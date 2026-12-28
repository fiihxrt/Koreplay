package com.github.tvbox.osc.mobile.vpm

import android.app.Activity
import android.content.Context
import android.net.VpnService
import android.util.Log
import com.fongmi.vodplus.module.ProxyHost
import com.github.tvbox.osc.util.OkGoHelper
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * ProxyHost 宿主侧（PR#23 移植①：内部模式 scopes/resumeInternal/connected 探活+路由接管）。
 *
 * 模块内核在本机回环端口提供 HTTP 代理，内核确认可用后 connected(port, vpn)，
 * 宿主先探活回环端口再接管，避免把流量送进未监听的端口：
 * - spider 与 player 共用 OkGoHelper.proxySelector()（播放器客户端
 *   initExoOkHttpClient 已注入同一选择器），选择器层接管一并生效；
 * - 配置代理规则优先，未命中走模块代理，回环与局域网直连，图片不经模块代理；
 * - 同一时间只有一个模块代理生效，后接入者替换先接入者；
 * - generation 防竞态：探活完成前断开/停用则作废本次接入。
 * 猫源 Node 流量不在 OkHttp 内，靠模块 VPN 隧道按应用范围捕获。
 * 移植保留 GPL-3.0 NOTICE 署名（见仓库 NOTICE）。
 */
object VpmProxy {
    private const val TAG = "VpmProxy"
    private val lock = Any()
    private var ownerId: String? = null
    private var ownerPort: Int = 0
    private var ownerVpnMode: Boolean = false
    /** 接入代次：探活完成前断开/停用则作废本次接入。 */
    private var generation = 0
    private var pendingId: String? = null

    private val probeExecutor = Executors.newSingleThreadExecutor { action ->
        Thread(action, "VPM-ProxyProbe").apply { isDaemon = true }
    }

    private fun hostPrefs() =
        VpmRuntime.hostContext()?.getSharedPreferences("vpm_host", Context.MODE_PRIVATE)

    private fun modulePrefs(module: VpmRuntime.VpmModule) =
        moduleContext(module).getSharedPreferences(ProxyHost.PREFERENCES, Context.MODE_PRIVATE)

    fun isConnected(moduleId: String): Boolean = synchronized(lock) { ownerId == moduleId }

    /** 恢复意愿（resumeInternal 记录存 host prefs，兼容旧版模块 prefs）。 */
    fun shouldResume(module: VpmRuntime.VpmModule): Boolean {
        hostPrefs()?.let { prefs ->
            if (prefs.contains("proxy_resume.${module.manifest.id}")) {
                return prefs.getBoolean("proxy_resume.${module.manifest.id}", false)
            }
        }
        return modulePrefs(module).getBoolean("resume_internal", false)
    }

    /**
     * 宿主就绪/模块重新启用后，仅恢复用户已选择的内部代理：
     * 通知入口 onProxySettingsChanged，由模块自行拉起内核并 connected()。
     * 宿主不在后台申请 VPN 授权，也不替模块启动内核。
     */
    fun notifyResumeIfWanted(module: VpmRuntime.VpmModule) {
        if (!module.enabled || !shouldResume(module)) return
        if (!module.manifest.hasKind("proxy")) return
        val entry = module.entry ?: return
        runCatching { entry.onProxySettingsChanged() }
            .onFailure { Log.e(TAG, "onProxySettingsChanged ${module.manifest.id}", it) }
    }

    /** 模块重新启用：通知入口恢复，并按恢复意愿拉起。 */
    fun onModuleEnabled(module: VpmRuntime.VpmModule) {
        if (!module.manifest.hasKind("proxy")) return
        val entry = module.entry ?: return
        runCatching { entry.onProxyEnabled() }
            .onFailure { Log.e(TAG, "onProxyEnabled ${module.manifest.id}", it) }
        notifyResumeIfWanted(module)
    }

