package com.github.tvbox.osc.mobile.ext.gdting

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.ui.download.OfflineDownloads
import com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService
import com.github.tvbox.osc.mobile.extension.bookshelf.GdBookshelfScreen
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfBridge
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfDomain
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfItem
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.concurrent.Executors

/**
 * GD听书：定版 HTML 转插件源，UI 不重写（照 GD漫画/GD小说写法）。
 *
 * HTML 原件（浅色主页三横抽屉切酷我/懒人+归类听书源、推荐排行
 * 3D实木书架设置、详情紫头图顶满藏底栏、竖屏播放页大封面进度倍速
 * 定时目录自动下一集、横屏左右分栏播放页/选集抽屉/更多设置、迷你条）
 * 打包进 WebView（TingAssets），取页走插件本地服务 /api/fetch 原生转发
 * （UA/Referer/重试，解决 WebView 跨域），封面走 /api/img 代理，
 * 归类听书源走 /api/cat/ 转发猫包 spider（JsTingApi），带头音频走
 * /api/audio 代理，下载接壳子 OfflineDownloads。
 *
 * 铺满（Kimura 规矩）：根容器背景铺满含导航栏区，WebView MATCH_PARENT
 * 且背景同色，顶部状态栏区由页面 safe-area 处理，详情头图顶满无遮挡。
 * 返回照 GD音乐写法：抽屉/详情/播放页都在 WebView 历史里逐级退，
 * 子页退回插件主页，只有插件主页（无历史）才交回壳子。
 */
