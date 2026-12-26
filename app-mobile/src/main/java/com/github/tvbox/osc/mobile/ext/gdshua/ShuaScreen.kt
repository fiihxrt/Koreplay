package com.github.tvbox.osc.mobile.ext.gdshua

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
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
 * GD刷刷：定版 HTML 转插件源，UI 不重写（照 GD漫画/GD小说写法）。
 *
 * HTML 原件（浅色主页三横抽屉切彩猫酷我/懒人两源、推荐排行书架设置、
 * 详情紫头图顶满藏底栏、播放页大封面进度倍速定时目录自动下一集、
 * 迷你条、横屏适配）打包进 WebView（ShuaAssets），取页走插件本地服务
 * /api/fetch 原生转发（UA/Referer/重试，解决 WebView 跨域），
 * 封面走 /api/img 代理，音频直链 WebView 播放。
 *
 * 铺满（Kimura 规矩）：根容器背景铺满含导航栏区，WebView MATCH_PARENT
 * 且背景同色，顶部状态栏区由页面 safe-area 处理，详情头图顶满无遮挡。
 * 返回照 GD音乐写法：抽屉/详情/播放页都在 WebView 历史里逐级退，
 * 子页退回插件主页，只有插件主页（无历史）才交回壳子。
 */
@Composable
fun ShuaScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val jdxPort = remember { ShuaJdx.ensure(context.applicationContext) }
    val port = remember { ShuaWebServer.ensure(context.applicationContext, jdxPort) }
    val keep = remember { GdShuaKeepAlive.obtain(context, port) }
    var webView by remember { mutableStateOf<WebView?>(keep.webView) }
    var canGoBack by remember { mutableStateOf(false) }
    // 保留的 WebView 回调重绑到当前组合（照 GD音乐）。
    androidx.compose.runtime.SideEffect {
        GdShuaKeepAlive.onHistoryChanged = { canGoBack = it }
    }
    // 页面层级（抽屉/详情/子页/全集/全屏）是否打开：pushState 不保证触发
    // doUpdateVisitedHistory，canGoBack 会一直 false，BackHandler 没启用
    // 返回被壳子接走直退主页（照 GD音乐 1.0.17 修法轮询页面真实层级）。
    var layerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        while (true) {
            canGoBack = view.canGoBack()
            view.evaluateJavascript(
                "(window.__shuaLayerOpen ? window.__shuaLayerOpen() : '0')",
            ) { raw -> layerOpen = raw?.contains("1") == true }
            kotlinx.coroutines.delay(250)
        }
    }
    // 返回逐级：抽屉/详情/子页/全集/全屏先关，只有推荐主页才交壳子。
    BackHandler(enabled = layerOpen || canGoBack || onBack != null) {
        val view = webView
        if (view == null) {
            onBack?.invoke()
            return@BackHandler
        }
        view.evaluateJavascript(
            "(window.__shuaBack ? window.__shuaBack() : 'none')",
        ) { raw ->
            if (raw?.contains("handled") == true) {
                canGoBack = view.canGoBack()
            } else if (view.canGoBack()) {
                view.goBack()
                canGoBack = view.canGoBack()
            } else {
                onBack?.invoke()
            }
        }
    }
    // 保活单实例（照 GD音乐 GdMusicKeepAlive）：WebView+原生播放层+桥
    // 全保留不销毁，退出到壳子首页再进复用同一实例、同一播放状态，
    // 不新建第二个播放器。旧写法每次进新建、退出 DisposableEffect 异步
    // post 释放旧播放器，再进新播放器先播、旧声音没停就双声关不掉。
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF000000))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                (keep.container.parent as? android.view.ViewGroup)?.removeView(keep.container)
                keep.container
            },
        )
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                (keep.webView.parent as? android.view.ViewGroup)?.removeView(keep.webView)
                keep.webView.onResume()
                keep.webView.requestLayout()
                canGoBack = keep.webView.canGoBack()
                keep.webView
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createShuaWebView(context: Context, onHistoryChanged: (Boolean) -> Unit): WebView =
    WebView(context).apply {
        // 照壳子原生 WebHome / GD音乐 / GD漫画：AndroidView 默认 WRAP_CONTENT
        // 会让 CSS 布局视口高度为 0 整屏白屏，必须 MATCH_PARENT。
        setBackgroundColor(android.graphics.Color.TRANSPARENT) // 透明露原生播放层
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
        val prefs = context.getSharedPreferences("gdshua_web_settings", Context.MODE_PRIVATE)
        if (prefs.getString("cache_version", "") != PLUGIN_CACHE_VERSION) {
            clearCache(true)
            prefs.edit().putString("cache_version", PLUGIN_CACHE_VERSION).apply()
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                GdShuaKeepAlive.onHistoryChanged?.invoke(view.canGoBack())
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                GdShuaKeepAlive.onHistoryChanged?.invoke(view.canGoBack())
            }

            override fun onReceivedError(
                view: WebView,
                request: android.webkit.WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                val msg = "GD刷刷加载失败 ${error.errorCode} ${error.description} ${request.url}"
                android.util.Log.e("GDShua", msg)
                view.loadDataWithBaseURL(
                    null,
                    "<meta charset=utf-8><body style='font-family:sans-serif;padding:24px'>" +
                        "<h3>GD刷刷加载失败</h3><p>$msg</p></body>",
                    "text/html", "utf-8", null,
                )
            }
        }
    }

private const val PLUGIN_CACHE_VERSION = "1.0.19"


/**
 * GD刷刷保活单实例（照 GD音乐 GdMusicKeepAlive）：同一进程永远只有一个
 * WebView + 一个原生三实例池桥。退出到壳子首页/切 tab 不销毁、不停声，
 * 再进复用同一实例，页面状态/当前条/进度/播放中原样接上，暂停能关声；
 * 不许再进新建第二个播放器与旧声音叠双声。
 */
