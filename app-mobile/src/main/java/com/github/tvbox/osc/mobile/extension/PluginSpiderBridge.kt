package com.github.tvbox.osc.mobile.extension

import android.util.Base64
import com.github.catvod.Proxy
import com.github.catvod.crawler.SpiderNull
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.node.NodeJsSpiderService
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * 插件归类源（[短]/[说]/[听]/[书]/[音]/[画]）的统一数据通道（本体接口）。
 *
 * 根因修复（2026-12-29）：各 GD 插件此前写死猫包本地端口
 * 127.0.0.1:36987 直连 spider，当前接口是 Py 接口时端口上没人监听，
 * 分类/章节全报 Failed connect。插件不许再猜接口形态与端口：
 * 一律走壳子当前接口的真实通道——
 *  - Node/猫源接口（api=/spider/{key}/{type}）：NodeJsSpiderService.callSpider，
 *    内部按当前接口拉起 Worker 并用它上报的实际端口；
 *  - Py/JS/Jar 源（type=3）：ApiConfig.getCSP 按 api 后缀分派
 *    pyLoader/jsLoader/jarLoader，与影视详情同一条路；
 *  - 在线 JSON/XML 源（type=0/1）：按 TVBox ac 参数直连源 api。
 * 进插件/切源时先 ensureInterfaceLoaded()：接口未选给明确中文提示，
 * 站点表还没加载就自动拉起当前接口（Node 拉 Worker 合并站点，
 * 普通接口 loadConfig+loadJar），不裸报 IP/端口。
 *
 * 本类在 extension 包（本体 scope，bootstrap 保留名），插件编译期引用；
 * 新符号同批升 hostVersion 并绑 minHostVersion（工作流自动绑 GD 插件）。
 * 调用方都在插件本地服务线程上，阻塞调用是既有形态。
 */
object PluginSpiderBridge {

    /** 当前接口未选/源不在当前接口时的统一中文提示（不带地址端口）。 */
    private fun noInterface(): IllegalStateException = IllegalStateException(
        "尚未选择接口，请先到「设置 → 接口配置」选择接口（Py / 猫源 / 在线接口都可以），再回来打开这个源",
    )

    private fun apiUrl(): String = Hawk.get(HawkConfig.API_URL, "").trim()

    /**
     * 确保当前接口的站点表已加载（进插件列源、切源请求前调用）。
     * 已加载直接返回；未选接口抛中文提示；加载失败抛中文原因。
     */
    fun ensureInterfaceLoaded() {
        val url = apiUrl()
        if (url.isEmpty()) throw noInterface()
        if (ApiConfig.get().sourceBeanList.isNotEmpty()) {
            // Node 接口站点表在但 Worker 可能没起：请求时 callSpider 会自拉，
            // 这里不预热，避免列源时白等 Worker 冷启动。
            return
        }
        val context = App.getInstance()
        if (NodeJsApiStore.isNodeUrl(url)) {
            NodeJsApiStore.setActive(url)
            try {
                runBlocking { NodeJsSpiderService.fetchAndMergeSites(context) }
            } catch (e: Exception) {
                throw IllegalStateException(
                    "当前接口启动失败：${clean(e)}。请到「设置 → 接口配置」确认接口可用后重试",
                )
            }
        } else {
            loadConfigBlocking()
            val spider = ApiConfig.get().spider.orEmpty()
            if (spider.isNotEmpty()) loadJarBlocking(spider)
        }
        if (ApiConfig.get().sourceBeanList.isEmpty()) {
            throw IllegalStateException(
                "当前接口没有可用站点，请到「设置 → 接口配置」换一个接口或刷新后再试",
            )
        }
    }

    private fun loadConfigBlocking() {
        val latch = CountDownLatch(1)
        var error: String? = null
        ApiConfig.get().loadConfig(true, object : ApiConfig.LoadConfigCallback {
            override fun success() { latch.countDown() }
            override fun error(msg: String) { error = msg; latch.countDown() }
            override fun notice(msg: String) = Unit
        }, null)
        if (!latch.await(60, TimeUnit.SECONDS)) {
            throw IllegalStateException("当前接口加载超时，请检查网络后重试")
        }
        error?.let {
            throw IllegalStateException("当前接口加载失败：${cleanText(it)}，请到「设置 → 接口配置」确认后重试")
        }
    }

    private fun loadJarBlocking(spider: String) {
        // jar 加载失败不阻断：py/js 源不依赖它，jar 源 getCSP 会再报错给中文提示
        val latch = CountDownLatch(1)
        ApiConfig.get().loadJar(true, spider, object : ApiConfig.LoadConfigCallback {
            override fun success() { latch.countDown() }
            override fun error(msg: String) { latch.countDown() }
            override fun notice(msg: String) = Unit
        })
        latch.await(60, TimeUnit.SECONDS)
    }