@Composable
fun TingScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val port = remember { TingWebServer.ensure(context.applicationContext) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var shelfItems by remember { mutableStateOf<List<GdShelfItem>?>(null) }
    // 保留的 WebView 回调重绑到当前组合，避免切回后历史回调失效（照 GD音乐）。
    SideEffect {
        GdTingKeepAlive.onHistoryChanged = { canGoBack = it }
        // 保活 WebView 的 GdShelf 桥在首次加载时绑定，页面不重载就换不了
        // 闭包；回调必须经 holder 转发到当前组合，否则离开插件再回来点
        // 书架，回调落到已销毁的旧组合，原生大书架不弹、只剩页面内嵌卡。
        GdTingKeepAlive.onShelfShow = { shelfItems = it }
    }
    // 听书源归类跳转：壳子写 Hawk gdting_pending，进插件后页面读走并直达
    // GD听书播放界面（详情取集后直接播第一集/pending 指定集，不经影视
    // 详情、不只填搜索框）。页面启动时自己也查一次，这里负责保留
    // WebView 切回时再触发（pending 读后清，不重复消费）。
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        kotlinx.coroutines.delay(700)
        view.evaluateJavascript(
            "window.__gdtCheckPending&&__gdtCheckPending()",
            null,
        )
    }
    BackHandler(enabled = canGoBack || onBack != null) {
        val view = webView
        if (view != null && view.canGoBack()) {
            view.goBack()
            canGoBack = view.canGoBack()
        } else {
            onBack?.invoke()
        }
    }
    // 铺满含导航栏区不缩 WebView，底栏胶囊 safe-area 在页面内让位，无白条（照 GD小说）
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFF4F5F8))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                // 保活（照 GD音乐）：回壳子首页再进插件复用保留的 WebView，
                // 播放不断、迷你条还在，不重新加载页面。
                GdTingKeepAlive.retained?.let { old ->
                    (old.parent as? android.view.ViewGroup)?.removeView(old)
                    // 保活 WebView 重挂强制铺满：旧 layoutParams 可能残留
                    // 半高，页面只占上半屏、底栏悬中间下半白。
                    old.layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    webView = old
                    old.addJavascriptInterface(GdShelfBridge { GdTingKeepAlive.onShelfShow?.invoke(it) }, "GdShelf")
                    canGoBack = old.canGoBack()
                    old.onResume()
                    old.requestLayout()
                    GdTingKeepAlive.restoreMini(old)
                    return@AndroidView old
                }
                createTingWebView(ctx) { GdTingKeepAlive.onHistoryChanged?.invoke(it) }
                    .also { view ->
                        webView = view
                    view.addJavascriptInterface(GdShelfBridge { GdTingKeepAlive.onShelfShow?.invoke(it) }, "GdShelf")
                        GdTingKeepAlive.attach(ctx.applicationContext, view)
                        view.loadUrl("http://127.0.0.1:$port/Ting/")
                    }
            },
            update = { view ->
                if (view.layoutParams?.width != android.view.ViewGroup.LayoutParams.MATCH_PARENT ||
                    view.layoutParams?.height != android.view.ViewGroup.LayoutParams.MATCH_PARENT
                ) {
                    view.layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    view.requestLayout()
                }
            },
        )
        shelfItems?.let { items ->
            GdBookshelfScreen(
                domain = GdShelfDomain.Audio,
                items = items,
                onBack = {
                    shelfItems = null
                    webView?.evaluateJavascript("window.__gdShelfBack&&__gdShelfBack()", null)
                },
                onOpen = { item ->
                    shelfItems = null
                    webView?.evaluateJavascript(
                        "window.__gdShelfOpen&&__gdShelfOpen(" + org.json.JSONObject.quote(item.key) + ")",
                        null,
                    )
                },
                onRemove = { item ->
                    shelfItems = items.filter { it.key != item.key }
                    webView?.evaluateJavascript(
                        "window.__gdShelfRemove&&__gdShelfRemove(" + org.json.JSONObject.quote(item.key) + ")",
                        null,
                    )
                },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createTingWebView(context: Context, onHistoryChanged: (Boolean) -> Unit): WebView =
    WebView(context).apply {
        // 照壳子原生 WebHome / GD音乐 / GD漫画：AndroidView 默认 WRAP_CONTENT
        // 会让 CSS 布局视口高度为 0 整屏白屏，必须 MATCH_PARENT。
        setBackgroundColor(android.graphics.Color.rgb(244, 245, 248))
        layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )
        isNestedScrollingEnabled = true
        isFocusable = true
        isFocusableInTouchMode = true
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = false
            loadWithOverviewMode = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            cacheMode = WebSettings.LOAD_NO_CACHE
            allowContentAccess = true
            setDefaultTextEncodingName("utf-8")
            mediaPlaybackRequiresUserGesture = false
        }
        // 插件升版清缓存，避免旧版 HTML 残留；IndexedDB 正文缓存不清除。
        val prefs = context.getSharedPreferences("gdting_web_settings", Context.MODE_PRIVATE)
        if (prefs.getString("cache_version", "") != PLUGIN_CACHE_VERSION) {
            clearCache(true)
            prefs.edit().putString("cache_version", PLUGIN_CACHE_VERSION).apply()
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                onHistoryChanged(view.canGoBack())
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                onHistoryChanged(view.canGoBack())
            }

            override fun onReceivedError(
                view: WebView,
                request: android.webkit.WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                val msg = "GD听书加载失败 ${error.errorCode} ${error.description} ${request.url}"
                android.util.Log.e("GDTing", msg)
                view.loadDataWithBaseURL(
                    null,
                    "<meta charset=utf-8><body style='font-family:sans-serif;padding:24px'>" +
                        "<h3>GD听书加载失败</h3><p>$msg</p></body>",
                    "text/html", "utf-8", null,
                )
            }
        }
    }

private const val PLUGIN_CACHE_VERSION = "1.0.11"

