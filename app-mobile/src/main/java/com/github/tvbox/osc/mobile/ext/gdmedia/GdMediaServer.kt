package com.github.tvbox.osc.mobile.ext.gdmedia

import android.content.Context
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * gdmedia 本地服务：只绑回环，给插件 WebView 供页面与跨域代理。
 * 路由与我们影视＋插件的本地服务同款，页面代码不用改：
 *  - /music/ /comic/ /audio/ /novel/  内嵌 HTML（gzip+base64 分片）
 *  - /__proxy?u=<url>                 跨域代理，X-Px-Headers 传原始请求头
 *  - /__acct/session                  账号 token 原生存储（不存密码）
 */
internal object GdMediaServer {
    private const val TAG = "gdmedia"
    @Volatile private var port: Int = 0
    @Volatile private var appContext: Context? = null
    private val pages = HashMap<String, ByteArray>()

    fun start(context: Context): Int {
        appContext = context.applicationContext
        if (port != 0) return port
        synchronized(this) {
            if (port != 0) return port
            val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
            port = server.localPort
            val pool = Executors.newCachedThreadPool { r ->
                Thread(r, "gdmedia-http").apply { isDaemon = true }
            }
            Thread({
                while (!server.isClosed) {
                    try {
                        val socket = server.accept()
                        pool.execute { handle(socket) }
                    } catch (e: Exception) {
                        Log.w(TAG, "accept failed", e)
                    }
                }
            }, "gdmedia-accept").apply { isDaemon = true }.start()
            Log.i(TAG, "local server on 127.0.0.1:$port")
            return port
        }
    }

    private fun page(name: String, chunks: Array<String>): ByteArray =
        pages.getOrPut(name) {
            val gz = Base64.decode(chunks.joinToString(""), Base64.DEFAULT)
            GZIPInputStream(gz.inputStream()).use { it.readBytes() }
        }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 120_000
            val input = BufferedInputStream(socket.getInputStream())
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.firstOrNull()?.split(" ") ?: return
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]
            val headers = HashMap<String, String>()
            for (line in lines.drop(1)) {
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] =
                    line.substring(i + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = if (length > 0) readN(input, length) else ByteArray(0)
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            when {
                path == "/__proxy" -> proxy(socket, method, query, headers, body)
                path == "/__acct/session" -> acct(socket, method, body)
                path.startsWith("/music") -> respond(socket, 200, "text/html; charset=utf-8",
                    page("music", PayloadMusic.chunks))
                path.startsWith("/comic") -> respond(socket, 200, "text/html; charset=utf-8",
                    page("comic", PayloadComic.chunks))
                path.startsWith("/audio") -> respond(socket, 200, "text/html; charset=utf-8",
                    page("audio", PayloadAudio.chunks))
                path.startsWith("/novel") -> respond(socket, 200, "text/html; charset=utf-8",
                    page("novel", PayloadNovel.chunks))
                else -> respond(socket, 404, "text/plain; charset=utf-8",
                    "not found".toByteArray())
            }
        } catch (e: Exception) {
            Log.w(TAG, "handle failed", e)
            runCatching {
                respond(socket, 502, "text/plain; charset=utf-8",
                    ("gdmedia proxy error: " + e.message).toByteArray())
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var state = 0
        while (buf.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            buf.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return buf.toString("ISO-8859-1")
                else -> 0
            }
        }
        return buf.toString("ISO-8859-1")
    }

    private fun readN(input: InputStream, n: Int): ByteArray {
        val out = ByteArrayOutputStream(n)
        val buf = ByteArray(8192)
        var left = n
        while (left > 0) {
            val r = input.read(buf, 0, minOf(buf.size, left))
            if (r < 0) break
            out.write(buf, 0, r)
            left -= r
        }
        return out.toByteArray()
    }

    private fun proxy(socket: Socket, method: String, query: String,
                      headers: Map<String, String>, body: ByteArray) {
        val raw = query.split('&').firstOrNull { it.startsWith("u=") }
            ?.substring(2) ?: run {
            respond(socket, 400, "text/plain", "missing u".toByteArray()); return
        }
        val url = URLDecoder.decode(raw, "UTF-8")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        // 页面把原始请求头 base64(JSON) 放在 X-Px-Headers 里
        val px = headers["x-px-headers"]
        var hasUa = false
        if (!px.isNullOrEmpty()) {
            runCatching {
                val obj = JSONObject(String(Base64.decode(px, Base64.DEFAULT), Charsets.UTF_8))
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k.equals("host", true) || k.equals("content-length", true)) continue
                    if (k.equals("user-agent", true)) hasUa = true
                    conn.setRequestProperty(k, obj.optString(k))
                }
            }
        }
        if (!hasUa) conn.setRequestProperty("User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        headers["content-type"]?.let { conn.setRequestProperty("Content-Type", it) }
        if (body.isNotEmpty() && method != "GET" && method != "HEAD") {
            conn.doOutput = true
            conn.outputStream.use { it.write(body) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..399) conn.inputStream else conn.errorStream
        val data = stream?.use { it.readBytes() } ?: ByteArray(0)
        val type = conn.contentType ?: "application/octet-stream"
        respond(socket, code, type, data)
    }

    private fun acct(socket: Socket, method: String, body: ByteArray) {
        val ctx = appContext
        if (ctx == null) {
            respond(socket, 200, "application/json", "{}".toByteArray()); return
        }
        val prefs = ctx.getSharedPreferences("gdmedia_acct", Context.MODE_PRIVATE)
        if (method == "POST") {
            runCatching {
                val obj = JSONObject(String(body, Charsets.UTF_8))
                if (obj.optBoolean("clear")) {
                    prefs.edit().clear().apply()
                } else {
                    prefs.edit()
                        .putString("token", obj.optString("token"))
                        .putString("user", obj.optJSONObject("user")?.toString() ?: "null")
                        .apply()
                }
            }
            respond(socket, 200, "application/json", "{\"ok\":true}".toByteArray())
        } else {
            val token = prefs.getString("token", "") ?: ""
            val user = prefs.getString("user", "null") ?: "null"
            val json = JSONObject().put("token", token)
                .put("user", runCatching { JSONObject(user) }.getOrNull() ?: JSONObject.NULL)
            respond(socket, 200, "application/json", json.toString().toByteArray())
        }
    }

    private fun respond(socket: Socket, code: Int, type: String, data: ByteArray) {
        val reason = when (code) {
            200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"
            502 -> "Bad Gateway"; else -> "Status"
        }
        val head = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $type\r\n" +
            "Content-Length: ${data.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(data)
        out.flush()
    }
}
