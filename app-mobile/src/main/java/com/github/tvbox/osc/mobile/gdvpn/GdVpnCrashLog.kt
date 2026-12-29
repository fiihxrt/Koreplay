package com.github.tvbox.osc.mobile.gdvpn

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
 * GD VPN 进程日志（重写版保留改记）：内核是独立 sing-box 进程，
 * 崩溃面只剩子进程。连接前落 attempt 标记（模式/节点/脱敏配置
 * 摘要/核心版本）；设置页「崩溃日志」显示 attempt + 内核
 * kernel.log 尾段 + 最近退出码；Java 未捕获异常仍 handler 落盘。
 * 订阅链接/token/节点密码一律不进报告，uuid/IP 脱敏。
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
                if (trace.contains("gdvpn") || trace.contains("GdVpn")) {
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

    /** onAppStart 调用：装 Java handler；内核日志常驻可查。 */
    fun collectOnStart(context: Context): Int {
        installJavaHandler(context)
        return 0
    }

    /** 内核 kernel.log 尾段，脱敏 uuid/IPv4。 */
    private fun kernelLogTail(context: Context): String = runCatching {
        val file = GdVpnCore.kernelLogFile(context)
        if (!file.isFile) return@runCatching "（无 kernel.log，内核还没启动过）"
        val tail = file.readText().lineSequence().toList()
            .takeLast(200).joinToString("\n")
        tail
            .replace(
                Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"),
                "<uuid>",
            )
            .replace(Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b"), "<ip>")
            .ifBlank { "（kernel.log 为空）" }
    }.getOrElse { "（kernel.log 读取失败：${it.message}）" }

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

    fun latestText(context: Context): String {
        val report = reports(context).firstOrNull()?.let {
            runCatching { it.readText() }.getOrDefault("")
        }.orEmpty()
        return buildString {
            appendLine("=== GD VPN 内核进程日志 ===")
            appendLine("最近退出码: ${GdVpnCore.lastExitCode ?: "（无/运行中）"}")
            appendLine("--- 连接 attempt ---")
            appendLine(lastAttempt(context))
            appendLine("--- kernel.log 尾段(脱敏) ---")
            appendLine(kernelLogTail(context))
            appendLine("--- 运行日志尾段 ---")
            appendLine(GdVpnCore.logs().takeLast(60).joinToString("\n"))
            if (report.isNotBlank()) {
                appendLine("--- 最近 Java 崩溃报告 ---")
                appendLine(report)
            }
        }
    }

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
