package com.github.tvbox.osc.mobile.ext.gdcomic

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.extension.bookshelf.GdBookshelfScreen
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfBridge
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfDomain
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfItem
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.runBlocking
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
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * GD漫画：web 漫画 HTML 转插件源，UI 不重写。
 *
 * HTML 原件（主页/排行/分类/追更/我的五页签无放大镜、详情藏底栏、
 * 阅读器真缓存+滑到底无限续章、横屏适配）打包进 WebView（ComicAssets），
 * 只把数据层换成插件本地服务 /api/ 真实源：
 * 神漫画/瓜子/拷贝/漫小肆/包子/绅士照汇璟漫画源端点直连，
 * 鸭鸭漫画调猫包 gn-gy 路由（需猫源运行+光鸭已登录，失败明确报错不假装）。
 * 封面/页图统一走 /api/img 代理带 Referer，WebView 同源 fetch 才能进
 * 阅读器 IndexedDB 真缓存。
 *
 * 漫画源归类（[画]/手动归类）走 JsComicApi 调猫包 spider，抽屉里与内置源
 * 并列，切过去分类=源分类，点开进同一详情页；pending 点书直达详情。
 * 追更/历史/进度经 /api/store 存 Hawk 原生存储，退出重进/更新不丢
 * （localStorage 随本地端口变 origin 会丢，只作镜像）。
 *
 * 返回照 GD音乐写法：抽屉/详情/阅读器都在 WebView 历史里逐级退，
 * 子页退回插件主页，只有插件主页（无历史）才交回壳子。
 */
@Composable
fun ComicScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val port = remember { ComicWebServer.ensure(context.applicationContext) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var shelfItems by remember { mutableStateOf<List<GdShelfItem>?>(null) }
    BackHandler(enabled = canGoBack || onBack != null) {
        val view = webView
        if (view != null && view.canGoBack()) {
            view.goBack()
            canGoBack = view.canGoBack()
        } else {
            onBack?.invoke()
        }
    }
    // 铺满含导航栏区：不加 bottom padding（否则胶囊下方露白条），
    // 页面底栏靠 CSS safe-area-inset-bottom 让位，背景与页面同色。
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFF4F5F8))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                createComicWebView(ctx) { canGoBack = it }.also { view ->
                    webView = view
                    view.addJavascriptInterface(GdShelfBridge { shelfItems = it }, "GdShelf")
                    view.loadUrl("http://127.0.0.1:$port/Comic/?v=" + PLUGIN_CACHE_VERSION)
                }
            },
        )
        shelfItems?.let { items ->
            GdBookshelfScreen(
                domain = GdShelfDomain.Comic,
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
private fun createComicWebView(context: Context, onHistoryChanged: (Boolean) -> Unit): WebView =
    WebView(context).apply {
        // 照壳子原生 WebHome / GD音乐：AndroidView 默认 WRAP_CONTENT 会让
        // CSS 布局视口高度为 0 整屏白屏，必须 MATCH_PARENT。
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
        }
        // 插件升版清缓存，避免旧版 HTML 残留；IndexedDB 阅读器缓存不清除。
        val prefs = context.getSharedPreferences("gdcomic_web_settings", Context.MODE_PRIVATE)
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
                val msg = "GD漫画加载失败 ${error.errorCode} ${error.description} ${request.url}"
                android.util.Log.e("GDComic", msg)
                view.loadDataWithBaseURL(
                    null,
                    "<meta charset=utf-8><body style='font-family:sans-serif;padding:24px'>" +
                        "<h3>GD漫画加载失败</h3><p>$msg</p></body>",
                    "text/html", "utf-8", null,
                )
            }
        }
    }

private const val PLUGIN_CACHE_VERSION = "1.0.18"

