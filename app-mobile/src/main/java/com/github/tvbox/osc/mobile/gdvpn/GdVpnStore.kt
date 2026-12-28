package com.github.tvbox.osc.mobile.gdvpn

import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject

/**
 * GD VPN 持久化（Hawk，退出重进/插件更新不丢，照 GD刷刷规矩不用
 * localStorage）。订阅、节点选择、模式、设置、排除名单全在这里。
 */
object GdVpnStore {
    private const val KEY_SUBS = "gdvpn_subs"
    private const val KEY_SETTINGS = "gdvpn_settings"
    private const val KEY_LOGS = "gdvpn_logs"

    // subs: [{id,name,url,nodes:[outbound...],updatedAt,traffic:{used,total,expire}|null}]
    fun subs(): JSONArray = runCatching { JSONArray(Hawk.get(KEY_SUBS, "[]")) }
        .getOrDefault(JSONArray())

    fun saveSubs(subs: JSONArray) = Hawk.put(KEY_SUBS, subs.toString())

    fun settings(): JSONObject = runCatching { JSONObject(Hawk.get(KEY_SETTINGS, "{}")) }
        .getOrDefault(JSONObject())

    fun saveSettings(settings: JSONObject) = Hawk.put(KEY_SETTINGS, settings.toString())

    fun settingBool(key: String, default: Boolean): Boolean =
        settings().optBoolean(key, default)

    fun putSetting(key: String, value: Any) {
        saveSettings(settings().put(key, value))
    }

    fun logs(): MutableList<String> = runCatching {
        val arr = JSONArray(Hawk.get(KEY_LOGS, "[]"))
        MutableList(arr.length()) { arr.optString(it) }
    }.getOrDefault(mutableListOf())

    fun saveLogs(logs: List<String>) =
        Hawk.put(KEY_LOGS, JSONArray(logs.takeLast(300)).toString())

    fun currentSub(): JSONObject? {
        val subs = subs()
        val currentId = settings().optString("currentSubId")
        for (i in 0 until subs.length()) {
            val sub = subs.optJSONObject(i) ?: continue
            if (sub.optString("id") == currentId) return sub
        }
        return subs.optJSONObject(0)
    }
}
