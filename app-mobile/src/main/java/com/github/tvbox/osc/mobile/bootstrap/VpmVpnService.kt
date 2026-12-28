package com.github.tvbox.osc.mobile.bootstrap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.fongmi.vodplus.module.VpnHost
import com.fongmi.vodplus.module.VpnSession
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * 影视＋ VPM 模块的 VPN 宿主服务（协议 references/vpn.md）。
 * 本体在 Manifest 注册这一个 VpnService，模块不注册 Service；
 * 同一宿主同时只有一个 VPN 会话，TUN 由宿主兜底关闭，
 * 通知栏可断开，系统撤销时释放会话。放在 bootstrap 包保证
 * 类在本体 dex 明文区，系统能按名实例化。
 */
class VpmVpnService : VpnService() {

    private var tunnel: ParcelFileDescriptor? = null
    @Volatile private var statusText: String = "正在连接"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            VpmVpnCoordinator.onNotificationStop()
            return START_NOT_STICKY
        }
        instance = this
        startForegroundNotification()
        VpmVpnCoordinator.onServiceReady(this)
        return START_STICKY
    }

    override fun onRevoke() {
        VpmVpnCoordinator.onRevoked()
        super.onRevoke()
    }

    override fun onDestroy() {
        closeTunnel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    internal fun hostFor(moduleName: String): VpnHost = object : VpnHost {
        override fun builder(): Builder = Builder().setSession(moduleName)
        override fun establish(builder: Builder): ParcelFileDescriptor {
            val established = builder.establish()
                ?: throw IllegalStateException("VPN 隧道建立失败（授权未给或被其他 VPN 占用）")
            closeTunnel()
            tunnel = established
            return established
        }
        override fun protect(socket: Int): Boolean = this@VpmVpnService.protect(socket)
        override fun protect(socket: Socket): Boolean = this@VpmVpnService.protect(socket)
        override fun protect(socket: DatagramSocket): Boolean = this@VpmVpnService.protect(socket)
        override fun setUnderlyingNetworks(networks: Array<Network>?): Boolean =
            this@VpmVpnService.setUnderlyingNetworks(networks)
        override fun status(text: String) {
            statusText = text.ifBlank { "已连接" }
            startForegroundNotification()
        }
        override fun stop() = VpmVpnCoordinator.stopCurrent("模块请求停止")
    }

    internal fun closeTunnel() {
        runCatching { tunnel?.close() }
        tunnel = null
    }

    internal fun shutdown() {
        closeTunnel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "VPM VPN", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val stopIntent = Intent(this, VpmVpnService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openPending = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(
                this, 2, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(VpmVpnCoordinator.currentModuleName() ?: "VPM VPN")
            .setContentText(statusText)
            .setSmallIcon(applicationInfo.icon)
            .apply { openPending?.let { setContentIntent(it) } }
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "断开", stopPending).build())
            .build()
        // Android 14+ VPN 前台类型 systemExempted（前提已获 VPN 授权），低版本用 specialUse
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "vpm_vpn"
        private const val NOTIFICATION_ID = 0x7670
        const val ACTION_START = "com.gdriplay.mobile.vpm.vpn.START"
        const val ACTION_STOP = "com.gdriplay.mobile.vpm.vpn.STOP"

        @Volatile var instance: VpmVpnService? = null
            private set

        fun isPrepared(context: Context): Boolean = prepare(context) == null
    }
}

/**
 * VPN 会话协调：同一宿主同时一个会话。start/close 在同一专用后台线程串行执行，
 * 停止时先关 TUN 并中断初始化，再调模块 close；通知断开/系统撤销先 onDisconnected。
 */
