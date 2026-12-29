package com.github.tvbox.osc.mobile.gdvpn

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.github.tvbox.osc.bean.ProxyRule
import com.github.tvbox.osc.mobile.bootstrap.GdVpnService
import com.github.tvbox.osc.util.OkGoHelper
import com.google.gson.Gson
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * GD VPN 本体门面：插件 UI 只调这里。订阅导入/更新/切换、节点测速
 * 点选、三模式启停、排除名单、网络检测、日志、开机自动连接、订阅
 * 自动更新、自动选最快都在本体真实现，不留 stub。
 * 内部模式：sing-box mixed 入站 127.0.0.1:2080，壳子 OkHttp 规则
 * （照 VpmProxy）+ WebView ProxyController 同步指向它，影视＋插件
 * 页面随之走代理；猫源站源默认直连，单独开关打开才进代理规则。
 */
object GdVpnApi {
    const val REQUEST_CODE = 0x7672
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingAuth = ConcurrentHashMap<Int, (Boolean) -> Unit>()
    private var activeRule: ProxyRule? = null
    @Volatile private var trafficUp: Long = 0
    @Volatile private var trafficDown: Long = 0

    // ---------- 状态 ----------
    fun stateJson(): String {
        val settings = GdVpnStore.settings()
        val subs = GdVpnStore.subs()
        val current = GdVpnStore.currentSub()
        val subList = JSONArray()
        for (i in 0 until subs.length()) {
            val sub = subs.optJSONObject(i) ?: continue
            subList.put(JSONObject()
                .put("id", sub.optString("id"))
                .put("name", sub.optString("name"))
                .put("url", sub.optString("url"))
                .put("nodeCount", sub.optJSONArray("nodes")?.length() ?: 0)
                .put("updatedAt", sub.optLong("updatedAt"))
                .put("using", sub.optString("id") == current?.optString("id"))
                .put("traffic", sub.optJSONObject("traffic") ?: JSONObject.NULL))
        }
        val nodes = JSONArray()
        val currentNodes = current?.optJSONArray("nodes") ?: JSONArray()
        val speeds = settings.optJSONObject("speeds") ?: JSONObject()
        for (i in 0 until currentNodes.length()) {
            val node = currentNodes.optJSONObject(i) ?: continue
            val tag = node.optString("tag")
            nodes.put(JSONObject()
                .put("tag", tag)
                .put("type", node.optString("type"))
                .put("server", node.optString("server"))
                .put("ms", if (speeds.has(tag)) speeds.optInt(tag) else JSONObject.NULL))
        }
        refreshTraffic()
        appContext?.let { GdVpnCore.refreshCoreReady(it) }
        return JSONObject()
            .put("core", JSONObject()
                .put("ready", GdVpnCore.coreReady)
                .put("downloading", GdVpnCore.coreDownloading)
                .put("progress", GdVpnCore.coreProgress)
                .put("error", GdVpnCore.coreError))
            .put("connected", GdVpnCore.connected)
            .put("mode", settings.optString("mode", GdVpnConfig.MODE_INTERNAL))
            .put("selectedNode", settings.optString("selectedNode"))
            .put("startedAt", GdVpnCore.startedAt)
            .put("trafficUp", trafficUp)
            .put("trafficDown", trafficDown)
            .put("currentSub", if (current == null) JSONObject.NULL else JSONObject()
                .put("id", current.optString("id"))
                .put("name", current.optString("name"))
                .put("nodeCount", currentNodes.length())
                .put("updatedAt", current.optLong("updatedAt"))
                .put("traffic", current.optJSONObject("traffic") ?: JSONObject.NULL))
            .put("subs", subList)
            .put("nodes", nodes)
            .put("settings", JSONObject()
                .put("autoConnect", settings.optBoolean("autoConnect", false))
                .put("autoUpdateSub", settings.optBoolean("autoUpdateSub", true))
                .put("autoFastest", settings.optBoolean("autoFastest", false))
                .put("proxyCatSource", settings.optBoolean("proxyCatSource", false)))
            .put("excludeApps", settings.optJSONArray("excludeApps") ?: JSONArray())
            .put("logs", JSONArray(GdVpnCore.logs()))
            .put("crash", appContext?.let { GdVpnCrashLog.summaryJson(it) }
                ?: JSONObject().put("count", 0).put("hasNew", false).put("latestAt", 0L))
            .toString()
    }

