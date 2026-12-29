package com.github.tvbox.osc.mobile.gdvpn

import org.json.JSONArray
import org.json.JSONObject

/**
 * GD VPN sing-box 配置生成（本体层）：照猫包 v314 SingBox 段
 * buildTemplateConfig/ensureProxyRoute 移植，JSONObject 生成一次
 * 序列化。三模式全走 mixed 入站（流量入口壳内 mixed，不做 TUN）：
 * 内部=壳内流量进 mixed、route 国内/网盘直连；规则=同入口 route
 * 国内直连国外走节点；全局=route 全走节点（私网/网盘仍直连）。
 * 国内网盘直链域名永远直连不进代理；猫源站源默认直连需单独开关
 * （壳子代理规则层，见 GdVpnApi）。
 */
object GdVpnConfig {
    const val MODE_INTERNAL = "internal"
    const val MODE_RULE = "rule"
    const val MODE_GLOBAL = "global"
    const val MIXED_PORT = 2080
    const val CLASH_PORT = 9090

    /** 国内网盘直链域名后缀：规则/内部模式强制直连。PikPak 是国外盘不在名单，走节点（猫包 v331 spider 经 mixed 2080 出网）。 */
    val PAN_DIRECT = listOf(
        "baidu.com", "bdstatic.com", "quark.cn", "uc.cn", "guangyapan.com",
        "aliyundrive.com", "alipan.com", "115.com", "123pan.com", "xunlei.com",
        "thundercdn.com", "cloud.189.cn", "189.cn", "caiyun.139.com", "139.com",
        "weiyun.com", "lanzou.com",
    )

    /**
     * 本地规则集（真机实锤 remote 经节点下 raw.githubusercontent
     * 403、从未缓存、每次首起降级）：.srs 由 GdVpnCore 经
     * gh-proxy.org 下载缓存到 files/gdvpn/rules/，配置只引用本地
     * 文件，内核启动不再联网下规则集。缓存缺失时不带 rule_set
     * 直接起（网盘/私网直连仍在），不走首起失败降级重试。
     */
    private fun ruleSets(ruleSetDir: String): JSONArray = JSONArray()
        .put(JSONObject().put("type", "local").put("tag", "geoip-cn")
            .put("format", "binary").put("path", "$ruleSetDir/geoip-cn.srs"))
        .put(JSONObject().put("type", "local").put("tag", "geosite-cn")
            .put("format", "binary").put("path", "$ruleSetDir/geosite-cn.srs"))

    fun build(
        nodes: JSONArray,
        selectedTag: String,
        mode: String,
        autoFastest: Boolean,
        ruleSetDir: String? = null,
    ): String {
        val tags = mutableListOf<String>()
        val outbounds = JSONArray()
        for (i in 0 until nodes.length()) {
            val node = JSONObject(nodes.getJSONObject(i).toString())
            // 存量订阅节点 ws Host 头曾被解析吞掉：配置生成时用
            // tls.server_name 补回，不用用户重新更新订阅才生效
            val transport = node.optJSONObject("transport")
            if (transport?.optString("type") == "ws") {
                val headers = transport.optJSONObject("headers") ?: JSONObject()
                if (!headers.has("Host") && !headers.has("host")) {
                    val sni = node.optJSONObject("tls")?.optString("server_name")
                    if (!sni.isNullOrBlank()) {
                        headers.put("Host", sni)
                        transport.put("headers", headers)
                    }
                }
            }
            tags.add(node.optString("tag"))
            outbounds.put(node)
        }
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        outbounds.put(JSONObject().put("type", "block").put("tag", "block"))
        val final: String
        if (autoFastest) {
            outbounds.put(JSONObject().put("type", "urltest").put("tag", "auto")
                .put("outbounds", JSONArray(tags))
                .put("url", "https://www.gstatic.com/generate_204")
                .put("interval", "3m").put("tolerance", 50))
            final = "auto"
        } else {
            outbounds.put(JSONObject().put("type", "selector").put("tag", "proxy")
                .put("outbounds", JSONArray(tags))
                .put("default", selectedTag.ifBlank { tags.firstOrNull() ?: "direct" }))
            final = "proxy"
        }

        val dnsRules = JSONArray()
        if (mode != MODE_GLOBAL && ruleSetDir != null) {
            dnsRules.put(JSONObject().put("rule_set", "geosite-cn").put("server", "local"))
        }
        val dns = JSONObject()
            .put("servers", JSONArray()
                // 照猫包模板：https 远程 DNS 经节点、local 本地解析，
                // local 不带 detour（detour 到空 direct 出站内核报错）。
                .put(JSONObject().put("type", "https").put("tag", "remote")
                    .put("server", "8.8.8.8").put("detour", final))
                .put(JSONObject().put("type", "local").put("tag", "local")))
            .put("rules", dnsRules)
            .put("final", "remote")
            .put("strategy", "prefer_ipv4")

        val rules = JSONArray()
            .put(JSONObject().put("action", "sniff"))
            .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        val route = JSONObject()
            .put("rules", rules)
            .put("final", final)
            .put("auto_detect_interface", false)
            .put("default_domain_resolver", "local")

        // 三模式同一 mixed 入站（照猫包 patchSingboxConfig 只留一个
        // mixed、删 tun）；差异只在 route 规则。
        val inbounds = JSONArray()
            .put(JSONObject().put("type", "mixed").put("tag", "mixed-in")
                .put("listen", "127.0.0.1").put("listen_port", MIXED_PORT))
        when (mode) {
            MODE_GLOBAL -> {
                rules.put(JSONObject().put("domain_suffix", JSONArray(PAN_DIRECT))
                    .put("outbound", "direct"))
                rules.put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
            }
            else -> {
                rules.put(JSONObject().put("domain_suffix", JSONArray(PAN_DIRECT))
                    .put("outbound", "direct"))
                rules.put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
                if (ruleSetDir != null) {
                    rules.put(JSONObject()
                        .put("rule_set", JSONArray(listOf("geoip-cn", "geosite-cn")))
                        .put("outbound", "direct"))
                    route.put("rule_set", ruleSets(ruleSetDir))
                }
            }
        }

        val cfg = JSONObject()
            .put("log", JSONObject().put("level", "info").put("timestamp", true))
            .put("dns", dns)
            .put("inbounds", inbounds)
            .put("outbounds", outbounds)
            .put("route", route)
            .put("experimental", JSONObject()
                .put("cache_file", JSONObject().put("enabled", true).put("path", "cache.db"))
                .put("clash_api", JSONObject()
                    .put("external_controller", "127.0.0.1:$CLASH_PORT")
                    .put("secret", "").put("default_mode", "Rule")))
        return ensureProxyRoute(cfg).toString()
    }

