package com.github.tvbox.osc.mobile.bootstrap

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Process
import android.system.OsConstants
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.ExchangeContext
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * GD VPN 全部 libbox 回调实现（bootstrap 包，本体 dex、应用类加载器）。
 *
 * 2026-12-30 真机两模式（internal mixed / rule tun）点连接 1 秒
 * SIGABRT，崩溃线程都在 libbox.so。上一版只把 System.load 搬到
 * bootstrap 并探针核了 NetworkInterface setter，但 Platform/Handler/
 * LocalResolver/StringIterator 仍是 sealed core 类：这些对象要交给
 * Go（gomobile Seq proxy）回调，类定义加载器与 libbox 类（应用
 * 加载器）不一致正是上次 setMetered undefined symbol 的同一根因类。
 * 所以凡是交给 Go 的回调对象一律在此实现；sealed core 只经
 * [GdVpnPlatformHooks] 的普通 lambda 回调日志/TUN/protect，Go 永远
 * 看不到 sealed 类。PlatformInterface 写法适配
 * sing-box-for-android（GPL-3.0）。
 */
object GdVpnPlatformHooks {
    @Volatile var logFn: (String) -> Unit = {}
    @Volatile var tunOpener: ((TunOptions) -> Int)? = null
    @Volatile var protectFd: ((Int) -> Boolean)? = null
    @Volatile var onServiceStop: (() -> Unit)? = null

    fun log(message: String) = runCatching { logFn(message) }
}

fun gdVpnStringIterator(list: List<String>): StringIterator = object : StringIterator {
    private var index = 0
    override fun hasNext(): Boolean = index < list.size
    override fun len(): Int = list.size
    override fun next(): String = list[index++]
}

object GdVpnCommandHandler : CommandServerHandler {
    override fun serviceStop() {
        GdVpnPlatformHooks.log("内核请求停止")
        GdVpnPlatformHooks.onServiceStop?.invoke()
    }
    override fun serviceReload() = GdVpnPlatformHooks.log("内核请求重载")
    override fun getSystemProxyStatus(): SystemProxyStatus =
        SystemProxyStatus().apply { available = false; enabled = false }
    override fun setSystemProxyEnabled(enabled: Boolean) = Unit
    override fun triggerNativeCrash() = throw UnsupportedOperationException("not supported")
    override fun writeDebugMessage(message: String) = GdVpnPlatformHooks.log(message)
    override fun connectSSHAgent(): Int = throw UnsupportedOperationException("not supported")
}