    /** 当前接口里取源；不在（换了接口/源已删）给明确中文提示。 */
    fun sourceOrThrow(sourceKey: String): SourceBean {
        ensureInterfaceLoaded()
        return ApiConfig.get().getSource(sourceKey)
            ?: throw IllegalStateException(
                "当前接口里没有这个源（可能已切换接口），请在抽屉里重新选择，或切回包含该源的接口",
            )
    }

    /**
     * 调当前接口里某个源的 spider 方法，回统一 JSON。
     * [method]：home/homeVod/category/search/detail/play 或扩展方法
     * （comment/dramaReview 等，Node 走原路由、type3 走 callExtension、
     * 在线源走 ac=<method>）。[body] 字段与旧猫包 POST 体一致
     * （id/tid/pg/page/wd/keyword/quick/extend/filter/flag/ids…）。
     */
    fun call(sourceKey: String, method: String, body: JSONObject = JSONObject()): JSONObject {
        val source = sourceOrThrow(sourceKey)
        val raw = try {
            when {
                ApiConfig.isNodeJsSource(source) -> nodeCall(source, method, body)
                source.type == 3 -> spiderCall(source, method, body)
                source.type == 0 || source.type == 1 -> httpCall(source, method, body)
                else -> throw IllegalStateException(
                    "「${source.name}」是网页入口源，没有分类/章节数据，请在抽屉里切到其它源",
                )
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("「${source.name}」$method 请求失败：${clean(e)}")
        }
        val text = raw.trim()
        if (text.isEmpty()) {
            throw IllegalStateException("「${source.name}」未返回 $method 数据，请稍后重试或切换源")
        }
        val json = if (text.startsWith("<")) {
            parseXml(text)
        } else {
            runCatching { JSONObject(text) }.getOrElse {
                throw IllegalStateException("「${source.name}」$method 返回的不是可用数据，请稍后重试或切换源")
            }
        }
        if (json.has("error") && !json.has("list") && !json.has("url") && !json.has("class")) {
            throw IllegalStateException(cleanText(json.optString("error")).ifEmpty { "「${source.name}」$method 请求失败" })
        }
        return normalizeJson(source, json)
    }

    private fun nodeCall(source: SourceBean, method: String, body: JSONObject): String {
        val args = HashMap<String, Any?>()
        body.keys().forEach { k -> args[k] = jsonValue(body.opt(k)) }
        // callSpider 内部：Worker 没起就按当前接口拉起，用实际上报端口
        return runBlocking {
            NodeJsSpiderService.callSpider(
                source.key, source.type, method, args, source.api, NodeJsApiStore.activeUrl(),
            ).toString()
        }
    }

    private fun jsonValue(v: Any?): Any? = when (v) {
        is JSONObject -> {
            val map = HashMap<String, Any?>()
            v.keys().forEach { k -> map[k] = jsonValue(v.opt(k)) }
            map
        }
        is JSONArray -> (0 until v.length()).map { jsonValue(v.opt(it)) }
        JSONObject.NULL -> null
        else -> v
    }

    /** type=3 按 api 后缀分派 py/js/jar，与影视详情同一条 getCSP 路。 */
    private fun spiderCall(source: SourceBean, method: String, body: JSONObject): String {
        val spider = ApiConfig.get().getCSP(source)
        if (spider == null || spider is SpiderNull) {
            throw IllegalStateException(
                "「${source.name}」未加载成功（Py/JS/Jar 运行时或源文件问题），请到接口配置里刷新接口后重试",
            )
        }
        val result = when (method) {
            "home" -> spider.homeContent(true)
            "homeVod" -> spider.homeVideoContent()
            "category" -> {
                val tid = body.optString("id").ifEmpty { body.optString("tid") }
                val pg = body.optString("pg").ifEmpty { body.optString("page") }.ifEmpty { "1" }
                spider.categoryContent(tid, pg, true, filterMap(body))
            }
            "search" -> {
                val wd = body.optString("wd").ifEmpty { body.optString("keyword") }
                    .ifEmpty { body.optString("key") }
                val pg = body.optString("pg").ifEmpty { body.optString("page") }.ifEmpty { "1" }
                spider.searchContent(wd, body.optBoolean("quick", false), pg)
            }
            "detail" -> spider.detailContent(listOf(body.optString("id")))
            "play" -> spider.playerContent(
                body.optString("flag"), body.optString("id"), ApiConfig.get().vipParseFlags,
            )
            "action" -> spider.action(body.optString("action").ifEmpty { body.optString("id") })
            else -> {
                val args = HashMap<String, Any>()
                body.keys().forEach { k -> jsonValue(body.opt(k))?.let { args[k] = it } }
                spider.callExtension(method, args)
            }
        }
        return result.orEmpty()
    }

    private fun filterMap(body: JSONObject): HashMap<String, String> {
        val out = HashMap<String, String>()
        for (field in listOf("extend", "filter", "filters")) {
            val obj = body.optJSONObject(field) ?: continue
            obj.keys().forEach { k -> out[k] = obj.optString(k) }
        }
        return out
    }

    /** 在线 JSON/XML 源（type=0/1）：TVBox ac 参数直连源 api。 */
    private fun httpCall(source: SourceBean, method: String, body: JSONObject): String {
        val params = LinkedHashMap<String, String>()
        when (method) {
            "home" -> params["filter"] = "true"
            "homeVod" -> params["ac"] = "detail"
            "category" -> {
                params["ac"] = if (source.type == 0) "videolist" else "detail"
                params["t"] = body.optString("id").ifEmpty { body.optString("tid") }
                params["pg"] = body.optString("pg").ifEmpty { body.optString("page") }.ifEmpty { "1" }
                val filters = filterMap(body)
                if (filters.isNotEmpty()) {
                    params["ext"] = Base64.encodeToString(
                        JSONObject(filters as Map<*, *>).toString().toByteArray(Charsets.UTF_8),
                        Base64.NO_WRAP,
                    )
                }
            }
            "detail" -> {
                params["ac"] = if (source.type == 0) "videolist" else "detail"
                params["ids"] = body.optString("id")
            }
            "search" -> {
                params["ac"] = "detail"
                params["wd"] = body.optString("wd").ifEmpty { body.optString("keyword") }
                params["pg"] = body.optString("pg").ifEmpty { body.optString("page") }.ifEmpty { "1" }
            }
            "play" -> {
                params["play"] = body.optString("id")
                params["flag"] = body.optString("flag")
            }
            else -> {
                params["ac"] = method
                body.keys().forEach { k ->
                    val v = body.opt(k)
                    val text = when (v) {
                        is JSONArray -> (0 until v.length()).joinToString(",") { v.optString(it) }
                        is JSONObject -> ""
                        else -> v?.toString().orEmpty()
                    }
                    if (text.isNotEmpty()) params[k] = text
                }
            }
        }
        if (source.ext.isNotBlank()) params["extend"] = source.ext
        val sep = if (source.api.contains("?")) "&" else "?"
        val url = source.api + sep + params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        )
        runCatching { JSONObject(source.header) }.getOrNull()?.let { h ->
            h.keys().forEach { k -> runCatching { conn.setRequestProperty(k, h.optString(k)) } }
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("源站请求失败（HTTP $code），请稍后重试")
        return text
    }

    /** XML 在线源回包转统一 JSON（照 ShortDramaRepository.parseXml 形态）。 */
    private fun parseXml(raw: String): JSONObject {
        val parser = android.util.Xml.newPullParser().apply { setInput(raw.reader()) }
        val result = JSONObject(); val list = JSONArray(); val classes = JSONArray()
        var video: JSONObject? = null; var tag = ""; var flag = ""; var categoryId = ""
        val flags = mutableListOf<String>(); val urls = mutableListOf<String>()
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (event) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> {
                    tag = parser.name
                    if (tag == "list") for (key in listOf("page", "pagecount", "total")) {
                        parser.getAttributeValue(null, key)?.let { result.put(key, it) }
                    }
                    if (tag == "video") { video = JSONObject(); flags.clear(); urls.clear() }
                    if (tag == "ty") categoryId = parser.getAttributeValue(null, "id").orEmpty()
                    if (tag == "dd") flag = parser.getAttributeValue(null, "flag").orEmpty()
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> {
                    val text = parser.text.orEmpty()
                    if (tag == "ty" && text.isNotBlank()) {
                        classes.put(JSONObject().put("type_id", categoryId).put("type_name", text))
                    }
                    if (tag == "dd" && text.isNotBlank()) { flags.add(flag); urls.add(text) }
                    val key = mapOf(
                        "id" to "vod_id", "name" to "vod_name", "pic" to "vod_pic",
                        "note" to "vod_remarks", "des" to "vod_content", "year" to "vod_year",
                        "actor" to "vod_actor", "director" to "vod_director", "type" to "type_name",
                    )[tag]
                    if (key != null && video != null) {
                        video.put(key, video.optString(key) + text)
                    }
                }
                org.xmlpull.v1.XmlPullParser.END_TAG -> {
                    if (parser.name == "video") {
                        video?.put("vod_play_from", flags.joinToString("$$$"))
                            ?.put("vod_play_url", urls.joinToString("$$$"))
                        list.put(video); video = null
                    }
                    tag = ""
                }
            }
            event = parser.next()
        }
        return result.put("list", list).put("class", classes)
    }