    /**
     * 照猫包 ensureProxyRoute：selector 的 direct 挪最后、default
     * 缺失/DIRECT/不在成员里时优先 urltest 否则第一个真实成员；
     * route.final 为空/direct 时补首选 selector；remote rule_set
     * 的 download_detour 与 dns detour 指向 direct 时改首选。
     */
    private fun ensureProxyRoute(cfg: JSONObject): JSONObject {
        val outs = cfg.optJSONArray("outbounds") ?: JSONArray()
        val byTag = mutableMapOf<String, JSONObject>()
        for (i in 0 until outs.length()) {
            val o = outs.optJSONObject(i) ?: continue
            if (o.optString("tag").isNotEmpty()) byTag[o.optString("tag")] = o
        }
        fun isDirectTag(tag: String?): Boolean {
            if (tag.isNullOrEmpty()) return true
            if (tag in listOf("direct", "DIRECT", "block", "dns-out")) return true
            return byTag[tag]?.optString("type") in listOf("direct", "block", "dns")
        }
        val real = mutableListOf<JSONObject>()
        val urltests = mutableListOf<JSONObject>()
        val selectors = mutableListOf<JSONObject>()
        for (i in 0 until outs.length()) {
            val o = outs.optJSONObject(i) ?: continue
            if (o.optString("tag").isEmpty()) continue
            when (o.optString("type")) {
                "urltest" -> urltests.add(o)
                "selector" -> selectors.add(o)
                "direct", "block", "dns" -> Unit
                else -> real.add(o)
            }
        }
        fun memberOk(tag: String): Boolean = byTag.containsKey(tag) && !isDirectTag(tag)
        for (sel in selectors) {
            var members = mutableListOf<String>()
            val arr = sel.optJSONArray("outbounds")
            if (arr != null) for (i in 0 until arr.length()) {
                val tag = arr.optString(i)
                if (byTag.containsKey(tag)) members.add(tag)
            }
            if (members.none { memberOk(it) }) {
                members = (urltests.map { it.optString("tag") } +
                    real.map { it.optString("tag") } + members).toMutableList()
            }
            val ordered = members.filter { !isDirectTag(it) } +
                members.filter { isDirectTag(it) }
            sel.put("outbounds", JSONArray(ordered))
            val default = sel.optString("default")
            if (default.isEmpty() || isDirectTag(default) || default !in ordered) {
                val pick = ordered.firstOrNull { byTag[it]?.optString("type") == "urltest" }
                    ?: ordered.firstOrNull { memberOk(it) } ?: default
                if (pick.isNotEmpty()) sel.put("default", pick)
            }
        }
        val prefSel = selectors.firstOrNull {
            Regex("节点选择|PROXY|代理|GLOBAL", RegexOption.IGNORE_CASE)
                .containsMatchIn(it.optString("tag")) &&
                (it.optJSONArray("outbounds")?.let { a ->
                    (0 until a.length()).any { i -> memberOk(a.optString(i)) }
                } ?: false)
        } ?: selectors.firstOrNull { sel ->
            sel.optJSONArray("outbounds")?.let { a ->
                (0 until a.length()).any { i -> memberOk(a.optString(i)) }
            } ?: false
        }
        val preferred = prefSel?.optString("tag")
            ?: urltests.firstOrNull()?.optString("tag")
            ?: real.firstOrNull()?.optString("tag") ?: ""
        val route = cfg.optJSONObject("route") ?: JSONObject().also { cfg.put("route", it) }
        if (preferred.isNotEmpty() && isDirectTag(route.optString("final"))) {
            route.put("final", preferred)
        }
        if (preferred.isNotEmpty()) {
            route.optJSONArray("rule_set")?.let { sets ->
                for (i in 0 until sets.length()) {
                    val rs = sets.optJSONObject(i) ?: continue
                    if (rs.optString("type") == "remote" &&
                        isDirectTag(rs.optString("download_detour"))
                    ) rs.put("download_detour", preferred)
                }
            }
            cfg.optJSONObject("dns")?.optJSONArray("servers")?.let { servers ->
                for (i in 0 until servers.length()) {
                    val sv = servers.optJSONObject(i) ?: continue
                    if (sv.has("detour") && isDirectTag(sv.optString("detour"))) {
                        sv.put("detour", preferred)
                    }
                }
            }
        }
        return cfg
    }
}