    fun notificationText(): String {
        val settings = GdVpnStore.settings()
        val node = settings.optString("selectedNode")
        val mode = GdVpnCore.modeName(settings.optString("mode", GdVpnConfig.MODE_RULE))
        return if (node.isBlank()) "$mode 模式已连接" else "$mode 模式 · $node"
    }

    // ---------- 订阅 ----------
    fun importSub(url: String, callback: (String?) -> Unit) {
        executor.execute {
            try {
                val (content, traffic) = fetchSub(url)
                val nodes = GdVpnParser.parse(content)
                if (nodes.isEmpty()) throw IllegalStateException("订阅里没解析到节点")
                val subs = GdVpnStore.subs()
                val name = subNameFromUrl(url, subs.length())
                val sub = JSONObject()
                    .put("id", UUID.randomUUID().toString())
                    .put("name", name)
                    .put("url", url)
                    .put("nodes", GdVpnParser.nodesToJson(nodes))
                    .put("updatedAt", System.currentTimeMillis())
                    .put("traffic", traffic ?: JSONObject.NULL)
                subs.put(sub)
                GdVpnStore.saveSubs(subs)
                if (GdVpnStore.currentSub()?.optString("id") == sub.optString("id") ||
                    subs.length() == 1
                ) {
                    GdVpnStore.putSetting("currentSubId", sub.optString("id"))
                    GdVpnStore.putSetting("selectedNode", nodes.first().optString("tag"))
                }
                GdVpnCore.log("导入订阅 $name，解析到 ${nodes.size} 个节点")
                callback(null)
            } catch (e: Throwable) {
                GdVpnCore.log("导入订阅失败：${e.message}")
                callback(e.message ?: "导入失败")
            }
        }
    }

    fun updateSub(id: String, callback: (String?) -> Unit) {
        executor.execute {
            try {
                val subs = GdVpnStore.subs()
                var target: JSONObject? = null
                for (i in 0 until subs.length()) {
                    val sub = subs.optJSONObject(i) ?: continue
                    if (sub.optString("id") == id) target = sub
                }
                val sub = target ?: throw IllegalStateException("订阅不存在")
                val (content, traffic) = fetchSub(sub.optString("url"))
                val nodes = GdVpnParser.parse(content)
                if (nodes.isEmpty()) throw IllegalStateException("订阅里没解析到节点")
                sub.put("nodes", GdVpnParser.nodesToJson(nodes))
                    .put("updatedAt", System.currentTimeMillis())
                    .put("traffic", traffic ?: JSONObject.NULL)
                GdVpnStore.saveSubs(subs)
                GdVpnCore.log("订阅 ${sub.optString("name")} 更新完成，${nodes.size} 个节点")
                if (GdVpnCore.connected &&
                    GdVpnStore.currentSub()?.optString("id") == id
                ) {
                    reloadIfConnected(null)
                }
                callback(null)
            } catch (e: Throwable) {
                GdVpnCore.log("更新订阅失败：${e.message}")
                callback(e.message ?: "更新失败")
            }
        }
    }

    fun useSub(id: String, callback: (String?) -> Unit) {
        val subs = GdVpnStore.subs()
        for (i in 0 until subs.length()) {
            val sub = subs.optJSONObject(i) ?: continue
            if (sub.optString("id") == id) {
                GdVpnStore.putSetting("currentSubId", id)
                val first = sub.optJSONArray("nodes")?.optJSONObject(0)
                if (first != null) {
                    GdVpnStore.putSetting("selectedNode", first.optString("tag"))
                }
                GdVpnCore.log("切换订阅 → ${sub.optString("name")}")
                reloadIfConnected(callback)
                return
            }
        }
        callback("订阅不存在")
    }

