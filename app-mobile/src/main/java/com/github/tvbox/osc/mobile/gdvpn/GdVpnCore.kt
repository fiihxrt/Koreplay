package com.github.tvbox.osc.mobile.gdvpn

import android.content.Context
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * GD VPN 内核宿主（本体层）：照猫包 v314 SingBox 段移植（Kimura 定：
 * 猫包在壳子里能运行 VPN 说明他写的对，抄那个）。形态与猫包一致：
 * 官方 sing-box 二进制云端下载缓存、JSONObject 配置写文件、启动前
 * `check -c` 校验不过不用、linker64 独立进程 `run -c 配置文件`、
 * 本地 mixed 代理 + clash_api、被杀自动拉起只有手动停止才停、
 * 内核日志落盘。进程崩只死子进程不带崩壳子，无 libbox/JNI/TUN。
 * 差异：下载源按 GD VPN 规矩只走 gh-proxy.org 单源不要兜底（猫包
 * 还有直连/CNB 镜像）；端口 mixed 2080/clash 9090；三模式全走
 * mixed 入站，规则/全局靠 route 分流（流量入口壳内 mixed）。
 */
object GdVpnCore {
    private const val TAG = "GdVpn"
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile var connected: Boolean = false
        private set
    @Volatile var connectedMode: String = ""
        private set
    @Volatile var startedAt: Long = 0
        private set
    @Volatile var lastExitCode: Int? = null
        private set

    private var process: Process? = null
    @Volatile private var manualStop = true
    @Volatile private var desiredMode = ""
    @Volatile private var desiredConfig = ""
    private var watchdogThread: Thread? = null
    @Volatile private var watchdogFails = 0
    @Volatile private var watchdogNextAt = 0L

    // ---------- 核心按需下载（照猫包 CLOUD_BIN：官方 1.12.12） ----------
    const val CORE_VERSION = "1.12.12"
    // arch -> tar.gz 内 sing-box md5（arm64 为猫包原值，实测一致）
    private val CORE_MD5 = mapOf(
        "arm64" to "71dbeab63e136150ac57415439093ea0",
        "arm" to "8f0faa44e098a21f3cb7b0346bf15f68",
    )
    @Volatile var coreReady: Boolean = false
        private set
    @Volatile var coreDownloading: Boolean = false
        private set
    @Volatile var coreProgress: Int = 0
        private set
    @Volatile var coreError: String = ""
        private set

