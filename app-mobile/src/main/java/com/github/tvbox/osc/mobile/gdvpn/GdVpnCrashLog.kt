package com.github.tvbox.osc.mobile.gdvpn

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * GD VPN 崩溃日志捕获（Kimura 2026-12-29 令，只加捕获不改连接逻辑）。
 *
 * native abort（Go panic / SIGABRT）进程直接死，进程内 handler 写不了
 * 完整 Abort message。照 CatTV BootGuard 思路：下次启动读
 * ApplicationExitInfo 历史退出原因，native crash 的 tombstone trace
 * （含 Abort message 首行、signal、backtrace）整段落盘；连接前先落
 * attempt 标记（模式/节点类型/脱敏配置摘要/核心版本），崩溃报告与
 * 最近一次 attempt 对齐；再补 logcat 里 GdVpn/libbox/panic 相关段
 * （系统不给读就如实写明）。Java 未捕获异常走 handler 同步落盘再交回
 * 原 handler。报告存 filesDir/gdvpn/crash/，插件设置页查看/复制/分享，
 * 有新报告时插件打开提示。订阅链接/token/节点密码一律不进报告。
 */
object GdVpnCrashLog {
    private const val MAX_REPORTS = 5
    private const val MAX_TEXT = 120_000

    @Volatile private var handlerInstalled = false

    private fun dir(context: Context): File =
        File(context.filesDir, "gdvpn/crash").apply { mkdirs() }

    private fun stamp(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(millis))

    // ---------- 连接前 attempt 标记 ----------
    /**
     * 点连接时调用（ensureCore/start 之前）：进程若死在连接期，
     * 下次启动靠这份标记知道崩溃发生在哪个模式/哪类节点/什么配置形态。
     * config 只取结构摘要：outbound 类型计数、inbound 类型、dns 形态，
     * 不落 server 域名全称、uuid、password、订阅链接。
     */
    fun markAttempt(context: Context, mode: String, nodeTag: String, configJson: String) {
        runCatching {
            val summary = configSummary(configJson)
            val attempt = JSONObject()
                .put("at", System.currentTimeMillis())
                .put("mode", mode)
                .put("nodeTag", nodeTag)
                .put("coreVersion", GdVpnCore.CORE_VERSION)
                .put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
                .put("android", Build.VERSION.SDK_INT)
                .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                .put("configSummary", summary)
            File(dir(context), "last-attempt.json").writeText(attempt.toString())
            // 连接期 logcat 锚点：下次启动只捞这个时刻之后的段
            GdVpnStore.putSetting("crashAttemptAt", attempt.optLong("at"))
        }
    }

    private fun configSummary(configJson: String): JSONObject {
        val out = JSONObject()
        runCatching {
            val root = JSONObject(configJson)
            val outboundTypes = mutableMapOf<String, Int>()
            val outbounds = root.optJSONArray("outbounds") ?: JSONArray()
            for (i in 0 until outbounds.length()) {
                val type = outbounds.optJSONObject(i)?.optString("type") ?: continue
                outboundTypes[type] = (outboundTypes[type] ?: 0) + 1
            }
            out.put("outboundTypes", JSONObject(outboundTypes as Map<*, *>))
            val inboundTypes = mutableListOf<String>()
            val inbounds = root.optJSONArray("inbounds") ?: JSONArray()
            for (i in 0 until inbounds.length()) {
                inbounds.optJSONObject(i)?.optString("type")?.let { inboundTypes.add(it) }
            }
            out.put("inboundTypes", JSONArray(inboundTypes))
            out.put("hasDns", root.has("dns"))
            out.put("hasRoute", root.has("route"))
            out.put("hasTun", inboundTypes.contains("tun"))
            out.put("configBytes", configJson.length)
        }
        return out
    }

    private fun lastAttempt(context: Context): String = runCatching {
        val file = File(dir(context), "last-attempt.json")
        if (!file.isFile) return@runCatching "（无连接 attempt 标记）"
        val json = JSONObject(file.readText())
        buildString {
            appendLine("attempt 时间: ${stamp(json.optLong("at"))}")
            appendLine("模式: ${json.optString("mode")}")
            appendLine("节点: ${json.optString("nodeTag")}")
            appendLine("核心版本: ${json.optString("coreVersion")} abi=${json.optString("abi")}")
            appendLine("设备: ${json.optString("device")} Android SDK ${json.optInt("android")}")
            appendLine("配置摘要(脱敏): ${json.optJSONObject("configSummary")}")
        }
    }.getOrDefault("（attempt 标记读取失败）")

