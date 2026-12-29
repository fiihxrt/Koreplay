package com.github.tvbox.osc.mobile.gdvpn

import android.content.Context
import android.net.Network
import android.os.Build
import android.util.Log
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.TunOptions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * GD VPN 内核宿主（本体层）：sing-box 官方 libbox（GPL-3.0）。
 * Kimura 22:25 定：核心 .so 不进本体（本体不带 71MB），第一次
 * 打开/连接 GD VPN 时按 ABI 从咱们市场仓下载 zip、sha256 校验后
 * 缓存 filesDir/gdvpn-core/<版本>/，更新本体不重复下载。
 * classes.jar（234KB）留本体，System.load 下载的 libbox.so 后
 * go.Seq 的 loadLibrary("box") 已 patch 跳过，靠已 load 的库注册 JNI；proguard 整包 keep go/libbox 防 R8 裁剪 native 回调。
 * PlatformInterface 写法适配 sing-box-for-android（GPL-3.0）：
 * openTun 交给 GdVpnService（bootstrap 包），其余平台能力在此实现。
 * 内部模式不开 TUN：mixed 入站 + 壳子代理指向它（GdVpnApi 同步）。
 */
object GdVpnCore {
    private const val TAG = "GdVpn"
    private val executor = Executors.newSingleThreadExecutor()
    private var server: CommandServer? = null
    private var setupDone = false

    @Volatile var connected: Boolean = false
        private set
    @Volatile var connectedMode: String = ""
        private set
    @Volatile var startedAt: Long = 0
        private set

    /** TUN 打开回调：GdVpnService 注册，规则/全局模式才会被调用。 */
    @Volatile var tunOpener: ((TunOptions) -> Int)? = null
    @Volatile var protectFd: ((Int) -> Boolean)? = null
    @Volatile var onStopped: (() -> Unit)? = null

    // ---------- 核心按需下载 ----------
    const val CORE_VERSION = "v1.14.11"
    private val CORE_SHA = mapOf(
        "arm64-v8a" to ("e58a29941a79c818aca8a24747794b005114f7a3957b4b1282ea460f88c75b16" to
            "10a98212dbec0f1701c9f29c9d77cd94453fb9459eebeade9226b602a8c4e0b1"),
        "armeabi-v7a" to ("d7344891545f0482fcaafbf13caf17e66f6a29006ad55aeaf4c0c489b4d63e82" to
            "67342eedc6d72c1f573ff8da4a2e5bf52df225449051917fabd3e7ca6897f68a"),
    )
    @Volatile var coreReady: Boolean = false
        private set
    @Volatile var coreDownloading: Boolean = false
        private set
    @Volatile var coreProgress: Int = 0
        private set
    @Volatile var coreError: String = ""
        private set
    @Volatile private var coreLoaded: Boolean = false

    private fun coreAbi(): String =
        Build.SUPPORTED_ABIS.firstOrNull { it in CORE_SHA } ?: "arm64-v8a"

    private fun coreFile(context: Context): File =
        File(context.filesDir, "gdvpn-core/$CORE_VERSION/libbox.so")

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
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

    /** 已缓存且校验对 = ready（不重复下载）。 */
    fun refreshCoreReady(context: Context): Boolean {
        if (coreReady) return true
        val file = coreFile(context)
        val expected = CORE_SHA[coreAbi()]?.second
        coreReady = file.isFile && expected != null &&
            runCatching { sha256(file) == expected }.getOrDefault(false)
        return coreReady
    }