    /**
     * 当前 Node/猫源接口的实际服务地址（Worker 上报端口）；当前接口不是
     * Node 接口或 Worker 还没起回空。鸭鸭漫画/网盘歌单这类猫包 website
     * 路由只认这个地址，不再写死 8888/36987/1344。
     */
    fun currentNodeBase(): String {
        if (!NodeJsApiStore.isNodeUrl(apiUrl())) return ""
        return NodeJsSpiderService.serverBaseUrl
    }

    /** 同上，但 Worker 没起先按当前接口拉起（进插件/切源自动拉起）。 */
    fun ensureNodeBase(): String {
        ensureInterfaceLoaded()
        val base = currentNodeBase()
        if (base.isNotEmpty()) return base
        if (!NodeJsApiStore.isNodeUrl(apiUrl())) return ""
        try {
            runBlocking { NodeJsSpiderService.ensureReady(App.getInstance()) }
        } catch (e: Exception) {
            throw IllegalStateException("当前接口启动失败：${clean(e)}，请到「设置 → 接口配置」确认后重试")
        }
        return currentNodeBase()
    }

    /**
     * 封面/播放/页图地址归一化到当前接口真实通道：
     * 相对路径与存量旧本地端口（7788/36987 等）地址——Node 接口换成
     * Worker 实际地址；/proxy 路径换成壳子 RemoteServer 实际端口；
     * 当前是 Py/在线接口时旧本地地址无处可达，回空让上层回填真图，
     * 不再直连死端口。远程地址原样。
     */
    fun absUrl(sourceKey: String, raw: String): String {
        val u = raw.trim()
        if (u.isEmpty()) return ""
        if (u.startsWith("//")) return "https:$u"
        if (u.startsWith("proxy://")) {
            return "http://127.0.0.1:${Proxy.getPort()}/proxy?" + u.removePrefix("proxy://")
        }
        val localPath = localPathOf(u) ?: if (u.startsWith("/")) u else return u
        if (localPath.startsWith("/proxy")) {
            return "http://127.0.0.1:${Proxy.getPort()}$localPath"
        }
        val source = ApiConfig.get().getSource(sourceKey)
        if (source != null && ApiConfig.isNodeJsSource(source)) {
            val base = currentNodeBase().ifEmpty { runCatching { ensureNodeBase() }.getOrDefault("") }
            if (base.isNotEmpty()) return base + localPath
        }
        // 非 Node 接口：相对/旧本地地址没有对应服务，回空走回填/占位
        return if (u.startsWith("/")) "" else ""
    }