    // ---------- Java 未捕获异常 ----------
    fun installJavaHandler(context: Context) {
        if (handlerInstalled) return
        handlerInstalled = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val trace = StringWriter().also {
                    error.printStackTrace(PrintWriter(it))
                }.toString()
                // 只记 GD VPN 相关栈，避免把壳子其他崩溃算到 VPN 头上；
                // 栈里没有 gdvpn/libbox 就不落报告，照常交回原 handler。
                if (trace.contains("gdvpn") || trace.contains("libbox") ||
                    trace.contains("GdVpn")
                ) {
                    writeReport(
                        appContext, "java",
                        buildString {
                            appendLine("=== GD VPN 崩溃日志 (Java) ===")
                            appendLine("时间: ${stamp(System.currentTimeMillis())}")
                            appendLine("线程: ${thread.name}")
                            appendLine(lastAttempt(appContext))
                            appendLine("--- stack trace ---")
                            appendLine(trace)
                            appendLine("--- 运行日志尾段 ---")
                            appendLine(GdVpnCore.logs().takeLast(60).joinToString("\n"))
                        },
                    )
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    // ---------- 启动时收集 native 崩溃 ----------
    /**
     * onAppStart 调用：读 ApplicationExitInfo（API 30+），只收上次
     * 检查之后、且与连接 attempt 时间接近的 native crash / crash，
     * tombstone trace 整段落盘。返回新增报告数。
     */
    fun collectOnStart(context: Context): Int {
        installJavaHandler(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
        return runCatching {
            val activityManager =
                context.getSystemService(ActivityManager::class.java) ?: return@runCatching 0
            val lastChecked = GdVpnStore.settings().optLong("crashCheckedAt", 0L)
            val attemptAt = GdVpnStore.settings().optLong("crashAttemptAt", 0L)
            val reasons = activityManager.getHistoricalProcessExitReasons(
                context.packageName, 0, 20,
            )
            var added = 0
            var newest = lastChecked
            for (info in reasons) {
                if (info.timestamp <= lastChecked) continue
                newest = maxOf(newest, info.timestamp)
                val nativeCrash = info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
                val javaCrash = info.reason == ApplicationExitInfo.REASON_CRASH
                if (!nativeCrash && !javaCrash) continue
                // 只收连接 attempt 前后窗口内的崩溃（attempt 后 10 分钟），
                // 或 connectInProgress 标记还在（死在连接期）的崩溃；
                // 无 attempt 标记时 native crash 也收（libbox 只在 VPN 用）。
                val nearAttempt = attemptAt > 0 &&
                    info.timestamp >= attemptAt - 60_000 &&
                    info.timestamp <= attemptAt + 10 * 60_000
                val diedConnecting =
                    GdVpnStore.settings().optBoolean("connectInProgress", false)
                if (!nearAttempt && !diedConnecting && !nativeCrash) continue
                val trace = runCatching {
                    info.traceInputStream?.bufferedReader()?.readText().orEmpty()
                }.getOrDefault("")
                writeReport(
                    context, if (nativeCrash) "native" else "java-exit",
                    buildString {
                        appendLine("=== GD VPN 崩溃日志 (${if (nativeCrash) "native" else "java"}) ===")
                        appendLine("崩溃时间: ${stamp(info.timestamp)}")
                        appendLine("reason: ${info.reason} status: ${info.status} pid: ${info.pid}")
                        appendLine("description: ${info.description ?: ""}")
                        appendLine("importance: ${info.importance} pss: ${info.pss} rss: ${info.rss}")
                        appendLine("--- 连接 attempt ---")
                        appendLine(lastAttempt(context))
                        appendLine("--- tombstone / trace (Abort message 在此段首部) ---")
                        appendLine(trace.ifBlank { "（系统未提供 trace）" })
                        appendLine("--- libbox CrashReport (Go panic 尾段, 已脱敏) ---")
                        appendLine(crashReportTail(context))
                        appendLine("--- logcat 相关段 ---")
                        appendLine(logcatSection(attemptAt))
                        appendLine("--- 运行日志尾段 ---")
                        appendLine(GdVpnCore.logs().takeLast(60).joinToString("\n"))
                        appendLine("--- libbox 工作目录文件 ---")
                        appendLine(libboxFiles(context))
                    },
                )
                added++
            }
            GdVpnStore.putSetting("crashCheckedAt", maxOf(newest, System.currentTimeMillis()))
            if (added > 0) {
                GdVpnStore.putSetting("crashUnseen", true)
                GdVpnCore.log("收集到 $added 份 GD VPN 崩溃日志，设置页「崩溃日志」可查看复制")
            }
            added
        }.getOrDefault(0)
    }

    /** logcat 尾段过滤 GdVpn/libbox/panic/abort；读不到如实写明。 */
    private fun logcatSection(attemptAt: Long): String = runCatching {
        val process = Runtime.getRuntime().exec(
            arrayOf("logcat", "-d", "-t", "3000", "-v", "time"),
        )
        val text = process.inputStream.bufferedReader().readText()
        process.waitFor()
        val keys = listOf(
            "GdVpn", "libbox", "panic", "Abort", "abort", "SIGABRT",
            "go.", "runtime", "nekohasekai", "sing-box",
        )
        val lines = text.lineSequence()
            .filter { line -> keys.any { line.contains(it) } }
            .toList()
            .takeLast(300)
        if (lines.isEmpty()) {
            "（logcat 无相关段或系统不允许读取历史日志，attemptAt=$attemptAt）"
        } else {
            lines.joinToString("\n")
        }
    }.getOrElse { "（logcat 读取失败：${it.message}）" }

    private fun libboxFiles(context: Context): String = runCatching {
        val base = File(context.filesDir, "gdvpn")
        if (!base.isDirectory) return@runCatching "（无 gdvpn 目录）"
        base.walkTopDown().filter { it.isFile }
            .sortedByDescending { it.lastModified() }
            .take(30)
            .joinToString("\n") {
                "${it.relativeTo(base).path} ${it.length()}B ${stamp(it.lastModified())}"
            }
            .ifBlank { "（空）" }
    }.getOrDefault("（列目录失败）")

    /**
     * libbox Setup 把 Go stderr 重定向到 working/CrashReport-<source>.log，
     * Go panic 的完整 traceback 在那里，tombstone protobuf 只是乱码。
     * 取尾段并脱敏 uuid/IPv4 再进报告。
     */
    private fun crashReportTail(context: Context): String = runCatching {
        val working = File(context.filesDir, "gdvpn/working")
        val candidates = working.listFiles { f ->
            f.isFile && (f.name.startsWith("CrashReport-") || f.name.endsWith(".log"))
        }?.sortedByDescending { it.lastModified() }.orEmpty()
        val file = candidates.firstOrNull()
            ?: return@runCatching "（无 CrashReport 文件）"
        val text = file.readText()
        val tail = text.lineSequence().toList().takeLast(200).joinToString("\n")
        tail
            .replace(
                Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"),
                "<uuid>",
            )
            .replace(Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b"), "<ip>")
            .ifBlank { "（CrashReport 为空）" }
    }.getOrElse { "（CrashReport 读取失败：${it.message}）" }

    // ---------- 报告读写 ----------
    private fun writeReport(context: Context, kind: String, text: String) {
        val file = File(dir(context), "crash-${System.currentTimeMillis()}-$kind.txt")
        file.writeText(text.take(MAX_TEXT))
        GdVpnStore.putSetting("crashUnseen", true)
        // 只留最近 MAX_REPORTS 份
        dir(context).listFiles { f -> f.name.startsWith("crash-") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_REPORTS)
            ?.forEach { it.delete() }
    }

    fun reports(context: Context): List<File> =
        dir(context).listFiles { f -> f.name.startsWith("crash-") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun latestText(context: Context): String =
        reports(context).firstOrNull()?.let {
            runCatching { it.readText() }.getOrDefault("")
        } ?: ""

    fun hasUnseen(): Boolean = GdVpnStore.settings().optBoolean("crashUnseen", false)

    fun markSeen() = GdVpnStore.putSetting("crashUnseen", false)

    fun clear(context: Context) {
        reports(context).forEach { it.delete() }
        markSeen()
    }

    fun summaryJson(context: Context): JSONObject {
        val list = reports(context)
        return JSONObject()
            .put("count", list.size)
            .put("hasNew", hasUnseen() && list.isNotEmpty())
            .put("latestAt", list.firstOrNull()?.lastModified() ?: 0L)
    }
}
