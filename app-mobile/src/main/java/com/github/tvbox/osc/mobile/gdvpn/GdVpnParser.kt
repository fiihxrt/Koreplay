package com.github.tvbox.osc.mobile.gdvpn

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * GD VPN 订阅解析（本体层，插件只做 UI）：Clash YAML / 通用订阅
 * （base64 链接列表）/ sing-box JSON 三种格式统一转 sing-box outbound。
 * 解析逻辑与离线原型一致并经官方 sing-box check 校验（见交付报告）。
 */
object GdVpnParser {

    /** 返回 outbound JSONObject 列表（tag=节点名，含 server/server_port/type）。 */
    fun parse(content: String): List<JSONObject> {
        val text = content.trim()
        if (text.isEmpty()) return emptyList()
        // sing-box JSON
        if (text.startsWith("{")) {
            runCatching {
                val root = JSONObject(text)
                val outs = root.optJSONArray("outbounds") ?: return@runCatching null
                val skip = setOf("direct", "block", "dns", "selector", "urltest")
                val list = mutableListOf<JSONObject>()
                for (i in 0 until outs.length()) {
                    val o = outs.optJSONObject(i) ?: continue
                    if (o.optString("type") in skip) continue
                    if (o.optString("server").isBlank()) continue
                    list.add(JSONObject(o.toString()))
                }
                if (list.isNotEmpty()) return dedupe(list)
            }
        }
        // Clash YAML
        if (text.contains("proxies:")) {
            val list = parseClash(text).mapNotNull { clashToOutbound(it) }
            if (list.isNotEmpty()) return dedupe(list)
        }
        // 通用订阅
        return dedupe(parseGeneric(text))
    }

    private fun dedupe(list: List<JSONObject>): List<JSONObject> {
        val seen = mutableMapOf<String, Int>()
        for (o in list) {
            var tag = o.optString("tag").ifBlank { o.optString("type") }
            val count = (seen[tag] ?: 0) + 1
            seen[tag] = count
            if (count > 1) tag = "$tag $count"
            o.put("tag", tag)
        }
        return list
    }

    // ---------- Clash YAML 子集 ----------
    private fun scalar(v: String): Any {
        val s = v.trim()
        if (s.length >= 2 && s.first() == s.last() && (s.first() == '"' || s.first() == '\'')) {
            return s.substring(1, s.length - 1)
        }
        if (s == "true" || s == "True") return true
        if (s == "false" || s == "False") return false
        return s.toIntOrNull() ?: s
    }

    private fun parseFlow(s0: String): MutableMap<String, Any> {
        val s = s0.trim().removePrefix("{").removeSuffix("}")
        val out = mutableMapOf<String, Any>()
        val parts = mutableListOf<String>()
        var depth = 0
        val cur = StringBuilder()
        for (ch in s) {
            if (ch == '{') depth++
            if (ch == '}') depth--
            if (ch == ',' && depth == 0) {
                parts.add(cur.toString()); cur.clear()
            } else cur.append(ch)
        }
        if (cur.isNotEmpty()) parts.add(cur.toString())
        for (p in parts) {
            val idx = p.indexOf(':')
            if (idx <= 0) continue
            val k = p.substring(0, idx).trim()
            val v = p.substring(idx + 1).trim()
            out[k] = if (v.startsWith("{")) parseFlow(v) else scalar(v)
        }
        return out
    }