    fun deleteSub(id: String) {
        val subs = GdVpnStore.subs()
        val kept = JSONArray()
        for (i in 0 until subs.length()) {
            val sub = subs.optJSONObject(i) ?: continue
            if (sub.optString("id") != id) kept.put(sub)
        }
        GdVpnStore.saveSubs(kept)
        if (GdVpnStore.settings().optString("currentSubId") == id) {
            val first = kept.optJSONObject(0)
            GdVpnStore.putSetting("currentSubId", first?.optString("id") ?: "")
            GdVpnStore.putSetting(
                "selectedNode",
                first?.optJSONArray("nodes")?.optJSONObject(0)?.optString("tag") ?: "",
            )
        }
        GdVpnCore.log("删除订阅")
    }

    /** 订阅改名：名字存 Hawk 订阅表，更新订阅不覆盖自定义名。 */
    fun renameSub(id: String, name: String) {
        val value = name.trim()
        if (value.isEmpty()) return
        val subs = GdVpnStore.subs()
        for (i in 0 until subs.length()) {
            val sub = subs.optJSONObject(i) ?: continue
            if (sub.optString("id") == id) {
                sub.put("name", value).put("customName", true)
                GdVpnStore.saveSubs(subs)
                GdVpnCore.log("订阅改名 → $value")
                return
            }
        }
    }

    private fun subNameFromUrl(url: String, index: Int): String {
        val host = runCatching { URL(url).host }.getOrNull().orEmpty()
        return if (host.isBlank()) "订阅 ${index + 1}" else host
    }