    /** http(s)://127.0.0.1|localhost[:port]/path 形态回 path+query，否则 null。 */
    private fun localPathOf(u: String): String? {
        if (!u.startsWith("http://") && !u.startsWith("https://")) return null
        val uri = runCatching { URI(u) }.getOrNull() ?: return null
        if (uri.host !in listOf("127.0.0.1", "localhost", "0.0.0.0")) return null
        return uri.rawPath.orEmpty().ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
    }

    /** 返回 JSON 里 url/封面类字段统一归一化（刷刷直读原始 JSON 用）。 */
    private fun normalizeJson(source: SourceBean, json: JSONObject): JSONObject {
        val keys = setOf("url", "vod_pic", "pic", "cover", "img", "audio", "audioUrl")
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> node.keys().forEach { k ->
                    val v = node.opt(k)
                    if (k in keys && v is String && v.isNotBlank()) {
                        val abs = absUrl(source.key, v)
                        if (abs.isNotEmpty()) node.put(k, abs)
                    } else walk(v)
                }
                is JSONArray -> for (i in 0 until node.length()) {
                    val v = node.opt(i)
                    if (v is String && (v.startsWith("/") || localPathOf(v) != null)) {
                        val abs = absUrl(source.key, v)
                        if (abs.isNotEmpty()) node.put(i, abs)
                    } else walk(v)
                }
            }
        }
        walk(json)
        return json
    }

    /** 错误文案清洗：不裸报 IP/端口/连接异常原文。 */
    fun clean(e: Throwable): String = cleanText(e.message ?: e.javaClass.simpleName)

    fun cleanText(s: String): String {
        val text = s.trim()
        if (text.isEmpty()) return "请求失败，请稍后重试"
        if (Regex(
                "Failed to connect|ConnectException|Connection refused|127\\.0\\.0\\.1|localhost|UnknownHost|SocketTimeout|timed out",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(text)
        ) {
            return "连接失败（当前接口或源站没响应），请确认接口已选好、网络正常后重试"
        }
        return text.replace(Regex("https?://\\S+"), "").trim().ifEmpty { "请求失败，请稍后重试" }
    }
}
