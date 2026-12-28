package com.github.tvbox.osc.mobile.bootstrap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.IpPrefix
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.github.tvbox.osc.mobile.gdvpn.GdVpnApi
import com.github.tvbox.osc.mobile.gdvpn.GdVpnCore
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.RoutePrefixIterator
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import java.net.InetAddress

/**
 * GD VPN 的系统 VpnService（本体，bootstrap 包保证系统能按名实例化，
 * 照 VpmVpnService 写法）。规则/全局模式由 libbox 经 openTun 回调
 * 建 TUN；内部模式不启动本服务。openTun 适配 sing-box-for-android
 * VPNService（GPL-3.0）。
 */
class GdVpnService : VpnService() {

    private var tunnel: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService 后系统只给约 5 秒：进门第一件事先
        // startForeground（极简通知，不读存储不碰核心），STOP 也一样，
        // 否则异步停机/类型抛错都会 ForegroundServiceDidNotStartInTime 闪退。
        val foreground = runCatching { startForegroundNotification() }
            .onFailure { GdVpnCore.log("GD VPN 前台启动失败：${it.message}") }
            .isSuccess
        if (!foreground) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            GdVpnApi.disconnectFromNotification()
            shutdown()
            return START_NOT_STICKY
        }
        instance = this
        GdVpnCore.tunOpener = { options -> openTun(options) }
        GdVpnCore.protectFd = { fd -> protect(fd) }
        return START_STICKY
    }

    override fun onRevoke() {
        GdVpnCore.log("系统撤销 VPN 授权")
        GdVpnApi.disconnectFromNotification()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            GdVpnCore.tunOpener = null
            GdVpnCore.protectFd = null
        }
        closeTunnel()
        super.onDestroy()
    }

    fun closeTunnel() {
        runCatching { tunnel?.close() }
        tunnel = null
    }

    fun shutdown() {
        closeTunnel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) error("android: missing vpn permission")
        val builder = Builder()
            .setSession("GD VPN")
            .setMtu(options.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        options.inet4Address.forEachPrefix { builder.addAddress(it.address(), it.prefix()) }
        options.inet6Address.forEachPrefix { builder.addAddress(it.address(), it.prefix()) }
        if (options.autoRoute) {
            if (options.dnsMode?.value != Libbox.DNSModeDisabled) {
                options.dnsServerAddress.forEachString { builder.addDnsServer(it) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                var hasRoute = false
                options.inet4RouteAddress.forEachPrefix {
                    builder.addRoute(it.toIpPrefix()); hasRoute = true
                }
                if (!hasRoute) builder.addRoute("0.0.0.0", 0)
                hasRoute = false
                options.inet6RouteAddress.forEachPrefix {
                    builder.addRoute(it.toIpPrefix()); hasRoute = true
                }
                if (!hasRoute) builder.addRoute("::", 0)
                options.inet4RouteExcludeAddress.forEachPrefix {
                    builder.excludeRoute(it.toIpPrefix())
                }
                options.inet6RouteExcludeAddress.forEachPrefix {
                    builder.excludeRoute(it.toIpPrefix())
                }
            } else {
                options.inet4RouteRange.forEachPrefix {
                    builder.addRoute(it.address(), it.prefix())
                }
                options.inet6RouteRange.forEachPrefix {
                    builder.addRoute(it.address(), it.prefix())
                }
            }
            options.includePackage.forEachString { pkg ->
                try {
                    builder.addAllowedApplication(pkg)
                } catch (e: PackageManager.NameNotFoundException) {
                    GdVpnCore.log("includePackage 不存在：$pkg")
                }
            }
            options.excludePackage.forEachString { pkg ->
                try {
                    builder.addDisallowedApplication(pkg)
                } catch (e: PackageManager.NameNotFoundException) {
                    GdVpnCore.log("排除名单 App 不存在：$pkg")
                }
            }
            // 壳子自己不进 TUN，避免节点连接绕回隧道；内部代理另走 mixed
            runCatching { builder.addDisallowedApplication(packageName) }
        }
        if (options.isHTTPProxyEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setHttpProxy(
                ProxyInfo.buildDirectProxy(
                    options.httpProxyServer,
                    options.httpProxyServerPort,
                    options.httpProxyBypassDomain.toList(),
                ),
            )
        }
        val pfd = builder.establish()
            ?: error("android: the application is not prepared or is revoked")
        closeTunnel()
        tunnel = pfd
        return pfd.fd
    }

    private fun RoutePrefix.toIpPrefix(): IpPrefix =
        IpPrefix(InetAddress.getByName(address()), prefix())

    private fun RoutePrefixIterator.forEachPrefix(action: (RoutePrefix) -> Unit) {
        while (hasNext()) action(next())
    }

    private fun StringIterator.forEachString(action: (String) -> Unit) {
        while (hasNext()) action(next())
    }

    private fun StringIterator.toList(): List<String> =
        mutableListOf<String>().also { list -> forEachString { list.add(it) } }

    private fun startForegroundNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "GD VPN", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val stopIntent = Intent(this, GdVpnService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 11, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openPending = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(
                this, 12, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("GD VPN")
            .setContentText("规则/全局模式运行中")
            .setSmallIcon(applicationInfo.icon)
            .apply { openPending?.let { setContentIntent(it) } }
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "断开", stopPending).build())
            .build()
        // systemExempted 非豁免应用在 Android 14/15 会抛 SecurityException，
        // 逐级回退 specialUse -> 无类型，保证 startForeground 一定被调用成功。
        val types = mutableListOf<Int>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            types += ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            types += ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        var lastError: Throwable? = null
        for (type in types) {
            try {
                startForeground(NOTIFICATION_ID, notification, type)
                return
            } catch (e: Throwable) {
                lastError = e
                GdVpnCore.log("GD VPN 前台类型 $type 失败，回退：${e.message}")
            }
        }
        try {
            startForeground(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            throw lastError ?: e
        }
    }

    companion object {
        private const val CHANNEL_ID = "gd_vpn"
        private const val NOTIFICATION_ID = 0x7671
        const val ACTION_START = "com.gdriplay.mobile.gdvpn.START"
        const val ACTION_STOP = "com.gdriplay.mobile.gdvpn.STOP"

        @Volatile var instance: GdVpnService? = null
            private set

        /** 连接失败/断开时停服务：instance 可能还没送达，用 ACTION_STOP
         *  意图停（服务会先 startForeground 再 shutdown，不挂超时）。 */
        fun stop(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, GdVpnService::class.java).setAction(ACTION_STOP),
                )
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, GdVpnService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