class GdVpnPlatform(private val context: Context) : PlatformInterface {
    private val connectivity: ConnectivityManager
        get() = context.getSystemService(ConnectivityManager::class.java)

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var defaultInterfaceName: String = ""

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        GdVpnPlatformHooks.protectFd?.invoke(fd)
    }

    override fun openTun(options: TunOptions): Int {
        val opener = GdVpnPlatformHooks.tunOpener
            ?: throw IllegalStateException("android: tun inbound requires VPN service")
        return opener(options)
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw UnsupportedOperationException("connection owner requires Android 10+")
        }
        val uid = connectivity.getConnectionOwnerUid(
            ipProtocol,
            InetSocketAddress(sourceAddress, sourcePort),
            InetSocketAddress(destinationAddress, destinationPort),
        )
        if (uid == Process.INVALID_UID) {
            throw IllegalStateException("android: connection owner not found")
        }
        val packages = context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        return ConnectionOwner().apply {
            userId = uid
            userName = packages.firstOrNull() ?: ""
            processPath = ""
            setAndroidPackageNames(gdVpnStringIterator(packages))
        }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        stopMonitor()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = report(network, listener)
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) =
                report(network, listener)
            override fun onLost(network: Network) {
                if (connectivity.activeNetwork == null) {
                    defaultInterfaceName = ""
                    listener.updateDefaultInterface("", -1, false, false)
                }
            }
        }
        networkCallback = callback
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build(),
            callback,
        )
        connectivity.activeNetwork?.let { report(it, listener) }
    }

    private fun report(network: Network, listener: InterfaceUpdateListener) {
        val lp = connectivity.getLinkProperties(network) ?: return
        val name = lp.interfaceName ?: return
        val index = runCatching {
            java.net.NetworkInterface.getByName(name)?.index ?: -1
        }.getOrDefault(-1)
        val caps = connectivity.getNetworkCapabilities(network)
        val expensive = caps?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
        ) == false
        defaultInterfaceName = name
        listener.updateDefaultInterface(name, index, expensive, false)
    }

    private fun stopMonitor() {
        networkCallback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        networkCallback = null
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) = stopMonitor()

    override fun getInterfaces(): NetworkInterfaceIterator {
        // Go 回调线程里 native 关联出错会 SIGABRT 整进程（真机实锤）；
        // 探针已在加载时核过，这里再兜底：出错记日志回空列表，
        // 内核按无接口处理，不崩壳子。
        return runCatching { collectInterfaces() }.getOrElse { e ->
            GdVpnPlatformHooks.log("getInterfaces 失败（已兜底回空）：${e.message ?: e}")
            object : NetworkInterfaceIterator {
                override fun hasNext(): Boolean = false
                override fun next(): NetworkInterface =
                    throw NoSuchElementException("no interfaces")
            }
        }
    }

    private fun collectInterfaces(): NetworkInterfaceIterator {
        val result = mutableListOf<NetworkInterface>()
        val javaInterfaces = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        }.getOrDefault(emptyList())
        for (network in connectivity.allNetworks) {
            val lp = connectivity.getLinkProperties(network) ?: continue
            val caps = connectivity.getNetworkCapabilities(network) ?: continue
            val name = lp.interfaceName ?: continue
            val ni = javaInterfaces.find { it.name == name } ?: continue
            val type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            var flags = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            if (ni.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            if (ni.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
            if (ni.supportsMulticast()) flags = flags or OsConstants.IFF_MULTICAST
            val addresses = ni.interfaceAddresses.map {
                "${it.address.hostAddress}/${it.networkPrefixLength}"
            }
            val gateways = lp.routes
                .filter { it.destination.prefixLength == 0 }
                .mapNotNull { it.gateway?.hostAddress }
                .filter { it != "0.0.0.0" && it != "::" }
            result.add(NetworkInterface().apply {
                index = ni.index
                mtu = runCatching { ni.mtu }.getOrDefault(0)
                this.name = name
                setAddresses(gdVpnStringIterator(addresses))
                this.flags = flags
                this.type = type
                setDNSServer(gdVpnStringIterator(lp.dnsServers.mapNotNull { it.hostAddress }))
                setGateway(gdVpnStringIterator(gateways))
                metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            })
        }
        val iterator = result.iterator()
        return object : NetworkInterfaceIterator {
            override fun hasNext(): Boolean = iterator.hasNext()
            override fun next(): NetworkInterface = iterator.next()
        }
    }

    override fun underNetworkExtension(): Boolean = false
    override fun underAppStore(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun clearDNSCache() = Unit
    override fun readWIFIState(): WIFIState = WIFIState("", "")
    override fun localDNSTransport(): LocalDNSTransport = GdVpnLocalResolver(context)
    override fun startNeighborMonitor(listener: NeighborUpdateListener) = Unit
    override fun closeNeighborMonitor(listener: NeighborUpdateListener) = Unit
    override fun registerMyInterface(name: String) = Unit
    override fun sendNotification(notification: Notification) =
        GdVpnPlatformHooks.log("内核通知：${notification.title} ${notification.body}")
    override fun cancelNotification(identifier: String, typeID: Int) = Unit
    override fun usePlatformShell(): Boolean = false
    override fun checkPlatformShell() = throw UnsupportedOperationException("no platform shell")
    override fun openShellSession(
        user: PlatformUser,
        command: String,
        environ: StringIterator,
        term: String,
        rows: Int,
        cols: Int,
    ): ShellSession = throw UnsupportedOperationException("no platform shell")
    override fun lookupUser(username: String): PlatformUser =
        throw UnsupportedOperationException("no platform shell")
    override fun lookupSFTPServer(): String =
        throw UnsupportedOperationException("no platform shell")
    override fun readSystemSSHHostKey(): String =
        throw UnsupportedOperationException("no platform shell")
    override fun tailscaleHostname(): String = ""
    override fun usePlatformBridge(): Boolean = false
    override fun createBridge(options: BridgeOptions): BridgeSession =
        throw UnsupportedOperationException("no platform bridge")
}

/** 本地 DNS：走系统 DnsResolver（Android 10+），适配 SFA LocalResolver。 */
class GdVpnLocalResolver(private val context: Context) : LocalDNSTransport {
    override fun raw(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override fun exchange(ctx: ExchangeContext, message: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw UnsupportedOperationException("local dns requires Android 10+")
        }
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork
            ?: throw IllegalStateException("no active network")
        android.net.DnsResolver.getInstance().rawQuery(
            network, message, android.net.DnsResolver.FLAG_NO_RETRY,
            Executors.newSingleThreadExecutor(), null,
            object : android.net.DnsResolver.Callback<ByteArray> {
                override fun onAnswer(answer: ByteArray, rcode: Int) {
                    if (rcode == 0) ctx.rawSuccess(answer) else ctx.errorCode(rcode)
                }
                override fun onError(error: android.net.DnsResolver.DnsException) {
                    ctx.errnoCode(error.code)
                }
            },
        )
    }

    override fun lookup(ctx: ExchangeContext, network: String, domain: String) {
        Thread {
            runCatching {
                val addresses = InetAddress.getAllByName(domain)
                    .joinToString("\n") { it.hostAddress ?: "" }
                ctx.success(addresses)
            }.onFailure { ctx.errorCode(2) }
        }.start()
    }
}