private object ComicWebServer {
    @Volatile private var port = 0
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "gdcomic-web-worker").apply { isDaemon = true }
    }

    private val indexBytes: ByteArray by lazy {
        val gz = android.util.Base64.decode(
            ComicAssets.INDEX_GZ_B64.joinToString(""), android.util.Base64.DEFAULT,
        )
        java.util.zip.GZIPInputStream(gz.inputStream()).readBytes()
    }

    @Synchronized
    fun ensure(context: Context): Int {
        if (port != 0) return port
        var lastError: Exception? = null
        // 8890 起避开猫包 GN 8888 与 GD音乐 1345 段
        for (candidate in 8890..8899) {
            try {
                val server = ServerSocket(candidate, 50, InetAddress.getByName("127.0.0.1"))
                port = candidate
                Thread({
                    while (true) {
                        val socket = runCatching { server.accept() }.getOrNull() ?: break
                        pool.execute { runCatching { handle(socket) } }
                    }
                }, "gdcomic-web").apply { isDaemon = true }.start()
                return port
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("GD漫画本地服务起不来", lastError)
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 90_000
            val input = BufferedInputStream(s.getInputStream())
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.firstOrNull()?.split(" ") ?: return
            if (parts.size < 2) return
            val length = lines.firstOrNull {
                it.lowercase().startsWith("content-length:")
            }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
            val body = if (length > 0) {
                val buf = ByteArray(length.coerceAtMost(4 * 1024 * 1024))
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n < 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            } else ""
            route(BufferedOutputStream(s.getOutputStream()), parts[0], parts[1], body)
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

    private fun route(out: OutputStream, method: String, rawPath: String, body: String) {
        val path = rawPath.substringBefore('?')
        val query = parseQuery(rawPath.substringAfter('?', ""))
        when (path) {
            "/" -> respond(out, 302, "text/plain", ByteArray(0), mapOf("Location" to "/Comic/"))
            "/Comic/", "/Comic/index.html" ->
                respond(out, 200, "text/html; charset=utf-8", indexBytes)
            "/api/home" -> apiList(out, query, search = false)
            "/api/search" -> apiList(out, query, search = true)
            "/api/detail" -> apiDetail(out, query)
            "/api/pages" -> apiPages(out, query)
            "/api/img" -> apiImage(out, query["u"] ?: "")
            "/api/pending" -> apiPending(out)
            "/api/store" -> apiStore(out, method, query["k"] ?: "", body)
            "/api/jssources" -> apiJsSources(out)
            "/api/jshome" -> apiJsHome(out, query)
            "/api/jscategory" -> apiJsList(out, query, category = true)
            "/api/jssearch" -> apiJsList(out, query, category = false)
            "/api/jsdetail" -> apiJsDetail(out, query)
            "/api/jspages" -> apiJsPages(out, query)
            else -> respond(out, 404, "text/plain", "not found".toByteArray())
        }
    }

    /**
     * 追更/历史/进度的原生持久化（Hawk）：localStorage 随本地服务端口变
     * origin 会丢，这里是权威副本，HTML 启动时读回、变更时写回。
     * 只允许 gdcomic- 前缀的已知键，避免变成通用存储口。
     */
    private val storeKeys = setOf(
        "gdcomic-followed", "gdcomic-history", "gdcomic-progress",
    )

    private fun apiStore(out: OutputStream, method: String, key: String, body: String) {
        runCatching {
            if (key !in storeKeys) throw IllegalStateException("未知存储键：$key")
            if (method == "POST" || method == "PUT") {
                Hawk.put("gdcomic_store_$key", body)
                ok(out, JSONObject().put("saved", true))
            } else {
                ok(out, Hawk.get("gdcomic_store_$key", ""))
            }
        }.onFailure { fail(out, it) }
    }

    private fun cleanSourceName(name: String): String =
        listOf("[画]", "[漫]", "[说]", "[书]", "[听]", "[音]")
            .fold(name) { acc, mark -> acc.replace(mark, "") }.trim()

    private fun jsBookJson(b: JsComicApi.JsBook, sourceName: String, jsKey: String): JSONObject =
        JSONObject()
            .put("id", b.id).put("title", b.title).put("author", b.author)
            .put("cover", proxied(b.cover)).put("latest", b.latest)
            .put("source", sourceName).put("jsKey", jsKey).put("cat", b.category)

    private fun apiJsSources(out: OutputStream) {
        runCatching {
            val arr = JSONArray()
            JsComicApi.sources().forEach { src ->
                arr.put(JSONObject().put("key", src.key).put("name", src.name))
            }
            ok(out, arr)
        }.onFailure { fail(out, it) }
    }

    private fun apiJsHome(out: OutputStream, query: Map<String, String>) {
        runCatching {
            val key = query["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val name = cleanSourceName(query["sourceName"] ?: key)
            val home = JsComicApi.home(key)
            val cats = JSONArray()
            home.categories.forEach { (id, catName) ->
                cats.put(JSONObject().put("id", id).put("name", catName))
            }
            val books = JSONArray()
            home.books.forEach { books.put(jsBookJson(it, name, key)) }
            ok(out, JSONObject().put("categories", cats).put("books", books))
        }.onFailure { fail(out, it) }
    }

    private fun apiJsList(out: OutputStream, query: Map<String, String>, category: Boolean) {
        runCatching {
            val key = query["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val name = cleanSourceName(query["sourceName"] ?: key)
            val books = if (category) {
                JsComicApi.category(
                    key, query["tid"] ?: "",
                    query["pg"]?.toIntOrNull() ?: 1,
                )
            } else {
                JsComicApi.search(key, query["q"] ?: "")
            }
            val arr = JSONArray()
            books.forEach { arr.put(jsBookJson(it, name, key)) }
            ok(out, arr)
        }.onFailure { fail(out, it) }
    }

    private fun sourceOf(query: Map<String, String>): GdComicSource {
        val label = query["source"] ?: ""
        return GdComicSource.values().firstOrNull { it.label == label || it.name == label }
            ?: throw IllegalStateException("未知漫画源：$label")
    }

    /** 封面/页图改走本地代理：带 Referer 防盗链 + 同源进阅读器缓存。 */
    private fun proxied(url: String): String =
        if (url.isEmpty()) "" else "/api/img?u=" + URLEncoder.encode(url, "UTF-8")

    private fun apiList(out: OutputStream, query: Map<String, String>, search: Boolean) {
        runCatching {
            val source = sourceOf(query)
            val list = runBlocking {
                if (search) GdComicApi.search(source, query["q"] ?: "")
                else GdComicApi.home(source)
            }
            val arr = JSONArray()
            for (c in list) {
                arr.put(
                    JSONObject()
                        .put("id", c.id).put("title", c.name)
                        .put("author", c.author).put("cover", proxied(c.cover))
                        .put("latest", c.latest).put("source", source.label)
                        .put("cat", if (source == GdComicSource.SQMH || source == GdComicSource.YAYA) c.latest else ""),
                )
            }
            ok(out, arr)
        }.onFailure { fail(out, it) }
    }

    private fun apiDetail(out: OutputStream, query: Map<String, String>) {
        runCatching {
            val source = sourceOf(query)
            val id = query["id"] ?: throw IllegalStateException("缺少漫画 id")
            val d = runBlocking { GdComicApi.detail(source, id) }
            val chapters = JSONArray()
            d.chapters.forEachIndexed { i, ch ->
                chapters.put(JSONObject().put("id", ch.id).put("no", i + 1).put("name", ch.title))
            }
            // intro 首行常是「作者：x」，拆出来给详情页作者行
            var author = ""
            var intro = d.intro
            val firstLine = intro.lineSequence().firstOrNull() ?: ""
            if (firstLine.startsWith("作者：")) {
                author = firstLine.removePrefix("作者：").trim()
                intro = intro.removePrefix(firstLine).trim()
            }
            ok(
                out, JSONObject()
                    .put("id", id).put("title", d.name).put("source", source.label)
                    .put("author", author).put("intro", intro)
                    .put("cover", proxied(d.cover)).put("chapters", chapters),
            )
        }.onFailure { fail(out, it) }
    }

    private fun apiPages(out: OutputStream, query: Map<String, String>) {
        runCatching {
            val source = sourceOf(query)
            val id = query["id"] ?: throw IllegalStateException("缺少漫画 id")
            val chapter = query["chapter"] ?: throw IllegalStateException("缺少章节 id")
            val images = runBlocking { GdComicApi.chapterImages(source, id, chapter) }
            val arr = JSONArray()
            images.forEach { arr.put(proxied(it)) }
            ok(out, arr)
        }.onFailure { fail(out, it) }
    }

    /** 漫画源归类跳转待打开条目：壳子写 Hawk，这里读走并清除。 */
    private fun apiPending(out: OutputStream) {
        runCatching {
            val raw = Hawk.get("gdcomic_pending", "")
            if (raw.isEmpty()) { ok(out, JSONObject()); return }
            Hawk.delete("gdcomic_pending")
            ok(out, JSONObject(raw))
        }.onFailure { fail(out, it) }
    }

    private fun apiJsDetail(out: OutputStream, query: Map<String, String>) {
        runCatching {
            val key = query["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val id = query["id"] ?: throw IllegalStateException("缺少漫画 id")
            val d = JsComicApi.detail(key, id)
            val chapters = JSONArray()
            d.chapters.forEachIndexed { i, (cid, name) ->
                chapters.put(JSONObject().put("id", cid).put("no", i + 1).put("name", name))
            }
            ok(
                out, JSONObject()
                    .put("id", id).put("title", d.title)
                    .put("source", cleanSourceName(query["sourceName"] ?: key))
                    .put("author", d.author).put("intro", d.intro)
                    .put("cover", proxied(d.cover)).put("chapters", chapters),
            )
        }.onFailure { fail(out, it) }
    }

    private fun apiJsPages(out: OutputStream, query: Map<String, String>) {
        runCatching {
            val key = query["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val chapter = query["chapter"] ?: throw IllegalStateException("缺少章节 id")
            val images = JsComicApi.pages(key, chapter)
            val arr = JSONArray()
            images.forEach { arr.put(proxied(it)) }
            ok(out, arr)
        }.onFailure { fail(out, it) }
    }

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

    private fun ok(out: OutputStream, data: Any) {
        val json = JSONObject().put("ok", true).put("data", data)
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