private object TingWebServer {
    @Volatile private var port = 0
    @Volatile private var appContext: Context? = null
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "gdting-web-worker").apply { isDaemon = true }
    }

    private val indexBytes: ByteArray by lazy {
        val gz = android.util.Base64.decode(
            TingAssets.INDEX_GZ_B64.joinToString(""), android.util.Base64.DEFAULT,
        )
        java.util.zip.GZIPInputStream(gz.inputStream()).readBytes()
    }

    @Synchronized
    fun ensure(context: Context): Int {
        appContext = context.applicationContext
        if (port != 0) return port
        var lastError: Exception? = null
        // 8920 起避开 GD漫画 8890/GD小说 8910 段与猫包端口
        for (candidate in 8920..8929) {
            try {
                val server = ServerSocket(candidate, 50, InetAddress.getByName("127.0.0.1"))
                port = candidate
                Thread({
                    while (true) {
                        val socket = runCatching { server.accept() }.getOrNull() ?: break
                        pool.execute { runCatching { handle(socket) } }
                    }
                }, "gdting-web").apply { isDaemon = true }.start()
                return port
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("GD听书本地服务起不来", lastError)
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 90_000
            val input = BufferedInputStream(s.getInputStream())
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.firstOrNull()?.split(" ") ?: return
            if (parts.size < 2) return
            val headers = lines.drop(1).mapNotNull { line ->
                val i = line.indexOf(':')
                if (i < 0) null
                else line.substring(0, i).trim().lowercase() to
                    line.substring(i + 1).trim()
            }.toMap()
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = if (length in 1..2_000_000) {
                val buf = ByteArray(length)
                var read = 0
                while (read < length) {
                    val n = input.read(buf, read, length - read)
                    if (n < 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            } else ""
            route(
                BufferedOutputStream(s.getOutputStream()), parts[0], parts[1],
                headers, body,
            )
        }
    }

    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var matched = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (buf.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            matched = if (b.toByte() == end[matched]) matched + 1 else if (b == 13) 1 else 0
            if (matched == 4) return buf.toString(Charsets.UTF_8.name())
        }
        return null
    }

    private fun route(
        out: OutputStream, method: String, rawPath: String,
        headers: Map<String, String>, body: String,
    ) {
        val path = rawPath.substringBefore('?')
        val query = parseQuery(rawPath.substringAfter('?', ""))
        when (path) {
            "/" -> respond(out, 302, "text/plain", ByteArray(0), mapOf("Location" to "/Ting/"))
            "/Ting/", "/Ting/index.html" ->
                respond(out, 200, "text/html; charset=utf-8", indexBytes)
            "/api/pending" -> apiPending(out)
            "/api/fetch" -> apiFetch(out, query)
            "/api/img" -> apiImage(out, query["u"] ?: "")
            "/api/store" -> apiStore(out, method, body)
            "/api/audio" -> apiAudio(out, query, headers)
            "/api/cat/sources" -> apiCatSources(out)
            "/api/cat/home" -> apiCat(out, query) { JsTingApi.home(it) }
            "/api/cat/category" -> apiCat(out, query) {
                JsTingApi.category(
                    it, query["tid"] ?: throw IllegalStateException("缺少 tid"),
                    query["page"]?.toIntOrNull() ?: 1,
                )
            }
            "/api/cat/search" -> apiCat(out, query) {
                JsTingApi.search(
                    it, query["wd"] ?: throw IllegalStateException("缺少 wd"),
                    query["page"]?.toIntOrNull() ?: 1,
                )
            }
            "/api/cat/detail" -> apiCat(out, query) {
                JsTingApi.detail(
                    it, query["id"] ?: throw IllegalStateException("缺少 id"),
                )
            }
            "/api/cat/play" -> apiCat(out, query) {
                JsTingApi.play(
                    it, query["flag"] ?: "",
                    query["id"] ?: throw IllegalStateException("缺少 id"),
                )
            }
            "/api/cat/download" -> apiDownload(out, query)
            else -> respond(out, 404, "text/plain", "not found".toByteArray())
        }
    }

    /** 归类听书源列表：SourceAssignments.sources(AUDIO)，几个多几个。 */
    private fun apiCatSources(out: OutputStream) {
        runCatching {
            val arr = JSONArray()
            JsTingApi.sources().forEach { s ->
                arr.put(
                    JSONObject().put("key", s.key).put("name", s.name)
                        .put("type", s.type),
                )
            }
            ok(out, JSONObject().put("sources", arr))
        }.onFailure { fail(out, it) }
    }

    private fun apiCat(
        out: OutputStream, query: Map<String, String>,
        block: (String) -> JSONObject,
    ) {
        runCatching {
            val key = query["key"] ?: throw IllegalStateException("缺少 key")
            ok(out, block(key))
        }.onFailure { fail(out, it) }
    }

    /**
     * 书架/历史/进度/设置 Hawk 镜像：localStorage 随本地服务端口变 origin
     * 会丢（GD刷刷教训），页面把快照同步到 Hawk，启动时取新者恢复。
     */
    private fun apiStore(out: OutputStream, method: String, body: String) {
        runCatching {
            if (method.equals("POST", ignoreCase = true)) {
                JSONObject(body) // 校验是 JSON 才存
                Hawk.put("gdting_store", body)
                ok(out, JSONObject())
            } else {
                val raw = Hawk.get("gdting_store", "")
                ok(out, if (raw.isEmpty()) JSONObject() else JSONObject(raw))
            }
        }.onFailure { fail(out, it) }
    }

    /** 离线下载接壳子 OfflineDownloads（选集面板下载钮真入队）。 */
    private fun apiDownload(out: OutputStream, query: Map<String, String>) {
        runCatching {
            val ctx = appContext ?: throw IllegalStateException("本地服务未初始化")
            val url = query["url"] ?: throw IllegalStateException("缺少 url")
            val headers = runCatching {
                val o = JSONObject(query["headers"] ?: "{}")
                o.keys().asSequence().associateWith { o.optString(it) }
            }.getOrDefault(emptyMap())
            OfflineDownloads.init(ctx)
            val task = OfflineDownloads.enqueue(
                title = query["title"] ?: "GD听书",
                episodeName = query["ep"] ?: "",
                pic = query["pic"] ?: "",
                url = url,
                headers = headers,
            ) ?: throw IllegalStateException("下载入队失败（存储位置不可用）")
            ok(out, JSONObject().put("fileName", task.fileName))
        }.onFailure { fail(out, it) }
    }

    /**
     * 带头音频代理：猫源 play 返回 header（Referer 等）时 WebView audio
     * 带不了头，走这里原生转发并透传 Range（拖进度能 seek）。
     */
    private fun apiAudio(
        out: OutputStream, query: Map<String, String>,
        reqHeaders: Map<String, String>,
    ) {
        val target = query["u"] ?: ""
        if (target.isEmpty()) {
            respond(out, 400, "text/plain", "missing u".toByteArray())
            return
        }
        runCatching {
            val conn = URL(target).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
            )
            runCatching {
                val o = JSONObject(query["h"] ?: "{}")
                o.keys().forEach { k -> conn.setRequestProperty(k, o.optString(k)) }
            }
            reqHeaders["range"]?.let { conn.setRequestProperty("Range", it) }
            val code = conn.responseCode
            val extra = mutableMapOf<String, String>()
            conn.getHeaderField("Content-Range")?.let { extra["Content-Range"] = it }
            extra["Accept-Ranges"] = conn.getHeaderField("Accept-Ranges") ?: "bytes"
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            writeHead(
                out, code, conn.contentType ?: "audio/mpeg",
                conn.contentLengthLong, extra,
            )
            stream?.use { it.copyTo(out, 32 * 1024) }
            out.flush()
        }.onFailure {
            runCatching { respond(out, 502, "text/plain", "audio fetch failed".toByteArray()) }
        }
    }

    /** 听书源归类跳转待打开条目：壳子写 Hawk，这里读走并清除（照 GD漫画）。 */
    private fun apiPending(out: OutputStream) {
        runCatching {
            val raw = Hawk.get("gdting_pending", "")
            if (raw.isEmpty()) { ok(out, JSONObject()); return }
            Hawk.delete("gdting_pending")
            ok(out, JSONObject(raw))
        }.onFailure { fail(out, it) }
    }

    /**
     * 听书源取页转发：原生 HttpURLConnection 带 UA/Referer，按源声明的
     * 编码（utf-8/gbk）解码回文本；rh 非空时回指定响应头（和图书式顺序表）。
     * 源站失败重试 2 次（酷我间歇断连实测）。
     */
    private fun apiFetch(out: OutputStream, query: Map<String, String>) {
        val target = query["u"] ?: ""
        if (target.isEmpty()) { fail(out, IllegalStateException("缺少 u")); return }
        val encoding = query["enc"]?.ifEmpty { "utf-8" } ?: "utf-8"
        val referer = query["ref"] ?: ""
        val responseHeader = query["rh"] ?: ""
        var lastError: Throwable? = null
        for (attempt in 0..2) {
            try {
                val conn = URL(target).openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/120.0 Safari/537.36",
                )
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                if (referer.isNotEmpty()) conn.setRequestProperty("Referer", referer)
                if (responseHeader.isNotEmpty()) {
                    conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                }
                val code = conn.responseCode
                if (responseHeader.isNotEmpty()) {
                    ok(out, JSONObject()
                        .put("text", "")
                        .put("header", conn.getHeaderField(responseHeader) ?: ""))
                    return
                }
                if (code >= 400) throw IllegalStateException("HTTP $code $target")
                val bytes = conn.inputStream.use { it.readBytes() }
                val charset = runCatching { Charset.forName(encoding) }
                    .getOrDefault(Charsets.UTF_8)
                ok(out, JSONObject()
                    .put("text", String(bytes, charset))
                    .put("header", ""))
                return
            } catch (e: Throwable) {
                lastError = e
                if (attempt < 2) Thread.sleep(1200L * (attempt + 1))
            }
        }
        fail(out, lastError ?: IllegalStateException("请求失败"))
    }

    /** 封面代理：带 Referer 防盗链（照 GD漫画 /api/img）。 */
    private fun apiImage(out: OutputStream, target: String) {
        if (target.isEmpty()) {
            respond(out, 400, "text/plain", "missing u".toByteArray())
            return
        }
        runCatching {
            val conn = URL(target).openConnection() as HttpURLConnection
            conn.connectTimeout = 12_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            )
            runCatching {
                val u = URL(target)
                conn.setRequestProperty("Referer", "${u.protocol}://${u.host}/")
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            writeHead(
                out, code, conn.contentType ?: "application/octet-stream",
                conn.contentLengthLong,
            )
            stream?.use { it.copyTo(out, 32 * 1024) }
            out.flush()
        }.onFailure {
            runCatching { respond(out, 502, "text/plain", "image fetch failed".toByteArray()) }
        }
    }

    private fun ok(out: OutputStream, data: JSONObject) {
        val json = JSONObject().put("ok", true)
        data.keys().forEach { json.put(it, data.get(it)) }
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    /** 错误透传映射：不裸报 IP/端口，接口没选/没响应给明确中文提示。 */
    private fun friendlyError(e: Throwable): String {
        val s = e.message ?: e.javaClass.simpleName
        return when {
            s.contains("Failed to connect", true) || s.contains("ConnectException", true) ||
                s.contains("Connection refused", true) || s.contains("127.0.0.1") ||
                s.contains("localhost", true) ->
                "连接失败（当前接口或源站没响应），请确认接口已选好、网络正常后重试"
            s.contains("timed out", true) || s.contains("timeout", true) ->
                "源站连接超时，请稍后重试"
            s.contains("Unable to resolve host", true) || s.contains("UnknownHost", true) ->
                "源站连接失败，请检查网络后重试"
            else -> s.replace(Regex("""\b\d{1,3}(?:\.\d{1,3}){3}(?::\d+)?\b"""), "源站")
        }
    }

    private fun fail(out: OutputStream, e: Throwable) {
        val json = JSONObject().put("ok", false)
            .put("error", friendlyError(e))
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val i = pair.indexOf('=')
            if (i < 0) null
            else URLDecoder.decode(pair.substring(0, i), "UTF-8") to
                URLDecoder.decode(pair.substring(i + 1), "UTF-8")
        }.toMap()
    }

    private fun respond(
        out: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        extra: Map<String, String> = emptyMap(),
    ) {
        writeHead(out, code, contentType, body.size.toLong(), extra)
        out.write(body)
        out.flush()
    }

    private fun writeHead(
        out: OutputStream,
        code: Int,
        contentType: String,
        length: Long,
        extra: Map<String, String> = emptyMap(),
    ) {
        val reason = when (code) {
            200 -> "OK"; 206 -> "Partial Content"; 302 -> "Found"; 400 -> "Bad Request"
            404 -> "Not Found"; 502 -> "Bad Gateway"; else -> "Status"
        }
        val head = StringBuilder()
            .append("HTTP/1.1 $code $reason\r\n")
            .append("Content-Type: $contentType\r\n")
        if (length >= 0) head.append("Content-Length: $length\r\n")
        head.append("Access-Control-Allow-Origin: *\r\n")
            .append("Cache-Control: no-cache\r\n")
            .append("Connection: close\r\n")
        for ((k, v) in extra) head.append("$k: $v\r\n")
        head.append("\r\n")
        out.write(head.toString().toByteArray(Charsets.UTF_8))
    }
}

