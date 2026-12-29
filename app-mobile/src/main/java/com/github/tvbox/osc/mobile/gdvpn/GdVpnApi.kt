package com.github.tvbox.osc.mobile.gdvpn

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.github.tvbox.osc.bean.ProxyRule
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
    private var activeRule: ProxyRule? = null
    @Volatile private var proxyOk: Boolean = false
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
            .put("proxyOk", proxyOk)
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

    /**
     * Node 服务（猫源 worker / 项目任务槽）出网代理：GD VPN 已连接、节点
     * 验证通过且「猫源站源走代理」开时返回 mixed 地址，否则 null（直连）。
     * localhost/私网/国内网盘绕过由 service-proxy.cjs 按 PAN_DIRECT 执行。
     */
    fun nodeServiceProxy(): String? =
        if (GdVpnCore.connected && proxyOk && GdVpnStore.settingBool("proxyCatSource", false)) {
            "http://127.0.0.1:${GdVpnConfig.MIXED_PORT}"
        } else null

    /** 任务槽显式选 GD VPN 时用：已连接且节点通就给 mixed，不受猫源开关限制。 */
    fun mixedProxyIfConnected(): String? =
        if (GdVpnCore.connected && proxyOk) "http://127.0.0.1:${GdVpnConfig.MIXED_PORT}" else null

    fun panDirectBypass(): String = GdVpnConfig.PAN_DIRECT.joinToString(",")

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
                val (nodes, traffic) = fetchAndParse(url)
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
                val (nodes, traffic) = fetchAndParse(sub.optString("url"))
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

    /**
     * 照猫包下载顺序：UA sing-box/1.0 先行拿 sing-box JSON
     * （outbound 原样保留，ws Host/path 不经 YAML 转换），解析
     * 不出再 clash.meta 拿 Clash YAML。
     */
    private fun fetchAndParse(url: String): Pair<List<JSONObject>, JSONObject?> {
        var lastError: Throwable? = null
        for (ua in listOf("sing-box/1.0", "clash.meta")) {
            try {
                val (content, traffic) = fetchSub(url, ua)
                val nodes = GdVpnParser.parse(content)
                if (nodes.isNotEmpty()) return nodes to traffic
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw IllegalStateException(
            "订阅里没解析到节点" + (lastError?.let { "（${it.message}）" } ?: ""),
        )
    }

    private fun fetchSub(url: String, ua: String): Pair<String, JSONObject?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", ua)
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

    /**
     * 节点测速（照猫包 clash_api delay）：已连接走内核
     * /proxies/{tag}/delay 经节点真测 generate_204；未连接 TCP
     * 直连 server:port（nanoTime 计时、两次取小、<5ms 视为本地
     * 拦截假数丢弃不显示，真机曾出 1ms）。结果存 Hawk。
     */
    fun speedTest(callback: (String?) -> Unit) {
        executor.execute {
            val nodes = GdVpnStore.currentSub()?.optJSONArray("nodes") ?: JSONArray()
            val speeds = JSONObject()
            val pool = Executors.newFixedThreadPool(8)
            val futures = mutableListOf<java.util.concurrent.Future<*>>()
            for (i in 0 until nodes.length()) {
                val node = nodes.optJSONObject(i) ?: continue
                futures.add(pool.submit {
                    val ms = if (GdVpnCore.connected) {
                        clashDelay(node.optString("tag"))
                    } else {
                        tcpLatency(
                            node.optString("server"), node.optInt("server_port"),
                        )
                    }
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

    private fun clashDelay(tag: String): Int? {
        if (tag.isBlank()) return null
        return runCatching {
            val encoded = java.net.URLEncoder.encode(tag, "UTF-8")
            val conn = URL(
                "http://127.0.0.1:${GdVpnConfig.CLASH_PORT}/proxies/$encoded/delay" +
                    "?url=https://www.gstatic.com/generate_204&timeout=5000",
            ).openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
            JSONObject(body).optInt("delay", -1).takeIf { it > 0 }
        }.getOrNull()
    }

    private fun tcpLatency(host: String, port: Int): Int? {
        if (host.isBlank() || port <= 0) return null
        var best: Int? = null
        repeat(2) {
            val started = System.nanoTime()
            val ms = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 3000)
                }
                ((System.nanoTime() - started) / 1_000_000).toInt()
            }.getOrNull()
            if (ms != null && (best == null || ms < best!!)) best = ms
        }
        // <5ms 不可能是真实跨网 TCP（本地拦截/假数），丢弃不显示
        return best?.takeIf { it >= 5 }
    }

    // ---------- 启停 / 模式 ----------
    fun setMode(mode: String, activity: Activity?, callback: (String?) -> Unit) {
        if (GdVpnStore.settings().optString("mode", GdVpnConfig.MODE_INTERNAL) == mode &&
            GdVpnCore.connectedMode == mode
        ) {
            callback(null)
            return
        }
        GdVpnStore.putSetting("mode", mode)
        GdVpnCore.log("模式切换 → ${GdVpnCore.modeName(mode)}")
        if (GdVpnCore.connected || connectInFlight) {
            connect(activity, callback)
        } else {
            callback(null)
        }
    }

    // 连接合并：连接进行中重复触发（开机自动连接+手动点、模式
    // 连切）只排队最新一次，完成后模式对不上再连一次，不重复 spawn。
    @Volatile private var connectInFlight = false
    private val connectLock = Any()
    private var pendingConnect: Pair<Activity?, (String?) -> Unit>? = null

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
        synchronized(connectLock) {
            if (connectInFlight) {
                pendingConnect = activity to callback
                return
            }
            connectInFlight = true
        }
        connectInner(activity) { error ->
            val pending = synchronized(connectLock) {
                connectInFlight = false
                pendingConnect.also { pendingConnect = null }
            }
            callback(error)
            // 排队期间模式/状态变了才补连一次，同状态不重复 spawn
            if (pending != null) {
                val wantMode = GdVpnStore.settings()
                    .optString("mode", GdVpnConfig.MODE_INTERNAL)
                if (!GdVpnCore.connected || GdVpnCore.connectedMode != wantMode) {
                    connect(pending.first, pending.second)
                } else {
                    pending.second(null)
                }
            }
        }
    }

    private fun connectInner(activity: Activity?, callback: (String?) -> Unit) {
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
        val startCore: (String?) -> Unit = { ruleSetDir ->
            val config = GdVpnConfig.build(
                nodes,
                settings.optString("selectedNode"),
                mode,
                settings.optBoolean("autoFastest", false),
                // 全局模式不用规则集；规则/内部用本地缓存，缺失不带
                if (mode == GdVpnConfig.MODE_GLOBAL) null else ruleSetDir,
            )
            val context = activity?.applicationContext ?: appContext
            if (context == null) {
                finishConnect("壳子还没就绪")
            } else {
                GdVpnCrashLog.markAttempt(
                    context, mode, settings.optString("selectedNode"), config,
                )
                GdVpnCore.start(context, config, mode) { error ->
                    if (error != null) {
                        finishConnect(error)
                        return@start
                    }
                    trafficUp = 0; trafficDown = 0
                    startTrafficPoller()
                    // fail-open：挂壳内代理前经 mixed 真发请求验证节点
                    // 流量走通，不通不挂死代理（真机假连接拖死账号
                    // 登录 Failed to fetch），壳内保持直连并明确提示
                    executor.execute {
                        val ok = probeProxy()
                        proxyOk = ok
                        if (ok) {
                            applyInternalProxy(mode)
                            GdVpnCore.log("节点流量验证通过，壳内代理已挂载")
                            finishConnect(null)
                        } else {
                            removeInternalProxy()
                            GdVpnCore.log("节点流量验证失败，壳内流量保持直连（换节点后重连）")
                            finishConnect("节点流量不通，壳内已保持直连，换节点再试")
                            // 冷启动慢节点可能只是还没热：10 秒后复检一次，
                            // 通了自动挂代理，不用用户手动重连
                            executor.execute {
                                Thread.sleep(10_000)
                                if (GdVpnCore.connected && !proxyOk &&
                                    GdVpnCore.connectedMode == mode && probeProxy()
                                ) {
                                    proxyOk = true
                                    applyInternalProxy(mode)
                                    GdVpnCore.log("节点流量复检通过，壳内代理已挂载")
                                }
                            }
                        }
                    }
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
            // 规则集先缓存本地（gh-proxy.org），内核只读本地文件
            GdVpnCore.ensureRuleSets(context0) { ruleSetDir ->
                try {
                    startCore(ruleSetDir)
                } catch (e: Throwable) {
                    GdVpnCore.log("连接失败：${e.message ?: e.toString()}")
                    finishConnect(e.message ?: e.toString())
                }
            }
        }
    }

    fun disconnect(callback: (() -> Unit)? = null) {
        proxyOk = false
        removeInternalProxy()
        GdVpnCore.stop { callback?.invoke() }
    }

    fun disconnectFromNotification() {
        removeInternalProxy()
        GdVpnCore.stop()
    }

    private fun reloadIfConnected(callback: ((String?) -> Unit)?) {
        if (!GdVpnCore.connected) {
            callback?.invoke(null)
            return
        }
        connect(null) { error -> callback?.invoke(error) }
    }

    @Volatile var appContext: Context? = null

    /** 无 TUN 后不再需要 VPN 授权，保留入口兼容 MainActivity 调用。 */
    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean = false

    // ---------- 内部模式代理同步 ----------
    @Synchronized
    private fun applyInternalProxy(mode: String) {
        removeInternalProxyLocked()
        // 三模式流量入口都是壳内 mixed，壳子代理同步一致，
        // 分流差异在 sing-box route（见 GdVpnConfig）。
        val proxyCat = GdVpnStore.settingBool("proxyCatSource", false)
        // 壳子 OkHttp：国内网盘直链直连，其余走代理；猫源默认直连，
        // 规则里网盘域名+localhost/私网负向先行，猫源本地服务不进代理。
        val excluded = GdVpnConfig.PAN_DIRECT
        val alternation = excluded.joinToString("|") { Regex.escape(it) }
        // localhost/私网必须绕过代理：猫源 Node 本地服务 127.0.0.1:36987/14789
        // 被挂 mixed 会连接失败、接口被判停止（真机实锤）。
        val localBypass = "localhost|127\\.\\d+\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+" +
            "|192\\.168\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+" +
            "|169\\.254\\.\\d+\\.\\d+|::1"
        val hostRule = "^(?!($localBypass)$)(?!.*\\.($alternation)$|($alternation)$).*"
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
                    listOf("127.0.0.1", "localhost", "10.*", "192.168.*", "169.254.*") +
                    (16..31).map { "172.$it.*" }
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
        if (key == "autoFastest") {
            reloadIfConnected(null)
        } else if (key == "proxyCatSource" && GdVpnCore.connected) {
            // 猫源开关只改壳子代理规则层，不重启内核
            applyInternalProxy(GdVpnCore.connectedMode)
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
        GdVpnCore.log("排除名单：$appName ${if (on) "已加入" else "已移除"}（无系统 VPN，名单暂不生效）")
        // 名单不生效，不重启内核（真机日志无谓重连一因）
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
                if (GdVpnCore.connected) {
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
        // 国内直连显式 NO_PROXY，绝不误走代理（真机曾测出 1105ms，
        // 显式直连后口径与文案一致）；国外连接时经 mixed。
        val proxy = when {
            url.contains("baidu") -> java.net.Proxy.NO_PROXY
            GdVpnCore.connected -> java.net.Proxy(
                java.net.Proxy.Type.HTTP,
                InetSocketAddress("127.0.0.1", GdVpnConfig.MIXED_PORT),
            )
            else -> java.net.Proxy.NO_PROXY
        }
        val conn = URL(url).openConnection(proxy) as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.instanceFollowRedirects = false
        conn.responseCode
        System.currentTimeMillis() - started
    }.getOrNull()

    /**
     * 经 mixed 真发 HTTPS 请求验证节点流量。与网络检测同路同口径：
     * 同测 Google/YouTube generate_204 与出口 IP（真机实锤旧探针只测
     * gstatic 两次 6 秒误判，网络检测三项全通却显节点不通）。
     * 三目标并发、任一通即通过；每轮等 12 秒（慢节点 1.5 秒级+
     * 冷启动 DNS/urltest 预热），最多两轮。真不通才 fail-open。
     * 内部模式 route 只直连网盘/私网/geoip-cn/geosite-cn，探测域名
     * 不在直连名单，走节点 final，不会被分流直连误判。
     */
    private fun probeProxy(): Boolean {
        val targets = listOf(
            "Google" to "https://www.google.com/generate_204",
            "YouTube" to "https://www.youtube.com/generate_204",
            "出口IP" to "https://api.ipify.org",
        )
        repeat(2) { round ->
            val latch = CountDownLatch(1)
            val passed = AtomicBoolean(false)
            for ((name, url) in targets) {
                executor.execute {
                    val started = System.currentTimeMillis()
                    val result = runCatching {
                        val conn = URL(url).openConnection(
                            java.net.Proxy(
                                java.net.Proxy.Type.HTTP,
                                InetSocketAddress("127.0.0.1", GdVpnConfig.MIXED_PORT),
                            ),
                        ) as HttpURLConnection
                        conn.connectTimeout = 10_000
                        conn.readTimeout = 10_000
                        conn.instanceFollowRedirects = false
                        conn.responseCode
                    }
                    val ms = System.currentTimeMillis() - started
                    val code = result.getOrNull()
                    if (code != null && code in 200..399) {
                        GdVpnCore.log("节点验证 $name 通 · ${ms}ms（第${round + 1}轮）")
                        if (passed.compareAndSet(false, true)) latch.countDown()
                    } else {
                        GdVpnCore.log(
                            "节点验证 $name 不通 · ${ms}ms（第${round + 1}轮）" +
                                (code?.let { " code=$it" }
                                    ?: " ${result.exceptionOrNull()?.javaClass?.simpleName}"),
                        )
                    }
                }
            }
            if (latch.await(12, TimeUnit.SECONDS)) return true
            if (round == 0) Thread.sleep(1000)
        }
        return false
    }

    // 流量统计：clash_api /connections 的 downloadTotal/uploadTotal
    // 是内核累计真值。后台 2 秒轮询更新，stateJson 直接回当前值，
    // 不再异步刷新回旧值（真机连上 32 秒显 0KB 的一因）。
    @Volatile private var trafficThread: Thread? = null

    private fun fetchTrafficOnce() {
        if (!GdVpnCore.connected) return
        runCatching {
            val conn = URL(
                "http://127.0.0.1:${GdVpnConfig.CLASH_PORT}/connections",
            ).openConnection() as HttpURLConnection
            conn.connectTimeout = 1500; conn.readTimeout = 1500
            val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
            val json = JSONObject(body)
            trafficDown = json.optLong("downloadTotal")
            trafficUp = json.optLong("uploadTotal")
        }
    }

    private fun startTrafficPoller() {
        if (trafficThread?.isAlive == true) return
        trafficThread = Thread {
            while (GdVpnCore.connected) {
                fetchTrafficOnce()
                try {
                    Thread.sleep(2000)
                } catch (e: InterruptedException) {
                    return@Thread
                }
            }
        }.apply { isDaemon = true; name = "gdvpn-traffic"; start() }
    }

    private fun refreshTraffic() {
        if (GdVpnCore.connected) startTrafficPoller()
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
                    val mode = fresh.optString("mode", GdVpnConfig.MODE_INTERNAL)
                    run {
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