    /**
     * Clash YAML proxies 子集：缩进栈解析嵌套 map（ws-opts.headers.Host
     * 三层嵌套必须保住——旧版只认一层，Host 头被吞，CF ws 节点
     * path 对但 Host 缺失，代理流量全死，真机实锤）。
     */
    private fun parseClash(text: String): List<MutableMap<String, Any>> {
        val nodes = mutableListOf<MutableMap<String, Any>>()
        var inProxies = false
        var cur: MutableMap<String, Any>? = null
        // (缩进, map) 栈：当前行挂到缩进比它小的最近一层
        val stack = mutableListOf<Pair<Int, MutableMap<String, Any>>>()
        fun flush() {
            cur?.let { nodes.add(it) }
            cur = null
            stack.clear()
        }
        for (raw in text.lines()) {
            if (raw.isBlank() || raw.trimStart().startsWith("#")) continue
            var indent = raw.length - raw.trimStart().length
            var line = raw.trim()
            if (indent == 0) {
                flush()
                inProxies = line.startsWith("proxies:")
                continue
            }
            if (!inProxies) continue
            if (line.startsWith("- ")) {
                flush()
                cur = mutableMapOf()
                stack.add(indent to cur!!)
                line = line.substring(2).trim()
                indent += 2
                if (line.startsWith("{")) {
                    cur = parseFlow(line); flush(); continue
                }
                if (line.isEmpty()) continue
            }
            if (cur == null) continue
            val m = Regex("^([\\w-]+):\\s*(.*)$").find(line) ?: continue
            val k = m.groupValues[1]
            val v = m.groupValues[2].trim()
            while (stack.isNotEmpty() && stack.last().first >= indent) {
                stack.removeAt(stack.lastIndex)
            }
            val parent = stack.lastOrNull()?.second ?: cur!!
            if (v.isEmpty()) {
                val child = mutableMapOf<String, Any>()
                parent[k] = child
                stack.add(indent to child)
            } else {
                parent[k] = if (v.startsWith("{")) parseFlow(v) else scalar(v)
            }
        }
        flush()
        return nodes
    }

    @Suppress("UNCHECKED_CAST")
    private fun clashToOutbound(p: Map<String, Any>): JSONObject? {
        val type = (p["type"]?.toString() ?: "").lowercase()
        val name = p["name"]?.toString() ?: "node"
        val server = p["server"]?.toString() ?: return null
        val port = (p["port"] as? Int) ?: p["port"]?.toString()?.toIntOrNull() ?: return null
        val o = JSONObject()
            .put("tag", name).put("server", server).put("server_port", port)
        fun tls(sni: String): JSONObject = JSONObject()
            .put("enabled", true).put("server_name", sni)
            .put("insecure", p["skip-cert-verify"] == true)
        when (type) {
            "ss", "shadowsocks" -> o.put("type", "shadowsocks")
                .put("method", p["cipher"]?.toString() ?: "")
                .put("password", p["password"]?.toString() ?: "")
            "trojan" -> {
                o.put("type", "trojan").put("password", p["password"]?.toString() ?: "")
                    .put("tls", tls(p["sni"]?.toString() ?: server))
                addTransport(o, p)
            }
            "vless" -> {
                o.put("type", "vless").put("uuid", p["uuid"]?.toString() ?: "")
                p["flow"]?.toString()?.takeIf { it.isNotBlank() }?.let { o.put("flow", it) }
                val reality = p["reality-opts"] as? Map<String, Any>
                if (p["tls"] == true || reality != null) {
                    val t = tls(p["servername"]?.toString() ?: p["sni"]?.toString() ?: "")
                    p["client-fingerprint"]?.toString()?.takeIf { it.isNotBlank() }?.let {
                        t.put("utls", JSONObject().put("enabled", true).put("fingerprint", it))
                    }
                    if (reality != null) {
                        t.put("reality", JSONObject().put("enabled", true)
                            .put("public_key", reality["public-key"]?.toString() ?: "")
                            .put("short_id", reality["short-id"]?.toString() ?: ""))
                    }
                    o.put("tls", t)
                }
                addTransport(o, p)
            }
            "vmess" -> {
                o.put("type", "vmess").put("uuid", p["uuid"]?.toString() ?: "")
                    .put("security", p["cipher"]?.toString() ?: "auto")
                    .put("alter_id", (p["alterId"] as? Int) ?: 0)
                if (p["tls"] == true) {
                    o.put("tls", tls(p["servername"]?.toString() ?: p["sni"]?.toString() ?: ""))
                }
                addTransport(o, p)
            }
            "hysteria2", "hy2" -> o.put("type", "hysteria2")
                .put("password", p["password"]?.toString() ?: "")
                .put("tls", tls(p["sni"]?.toString() ?: server))
            "tuic" -> o.put("type", "tuic")
                .put("uuid", p["uuid"]?.toString() ?: "")
                .put("password", p["password"]?.toString() ?: "")
                .put("congestion_control", p["congestion-controller"]?.toString() ?: "bbr")
                .put("tls", tls(p["sni"]?.toString() ?: server))
            "socks5", "socks" -> {
                o.put("type", "socks").put("version", "5")
                p["username"]?.toString()?.let {
                    o.put("username", it).put("password", p["password"]?.toString() ?: "")
                }
            }
            "http", "https" -> {
                o.put("type", "http")
                p["username"]?.toString()?.let {
                    o.put("username", it).put("password", p["password"]?.toString() ?: "")
                }
                if (type == "https" || p["tls"] == true) {
                    o.put("tls", tls(p["sni"]?.toString() ?: server))
                }
            }
            else -> return null
        }
        return o
    }

