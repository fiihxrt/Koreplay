package com.github.tvbox.osc.mobile.ext.gdmusic

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

/**
 * GD音乐 = 猫源 web Apple Music 的 HTML 源转插件源，不重写。
 * index.html/app.js/style.css 是 v304 定版包 127.0.0.1:1344/Music/ 的原件
 * （见 AmWebAssets），插件内起本地小服务按原路径供页，WebView 打开，
 * UI/数据/播放全是 web 版那一套。网盘歌单与汽水/网易转发优先转给猫包
 * 本地服务（127.0.0.1:1344），猫包没开时网易/汽水转发本地直连兜底，
 * 网盘歌单需猫包开着（光鸭登录态在猫包里）。
 */
@Composable
fun MusicScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val port = remember { AmWebServer.ensure(context.applicationContext) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cb = fileCallback
        fileCallback = null
        val uri = result.data?.data
        cb?.onReceiveValue(
            if (result.resultCode == Activity.RESULT_OK && uri != null) arrayOf(uri) else null,
        )
    }
    BackHandler(enabled = onBack != null) {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onBack?.invoke()
    }
    Box(Modifier.fillMaxSize().padding(bottom = bottomPadding)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                createAmWebView(ctx) { cb ->
                    fileCallback?.onReceiveValue(null)
                    fileCallback = cb
                    runCatching {
                        filePicker.launch(
                            Intent(Intent.ACTION_GET_CONTENT).apply {
                                type = "*/*"
                                addCategory(Intent.CATEGORY_OPENABLE)
                            },
                        )
                    }.onFailure {
                        fileCallback?.onReceiveValue(null)
                        fileCallback = null
                    }
                }.also { view ->
                    webView = view
                    view.loadUrl("http://127.0.0.1:$port/Music/")
                }
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createAmWebView(
    context: Context,
    onFileChooser: (ValueCallback<Array<Uri>>) -> Unit,
): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.databaseEnabled = true
    settings.mediaPlaybackRequiresUserGesture = false
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
    settings.loadWithOverviewMode = true
    settings.useWideViewPort = true
    settings.cacheMode = WebSettings.LOAD_DEFAULT
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    cm.setAcceptThirdPartyCookies(this, true)
    webViewClient = WebViewClient()
    webChromeClient = object : WebChromeClient() {
        override fun onShowFileChooser(
            view: WebView?,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            onFileChooser(callback)
            return true
        }
    }
}

private object AmWebServer {
    @Volatile private var port = 0
    @Volatile private var appContext: Context? = null

    private val indexBytes: ByteArray by lazy { decode(AmWebAssets.INDEX_GZ_B64) }
    private val appJsBytes: ByteArray by lazy { decode(AmWebAssets.APP_JS_GZ_B64) }
    private val styleCssBytes: ByteArray by lazy { decode(AmWebAssets.STYLE_CSS_GZ_B64) }

    private fun decode(chunks: Array<String>): ByteArray {
        val gz = Base64.decode(chunks.joinToString(""), Base64.DEFAULT)
        return GZIPInputStream(gz.inputStream()).readBytes()
    }