    fun hostFor(module: VpmRuntime.VpmModule): ProxyHost = object : ProxyHost {
        @Deprecated("旧版扩展兼容")
        override fun port(): Int =
            modulePrefs(module).getInt(ProxyHost.PORT, ProxyHost.DEFAULT_PORT)

        @Deprecated("旧版扩展兼容")
        override fun enabled(): Boolean = isConnected(module.manifest.id)

        /**
         * 生效范围（宿主按请求判断）：spider/player 已接入，
         * image 固定不走模块代理。值为 "true"/"false"。
         */
        override fun scopes(): Map<String, String> = mapOf(
            "spider" to "true",
            "player" to "true",
            "image" to "false",
        )

        /** 绕过域名集合（与模块偏好 bypass 合并生效）。 */
        override fun excluded(): Set<String> =
            hostPrefs()?.getStringSet("proxy_excluded.${module.manifest.id}", emptySet())
                ?: modulePrefs(module).getStringSet("excluded", emptySet())
                ?: emptySet()

        override fun exclude(keys: Set<String>?) {
            val values = keys?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
                ?: emptySet()
            hostPrefs()?.edit()
                ?.putStringSet("proxy_excluded.${module.manifest.id}", values)?.apply()
            modulePrefs(module).edit().putStringSet("excluded", values).apply()
            synchronized(lock) {
                if (ownerId == module.manifest.id) applyRoutingLocked(module, ownerPort)
            }
        }

        override fun resumeInternal(enabled: Boolean) {
            hostPrefs()?.edit()
                ?.putBoolean("proxy_resume.${module.manifest.id}", enabled)?.apply()
            modulePrefs(module).edit().putBoolean("resume_internal", enabled).apply()
        }

        override fun connected(port: Int, vpn: Boolean) = connect(module, port, vpn)

        override fun disconnected() = disconnect(module.manifest.id)
    }

    private fun connect(module: VpmRuntime.VpmModule, port: Int, vpn: Boolean) {
        val moduleId = module.manifest.id
        if (port !in 1..65535) {
            Log.w(TAG, "内部代理端口无效，已忽略 $moduleId port=$port")
            return
        }
        if (!module.enabled) {
            Log.w(TAG, "内部代理接入被拒：模块未启用 $moduleId")
            return
        }
        modulePrefs(module).edit().putInt(ProxyHost.PORT, port).apply()
        val ticket = synchronized(lock) { pendingId = moduleId; ++generation }
        // 先探活回环端口再接管，避免把宿主流量送进未监听的端口。
        probeExecutor.execute {
            val reachable = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 500)
                }
                true
            }.getOrDefault(false)
            if (!reachable) {
                Log.w(TAG, "内部代理回环端口不可达，未接管 $moduleId port=$port")
                return@execute
            }
            if (!module.enabled) return@execute
            synchronized(lock) {
                if (ticket != generation) return@execute
                val previous = ownerId
                ownerId = moduleId
                ownerPort = port
                ownerVpnMode = vpn
                applyRoutingLocked(module, port)
                if (previous != null && previous != moduleId) {
                    Log.i(TAG, "内部代理已被模块 $moduleId 替换（原 $previous）")
                }
            }
            Log.i(TAG, "内部代理已接入 $moduleId port=$port ${if (vpn) "VPN" else "内部"}模式")
        }
    }

    @Synchronized
    fun disconnect(moduleId: String) {
        synchronized(lock) {
            if (pendingId == moduleId) { pendingId = null; generation++ }
            if (ownerId != moduleId) return
            ownerId = null
            ownerPort = 0
            ownerVpnMode = false
            runCatching { OkGoHelper.proxySelector().clearModuleProxy() }
        }
        Log.i(TAG, "proxy disconnected $moduleId")
    }

    private fun bypassOf(module: VpmRuntime.VpmModule): Set<String> {
        val result = HashSet<String>()
        modulePrefs(module).getString(ProxyHost.BYPASS, "")
            ?.split(',', ';', '\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.let { result.addAll(it) }
        hostPrefs()?.getStringSet("proxy_excluded.${module.manifest.id}", emptySet())
            ?.let { result.addAll(it) }
        modulePrefs(module).getStringSet("excluded", emptySet())
            ?.let { result.addAll(it) }
        return result
    }

    private fun applyRoutingLocked(module: VpmRuntime.VpmModule, port: Int) {
        runCatching { OkGoHelper.proxySelector().setModuleProxy(port, bypassOf(module)) }
            .onFailure { Log.e(TAG, "宿主代理接管失败 ${module.manifest.id}", it) }
    }

    private fun moduleContext(module: VpmRuntime.VpmModule): Context =
        VpmRuntime.environment(module).context()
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