    @Suppress("UNCHECKED_CAST")
    private fun addTransport(o: JSONObject, p: Map<String, Any>) {
        when ((p["network"]?.toString() ?: "tcp").lowercase()) {
            "ws" -> {
                val ws = p["ws-opts"] as? Map<String, Any> ?: emptyMap()
                val tr = JSONObject().put("type", "ws")
                    .put("path", ws["path"]?.toString() ?: "/")
                val headers = ws["headers"] as? Map<String, Any>
                val h = JSONObject()
                headers?.forEach { (k, v) -> h.put(k, v.toString()) }
                // CF ws 节点靠 Host 头路由，订阅没写 headers 时用
                // servername/sni 兜底，缺了代理流量全死（真机实锤）
                if (!h.has("Host") && !h.has("host")) {
                    val host = p["servername"]?.toString()
                        ?: p["sni"]?.toString() ?: ws["Host"]?.toString()
                    if (!host.isNullOrBlank()) h.put("Host", host)
                }
                if (h.length() > 0) tr.put("headers", h)
                o.put("transport", tr)
            }
            "grpc" -> {
                val g = p["grpc-opts"] as? Map<String, Any> ?: emptyMap()
                o.put("transport", JSONObject().put("type", "grpc")
                    .put("service_name", g["grpc-service-name"]?.toString() ?: ""))
            }
            "h2", "http" -> {
                val h = p["h2-opts"] as? Map<String, Any> ?: emptyMap()
                o.put("transport", JSONObject().put("type", "http")
                    .put("path", h["path"]?.toString() ?: "/"))
            }
        }
    }

    // ---------- 通用订阅 ----------
    private fun b64decode(s: String): String? = runCatching {
        val padded = s.trim().replace('-', '+').replace('_', '/')
            .let { it + "=".repeat((4 - it.length % 4) % 4) }
        String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
    }.getOrNull()

    private fun parseGeneric(text: String): List<JSONObject> {
        var t = text.trim()
        b64decode(t)?.takeIf { it.contains("://") }?.let { t = it }
        return t.lines().mapNotNull { line ->
            val l = line.trim()
            if (!l.contains("://")) null else runCatching { parseLink(l) }.getOrNull()
        }
    }

