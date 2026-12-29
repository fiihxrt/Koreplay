package com.github.tvbox.osc.mobile.gdvpn

import org.json.JSONArray
import org.json.JSONObject

/**
 * GD VPN sing-box 配置生成（本体层）。
 * 分流规矩（Kimura 定）：默认规则模式国内直连国外走节点，国内网盘
 * 直链域名永远直连不进代理；内部模式只代理壳子流量（mixed 入站 +
 * 壳子 OkHttp/WebView 代理指向它），猫源站源默认直连需单独开关；
 * 全局手动切才全走（私网仍直连）。
 */
object GdVpnConfig {
    const val MODE_INTERNAL = "internal"
    const val MODE_RULE = "rule"
    const val MODE_GLOBAL = "global"
    const val MIXED_PORT = 2080
    const val CLASH_PORT = 9090

    /** 国内网盘直链域名后缀：规则/内部模式强制直连。 */
    val PAN_DIRECT = listOf(
        "baidu.com", "bdstatic.com", "quark.cn", "uc.cn", "guangyapan.com",
        "aliyundrive.com", "alipan.com", "115.com", "123pan.com", "xunlei.com",
        "thundercdn.com", "cloud.189.cn", "189.cn", "caiyun.139.com", "139.com",
        "weiyun.com", "lanzou.com", "mypikpak.com", "pikpak.com",
    )

    private fun ruleSets(final: String): JSONArray = JSONArray()
        .put(JSONObject().put("type", "remote").put("tag", "geoip-cn")
            .put("format", "binary")
            .put("url", "https://raw.githubusercontent.com/SagerNet/sing-geoip/rule-set/geoip-cn.srs")
            .put("download_detour", final).put("update_interval", "1d"))
        .put(JSONObject().put("type", "remote").put("tag", "geosite-cn")
            .put("format", "binary")
            .put("url", "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-cn.srs")
            .put("download_detour", final).put("update_interval", "1d"))

    fun build(
        nodes: JSONArray,
        selectedTag: String,
        mode: String,
        excludePackages: List<String>,
        autoFastest: Boolean,
    ): String {
        val tags = mutableListOf<String>()
        val outbounds = JSONArray()
        for (i in 0 until nodes.length()) {
            val node = JSONObject(nodes.getJSONObject(i).toString())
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
        if (mode != MODE_GLOBAL) {
            dnsRules.put(JSONObject().put("rule_set", "geosite-cn").put("server", "local"))
        }
        val dns = JSONObject()
            .put("servers", JSONArray()
                .put(JSONObject().put("type", "https").put("tag", "remote")
                    .put("server", "dns.google").put("detour", final))
                // local 不带 detour：detour 到空 direct 出站 sing-box
                // 1.14 启动直接报错 "detour to an empty direct outbound
                // makes no sense"（本地 sing-box run 实测 FATAL），
                // 默认直连就是 direct 语义。
                .put(JSONObject().put("type", "udp").put("tag", "local")
                    .put("server", "223.5.5.5")))
            .put("rules", dnsRules)
            .put("final", "remote")
            .put("strategy", "prefer_ipv4")

        val rules = JSONArray()
            .put(JSONObject().put("action", "sniff"))
            .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        val route = JSONObject()
            .put("rules", rules)
            .put("final", final)
            .put("auto_detect_interface", true)
            .put("default_domain_resolver", "local")

        val inbounds = JSONArray()
        when (mode) {
            MODE_INTERNAL -> {
                inbounds.put(JSONObject().put("type", "mixed").put("tag", "mixed-in")
                    .put("listen", "127.0.0.1").put("listen_port", MIXED_PORT))
                rules.put(JSONObject().put("domain_suffix", JSONArray(PAN_DIRECT))
                    .put("outbound", "direct"))
                rules.put(JSONObject()
                    .put("rule_set", JSONArray(listOf("geoip-cn", "geosite-cn")))
                    .put("outbound", "direct"))
                route.put("rule_set", ruleSets(final))
            }
            MODE_GLOBAL -> {
                inbounds.put(tunInbound(excludePackages))
                rules.put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
            }
            else -> {
                inbounds.put(tunInbound(excludePackages))
                rules.put(JSONObject().put("domain_suffix", JSONArray(PAN_DIRECT))
                    .put("outbound", "direct"))
                rules.put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
                rules.put(JSONObject()
                    .put("rule_set", JSONArray(listOf("geoip-cn", "geosite-cn")))
                    .put("outbound", "direct"))
                route.put("rule_set", ruleSets(final))
            }
        }

        return JSONObject()
            .put("log", JSONObject().put("level", "info").put("timestamp", true))
            .put("dns", dns)
            .put("inbounds", inbounds)
            .put("outbounds", outbounds)
            .put("route", route)
            .put("experimental", JSONObject()
                .put("cache_file", JSONObject().put("enabled", true).put("path", "cache.db"))
                .put("clash_api", JSONObject()
                    .put("external_controller", "127.0.0.1:$CLASH_PORT")))
            .toString()
    }

    private fun tunInbound(excludePackages: List<String>): JSONObject =
        JSONObject().put("type", "tun").put("tag", "tun-in")
            .put("address", JSONArray(listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126")))
            .put("mtu", 9000)
            .put("auto_route", true)
            .put("strict_route", true)
            .put("stack", "mixed")
            .put("exclude_package", JSONArray(excludePackages))
}