internal object GdShuaKeepAlive {
    class Keep(
        val container: android.widget.FrameLayout,
        val bridge: ShuaNativeBridge,
        val webView: WebView,
    )

    @Volatile var onHistoryChanged: ((Boolean) -> Unit)? = null
    @Volatile private var retained: Keep? = null

    @Synchronized
    fun obtain(context: Context, port: Int): Keep {
        retained?.let { return it }
        val appContext = context.applicationContext
        val container = android.widget.FrameLayout(appContext).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val bridge = ShuaNativeBridge(appContext, container)
        val view = createShuaWebView(context) { onHistoryChanged?.invoke(it) }
        bridge.webView = view
        view.addJavascriptInterface(bridge, "ShuaNative")
        view.loadUrl("http://127.0.0.1:$port/Shua/")
        return Keep(container, bridge, view).also { retained = it }
    }
}

private object ShuaWebServer {
    @Volatile private var port = 0
    @Volatile private var jdxBase = "http://127.0.0.1:0"
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "gdshua-web-worker").apply { isDaemon = true }
    }

    private val indexBytes: ByteArray by lazy {
        val gz = android.util.Base64.decode(
            ShuaAssets.INDEX_GZ_B64.joinToString(""), android.util.Base64.DEFAULT,
        )
        java.util.zip.GZIPInputStream(gz.inputStream()).readBytes()
    }

    @Synchronized
    fun ensure(context: Context, jdxPort: Int): Int {
        if (port != 0) return port
        var lastError: Exception? = null
        // 8920 起避开 GD漫画 8890/GD小说 8910 段与猫包端口
        for (candidate in 8930..8939) {
            try {
                val server = ServerSocket(candidate, 50, InetAddress.getByName("127.0.0.1"))
                port = candidate
                jdxBase = "http://127.0.0.1:" + jdxPort
                Thread({
                    while (true) {
                        val socket = runCatching { server.accept() }.getOrNull() ?: break
                        pool.execute { runCatching { handle(socket) } }
                    }
                }, "gdshua-web").apply { isDaemon = true }.start()
                return port
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("GD刷刷本地服务起不来", lastError)
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 90_000
            val input = BufferedInputStream(s.getInputStream())
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.firstOrNull()?.split(" ") ?: return
            if (parts.size < 2) return
            val len = lines.firstOrNull { it.startsWith("Content-Length:", true) }
                ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
            val body = if (len > 0) input.readNBytes(len) else ByteArray(0)
            route(BufferedOutputStream(s.getOutputStream()), parts[1], body)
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

    private fun route(out: OutputStream, rawPath: String, body: ByteArray = ByteArray(0)) {
        val path = rawPath.substringBefore('?')
        val query = parseQuery(rawPath.substringAfter('?', ""))
        when (path) {
            "/" -> respond(out, 302, "text/plain", ByteArray(0), mapOf("Location" to "/Shua/"))
            "/Shua/", "/Shua/index.html" -> {
                val html = indexBytes.toString(Charsets.UTF_8)
                    .replace("__JDX_BASE__", jdxBase)
                    .toByteArray(Charsets.UTF_8)
                respond(out, 200, "text/html; charset=utf-8", html)
            }
            "/api/fetch" -> apiFetch(out, query)
            "/api/post" -> apiPost(out, query, body)
            "/api/prefs" -> ok(out, JSONObject().put("btmProgress",
                runCatching { com.orhanobut.hawk.Hawk.get<Int>("mobile_btm_progress", 0) }.getOrDefault(0)))
            // 历史/关注/进度持久化存 Hawk：本地服务端口会变 localStorage 会丢，
            // Hawk 升版不清缓存也不丢。GET 回存的字符串，POST 存 body 原文。
            "/api/state" -> if (body.isEmpty()) {
                ok(out, JSONObject().put("state",
                    runCatching { com.orhanobut.hawk.Hawk.get<String>("gdshua_state", "") }
                        .getOrDefault("")))
            } else {
                runCatching {
                    com.orhanobut.hawk.Hawk.put("gdshua_state", String(body, Charsets.UTF_8))
                }
                ok(out, JSONObject().put("saved", true))
            }
            "/api/img" -> apiImage(out, query["u"] ?: "")
            else -> respond(out, 404, "text/plain", "not found".toByteArray())
        }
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
                conn.setRequestProperty("User-Agent", "okhttp/3.12.1")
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


    /** 红果猫包 spider POST 转发（127.0.0.1:36987，依赖猫源接口开着）。 */
    private fun apiPost(out: OutputStream, query: Map<String, String>, body: ByteArray) {
        val target = query["u"] ?: ""
        if (target.isEmpty()) { fail(out, IllegalStateException("缺少 u")); return }
        var lastError: Throwable? = null
        for (attempt in 0..1) {
            try {
                val conn = URL(target).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.doOutput = true
                conn.connectTimeout = 15_000; conn.readTimeout = 90_000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "{}"
                if (code >= 400) throw IllegalStateException("HTTP $code 猫源接口")
                ok(out, JSONObject().put("data", JSONObject(text)))
                return
            } catch (e: Throwable) {
                lastError = e
                if (attempt < 1) Thread.sleep(1000)
            }
        }
        fail(out, lastError ?: IllegalStateException("猫源接口没响应，先打开猫源"))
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

    private fun fail(out: OutputStream, e: Throwable) {
        val json = JSONObject().put("ok", false)
            .put("error", e.message ?: e.javaClass.simpleName)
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
            200 -> "OK"; 302 -> "Found"; 400 -> "Bad Request"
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
