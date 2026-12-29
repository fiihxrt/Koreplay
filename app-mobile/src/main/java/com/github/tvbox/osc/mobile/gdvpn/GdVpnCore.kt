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
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * GD VPN 内核宿主（本体层）：sing-box 官方 libbox（GPL-3.0）。
 * Kimura 22:25 定：核心 .so 不进本体（本体不带 71MB），第一次
 * 打开/连接 GD VPN 时按 ABI 从咱们市场仓下载 zip、sha256 校验后
 * 缓存 filesDir/gdvpn-core/<版本>/，更新本体不重复下载。
 * classes.jar（234KB）留本体，System.load 下载的 libbox.so 后
 * go.Seq 的 loadLibrary("box") 已 patch 跳过，靠已 load 的库注册 JNI；proguard 整包 keep go/libbox 防 R8 裁剪 native 回调。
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

    // ---------- 核心按需下载 ----------
    const val CORE_VERSION = "v1.14.11"
    private val CORE_SHA = mapOf(
        "arm64-v8a" to ("e58a29941a79c818aca8a24747794b005114f7a3957b4b1282ea460f88c75b16" to
            "10a98212dbec0f1701c9f29c9d77cd94453fb9459eebeade9226b602a8c4e0b1"),
        "armeabi-v7a" to ("d7344891545f0482fcaafbf13caf17e66f6a29006ad55aeaf4c0c489b4d63e82" to
            "67342eedc6d72c1f573ff8da4a2e5bf52df225449051917fabd3e7ca6897f68a"),
    )
    @Volatile var coreReady: Boolean = false
        private set
    @Volatile var coreDownloading: Boolean = false
        private set
    @Volatile var coreProgress: Int = 0
        private set
    @Volatile var coreError: String = ""
        private set
    @Volatile private var coreLoaded: Boolean = false

    private fun coreAbi(): String =
        Build.SUPPORTED_ABIS.firstOrNull { it in CORE_SHA } ?: "arm64-v8a"

    private fun coreFile(context: Context): File =
        File(context.filesDir, "gdvpn-core/$CORE_VERSION/libbox.so")

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 已缓存且校验对 = ready（不重复下载）。 */
    fun refreshCoreReady(context: Context): Boolean {
        if (coreReady) return true
        val file = coreFile(context)
        val expected = CORE_SHA[coreAbi()]?.second
        coreReady = file.isFile && expected != null &&
            runCatching { sha256(file) == expected }.getOrDefault(false)
        return coreReady
    }

    /**
     * 确保核心已下载校验并加载。callback(error)，error=null 就绪。
     * 下载源咱们市场仓公开直链；校验失败不加载、删坏文件可重试。
     */
    fun ensureCore(context: Context, callback: (String?) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                if (!refreshCoreReady(appContext)) {
                    downloadCore(appContext)
                }
                loadCore(appContext)
                coreError = ""
                callback(null)
            } catch (e: Throwable) {
                coreDownloading = false
                coreError = e.message ?: e.toString()
                runCatching { log("核心下载/加载失败：$coreError") }
                runCatching { callback(coreError) }
            }
        }
    }

    private fun downloadCore(context: Context) {
        val abi = coreAbi()
        val (zipSha, soSha) = CORE_SHA[abi]
            ?: throw IllegalStateException("不支持的架构 $abi")
        // Kimura 23:34 定：只用猫源同款代理头一个源，不直连兜底。
        // 钉 commit：代理对 main 路径缓存了旧 404，钉版实测 206。
        val url = "https://gh-proxy.org/https://raw.githubusercontent.com/" +
            "fiihxrt/Koreplay/62a33f08534df37791274ea33ea36d7a06493a59/" +
            "plugins-dist/libbox-$CORE_VERSION-$abi.zip"
        val dir = coreFile(context).parentFile.apply { mkdirs() }
        val zipFile = File(dir, "libbox.zip.tmp")
        val soTmp = File(dir, "libbox.so.tmp")
        coreDownloading = true
        coreProgress = 0
        log("首次使用，下载 sing-box 核心（$abi，约 27MB）…")
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) {
                throw IllegalStateException("核心下载失败 HTTP ${conn.responseCode}（代理源），点重试再下")
            }
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                zipFile.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) coreProgress = (done * 100 / total).toInt()
                    }
                }
            }
            if (sha256(zipFile) != zipSha) {
                zipFile.delete()
                throw IllegalStateException("核心下载校验失败，已删除坏文件，请重试")
            }
            var extracted = false
            ZipInputStream(zipFile.inputStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == "libbox.so") {
                        soTmp.outputStream().use { zip.copyTo(it) }
                        extracted = true
                    }
                    entry = zip.nextEntry
                }
            }
            zipFile.delete()
            if (!extracted || sha256(soTmp) != soSha) {
                soTmp.delete()
                throw IllegalStateException("核心解压校验失败，请重试")
            }
            val target = coreFile(context)
            if (target.exists()) target.delete()
            if (!soTmp.renameTo(target)) {
                soTmp.copyTo(target, overwrite = true)
                soTmp.delete()
            }
            coreReady = true
            coreProgress = 100
            log("sing-box 核心下载完成并校验通过")
        } catch (e: Throwable) {
            zipFile.delete()
            soTmp.delete()
            throw if (e is IllegalStateException) e
            else IllegalStateException("核心下载失败（${e.message ?: e}），检查网络后重试")
        } finally {
            coreDownloading = false
        }
    }

    private fun loadCore(context: Context) {
        if (coreLoaded) return
        if (!refreshCoreReady(context)) {
            throw IllegalStateException("sing-box 核心未下载")
        }
        // 必须经 bootstrap 加载器 System.load：本类在 sealed core，
        // 在这里 load 库登记在 core 加载器名下，libbox 类（应用加载器）
        // 的 native 方法 ART 找不到符号，Go 回调里 SIGABRT（真机实锤
        // setMetered）。加载器内含全 setter 探针，关联不对当场抛错。
        com.github.tvbox.osc.mobile.bootstrap.GdVpnCoreLoader.load(
            context, coreFile(context).absolutePath,
        )
        coreLoaded = true
    }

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
        loadCore(context)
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
            } catch (e: Throwable) {
                // libbox 是 gomobile native 库：UnsatisfiedLinkError /
                // AbstractMethodError 等 Error 不在 Exception 范围，
                // 不抓会直接杀进程（真机配订阅后闪退实锤链）。
                connected = false
                runCatching { log("连接失败：${e.message ?: e.toString()}") }
                runCatching { callback(e.message ?: e.toString()) }
            }
        }
    }

    fun stop(callback: (() -> Unit)? = null) {
        executor.execute {
            runCatching { server?.closeService() }
            connected = false
            connectedMode = ""
            runCatching { log("已断开连接") }
            runCatching { callback?.invoke() }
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
            // Go 回调线程里 native 关联出错会 SIGABRT 整进程（真机实锤）；
            // 探针已在加载时核过，这里再兜底：出错记日志回空列表，
            // 内核按无接口处理，不崩壳子。
            return runCatching { collectInterfaces() }.getOrElse { e ->
                log("getInterfaces 失败（已兜底回空）：${e.message ?: e}")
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