    private fun coreArch(): String =
        if (Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }) "arm64" else "arm"

    private fun workDir(context: Context): File =
        File(context.filesDir, "gdvpn").apply { mkdirs() }

    private fun binFile(context: Context): File = File(workDir(context), "sing-box")
    private fun configFile(context: Context): File = File(workDir(context), "config.json")
    fun kernelLogFile(context: Context): File = File(workDir(context), "kernel.log")

    private fun md5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 已缓存且 md5 对 = ready（不重复下载，照猫包 findExistingBinary）。 */
    fun refreshCoreReady(context: Context): Boolean {
        if (coreReady) return true
        val file = binFile(context)
        val expected = CORE_MD5[coreArch()]
        coreReady = file.isFile && file.length() > 1_000_000 && expected != null &&
            runCatching { md5(file) == expected }.getOrDefault(false)
        return coreReady
    }

    /** 确保核心已下载校验。callback(error)，error=null 就绪。 */
    fun ensureCore(context: Context, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                if (!refreshCoreReady(appContext)) downloadCore(appContext)
                coreError = ""
                callback(null)
            } catch (e: Throwable) {
                coreDownloading = false
                coreError = e.message ?: e.toString()
                runCatching { log("核心下载失败：$coreError") }
                runCatching { callback(coreError) }
            }
        }
    }

    private fun downloadCore(context: Context) {
        val arch = coreArch()
        val expectedMd5 = CORE_MD5[arch]
            ?: throw IllegalStateException("不支持的架构 $arch")
        // Kimura 定：只用 gh-proxy.org 一个源，不直连不兜底。
        val url = "https://gh-proxy.org/https://github.com/SagerNet/sing-box/" +
            "releases/download/v$CORE_VERSION/sing-box-$CORE_VERSION-android-$arch.tar.gz"
        val dir = workDir(context)
        val tarFile = File(dir, "sing-box.tar.gz.tmp")
        val binTmp = File(dir, "sing-box.tmp")
        coreDownloading = true
        coreProgress = 0
        log("首次使用，下载 sing-box 核心 v$CORE_VERSION（$arch，约 15MB）…")
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) {
                throw IllegalStateException("核心下载失败 HTTP ${conn.responseCode}（代理源），点重试再下")
            }
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                tarFile.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) coreProgress = (done * 100 / total).toInt()
                    }
                }
            }
            if (!extractTarGz(tarFile, "sing-box", binTmp)) {
                throw IllegalStateException("核心解压失败，请重试")
            }
            tarFile.delete()
            val head = ByteArray(4)
            binTmp.inputStream().use { it.read(head) }
            if (binTmp.length() < 1_000_000 || head[0] != 0x7f.toByte() ||
                head[1] != 'E'.code.toByte()
            ) {
                binTmp.delete()
                throw IllegalStateException("下载内容不是 sing-box 二进制，请重试")
            }
            if (md5(binTmp) != expectedMd5) {
                binTmp.delete()
                throw IllegalStateException("核心 md5 校验失败，已删除坏文件，请重试")
            }
            val target = binFile(context)
            if (target.exists()) target.delete()
            if (!binTmp.renameTo(target)) {
                binTmp.copyTo(target, overwrite = true)
                binTmp.delete()
            }
            target.setExecutable(true, false)
            coreReady = true
            coreProgress = 100
            log("sing-box 核心 v$CORE_VERSION 下载完成并校验通过")
        } catch (e: Throwable) {
            tarFile.delete()
            binTmp.delete()
            throw if (e is IllegalStateException) e
            else IllegalStateException("核心下载失败（${e.message ?: e}），检查网络后重试")
        } finally {
            coreDownloading = false
        }
    }

    // ---------- 规则集本地缓存（gh-proxy.org 单源，照核心下载规矩） ----------
    private val RULE_SETS = listOf(
        "geoip-cn.srs" to
            "https://gh-proxy.org/https://raw.githubusercontent.com/SagerNet/sing-geoip/rule-set/geoip-cn.srs",
        "geosite-cn.srs" to
            "https://gh-proxy.org/https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-cn.srs",
    )
    private const val RULE_SET_MAX_AGE_MS = 7L * 24 * 3600 * 1000

    private fun ruleSetDir(context: Context): File =
        File(workDir(context), "rules").apply { mkdirs() }

    private fun ruleSetOk(file: File): Boolean {
        if (!file.isFile || file.length() < 10_000) return false
        val head = ByteArray(4)
        return runCatching {
            file.inputStream().use { it.read(head) }
            head[0] == 'S'.code.toByte() && head[1] == 'R'.code.toByte() &&
                head[2] == 'S'.code.toByte()
        }.getOrDefault(false)
    }

    /**
     * 确保 geoip-cn/geosite-cn .srs 已缓存本地。缺失或超 7 天经
     * gh-proxy.org 下载（校验 SRS 头+大小，原子替换）；下载失败
     * 有旧缓存用旧缓存，没有返回 null（配置不带 rule_set 直接起，
     * 不再首起 403 降级刷屏）。callback 在后台线程。
     */
    fun ensureRuleSets(context: Context, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            val dir = ruleSetDir(appContext)
            var allOk = true
            for ((name, url) in RULE_SETS) {
                val target = File(dir, name)
                val fresh = ruleSetOk(target) &&
                    System.currentTimeMillis() - target.lastModified() < RULE_SET_MAX_AGE_MS
                if (fresh) continue
                val tmp = File(dir, "$name.tmp")
                val downloaded = runCatching {
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10000
                    conn.readTimeout = 30000
                    conn.instanceFollowRedirects = true
                    check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { input.copyTo(it) }
                    }
                    check(ruleSetOk(tmp)) { "规则集校验失败" }
                    if (target.exists()) target.delete()
                    check(tmp.renameTo(target)) { "规则集落盘失败" }
                    log("规则集 $name 已缓存本地（${target.length() / 1024}KB）")
                }.onFailure {
                    tmp.delete()
                    log("规则集 $name 下载失败（${it.message}），" +
                        if (ruleSetOk(target)) "用旧缓存" else "本次不带规则集启动")
                }.isSuccess
                if (!downloaded && !ruleSetOk(target)) allOk = false
            }
            callback(if (allOk) dir.absolutePath else null)
        }
    }

    /** 照猫包 extractTarGz：tar 512 字节头逐项找目标文件。 */
    private fun extractTarGz(tarGz: File, wantedName: String, dest: File): Boolean {
        GZIPInputStream(tarGz.inputStream().buffered()).use { input ->
            val header = ByteArray(512)
            while (true) {
                var read = 0
                while (read < 512) {
                    val n = input.read(header, read, 512 - read)
                    if (n < 0) return false
                    read += n
                }
                if (header.all { it == 0.toByte() }) return false
                val name = String(header, 0, 100, Charsets.UTF_8).trim('\u0000', ' ')
                val sizeText = String(header, 124, 12, Charsets.UTF_8).trim('\u0000', ' ')
                val size = sizeText.toLongOrNull(8) ?: 0L
                val padded = ((size + 511) / 512) * 512
                if (name == wantedName || name.endsWith("/$wantedName")) {
                    dest.outputStream().use { output ->
                        var remaining = size
                        val buffer = ByteArray(1 shl 16)
                        while (remaining > 0) {
                            val n = input.read(
                                buffer, 0,
                                minOf(buffer.size.toLong(), remaining).toInt(),
                            )
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            remaining -= n
                        }
                    }
                    return dest.length() == size
                }
                var skip = padded
                val buffer = ByteArray(1 shl 16)
                while (skip > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), skip).toInt())
                    if (n < 0) return false
                    skip -= n
                }
            }
        }
    }

    // ---------- 日志 ----------
    private val logLock = Any()
    private val memoryLogs = mutableListOf<String>()

    fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "[$time] $message"
        Log.i(TAG, message)
        synchronized(logLock) {
            if (memoryLogs.isEmpty()) memoryLogs.addAll(GdVpnStore.logs())
            memoryLogs.add(line)
            while (memoryLogs.size > 300) memoryLogs.removeAt(0)
            GdVpnStore.saveLogs(memoryLogs)
        }
    }

    fun logs(): List<String> = synchronized(logLock) {
        if (memoryLogs.isEmpty()) memoryLogs.addAll(GdVpnStore.logs())
        memoryLogs.toList()
    }

    // ---------- 进程管理（照猫包 startKernelInner / runCheckGate） ----------
    private fun linkerPath(): String =
        if (coreArch() == "arm64") "/apex/com.android.runtime/bin/linker64"
        else "/apex/com.android.runtime/bin/linker"

    private fun runOnce(context: Context, args: List<String>, timeoutMs: Long): Pair<Int, String> {
        val command = listOf(linkerPath(), binFile(context).absolutePath) + args
        val proc = ProcessBuilder(command)
            .directory(workDir(context))
            .redirectErrorStream(true)
            .start()
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                proc.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(output) { output.append(line).append('\n') }
                }
            }
        }.apply { isDaemon = true; start() }
        val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly()
            return -1 to synchronized(output) { output.toString() }
        }
        reader.join(1000)
        return proc.exitValue() to synchronized(output) { output.toString() }
    }

    /**
     * 照猫包 runCheckGate + 兼容降级：check 不过先剥
     * route.rule_set/default_domain_resolver 及引用 rule_set 的
     * 规则再 check，仍不过不用。返回可用配置，null 表示失败。
     */
    private fun checkGate(context: Context, config: String): Pair<String?, String> {
        val tmp = File(workDir(context), "config_check.json")
        fun checkOnce(cfg: String): Pair<Int, String> {
            tmp.writeText(cfg)
            return runOnce(context, listOf("check", "-c", tmp.absolutePath), 30000)
        }
        var (code, out) = checkOnce(config)
        log("sing-box check code=$code" + if (code == 0) "" else " out=${out.takeLast(300)}")
        if (code == 0) { tmp.delete(); return config to "" }
        val compat = compatConfig(config)
        if (compat != null && compat != config) {
            val retry = checkOnce(compat)
            code = retry.first; out = retry.second
            log("sing-box check 兼容降级 code=$code" +
                if (code == 0) "" else " out=${out.takeLast(300)}")
            if (code == 0) { tmp.delete(); return compat to "" }
        }
        tmp.delete()
        return null to out.takeLast(300)
    }

    /** 兼容降级配置：剥 remote rule_set 及引用它的规则。 */
    private fun compatConfig(config: String): String? = runCatching {
        val json = JSONObject(config)
        json.optJSONObject("route")?.apply {
            remove("rule_set")
            remove("default_domain_resolver")
            optJSONArray("rules")?.let { rules ->
                val kept = JSONArray()
                for (i in 0 until rules.length()) {
                    val rule = rules.optJSONObject(i) ?: continue
                    if (!rule.has("rule_set")) kept.put(rule)
                }
                put("rules", kept)
            }
        }
        json.optJSONObject("dns")?.remove("rules")
        json.toString()
    }.getOrNull()?.takeIf { it != config }

    private fun portOpen(port: Int, timeoutMs: Int = 600): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), timeoutMs) }
        true
    }.getOrDefault(false)

    /** 启动/重载内核进程。回调在后台线程，error=null 表示成功。 */
    fun start(context: Context, config: String, mode: String, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                // 去重：已连接且同模式同配置、进程活着端口通，不重复
                // spawn（真机日志连接/模式切换重复起两次）。
                if (connected && connectedMode == mode && desiredConfig == config &&
                    process?.isAlive == true && portOpen(GdVpnConfig.MIXED_PORT)
                ) {
                    callback(null)
                    return@execute
                }
                if (!refreshCoreReady(appContext)) {
                    throw IllegalStateException("sing-box 核心未下载")
                }
                val (checkedRaw, checkError) = checkGate(appContext, config)
                val checked = checkedRaw
                    ?: throw IllegalStateException(
                        "sing-box check 未通过（配置错误）：$checkError",
                    )
                stopProcessLocked()
                // remote rule_set 首次下载失败内核直接 FATAL（本地
                // sing-box 1.12.12 实测）；照猫包兼容降级：首起失败
                // 剥 rule_set 再起一次，国内分流退化为网盘/私网直连。
                var effective = checked
                var lastError = ""
                var ready = false
                for (attempt in 0..1) {
                    configFile(appContext).writeText(effective)
                    val logFile = kernelLogFile(appContext)
                    if (logFile.isFile && logFile.length() > 2 * 1024 * 1024) {
                        runCatching { logFile.writeText("") }
                    }
                    logFile.appendText(
                        "\n[gdvpn] kernel spawn ${Date()} mode=$mode attempt=$attempt\n",
                    )
                    val command = listOf(
                        linkerPath(), binFile(appContext).absolutePath,
                        "run", "-c", configFile(appContext).absolutePath,
                    )
                    log("kernel spawn ${command.joinToString(" ")}")
                    val proc = ProcessBuilder(command)
                        .directory(workDir(appContext))
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
                        .start()
                    process = proc
                    val deadline = System.currentTimeMillis() + 15000
                    ready = false
                    while (System.currentTimeMillis() < deadline) {
                        if (!proc.isAlive) break
                        if (portOpen(GdVpnConfig.MIXED_PORT) &&
                            portOpen(GdVpnConfig.CLASH_PORT)
                        ) {
                            ready = true
                            break
                        }
                        Thread.sleep(300)
                    }
                    if (ready) break
                    val exit = if (proc.isAlive) null else proc.exitValue()
                    lastExitCode = exit
                    if (proc.isAlive) proc.destroyForcibly()
                    process = null
                    val tail = runCatching { logFile.readText().takeLast(500) }
                        .getOrDefault("")
                    lastError = "sing-box 内核启动失败" +
                        (exit?.let { "（退出码 $it）" } ?: "（端口未就绪）") +
                        "，日志尾：$tail"
                    val compat = if (attempt == 0) compatConfig(effective) else null
                    if (compat == null) break
                    log("内核首起失败，兼容降级剥 rule_set 重试（详情见 kernel.log）")
                    effective = compat
                }
                if (!ready) {
                    connected = false
                    throw IllegalStateException(lastError)
                }
                manualStop = false
                desiredMode = mode
                desiredConfig = effective
                connected = true
                connectedMode = mode
                startedAt = System.currentTimeMillis()
                watchdogFails = 0
                watchdogNextAt = 0
                startWatchdog(appContext)
                log("连接成功（${modeName(mode)}模式，mixed 127.0.0.1:${GdVpnConfig.MIXED_PORT}）")
                callback(null)
            } catch (e: Throwable) {
                connected = false
                runCatching { log("连接失败：${e.message ?: e.toString()}") }
                runCatching { callback(e.message ?: e.toString()) }
            }
        }
    }

    private fun stopProcessLocked() {
        val proc = process ?: return
        process = null
        runCatching {
            proc.destroy()
            if (!proc.waitFor(5, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                proc.waitFor(3, TimeUnit.SECONDS)
            }
            lastExitCode = runCatching { proc.exitValue() }.getOrNull()
        }
    }

    /** 手动停止：保活不再拉起（照猫包 manualStop）。 */
    fun stop(callback: (() -> Unit)? = null) {
        executor.execute {
            manualStop = true
            stopProcessLocked()
            connected = false
            connectedMode = ""
            runCatching { log("已断开连接") }
            runCatching { callback?.invoke() }
        }
    }

    /** 照猫包 watchdogTick：被杀自动拉起，退避重试，手动停才停。 */
    private fun startWatchdog(context: Context) {
        if (watchdogThread?.isAlive == true) return
        watchdogThread = Thread {
            while (true) {
                try {
                    Thread.sleep(15000)
                    if (manualStop || desiredConfig.isBlank()) continue
                    if (portOpen(GdVpnConfig.MIXED_PORT, 400)) {
                        if (watchdogFails > 0) log("watchdog: mixed 端口恢复")
                        watchdogFails = 0
                        watchdogNextAt = 0
                        if (!connected) connected = true
                        continue
                    }
                    val now = System.currentTimeMillis()
                    if (now < watchdogNextAt) continue
                    connected = false
                    log("watchdog 拉起：mixed ${GdVpnConfig.MIXED_PORT} 未监听（内核被杀或退出）")
                    val latch = CountDownLatch(1)
                    var error: String? = null
                    start(context, desiredConfig, desiredMode) {
                        error = it
                        latch.countDown()
                    }
                    latch.await(60, TimeUnit.SECONDS)
                    if (error == null) {
                        watchdogFails = 0
                        watchdogNextAt = 0
                        log("watchdog 拉起成功")
                    } else {
                        watchdogFails++
                        val delay = minOf(
                            5 * 60 * 1000L,
                            15000L shl minOf(watchdogFails - 1, 5),
                        )
                        watchdogNextAt = System.currentTimeMillis() + delay
                        log("watchdog 拉起失败：$error，${delay / 1000}s 后重试")
                    }
                } catch (e: InterruptedException) {
                    return@Thread
                } catch (e: Throwable) {
                    runCatching { log("watchdog 异常：${e.message}") }
                }
            }
        }.apply { isDaemon = true; name = "gdvpn-watchdog"; start() }
        log("watchdog started interval=15000ms manualStop=$manualStop")
    }

    fun modeName(mode: String): String = when (mode) {
        GdVpnConfig.MODE_INTERNAL -> "内部"
        GdVpnConfig.MODE_GLOBAL -> "全局"
        else -> "规则"
    }
}