    @Synchronized
    fun ensure(context: Context): Int {
        appContext = context
        if (port != 0) return port
        var lastError: Exception? = null
        for (candidate in 1345..1354) {
            try {
                val server = ServerSocket(candidate, 50, InetAddress.getByName("127.0.0.1"))
                port = candidate
                thread(isDaemon = true, name = "gdmusic-web") {
                    while (true) {
                        val socket = runCatching { server.accept() }.getOrNull() ?: break
                        thread(isDaemon = true) { runCatching { handle(socket) } }
                    }
                }
                return port
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("GD音乐本地服务起不来", lastError)
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 30_000
            val input = BufferedInputStream(s.getInputStream())
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.firstOrNull()?.split(" ") ?: return
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1]
            val headers = mutableMapOf<String, String>()
            for (line in lines.drop(1)) {
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] =
                    line.substring(i + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = if (length > 0) readExact(input, length) else ByteArray(0)
            route(s.getOutputStream(), method, rawPath, headers, body)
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

    private fun readExact(input: InputStream, length: Int): ByteArray {
        val out = ByteArrayOutputStream(length)
        val chunk = ByteArray(8192)
        var remain = length
        while (remain > 0) {
            val n = input.read(chunk, 0, minOf(chunk.size, remain))
            if (n < 0) break
            out.write(chunk, 0, n)
            remain -= n
        }
        return out.toByteArray()
    }

    private fun route(
        out: OutputStream,
        method: String,
        rawPath: String,
        headers: Map<String, String>,
        body: ByteArray,
    ) {
        val path = rawPath.substringBefore('?')
        when {
            path == "/" -> respond(out, 302, "text/plain", ByteArray(0), mapOf("Location" to "/Music/"))
            path == "/Music/" || path == "/Music/index.html" ->
                respond(out, 200, "text/html; charset=utf-8", indexWithSettings())
            path.endsWith("/assets/app.js") ->
                respond(out, 200, "application/javascript; charset=utf-8", appJsBytes)
            path.endsWith("/assets/style.css") ->
                respond(out, 200, "text/css; charset=utf-8", styleCssBytes)
            path == "/Music/settings" -> settings(out, method, body)
            path.startsWith("/website/guangyapan/") -> forwardOrDirect(out, rawPath)
            path.startsWith("/spider/panpl/") -> forwardCat(out, method, rawPath, headers, body)
            else -> respond(out, 404, "text/plain", "not found".toByteArray())
        }
    }

    // 猫包下发 index 时把已同步设置注入 cfg，插件本地服务照此注入，
    // 否则页面 refresh 发现服务端值与 cfg 不一致会反复 reload。
    private fun indexWithSettings(): ByteArray {
        val values = settingsValues()
        val html = String(indexBytes, Charsets.UTF_8)
        val injected = html.replace(
            "\"initialized\":false,\"values\":{}",
            "\"initialized\":${values.length() > 0},\"values\":$values",
        )
        return injected.toByteArray(Charsets.UTF_8)
    }

    private fun prefs() = appContext!!.getSharedPreferences("gdmusic_web_settings", Context.MODE_PRIVATE)

    private fun settingsValues(): JSONObject {
        val values = JSONObject()
        for ((k, v) in prefs().all) if (k.startsWith("aq_") && v is String) values.put(k, v)
        return values
    }

    private fun settings(out: OutputStream, method: String, body: ByteArray) {
        if (method == "POST") {
            runCatching {
                val changes = JSONObject(String(body, Charsets.UTF_8)).optJSONObject("changes")
                if (changes != null) {
                    val editor = prefs().edit()
                    for (key in changes.keys()) {
                        if (!key.startsWith("aq_")) continue
                        if (changes.isNull(key)) editor.remove(key)
                        else editor.putString(key, changes.optString(key))
                    }
                    editor.apply()
                }
            }
        }
        val json = JSONObject().put("ok", true).put("values", settingsValues())
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    /** 网易/汽水转发：先转猫包本地服务，猫包没开就本地直连目标。 */
    private fun forwardOrDirect(out: OutputStream, rawPath: String) {
        if (forwardCat(out, "GET", rawPath, emptyMap(), ByteArray(0), quiet = true)) return
        val query = rawPath.substringAfter('?', "")
        val target = query.split('&').firstOrNull { it.startsWith("u=") }
            ?.substring(2)?.let { URLDecoder.decode(it, "UTF-8") }
        if (target.isNullOrBlank()) {
            respond(out, 400, "text/plain", "missing u".toByteArray())
            return
        }
        runCatching {
            val conn = URL(target).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            runCatching {
                val u = URL(target)
                conn.setRequestProperty("Referer", "${u.protocol}://${u.host}/")
            }
            val code = conn.responseCode
            val data = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.readBytes() ?: ByteArray(0)
            respond(out, code, conn.contentType ?: "application/octet-stream", data)
        }.onFailure {
            respond(out, 502, "text/plain", "forward failed".toByteArray())
        }
    }

    /** 转给猫包本地服务 127.0.0.1:1344（网盘歌单/转发接口都在那）。 */
    private fun forwardCat(
        out: OutputStream,
        method: String,
        rawPath: String,
        headers: Map<String, String>,
        body: ByteArray,
        quiet: Boolean = false,
    ): Boolean {
        return try {
            val conn = URL("http://127.0.0.1:1344$rawPath").openConnection() as HttpURLConnection
            conn.connectTimeout = 3_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            headers["range"]?.let { conn.setRequestProperty("Range", it) }
            headers["content-type"]?.let { conn.setRequestProperty("Content-Type", it) }
            if (body.isNotEmpty()) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val extra = mutableMapOf<String, String>()
            conn.getHeaderField("Location")?.let { extra["Location"] = it }
            conn.getHeaderField("Content-Range")?.let { extra["Content-Range"] = it }
            conn.getHeaderField("Accept-Ranges")?.let { extra["Accept-Ranges"] = it }
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val data = stream?.readBytes() ?: ByteArray(0)
            respond(out, code, conn.contentType ?: "application/octet-stream", data, extra)
            true
        } catch (e: Exception) {
            if (!quiet) {
                val json = JSONObject().put("ok", false).put("error", "猫包本地服务未开，网盘歌单不可用")
                respond(out, 503, "application/json; charset=utf-8", json.toString().toByteArray())
            }
            false
        }
    }

    private fun respond(
        out: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        extra: Map<String, String> = emptyMap(),
    ) {
        val reason = when (code) {
            200 -> "OK"; 206 -> "Partial Content"; 302 -> "Found"
            400 -> "Bad Request"; 404 -> "Not Found"; 502 -> "Bad Gateway"
            503 -> "Service Unavailable"; else -> "Status"
        }
        val head = StringBuilder()
            .append("HTTP/1.1 $code $reason\r\n")
            .append("Content-Type: $contentType\r\n")
            .append("Content-Length: ${body.size}\r\n")
            .append("Access-Control-Allow-Origin: *\r\n")
            .append("Cache-Control: no-cache\r\n")
            .append("Connection: close\r\n")
        for ((k, v) in extra) head.append("$k: $v\r\n")
        head.append("\r\n")
        out.write(head.toString().toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }
}
