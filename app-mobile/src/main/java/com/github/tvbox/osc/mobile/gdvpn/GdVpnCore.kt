package com.github.tvbox.osc.mobile.gdvpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Process
import android.system.OsConstants
import android.util.Log
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.CommandServer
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
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * GD VPN 内核宿主（本体层）：sing-box 官方 libbox（gomobile AAR，
 * GPL-3.0，CI 从 SagerNet/sing-box 源码构建）嵌入，不 exec 外部二进制。
 * PlatformInterface 写法适配 sing-box-for-android（GPL-3.0）：
 * openTun 交给 GdVpnService（bootstrap 包），其余平台能力在此实现。
 * 内部模式不开 TUN：mixed 入站 + 壳子代理指向它（GdVpnApi 同步）。
 */
object GdVpnCore {
    private const val TAG = "GdVpn"
    private val executor = Executors.newSingleThreadExecutor()
    private var server: CommandServer? = null
    private var setupDone = false

    @Volatile var connected: Boolean = false
        private set
    @Volatile var connectedMode: String = ""
        private set
    @Volatile var startedAt: Long = 0
        private set

    /** TUN 打开回调：GdVpnService 注册，规则/全局模式才会被调用。 */
    @Volatile var tunOpener: ((TunOptions) -> Int)? = null
    @Volatile var protectFd: ((Int) -> Boolean)? = null
    @Volatile var onStopped: (() -> Unit)? = null

    private val logLock = Any()
    private val memoryLogs = mutableListOf<String>()

    fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "[$time] $message"
        Log.i(TAG, message)
        synchronized(logLock) {
            if (memoryLogs.isEmpty()) memoryLogs.addAll(GdVpnStore.logs())
            memoryLogs.add(line)
            while (memoryLogs.size > 300) memoryLogs.removeAt(0)
            GdVpnStore.saveLogs(memoryLogs)
        }
    }

    fun logs(): List<String> = synchronized(logLock) {
        if (memoryLogs.isEmpty()) memoryLogs.addAll(GdVpnStore.logs())
        memoryLogs.toList()
    }

    private fun ensureSetup(context: Context) {
        if (setupDone) return
        val base = File(context.filesDir, "gdvpn").apply { mkdirs() }
        val working = File(base, "working").apply { mkdirs() }
        val options = SetupOptions().apply {
            basePath = base.absolutePath
            workingPath = working.absolutePath
            tempPath = context.cacheDir.absolutePath
            fixAndroidStack = true
            logMaxLines = 300
            crashReportSource = "GDVPN"
            appVersion = "1.0.0"
            appMarketingVersion = "GD VPN"
        }
        Libbox.setup(options)
        setupDone = true
        log("sing-box libbox ${Libbox.version()} 内核就绪")
    }

    fun checkConfig(context: Context, config: String) {
        ensureSetup(context)
        Libbox.checkConfig(config)
    }

    /** 启动/重载内核。回调在后台线程，error=null 表示成功。 */
    fun start(context: Context, config: String, mode: String, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                ensureSetup(appContext)
                Libbox.checkConfig(config)
                val commandServer = server ?: Libbox.newCommandServer(Handler, Platform(appContext)).also {
                    it.start()
                    server = it
                }
                commandServer.startOrReloadService(config, OverrideOptions())
                connected = true
                connectedMode = mode
                startedAt = System.currentTimeMillis()
                log("连接成功（${modeName(mode)}模式）")
                callback(null)
            } catch (e: Exception) {
                connected = false
                log("连接失败：${e.message}")
                callback(e.message ?: e.toString())
            }
        }
    }

    fun stop(callback: (() -> Unit)? = null) {
        executor.execute {
            runCatching { server?.closeService() }
            connected = false
            connectedMode = ""
            log("已断开连接")
            callback?.invoke()
        }
    }

    fun modeName(mode: String): String = when (mode) {
        GdVpnConfig.MODE_INTERNAL -> "内部"
        GdVpnConfig.MODE_GLOBAL -> "全局"
        else -> "规则"
    }

    private object Handler : CommandServerHandler {
        override fun serviceStop() {
            connected = false
            log("内核请求停止")
            onStopped?.invoke()
        }
        override fun serviceReload() = log("内核请求重载")
        override fun getSystemProxyStatus(): SystemProxyStatus =
            SystemProxyStatus().apply { available = false; enabled = false }
        override fun setSystemProxyEnabled(enabled: Boolean) = Unit
        override fun triggerNativeCrash() = throw UnsupportedOperationException("not supported")
        override fun writeDebugMessage(message: String) = log(message)
        override fun connectSSHAgent(): Int = throw UnsupportedOperationException("not supported")
    }

    private fun stringIterator(list: List<String>): StringIterator = object : StringIterator {
        private var index = 0
        override fun hasNext(): Boolean = index < list.size
        override fun len(): Int = list.size
        override fun next(): String = list[index++]
    }

    /** 平台接口：适配 sing-box-for-android PlatformInterfaceWrapper（GPL-3.0）。 */
    private class Platform(private val context: Context) : PlatformInterface {
        private val connectivity: ConnectivityManager
            get() = context.getSystemService(ConnectivityManager::class.java)

        private var networkCallback: ConnectivityManager.NetworkCallback? = null
        @Volatile private var defaultInterfaceName: String = ""

        override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

        override fun autoDetectInterfaceControl(fd: Int) {
            protectFd?.invoke(fd)
        }

        override fun openTun(options: TunOptions): Int {
            val opener = tunOpener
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
                setAndroidPackageNames(stringIterator(packages))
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
                    setAddresses(stringIterator(addresses))
                    this.flags = flags
                    this.type = type
                    setDNSServer(stringIterator(lp.dnsServers.mapNotNull { it.hostAddress }))
                    setGateway(stringIterator(gateways))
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
        override fun localDNSTransport(): LocalDNSTransport = LocalResolver(context)
        override fun startNeighborMonitor(listener: NeighborUpdateListener) = Unit
        override fun closeNeighborMonitor(listener: NeighborUpdateListener) = Unit
        override fun registerMyInterface(name: String) = Unit
        override fun sendNotification(notification: Notification) =
            log("内核通知：${notification.title} ${notification.body}")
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
    private class LocalResolver(private val context: Context) : LocalDNSTransport {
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
}