object VpmVpnCoordinator {
    private const val TAG = "VpmVpn"
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "vpm-vpn").apply { isDaemon = true }
    }

    @Volatile private var currentModuleId: String? = null
    @Volatile private var currentModuleName: String? = null
    @Volatile private var session: VpnSession? = null
    @Volatile private var sessionThread: Thread? = null
    @Volatile private var pending: PendingStart? = null
    @Volatile var establishedModuleId: String? = null
        private set
    /** TUN 实际建立后回调（记录可恢复模块），由 VpmRuntime 设置 */
    @Volatile var onEstablished: ((String) -> Unit)? = null
    @Volatile var onStopped: ((String) -> Unit)? = null

    private class PendingStart(
        val moduleId: String,
        val moduleName: String,
        val createSession: () -> VpnSession?,
        val options: android.os.Bundle,
    )

    fun currentModuleName(): String? = currentModuleName
    fun isRunning(moduleId: String): Boolean = currentModuleId == moduleId && session != null
    fun isBusy(): Boolean = session != null || pending != null

    /** 页面 start：授权已确认后调用。再次连接先关当前会话再建新会话。 */
    fun start(
        context: Context,
        moduleId: String,
        moduleName: String,
        createSession: () -> VpnSession?,
        options: android.os.Bundle,
    ) {
        pending = PendingStart(moduleId, moduleName, createSession, options)
        val intent = Intent(context, VpmVpnService::class.java)
            .setAction(VpmVpnService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        // 服务已在跑时 onStartCommand 也会回调 onServiceReady，这里兜底直接派发
        VpmVpnService.instance?.let { onServiceReady(it) }
    }

    internal fun onServiceReady(service: VpmVpnService) {
        val start = pending ?: return
        pending = null
        executor.execute {
            closeCurrentLocked(disconnected = false)
            val created = runCatching { start.createSession() }
                .onFailure { Log.e(TAG, "createVpn failed ${start.moduleId}", it) }
                .getOrNull()
            if (created == null) {
                service.shutdown()
                return@execute
            }
            currentModuleId = start.moduleId
            currentModuleName = start.moduleName
            session = created
            sessionThread = Thread.currentThread()
            try {
                created.start(service.hostFor(start.moduleName), start.options)
                establishedModuleId = start.moduleId
                onEstablished?.invoke(start.moduleId)
                Log.i(TAG, "vpn session started ${start.moduleId}")
            } catch (error: Throwable) {
                Log.e(TAG, "vpn session start failed ${start.moduleId}", error)
                closeCurrentLocked(disconnected = false)
                service.shutdown()
            } finally {
                sessionThread = null
            }
        }
    }

    fun stopCurrent(reason: String) {
        executor.execute {
            val stoppedId = currentModuleId
            closeCurrentLocked(disconnected = false)
            VpmVpnService.instance?.shutdown()
            if (stoppedId != null) onStopped?.invoke(stoppedId)
            Log.i(TAG, "vpn stopped: $reason")
        }
    }

    fun stopModule(moduleId: String) {
        if (currentModuleId == moduleId || pending?.moduleId == moduleId) {
            pending = null
            stopCurrent("停用/卸载模块")
        }
    }

    internal fun onNotificationStop() {
        executor.execute {
            val stoppedId = currentModuleId
            runCatching { session?.onDisconnected() }
            closeCurrentLocked(disconnected = true)
            VpmVpnService.instance?.shutdown()
            if (stoppedId != null) onStopped?.invoke(stoppedId)
        }
    }

    internal fun onRevoked() {
        executor.execute {
            val stoppedId = currentModuleId
            runCatching { session?.onDisconnected() }
            closeCurrentLocked(disconnected = true)
            VpmVpnService.instance?.shutdown()
            if (stoppedId != null) onStopped?.invoke(stoppedId)
        }
    }

    private fun closeCurrentLocked(disconnected: Boolean) {
        val current = session
        session = null
        currentModuleId = null
        currentModuleName = null
        establishedModuleId = null
        // 先关 TUN 并中断初始化，再调模块 close（协议要求）
        VpmVpnService.instance?.closeTunnel()
        sessionThread?.interrupt()
        if (current != null) {
            runCatching { current.close() }
                .onFailure { Log.e(TAG, "vpn session close failed", it) }
        }
    }
}
