package com.github.tvbox.osc.mobile.vpm

import android.app.Activity
import android.content.Context
import android.net.VpnService
import android.util.Log
import com.fongmi.vodplus.module.ProxyHost
import com.github.tvbox.osc.bean.ProxyRule
import com.github.tvbox.osc.util.OkGoHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.concurrent.ConcurrentHashMap

/**
 * ProxyHost 宿主侧：模块内核确认可用后 connected(port, vpn)，
 * 宿主 OkHttp 请求经 127.0.0.1:port 转发（排除名单域名直连）。
 * 猫源 Node 流量不在 OkHttp 内，靠模块 VPN 隧道按应用范围捕获。
 */
object VpmProxy {
    private const val TAG = "VpmProxy"
    private val gson = Gson()
    @Volatile private var connectedModuleId: String? = null
    @Volatile private var connectedPort: Int = 0
    private var activeRule: ProxyRule? = null

    fun hostFor(module: VpmRuntime.VpmModule): ProxyHost = object : ProxyHost {
        private fun prefs() = moduleContext(module)
            .getSharedPreferences(ProxyHost.PREFERENCES, Context.MODE_PRIVATE)

        @Deprecated("旧版扩展兼容")
        override fun port(): Int = prefs().getInt(ProxyHost.PORT, ProxyHost.DEFAULT_PORT)

        @Deprecated("旧版扩展兼容")
        override fun enabled(): Boolean = connectedModuleId == module.manifest.id

        override fun scopes(): Map<String, String> {
            val json = prefs().getString("scopes", "{}") ?: "{}"
            val type = object : TypeToken<Map<String, String>>() {}.type
            return runCatching { gson.fromJson<Map<String, String>>(json, type) }
                .getOrNull() ?: emptyMap()
        }

        override fun excluded(): Set<String> =
            prefs().getStringSet("excluded", emptySet())?.toSet() ?: emptySet()

        override fun exclude(keys: Set<String>?) {
            prefs().edit().putStringSet("excluded", keys ?: emptySet()).apply()
            if (connectedModuleId == module.manifest.id) applyRule(module, connectedPort)
        }

        override fun resumeInternal(enabled: Boolean) {
            prefs().edit().putBoolean("resume_internal", enabled).apply()
        }

        override fun connected(port: Int, vpn: Boolean) {
            connectedModuleId = module.manifest.id
            connectedPort = port
            prefs().edit().putInt(ProxyHost.PORT, port).apply()
            applyRule(module, port)
            Log.i(TAG, "proxy connected ${module.manifest.id} port=$port vpn=$vpn")
        }

        override fun disconnected() = disconnect(module.manifest.id)
    }

    private fun moduleContext(module: VpmRuntime.VpmModule): Context =
        VpmRuntime.environment(module).context()

    @Synchronized
    private fun applyRule(module: VpmRuntime.VpmModule, port: Int) {
        removeRule()
        val excluded = hostFor(module).excluded()
            .map { it.lowercase().removePrefix("*.") }
            .filter { it.isNotBlank() }
        // 全部域名走代理，排除后缀直连：用负向先行正则匹配 host
        // localhost/私网必须绕过代理（猫源 Node 本地服务不进代理）
        val localBypass = "localhost|127\\.\\d+\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+" +
            "|192\\.168\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+" +
            "|169\\.254\\.\\d+\\.\\d+|::1"
        val hostRule = if (excluded.isEmpty()) {
            "^(?!($localBypass)$).*"
        } else {
            val alternation = excluded.joinToString("|") { Regex.escape(it) }
            "^(?!($localBypass)$)(?!.*\\.($alternation)$|($alternation)$).*"
        }
        val rule = gson.fromJson(
            gson.toJson(
                mapOf(
                    "name" to "vpm-${module.manifest.id}",
                    "hosts" to listOf(hostRule),
                    "urls" to listOf("http://127.0.0.1:$port"),
                ),
            ),
            ProxyRule::class.java,
        )
        activeRule = rule
        OkGoHelper.proxySelector().addAll(listOf(rule))
    }

    @Synchronized
    private fun removeRule() {
        activeRule?.let { OkGoHelper.proxySelector().getProxy().remove(it) }
        activeRule = null
    }

    @Synchronized
    fun disconnect(moduleId: String) {
        if (connectedModuleId != moduleId) return
        connectedModuleId = null
        connectedPort = 0
        removeRule()
        Log.i(TAG, "proxy disconnected $moduleId")
    }
}

/**
 * 系统 VPN 授权：只在用户点击连接时申请。Activity 结果经
 * MainActivity.onActivityResult 转发到这里。
 */
object VpmVpnAuth {
    const val REQUEST_CODE = 0x7670
    private val pending = ConcurrentHashMap<Int, (Boolean) -> Unit>()

    fun request(activity: Activity, callback: (Boolean) -> Unit) {
        val intent = VpnService.prepare(activity)
        if (intent == null) {
            callback(true)
            return
        }
        pending[REQUEST_CODE] = callback
        activity.startActivityForResult(intent, REQUEST_CODE)
    }

    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean {
        val callback = pending.remove(requestCode) ?: return false
        callback(resultCode == Activity.RESULT_OK)
        return true
    }
}