/**
 * GD听书永久保活（照 GD音乐 GdMusicKeepAlive）：WebView 实例保留不销毁，
 * 回壳子首页/切 tab/切后台/锁屏播放不中断，再进迷你条还在；
 * Handler 轮询页面播放状态写 Hawk，播放中启动壳子前台服务+媒体会话
 * （通知栏/锁屏控制），暂停停服务；通知栏命令经 Hawk gdting_cmd 下发。
 * 页面侧播放状态另有 localStorage 持久化（gdt_player），WebView 重建时恢复迷你条。
 */
object GdTingKeepAlive {
    @Volatile var onHistoryChanged: ((Boolean) -> Unit)? = null
    @Volatile var onShelfShow: ((List<GdShelfItem>) -> Unit)? = null
    @Volatile var retained: WebView? = null
        private set
    private var appContext: Context? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var polling = false
    @Volatile private var title = ""
    @Volatile private var playing = false
    @Volatile private var serviceOn = false

    /** 切回插件恢复迷你条显示，不动播放。 */
    fun restoreMini(view: WebView) {
        view.evaluateJavascript(
            "(function(){if(window.updateMini)updateMini();" +
                "window.dispatchEvent(new Event('resize'));})()",
            null,
        )
    }

    fun attach(context: Context, view: WebView) {
        appContext = context
        retained = view
        if (!polling) { polling = true; handler.post(poll) }
    }