    /**
     * 确保核心已下载校验并加载。callback(error)，error=null 就绪。
     * 下载源咱们市场仓公开直链；校验失败不加载、删坏文件可重试。
     */
    fun ensureCore(context: Context, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                if (!refreshCoreReady(appContext)) {
                    downloadCore(appContext)
                }
                loadCore(appContext)
                coreError = ""
                callback(null)
            } catch (e: Throwable) {
                coreDownloading = false
                coreError = e.message ?: e.toString()
                runCatching { log("核心下载/加载失败：$coreError") }
                runCatching { callback(coreError) }
            }
        }
    }

    private fun downloadCore(context: Context) {
        val abi = coreAbi()
        val (zipSha, soSha) = CORE_SHA[abi]
            ?: throw IllegalStateException("不支持的架构 $abi")
        // Kimura 23:34 定：只用猫源同款代理头一个源，不直连兜底。
        // 钉 commit：代理对 main 路径缓存了旧 404，钉版实测 206。
        val url = "https://gh-proxy.org/https://raw.githubusercontent.com/" +
            "fiihxrt/Koreplay/62a33f08534df37791274ea33ea36d7a06493a59/" +
            "plugins-dist/libbox-$CORE_VERSION-$abi.zip"
        val dir = coreFile(context).parentFile.apply { mkdirs() }
        val zipFile = File(dir, "libbox.zip.tmp")
        val soTmp = File(dir, "libbox.so.tmp")
        coreDownloading = true
        coreProgress = 0
        log("首次使用，下载 sing-box 核心（$abi，约 27MB）…")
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
                zipFile.outputStream().use { output ->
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
            if (sha256(zipFile) != zipSha) {
                zipFile.delete()
                throw IllegalStateException("核心下载校验失败，已删除坏文件，请重试")
            }
            var extracted = false
            ZipInputStream(zipFile.inputStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == "libbox.so") {
                        soTmp.outputStream().use { zip.copyTo(it) }
                        extracted = true
                    }
                    entry = zip.nextEntry
                }
            }
            zipFile.delete()
            if (!extracted || sha256(soTmp) != soSha) {
                soTmp.delete()
                throw IllegalStateException("核心解压校验失败，请重试")
            }
            val target = coreFile(context)
            if (target.exists()) target.delete()
            if (!soTmp.renameTo(target)) {
                soTmp.copyTo(target, overwrite = true)
                soTmp.delete()
            }
            coreReady = true
            coreProgress = 100
            log("sing-box 核心下载完成并校验通过")
        } catch (e: Throwable) {
            zipFile.delete()
            soTmp.delete()
            throw if (e is IllegalStateException) e
            else IllegalStateException("核心下载失败（${e.message ?: e}），检查网络后重试")
        } finally {
            coreDownloading = false
        }
    }

    private fun loadCore(context: Context) {
        if (coreLoaded) return
        if (!refreshCoreReady(context)) {
            throw IllegalStateException("sing-box 核心未下载")
        }
        // 必须经 bootstrap 加载器 System.load：本类在 sealed core，
        // 在这里 load 库登记在 core 加载器名下，libbox 类（应用加载器）
        // 的 native 方法 ART 找不到符号，Go 回调里 SIGABRT（真机实锤
        // setMetered）。加载器内含全 setter 探针，关联不对当场抛错。
        com.github.tvbox.osc.mobile.bootstrap.GdVpnCoreLoader.load(
            context, coreFile(context).absolutePath,
        )
        coreLoaded = true
    }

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

    private fun ensureSetup(context: Context) {
        if (setupDone) return
        loadCore(context)
        val base = File(context.filesDir, "gdvpn").apply { mkdirs() }
        val working = File(base, "working").apply { mkdirs() }
        val options = SetupOptions().apply {
            basePath = base.absolutePath
            workingPath = working.absolutePath
            tempPath = context.cacheDir.absolutePath
            fixAndroidStack = true
            logMaxLines = 300
            crashReportSource = "GDVPN"
            appVersion = "1.0.0"
            appMarketingVersion = "GD VPN"
        }
        Libbox.setup(options)
        setupDone = true
        log("sing-box libbox ${Libbox.version()} 内核就绪")
    }

    fun checkConfig(context: Context, config: String) {
        ensureSetup(context)
        Libbox.checkConfig(config)
    }

    /** 启动/重载内核。回调在后台线程，error=null 表示成功。 */
    fun start(context: Context, config: String, mode: String, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                // 回调对象全在 bootstrap（应用加载器），sealed core 只
                // 经普通 lambda 回日志/TUN/protect，Go 不见 sealed 类。
                com.github.tvbox.osc.mobile.bootstrap.GdVpnPlatformHooks.logFn = { log(it) }
                com.github.tvbox.osc.mobile.bootstrap.GdVpnPlatformHooks.tunOpener = tunOpener
                com.github.tvbox.osc.mobile.bootstrap.GdVpnPlatformHooks.protectFd = protectFd
                com.github.tvbox.osc.mobile.bootstrap.GdVpnPlatformHooks.onServiceStop = {
                    connected = false
                    onStopped?.invoke()
                }
                ensureSetup(appContext)
                Libbox.checkConfig(config)
                val commandServer = server ?: Libbox.newCommandServer(
                    com.github.tvbox.osc.mobile.bootstrap.GdVpnCommandHandler,
                    com.github.tvbox.osc.mobile.bootstrap.GdVpnPlatform(appContext),
                ).also {
                    it.start()
                    server = it
                }
                commandServer.startOrReloadService(config, OverrideOptions())
                connected = true
                connectedMode = mode
                startedAt = System.currentTimeMillis()
                log("连接成功（${modeName(mode)}模式）")
                callback(null)
            } catch (e: Throwable) {
                // libbox 是 gomobile native 库：UnsatisfiedLinkError /
                // AbstractMethodError 等 Error 不在 Exception 范围，
                // 不抓会直接杀进程（真机配订阅后闪退实锤链）。
                connected = false
                runCatching { log("连接失败：${e.message ?: e.toString()}") }
                runCatching { callback(e.message ?: e.toString()) }
            }
        }
    }

    fun stop(callback: (() -> Unit)? = null) {
        executor.execute {
            runCatching { server?.closeService() }
            connected = false
            connectedMode = ""
            runCatching { log("已断开连接") }
            runCatching { callback?.invoke() }
        }
    }

    fun modeName(mode: String): String = when (mode) {
        GdVpnConfig.MODE_INTERNAL -> "内部"
        GdVpnConfig.MODE_GLOBAL -> "全局"
        else -> "规则"
    }

}