    private fun fetchSub(url: String): Pair<String, JSONObject?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "clash.meta")
        connection.instanceFollowRedirects = true
        val traffic = GdVpnParser.trafficFromHeader(
            connection.getHeaderField("subscription-userinfo"),
        )
        val content = connection.inputStream.bufferedReader().use(BufferedReader::readText)
        return content to traffic
    }

    // ---------- 节点 ----------
    fun selectNode(tag: String, callback: (String?) -> Unit) {
        GdVpnStore.putSetting("selectedNode", tag)
        GdVpnCore.log("切换节点 → $tag")
        // 连接中切换：clash_api 切 selector 立即生效，不重启内核
        if (GdVpnCore.connected &&
            !GdVpnStore.settingBool("autoFastest", false)
        ) {
            executor.execute {
                val ok = runCatching {
                    val conn = URL(
                        "http://127.0.0.1:${GdVpnConfig.CLASH_PORT}/proxies/proxy",
                    ).openConnection() as HttpURLConnection
                    conn.requestMethod = "PUT"
                    conn.doOutput = true
                    conn.outputStream.use {
                        it.write(JSONObject().put("name", tag).toString().toByteArray())
                    }
                    conn.responseCode in 200..299
                }.getOrDefault(false)
                if (!ok) reloadIfConnected(callback) else callback(null)
            }
        } else {
            callback(null)
        }
    }

    /** TCP 连接延迟测速（真实连节点 server:port），结果存 Hawk。 */
    fun speedTest(callback: (String?) -> Unit) {
        executor.execute {
            val nodes = GdVpnStore.currentSub()?.optJSONArray("nodes") ?: JSONArray()
            val speeds = JSONObject()
            val pool = Executors.newFixedThreadPool(8)
            val futures = mutableListOf<java.util.concurrent.Future<*>>()
            for (i in 0 until nodes.length()) {
                val node = nodes.optJSONObject(i) ?: continue
                futures.add(pool.submit {
                    val ms = tcpLatency(
                        node.optString("server"), node.optInt("server_port"),
                    )
                    synchronized(speeds) {
                        if (ms != null) speeds.put(node.optString("tag"), ms)
                    }
                })
            }
            futures.forEach { runCatching { it.get() } }
            pool.shutdown()
            GdVpnStore.putSetting("speeds", speeds)
            var bestTag = ""
            var bestMs = Int.MAX_VALUE
            speeds.keys().forEach { tag ->
                val ms = speeds.optInt(tag)
                if (ms < bestMs) { bestMs = ms; bestTag = tag }
            }
            if (bestTag.isNotBlank()) {
                GdVpnCore.log("测速完成，最快 $bestTag $bestMs ms")
            } else {
                GdVpnCore.log("测速完成，没有节点连通")
            }
            callback(if (bestTag.isBlank()) null else "$bestTag $bestMs ms")
        }
    }

    private fun tcpLatency(host: String, port: Int): Int? {
        if (host.isBlank() || port <= 0) return null
        val started = System.currentTimeMillis()
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 3000)
            }
            (System.currentTimeMillis() - started).toInt()
        }.getOrNull()
    }

    // ---------- 启停 / 模式 ----------
    fun setMode(mode: String, activity: Activity?, callback: (String?) -> Unit) {
        GdVpnStore.putSetting("mode", mode)
        GdVpnCore.log("模式切换 → ${GdVpnCore.modeName(mode)}")
        if (GdVpnCore.connected) {
            connect(activity, callback)
        } else {
            callback(null)
        }
    }

    /** 页面打开时预下载核心（首次），进度经 state.core 回页面。 */
    fun ensureCore(callback: (String?) -> Unit) {
        val context = appContext
        if (context == null) {
            callback("壳子还没就绪")
            return
        }
        GdVpnCore.ensureCore(context, callback)
    }

    fun connect(activity: Activity?, callback: (String?) -> Unit) {
        val settings = GdVpnStore.settings()
        val mode = settings.optString("mode", GdVpnConfig.MODE_INTERNAL)
        val current = GdVpnStore.currentSub()
        val nodes = current?.optJSONArray("nodes")
        if (current == null || nodes == null || nodes.length() == 0) {
            callback("先导入订阅")
            return
        }
        // 连接中标记：进程若死在连接期（native 崩溃抓不到），
        // 下次启动 onAppStart 见标记自动禁用自动连接自救。
        GdVpnStore.putSetting("connectInProgress", true)
        val finishConnect: (String?) -> Unit = { error ->
            GdVpnStore.putSetting("connectInProgress", false)
            if (error == null) GdVpnStore.putSetting("connectEverSucceeded", true)
            callback(error)
        }
        val startCore = {
            val exclude = mutableListOf<String>()
            val excludeApps = settings.optJSONArray("excludeApps") ?: JSONArray()
            for (i in 0 until excludeApps.length()) {
                val app = excludeApps.optJSONObject(i) ?: continue
                if (app.optBoolean("on")) exclude.add(app.optString("pkg"))
            }
            val config = GdVpnConfig.build(
                nodes,
                settings.optString("selectedNode"),
                mode,
                exclude,
                settings.optBoolean("autoFastest", false),
            )
            val context = activity?.applicationContext ?: appContext
            if (context == null) {
                finishConnect("壳子还没就绪")
            } else {
                // 崩溃捕获：连接前落 attempt 标记（脱敏），进程死在
                // 连接期时下次启动靠它对齐 ApplicationExitInfo 报告。
                GdVpnCrashLog.markAttempt(
                    context, mode, settings.optString("selectedNode"), config,
                )
                if (mode != GdVpnConfig.MODE_INTERNAL) {
                    GdVpnService.start(context)
                }
                GdVpnCore.start(context, config, mode) { error ->
                    if (error == null) {
                        applyInternalProxy(mode)
                        trafficUp = 0; trafficDown = 0
                    } else if (mode != GdVpnConfig.MODE_INTERNAL) {
                        GdVpnService.stop(context)
                    }
                    finishConnect(error)
                }
            }
        }
        val context0 = activity?.applicationContext ?: appContext
        if (context0 == null) {
            finishConnect("壳子还没就绪")
            return
        }
        // 首次连接先下载核心（进度回页面），失败 toast 可重试
        GdVpnCore.ensureCore(context0) { coreError ->
            if (coreError != null) {
                finishConnect(coreError)
                return@ensureCore
            }
            try {
            if (mode == GdVpnConfig.MODE_INTERNAL) {
                startCore()
            } else {
                requestVpnAuth(activity) { granted ->
                    if (granted) {
                        runCatching { startCore() }
                            .onFailure { finishConnect(it.message ?: it.toString()) }
                    } else {
                        finishConnect("没有 VPN 授权")
                    }
                }
            }
            } catch (e: Throwable) {
                GdVpnCore.log("连接失败：${e.message ?: e.toString()}")
                finishConnect(e.message ?: e.toString())
            }
        }
    }

    fun disconnect(callback: (() -> Unit)? = null) {
        removeInternalProxy()
        GdVpnCore.stop {
            GdVpnService.instance?.shutdown()
            callback?.invoke()
        }
    }

    fun disconnectFromNotification() {
        removeInternalProxy()
        GdVpnCore.stop { GdVpnService.instance?.shutdown() }
    }

    private fun reloadIfConnected(callback: ((String?) -> Unit)?) {
        if (!GdVpnCore.connected) {
            callback?.invoke(null)
            return
        }
        connect(null) { error -> callback?.invoke(error) }
    }

    @Volatile var appContext: Context? = null

    private fun requestVpnAuth(activity: Activity?, callback: (Boolean) -> Unit) {
        val context = activity ?: appContext
        if (context == null) {
            callback(false)
            return
        }
        val intent: Intent? = VpnService.prepare(context)
        if (intent == null) {
            callback(true)
            return
        }
        if (activity == null) {
            GdVpnCore.log("需要 VPN 授权，请打开 GD VPN 点连接")
            callback(false)
            return
        }
        pendingAuth[REQUEST_CODE] = callback
        activity.startActivityForResult(intent, REQUEST_CODE)
    }

    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean {
        val callback = pendingAuth.remove(requestCode) ?: return false
        callback(resultCode == Activity.RESULT_OK)
        return true
    }

    // ---------- 内部模式代理同步 ----------
    @Synchronized
    private fun applyInternalProxy(mode: String) {
        removeInternalProxyLocked()
        if (mode != GdVpnConfig.MODE_INTERNAL) {
            clearWebViewProxy()
            return
        }
        val proxyCat = GdVpnStore.settingBool("proxyCatSource", false)
        // 壳子 OkHttp：国内网盘直链直连，其余走代理；猫源默认直连，
        // 规则里网盘域名负向先行，猫源本地服务 127.0.0.1 天然不进。
        val excluded = GdVpnConfig.PAN_DIRECT
        val alternation = excluded.joinToString("|") { Regex.escape(it) }
        val hostRule = "^(?!.*\\.($alternation)$|($alternation)$).*"
        val rule = Gson().fromJson(
            Gson().toJson(
                mapOf(
                    "name" to "gdvpn-internal",
                    "hosts" to listOf(hostRule),
                    "urls" to listOf("http://127.0.0.1:${GdVpnConfig.MIXED_PORT}"),
                ),
            ),
            ProxyRule::class.java,
        )
        activeRule = rule
        OkGoHelper.proxySelector().addAll(listOf(rule))
        // WebView（含影视＋插件页面）同步 ProxyController
        mainHandler.post {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                val bypass = GdVpnConfig.PAN_DIRECT.map { "*.$it" } +
                    listOf("127.0.0.1", "localhost")
                val config = ProxyConfig.Builder()
                    .addProxyRule("127.0.0.1:${GdVpnConfig.MIXED_PORT}")
                    .apply { bypass.forEach { addBypassRule(it) } }
                    .build()
                ProxyController.getInstance().setProxyOverride(config, { it.run() }) {
                    GdVpnCore.log("WebView 代理已同步（影视＋插件页面走内部代理）")
                }
            }
        }
        GdVpnCore.log(
            "内部代理已挂到壳子流量（网盘直连，猫源${if (proxyCat) "走代理" else "直连"}）",
        )
    }

    @Synchronized
    private fun removeInternalProxy() {
        removeInternalProxyLocked()
        clearWebViewProxy()
    }

    private fun removeInternalProxyLocked() {
        activeRule?.let { OkGoHelper.proxySelector().getProxy().remove(it) }
        activeRule = null
    }

    private fun clearWebViewProxy() {
        mainHandler.post {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                ProxyController.getInstance().clearProxyOverride({ it.run() }) {}
            }
        }
    }

    // ---------- 设置 / 排除名单 ----------
    fun setSetting(key: String, value: Boolean) {
        GdVpnStore.putSetting(key, value)
        GdVpnCore.log("$key → ${if (value) "开" else "关"}")
        if (key == "autoFastest" || key == "proxyCatSource") {
            reloadIfConnected(null)
        }
    }

    /** 已安装 App 列表（排除名单勾选），带当前开关状态。 */
    fun installedApps(context: Context): String {
        val settings = GdVpnStore.settings()
        val excludeApps = settings.optJSONArray("excludeApps") ?: JSONArray()
        val state = mutableMapOf<String, Boolean>()
        for (i in 0 until excludeApps.length()) {
            val app = excludeApps.optJSONObject(i) ?: continue
            state[app.optString("pkg")] = app.optBoolean("on")
        }
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(0)
            .filter { it.packageName != context.packageName }
            .sortedBy { pm.getApplicationLabel(it).toString() }
        val list = JSONArray()
        for (app in apps) {
            val system = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            list.put(JSONObject()
                .put("app", pm.getApplicationLabel(app).toString())
                .put("pkg", app.packageName)
                .put("system", system)
                .put("on", state[app.packageName] ?: false))
        }
        return list.toString()
    }

    fun setExcludeApp(pkg: String, appName: String, on: Boolean) {
        val settings = GdVpnStore.settings()
        val excludeApps = settings.optJSONArray("excludeApps") ?: JSONArray()
        var found = false
        for (i in 0 until excludeApps.length()) {
            val app = excludeApps.optJSONObject(i) ?: continue
            if (app.optString("pkg") == pkg) {
                app.put("on", on).put("app", appName)
                found = true
            }
        }
        if (!found) {
            excludeApps.put(JSONObject().put("pkg", pkg).put("app", appName).put("on", on))
        }
        GdVpnStore.putSetting("excludeApps", excludeApps)
        GdVpnCore.log("排除名单：$appName ${if (on) "已加入" else "已移除"}")
        reloadIfConnected(null)
    }

    // ---------- 网络检测 ----------
    fun networkCheck(callback: (String) -> Unit) {
        executor.execute {
            val results = JSONArray()
            fun add(name: String, ok: Boolean, detail: String) {
                results.put(JSONObject().put("name", name)
                    .put("ok", ok).put("detail", detail))
            }
            // 出口 IP（连接时经代理/隧道，未连接为直连出口）
            val ip = runCatching {
                var conn = URL("https://api.ipify.org").openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                if (GdVpnCore.connected &&
                    GdVpnCore.connectedMode == GdVpnConfig.MODE_INTERNAL
                ) {
                    conn = URL("https://api.ipify.org").openConnection(
                        java.net.Proxy(
                            java.net.Proxy.Type.HTTP,
                            InetSocketAddress("127.0.0.1", GdVpnConfig.MIXED_PORT),
                        ),
                    ) as HttpURLConnection
                    conn.connectTimeout = 8000; conn.readTimeout = 8000
                }
                conn.inputStream.bufferedReader().use(BufferedReader::readText).trim()
            }.getOrNull()
            add("出口 IP", ip != null, ip ?: "获取失败")
            val dnsMs = runCatching {
                val started = System.currentTimeMillis()
                java.net.InetAddress.getByName("www.baidu.com")
                System.currentTimeMillis() - started
            }.getOrNull()
            add("DNS 解析", dnsMs != null, if (dnsMs != null) "正常 · $dnsMs ms" else "失败")
            val google = httpLatency("https://www.google.com/generate_204")
            add("Google 连通性", google != null, google?.let { "正常 · $it ms" } ?: "不通")
            val youtube = httpLatency("https://www.youtube.com/generate_204")
            add("YouTube 连通性", youtube != null, youtube?.let { "正常 · $it ms" } ?: "不通")
            val domestic = httpLatency("https://www.baidu.com")
            add("国内直连", domestic != null, domestic?.let { "正常 · $it ms" } ?: "不通")
            GdVpnCore.log("网络检测完成")
            callback(results.toString())
        }
    }

    private fun httpLatency(url: String): Long? = runCatching {
        val started = System.currentTimeMillis()
        var conn = URL(url).openConnection() as HttpURLConnection
        if (GdVpnCore.connected &&
            GdVpnCore.connectedMode == GdVpnConfig.MODE_INTERNAL &&
            !url.contains("baidu")
        ) {
            conn = URL(url).openConnection(
                java.net.Proxy(
                    java.net.Proxy.Type.HTTP,
                    InetSocketAddress("127.0.0.1", GdVpnConfig.MIXED_PORT),
                ),
            ) as HttpURLConnection
        }
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.instanceFollowRedirects = false
        conn.responseCode
        System.currentTimeMillis() - started
    }.getOrNull()

    private fun refreshTraffic() {
        if (!GdVpnCore.connected) return
        executor.execute {
            runCatching {
                val conn = URL(
                    "http://127.0.0.1:${GdVpnConfig.CLASH_PORT}/connections",
                ).openConnection() as HttpURLConnection
                conn.connectTimeout = 2000; conn.readTimeout = 2000
                val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
                val json = JSONObject(body)
                trafficDown = json.optLong("downloadTotal")
                trafficUp = json.optLong("uploadTotal")
            }
        }
    }

    // ---------- 开机自动连接 / 订阅自动更新 ----------
    fun onAppStart(context: Context) {
        appContext = context.applicationContext
        // 崩溃捕获：收集上次进程 native abort 的 tombstone 落盘，
        // 插件设置页「崩溃日志」查看/复制/分享。
        runCatching { GdVpnCrashLog.collectOnStart(context.applicationContext) }
        executor.execute {
            try {
                val settings = GdVpnStore.settings()
                // 自救：上次进程死在连接期，或存量 autoConnect=true
                // 但从未手动连接成功过（旧版默认开+内核闪退的用户），
                // 自动禁用自动连接，保证能进壳子手动排查。
                val diedConnecting = settings.optBoolean("connectInProgress", false)
                val neverSucceeded = !settings.optBoolean("connectEverSucceeded", false)
                if (diedConnecting ||
                    (settings.optBoolean("autoConnect", false) && neverSucceeded)
                ) {
                    GdVpnStore.putSetting("connectInProgress", false)
                    if (settings.optBoolean("autoConnect", false)) {
                        GdVpnStore.putSetting("autoConnect", false)
                        GdVpnCore.log("检测到上次连接异常退出，已自动关闭开机自动连接，请手动点连接")
                        mainHandler.post {
                            runCatching {
                                android.widget.Toast.makeText(
                                    context,
                                    "GD VPN 已自动关闭开机自动连接，请手动点连接",
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                }
                if (settings.optBoolean("autoUpdateSub", true)) {
                    val current = GdVpnStore.currentSub()
                    val updatedAt = current?.optLong("updatedAt") ?: 0L
                    if (current != null &&
                        System.currentTimeMillis() - updatedAt > 24 * 3600 * 1000L
                    ) {
                        updateSub(current.optString("id")) { error ->
                            if (error == null) GdVpnCore.log("订阅自动更新完成")
                        }
                    }
                }
                val fresh = GdVpnStore.settings()
                if (fresh.optBoolean("autoConnect", false) &&
                    GdVpnStore.currentSub() != null && !GdVpnCore.connected
                ) {
                    // 规则/全局模式无授权时不弹系统框，等用户进插件点连接
                    val mode = fresh.optString("mode", GdVpnConfig.MODE_INTERNAL)
                    if (mode == GdVpnConfig.MODE_INTERNAL ||
                        VpnService.prepare(context) == null
                    ) {
                        GdVpnCore.log("开机自动连接（${GdVpnCore.modeName(mode)}模式）")
                        connect(null) { error ->
                            if (error != null) {
                                GdVpnCore.log("自动连接失败：$error")
                                mainHandler.post {
                                    runCatching {
                                        android.widget.Toast.makeText(
                                            context,
                                            "GD VPN 自动连接失败：$error",
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                runCatching { GdVpnCore.log("开机自动连接异常：${e.message ?: e.toString()}") }
            }
        }
    }

    // ---------- 崩溃日志 ----------
    fun crashLogText(): String =
        appContext?.let { GdVpnCrashLog.latestText(it) } ?: ""

    fun markCrashSeen() = GdVpnCrashLog.markSeen()

    fun clearCrashLog() {
        appContext?.let { GdVpnCrashLog.clear(it) }
    }

    fun formatTime(millis: Long): String {
        if (millis <= 0) return "未更新"
        val now = System.currentTimeMillis()
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(millis))
        return when {
            now - millis < 60_000 -> "刚刚"
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now)) ==
                SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(millis)) -> "今天 $time"
            now - millis < 48 * 3600 * 1000L -> "昨天 $time"
            else -> SimpleDateFormat("M月d日", Locale.CHINA).format(Date(millis))
        }
    }
}