    private val poll = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 1000)
            val view = retained ?: return
            val cmd = runCatching { Hawk.get("gdting_cmd", "") }.getOrDefault("")
            if (cmd.isNotEmpty()) {
                runCatching { Hawk.delete("gdting_cmd") }
                if (cmd in setOf("toggle", "next", "prev")) {
                    view.evaluateJavascript("window.__gdtCmd&&__gdtCmd('$cmd')", null)
                }
            }
            view.evaluateJavascript(
                "window.__gdtState?__gdtState():'{}'",
            ) { raw ->
                runCatching {
                    val json = JSONObject(org.json.JSONTokener(raw).nextValue().toString())
                    val has = json.optBoolean("has")
                    title = if (has) json.optString("title") else ""
                    playing = has && json.optBoolean("playing")
                    // 后台播放开关（更多设置/三点菜单）：关了不起前台服务，
                    // 退后台/锁屏不保活；开着照旧播放中启动服务+媒体会话。
                    val bgPlay = json.optBoolean("bg", true)
                    val state = JSONObject()
                        .put("title", title)
                        .put("ep", if (has) json.optInt("ep") else 0)
                        .put("chName", if (has) json.optString("chName") else "")
                        .put("cover", if (has) json.optString("cover") else "")
                        .put("playing", playing)
                    Hawk.put("gdting_state", state.toString())
                    val ctx = appContext ?: return@runCatching
                    if (playing && bgPlay && !serviceOn) {
                        serviceOn = true
                        BackgroundPlaybackService.enableMusic(
                            ctx,
                            title = { if (title.isBlank()) "GD听书" else title },
                            isPlaying = { playing },
                            play = { Hawk.put("gdting_cmd", "toggle") },
                            pause = { Hawk.put("gdting_cmd", "toggle") },
                            next = { Hawk.put("gdting_cmd", "next") },
                        )
                    } else if ((!playing || !bgPlay) && serviceOn) {
                        serviceOn = false
                        BackgroundPlaybackService.disableMusic(ctx)
                    }
                }
            }
        }
    }
}