    private fun parseLink(link: String): JSONObject? {
        val scheme = link.substringBefore("://").lowercase()
        val rest = link.substringAfter("://")
        val name = if (rest.contains("#")) {
            URLDecoder.decode(rest.substringAfter("#"), "UTF-8")
        } else scheme
        val main = rest.substringBefore("#")
        when (scheme) {
            "ss" -> {
                val method: String
                val password: String
                val hostPort: String
                if (main.contains("@")) {
                    val ui = b64decode(main.substringBeforeLast("@"))
                        ?: URLDecoder.decode(main.substringBeforeLast("@"), "UTF-8")
                    method = ui.substringBefore(":")
                    password = ui.substringAfter(":", "")
                    hostPort = main.substringAfterLast("@").substringBefore("?")
                } else {
                    val dec = b64decode(main) ?: return null
                    val ui = dec.substringBeforeLast("@")
                    method = ui.substringBefore(":")
                    password = ui.substringAfter(":", "")
                    hostPort = dec.substringAfterLast("@")
                }
                return JSONObject().put("type", "shadowsocks").put("tag", name)
                    .put("server", hostPort.substringBeforeLast(":"))
                    .put("server_port", hostPort.substringAfterLast(":").toInt())
                    .put("method", method).put("password", password)
            }
            "vmess" -> {
                val j = JSONObject(b64decode(main) ?: return null)
                val o = JSONObject().put("type", "vmess")
                    .put("tag", j.optString("ps", name))
                    .put("server", j.optString("add"))
                    .put("server_port", j.optString("port").toIntOrNull() ?: j.optInt("port"))
                    .put("uuid", j.optString("id"))
                    .put("security", j.optString("scy", "auto"))
                    .put("alter_id", j.optString("aid").toIntOrNull() ?: j.optInt("aid"))
                if (j.optString("tls") == "tls") {
                    o.put("tls", JSONObject().put("enabled", true)
                        .put("server_name", j.optString("sni").ifBlank { j.optString("host") }))
                }
                when (j.optString("net")) {
                    "ws" -> o.put("transport", JSONObject().put("type", "ws")
                        .put("path", j.optString("path", "/"))
                        .apply {
                            if (j.optString("host").isNotBlank()) {
                                put("headers", JSONObject().put("Host", j.optString("host")))
                            }
                        })
                    "grpc" -> o.put("transport", JSONObject().put("type", "grpc")
                        .put("service_name", j.optString("path")))
                }
                return o
            }
        }
        val uri = android.net.Uri.parse(link)
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        fun q(k: String): String = uri.getQueryParameter(k) ?: ""
        val user = uri.userInfo?.substringBefore(":")?.let { URLDecoder.decode(it, "UTF-8") } ?: ""
        val pass = uri.userInfo?.substringAfter(":", "")?.let { URLDecoder.decode(it, "UTF-8") } ?: ""
        return when (scheme) {
            "trojan" -> JSONObject().put("type", "trojan").put("tag", name)
                .put("server", host).put("server_port", port).put("password", user)
                .put("tls", JSONObject().put("enabled", true)
                    .put("server_name", q("sni").ifBlank { host })
                    .put("insecure", q("allowInsecure") == "1"))
                .apply { addLinkTransport(this, q("type"), q("path"), q("serviceName"), q("host")) }
            "vless" -> JSONObject().put("type", "vless").put("tag", name)
                .put("server", host).put("server_port", port).put("uuid", user)
                .apply {
                    if (q("flow").isNotBlank()) put("flow", q("flow"))
                    if (q("security") == "tls" || q("security") == "reality") {
                        val tls = JSONObject().put("enabled", true)
                            .put("server_name", q("sni"))
                            .put("insecure", q("allowInsecure") == "1")
                        if (q("fp").isNotBlank()) {
                            tls.put("utls", JSONObject().put("enabled", true)
                                .put("fingerprint", q("fp")))
                        }
                        if (q("security") == "reality") {
                            tls.put("reality", JSONObject().put("enabled", true)
                                .put("public_key", q("pbk")).put("short_id", q("sid")))
                        }
                        put("tls", tls)
                    }
                    addLinkTransport(this, q("type"), q("path"), q("serviceName"), q("host"))
                }
            "hysteria2", "hy2" -> JSONObject().put("type", "hysteria2").put("tag", name)
                .put("server", host).put("server_port", port).put("password", user)
                .put("tls", JSONObject().put("enabled", true)
                    .put("server_name", q("sni").ifBlank { host })
                    .put("insecure", q("insecure") == "1"))
            "tuic" -> JSONObject().put("type", "tuic").put("tag", name)
                .put("server", host).put("server_port", port)
                .put("uuid", user).put("password", pass)
                .put("congestion_control", q("congestion_control").ifBlank { "bbr" })
                .put("tls", JSONObject().put("enabled", true)
                    .put("server_name", q("sni").ifBlank { host })
                    .put("insecure", q("allow_insecure") == "1"))
            else -> null
        }
    }

    private fun addLinkTransport(o: JSONObject, type: String, path: String, service: String, host: String) {
        when (type) {
            "ws" -> o.put("transport", JSONObject().put("type", "ws")
                .put("path", path.ifBlank { "/" })
                .apply { if (host.isNotBlank()) put("headers", JSONObject().put("Host", host)) })
            "grpc" -> o.put("transport", JSONObject().put("type", "grpc")
                .put("service_name", service))
        }
    }

    /** 订阅响应头流量信息（subscription-userinfo），没有返回 null。 */
    fun trafficFromHeader(header: String?): JSONObject? {
        if (header.isNullOrBlank()) return null
        val map = header.split(";").mapNotNull {
            val kv = it.trim().split("=", limit = 2)
            if (kv.size == 2) kv[0].trim() to (kv[1].trim().toLongOrNull() ?: 0L) else null
        }.toMap()
        val total = map["total"] ?: 0L
        if (total <= 0) return null
        return JSONObject()
            .put("used", (map["upload"] ?: 0L) + (map["download"] ?: 0L))
            .put("total", total)
            .put("expire", map["expire"] ?: 0L)
    }

    fun nodesToJson(nodes: List<JSONObject>): JSONArray =
        JSONArray().apply { nodes.forEach { put(it) } }
}
