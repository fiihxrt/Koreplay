package com.github.tvbox.osc.mobile.vpm

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fongmi.vodplus.module.HostServices
import com.fongmi.vodplus.module.ModuleEntry
import com.fongmi.vodplus.module.ModuleEnvironment
import com.fongmi.vodplus.module.CrawlerEngine
import com.fongmi.vodplus.module.ModuleSource
import com.fongmi.vodplus.module.SourceRequest
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.fongmi.vodplus.module.ModuleTab
import com.fongmi.vodplus.module.ModuleTasks
import com.fongmi.vodplus.module.NativeLibraries
import com.fongmi.vodplus.module.ProxyHost
import com.fongmi.vodplus.module.VpnControl
import com.fongmi.vodplus.module.VpnRestore
import com.github.tvbox.osc.mobile.bootstrap.VpmVpnCoordinator
import com.github.tvbox.osc.mobile.bootstrap.VpmVpnService
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dalvik.system.DexClassLoader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * 影视＋ VPM 模块运行时适配层一期。
 *
 * 接通：安装验签（VpmPackage）、DexClassLoader+assets+native、入口与生命周期、
 * ModuleTasks、页面/Tab/PageHost（VpmPageHost）、VPN（VpmVpnService）、ProxyHost、
 * HostServices log/request/registerSource/showModulePage。
 * 二期核心已接：PageHost.play 直链进原生播放器（MobileRoot）、registerSource
 * 注入站源系统（vpm_ 前缀 SourceBean + CrawlerEngine.create 分发，停用/卸载同步移除）。
 * 仍未接（supports 返回 false，不写 stub 冒充）：Detail/Content/Catalog/Music/Font/
 * Settings/Config 宿主、slots、BrowserProvider、字体包。
 */
object VpmRuntime {
    private const val TAG = "VpmRuntime"
    private val gson = Gson()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var appContext: Context? = null
    @Volatile private var hostReady = false
    @Volatile private var foreground = false

    private val modules = ConcurrentHashMap<String, VpmModule>()
    private val sources = ConcurrentHashMap<String, ModuleSource>()
    private val _version = MutableStateFlow(0)
    /** 模块集合/启停变化计数，UI 收集后重建 tab 与列表 */
    val version: StateFlow<Int> = _version

    /** UI 层注册的导航回调（showModulePage / openDetail / play） */
    @Volatile var navigator: VpmNavigator? = null

    interface VpmNavigator {
        fun openModulePage(moduleId: String, route: String, instanceId: String)
        fun openDetail(sourceKey: String, mediaId: String, title: String, poster: String)
        fun play(url: String, title: String)
        fun currentActivity(): Activity?
    }

    val deviceAbi: String
        get() = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" }
            ?: Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        NativeLibraries.install(object : NativeLibraries.Provider {
            override fun load(name: String): Boolean {
                val module = moduleForCaller() ?: return false
                val file = File(module.nativeDirectory(), "lib$name.so")
                if (!file.exists()) return false
                System.load(file.absolutePath)
                return true
            }

            override fun asset(name: String): File? {
                val module = moduleForCaller() ?: return null
                val file = File(module.assetsDirectory(), name)
                return if (file.exists()) file else null
            }
        })
        VpmVpnCoordinator.onEstablished = { moduleId ->
            // TUN 实际建立后记住模块与发布者，供 sdk12 vpn.restore 校验
            modules[moduleId]?.let { module ->
                prefs().edit()
                    .putString("vpn_last_module", moduleId)
                    .putString("vpn_last_fingerprint", module.manifest.fingerprint)
                    .apply()
            }
        }
        // 模块站源引擎桥：core getCSP 按 vpm_ 前缀路由到模块 CrawlerEngine
        ApiConfig.get().setModuleSpiderFactory(object : ApiConfig.ModuleSpiderFactory {
            override fun create(sourceBean: SourceBean): Spider? = createModuleSpider(sourceBean)
            override fun onConfigLoaded() = syncSourcesToApiConfig()
        })
        loadInstalled()
        bump()
    }

    // ---------- 模块站源注入站源系统 ----------

    /** ModuleSource 落站源体系的稳定 key（照 PR #23 VpmEngines.sourceKey）。 */
    fun sourceKey(source: ModuleSource): String =
        "vpm_" + sanitize(source.moduleId) + "_" + sanitize(source.instanceId)

    private fun sanitize(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_]"), "_")

    private fun toSourceBean(source: ModuleSource): SourceBean = SourceBean().apply {
        key = sourceKey(source)
        name = source.name.ifBlank { source.instanceId }
        api = source.api
        ext = source.extension
        type = 3
        setSearchable(1)
        setQuickSearch(1)
        setFilterable(1)
        setChangeable(1)
    }

    /** 已启用模块的注册站源同步进 ApiConfig；停用/卸载的同步移除不留僵尸源。 */
    fun syncSourcesToApiConfig() {
        val active = sources.values.filter { modules[it.moduleId]?.enabled == true }
        val activeKeys = active.map { sourceKey(it) }.toSet()
        ApiConfig.get().getSourceBeanList()
            .filter { it.key.startsWith("vpm_") && it.key != "vpm_direct" && it.key !in activeKeys }
            .forEach { ApiConfig.get().removeSource(it.key) }
        active.forEach { ApiConfig.get().upsertSource(toSourceBean(it)) }
    }

    /** openDetail 传的 sourceKey 可能是 instanceId，映射到注入站源的 vpm_ key。 */
    fun resolveSourceKey(key: String): String {
        if (key.startsWith("vpm_")) return key
        val source = sources.values.firstOrNull {
            it.instanceId == key || "${it.moduleId}/${it.instanceId}" == key
        } ?: return key
        return sourceKey(source)
    }

    /** vpm_ 站源 spider：按注册来源模块的 CrawlerEngine supports→create 分发。 */
    private fun createModuleSpider(sourceBean: SourceBean): Spider? {
        val source = sources.values.firstOrNull { sourceKey(it) == sourceBean.key } ?: return null
        val module = modules[source.moduleId]?.takeIf { it.enabled } ?: return null
        runCatching { ensureEntry(module) }
            .onFailure { Log.e(TAG, "engine ensureEntry ${module.manifest.id}", it) }
        val engine: CrawlerEngine = runCatching { module.entry?.engine() }
            .onFailure { Log.e(TAG, "engine() ${module.manifest.id}", it) }
            .getOrNull() ?: return null
        val request = SourceRequest(
            sourceBean.key, sourceBean.api, sourceBean.ext, sourceBean.jar,
            when {
                sourceBean.api.contains(".js") -> "js"
                sourceBean.api.contains(".py") -> "py"
                else -> ""
            },
        )
        val supported = runCatching { engine.supports(request) }
            .onFailure { Log.e(TAG, "engine supports ${module.manifest.id}", it) }
            .getOrDefault(false)
        if (!supported) return null
        val spider = runCatching { engine.create(request) }
            .onFailure { Log.e(TAG, "engine create ${module.manifest.id}", it) }
            .getOrNull() ?: return null
        spider.siteKey = sourceBean.key
        runCatching {
            spider.initApi(SpiderApi())
            appContext?.let { spider.init(it, sourceBean.ext) }
        }.onFailure { Log.e(TAG, "spider init ${module.manifest.id}", it) }
        return spider
    }

    private fun moduleForCaller(): VpmModule? {
        val stack = Thread.currentThread().stackTrace
        for (frame in stack) {
            val loader = runCatching { Class.forName(frame.className).classLoader }.getOrNull()
            modules.values.firstOrNull { it.classLoader === loader }?.let { return it }
        }
        return modules.values.singleOrNull { it.enabled }
    }

    private fun rootDir(): File = File(appContext!!.filesDir, "vpm/modules")
    private fun prefs(): SharedPreferences =
        appContext!!.getSharedPreferences("vpm_runtime", Context.MODE_PRIVATE)

    private fun bump() {
        _version.value += 1
    }

    // ---------- 已安装模块 ----------

    class VpmModule(
        val manifest: VpmPackage.Manifest,
        val dir: File,
        var enabled: Boolean,
        var everEnabled: Boolean,
        var pendingUpdateFrom: Int = 0,
    ) {
        @Volatile var entry: ModuleEntry? = null
        @Volatile var classLoader: ClassLoader? = null
        @Volatile var attached = false
        @Volatile var hostReadySent = false
        @Volatile var loadError: String = ""
        val lifecycleExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "vpm-lifecycle-${manifest.id}").apply { isDaemon = true }
        }
        @Volatile var tasks: VpmTasks? = null

        fun pkgDir(): File = File(dir, "pkg")
        fun dataDir(): File = File(dir, "data")
        fun archiveFile(): File = File(dir, "module.vpm")
        fun assetsDirectory(): File = File(pkgDir(), "assets")

        /** native 目录为激活包内 lib/<abi>（协议定义的包数据位置，恢复 1.0.41 前形态）。 */
        fun nativeDirectory(): File = File(pkgDir(), "lib/" + deviceAbiStatic())

        fun iconFile(): File? {
            if (manifest.icon.isEmpty() || manifest.icon.startsWith("http")) return null
            val file = File(pkgDir(), manifest.icon)
            return if (file.exists()) file else null
        }
    }

    private fun deviceAbiStatic(): String = deviceAbi

    fun installedModules(): List<VpmModule> =
        modules.values.sortedBy { it.manifest.name }

    fun module(id: String): VpmModule? = modules[id]

    fun registeredSources(): List<ModuleSource> = sources.values.sortedBy { it.name }

    private data class Meta(
        var enabled: Boolean = true,
        var everEnabled: Boolean = false,
        var pendingUpdateFrom: Int = 0,
        var fingerprint: String = "",
        var versionCode: Int = 0,
    )

    private fun loadInstalled() {
        val root = rootDir()
        root.mkdirs()
        // 处理上次含 native 更新的待切换包（重启后生效）
        root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val staged = File(dir, "staged")
            if (staged.exists()) {
                File(dir, "pkg").deleteRecursively()
                staged.renameTo(File(dir, "pkg"))
                File(dir, "staged.vpm").takeIf { it.exists() }
                    ?.renameTo(File(dir, "module.vpm"))
            }
        }
        root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            runCatching {
                val manifestFile = File(dir, "pkg/manifest.json")
                if (!manifestFile.exists()) return@runCatching
                val verified = VpmPackage.verify(
                    File(dir, "module.vpm"), Build.VERSION.SDK_INT, deviceAbi,
                )
                val meta = readMeta(dir)
                val module = VpmModule(
                    verified.manifest, dir, meta.enabled, meta.everEnabled, meta.pendingUpdateFrom,
                )
                modules[module.manifest.id] = module
            }.onFailure { Log.e(TAG, "load installed ${dir.name} failed", it) }
        }
        modules.values.filter { it.enabled }.forEach { activate(it, coldStart = true) }
    }

    private fun readMeta(dir: File): Meta {
        val file = File(dir, "meta.json")
        if (!file.exists()) return Meta()
        return runCatching {
            gson.fromJson(file.readText(), Meta::class.java) ?: Meta()
        }.getOrDefault(Meta())
    }

    private fun writeMeta(module: VpmModule) {
        val meta = Meta(
            enabled = module.enabled,
            everEnabled = module.everEnabled,
            pendingUpdateFrom = module.pendingUpdateFrom,
            fingerprint = module.manifest.fingerprint,
            versionCode = module.manifest.versionCode,
        )
        File(module.dir, "meta.json").writeText(gson.toJson(meta))
    }

    // ---------- 安装 / 更新 / 卸载 ----------

    sealed class InstallResult {
        data class NeedsConfirm(val verified: VpmPackage.Verified, val archive: File, val isUpdate: Boolean) : InstallResult()
        data class Done(val module: VpmModule, val needsRestart: Boolean) : InstallResult()
        data class Failed(val message: String) : InstallResult()
    }

    /** 第一步：校验包并做更新规则检查，返回待用户确认（展示发布者指纹）。 */
    fun inspect(archive: File): InstallResult {
        return try {
            val verified = VpmPackage.verify(archive, Build.VERSION.SDK_INT, deviceAbi)
            val existing = modules[verified.manifest.id]
            if (existing != null) {
                VpmPackage.checkUpdate(
                    verified.manifest,
                    existing.manifest.fingerprint,
                    existing.manifest.versionCode,
                )
            }
            InstallResult.NeedsConfirm(verified, archive, existing != null)
        } catch (error: Throwable) {
            InstallResult.Failed(error.message ?: "模块包校验失败")
        }
    }

    /** 第二步：用户确认指纹后真正安装。 */
    fun install(verified: VpmPackage.Verified, archive: File): InstallResult {
        val manifest = verified.manifest
        val existing = modules[manifest.id]
        val dir = File(rootDir(), manifest.id)
        return try {
            dir.mkdirs()
            val hasNative = verified.entries.keys.any { it.startsWith("lib/") }
            val needsRestart = existing?.entry != null && hasNative
            if (needsRestart) {
                val staged = File(dir, "staged")
                staged.deleteRecursively()
                VpmPackage.unpack(verified, staged)
                archive.copyTo(File(dir, "staged.vpm"), overwrite = true)
                existing.pendingUpdateFrom = existing.manifest.versionCode
                writeMeta(existing)
                bump()
                return InstallResult.Done(existing, needsRestart = true)
            }
            if (existing != null) {
                deactivate(existing, uninstall = false)
                existing.entry = null
                existing.classLoader = null
                existing.attached = false
                existing.hostReadySent = false
            }
            File(dir, "pkg").deleteRecursively()
            VpmPackage.unpack(verified, File(dir, "pkg"))
            archive.copyTo(File(dir, "module.vpm"), overwrite = true)
            val module = VpmModule(
                manifest, dir,
                enabled = existing?.enabled ?: true,
                everEnabled = existing?.everEnabled ?: false,
                pendingUpdateFrom = if (existing != null) existing.manifest.versionCode else 0,
            )
            modules[manifest.id] = module
            writeMeta(module)
            if (module.enabled) activate(module, coldStart = false)
            bump()
            InstallResult.Done(module, needsRestart = false)
        } catch (error: Throwable) {
            Log.e(TAG, "install ${manifest.id} failed", error)
            InstallResult.Failed(error.message ?: "安装失败")
        }
    }

    fun setEnabled(moduleId: String, enabled: Boolean) {
        val module = modules[moduleId] ?: return
        if (module.enabled == enabled) return
        module.enabled = enabled
        writeMeta(module)
        if (enabled) {
            activate(module, coldStart = false)
        } else {
            deactivate(module, uninstall = false)
        }
        syncSourcesToApiConfig()
        bump()
    }

    fun uninstall(moduleId: String) {
        val module = modules.remove(moduleId) ?: return
        deactivate(module, uninstall = true)
        // 卸载保留模块数据（data/），只删包与元数据
        File(module.dir, "pkg").deleteRecursively()
        File(module.dir, "module.vpm").delete()
        File(module.dir, "meta.json").delete()
        File(module.dir, "staged").deleteRecursively()
        File(module.dir, "staged.vpm").delete()
        sources.keys.removeAll { it.startsWith("$moduleId/") }
        syncSourcesToApiConfig()
        bump()
    }

    // ---------- 类加载与生命周期 ----------

    private fun activate(module: VpmModule, coldStart: Boolean) {
        module.lifecycleExecutor.execute {
            try {
                ensureEntry(module)
                val entry = module.entry ?: return@execute
                if (module.manifest.lifecycle) {
                    if (!module.everEnabled) {
                        runCatching { entry.onInstall() }
                            .onFailure { Log.e(TAG, "onInstall ${module.manifest.id}", it) }
                        module.everEnabled = true
                        writeMeta(module)
                    }
                    if (module.pendingUpdateFrom > 0) {
                        runCatching { entry.onUpdate(module.pendingUpdateFrom) }
                            .onFailure { Log.e(TAG, "onUpdate ${module.manifest.id}", it) }
                        module.pendingUpdateFrom = 0
                        writeMeta(module)
                    }
                    if (!coldStart) {
                        runCatching { entry.onEnable() }
                            .onFailure { Log.e(TAG, "onEnable ${module.manifest.id}", it) }
                    }
                }
                if (hostReady && !module.hostReadySent) {
                    module.hostReadySent = true
                    if (module.manifest.lifecycle) {
                        runCatching { entry.onHostReady() }
                            .onFailure { Log.e(TAG, "onHostReady ${module.manifest.id}", it) }
                        if (foreground) runCatching { entry.onHostForeground() }
                    }
                }
                bump()
            } catch (error: Throwable) {
                module.loadError = error.message ?: "模块加载失败"
                Log.e(TAG, "activate ${module.manifest.id} failed", error)
                bump()
            }
        }
    }

    private fun deactivate(module: VpmModule, uninstall: Boolean) {
        VpmVpnCoordinator.stopModule(module.manifest.id)
        VpmProxy.disconnect(module.manifest.id)
        module.lifecycleExecutor.execute {
            val entry = module.entry
            if (entry != null) {
                if (module.manifest.lifecycle) {
                    runCatching { entry.onDisable() }
                        .onFailure { Log.e(TAG, "onDisable ${module.manifest.id}", it) }
                    if (uninstall) {
                        runCatching { entry.onUninstall() }
                            .onFailure { Log.e(TAG, "onUninstall ${module.manifest.id}", it) }
                    }
                }
                runCatching { entry.stopProxy() }
                if (uninstall) runCatching { entry.close() }
            }
            module.tasks?.cancelAll()
            module.tasks = null
            module.hostReadySent = false
            bump()
        }
    }

    private fun ensureEntry(module: VpmModule) {
        if (module.entry != null) return
        val manifest = module.manifest
        if (manifest.entry.isEmpty()) return
        val dexFiles = listOf("classes.dex", "classes2.dex", "classes3.dex")
            .map { File(module.pkgDir(), it) }.filter { it.exists() }
        if (dexFiles.isEmpty()) throw IllegalStateException("模块缺 classes.dex")
        val optimized = File(module.dataDir(), "dexopt").apply { mkdirs() }
        val nativeDir = module.nativeDirectory()
        // ELF 架构校验 + nativeDependencies 顺序预加载共享库（跳过 PIE 可执行文件如内核）
        preloadNativeLibraries(module)
        val loader = VpmClassLoader(
            dexFiles.joinToString(File.pathSeparator) { it.absolutePath },
            optimized.absolutePath,
            if (nativeDir.exists()) nativeDir.absolutePath else null,
            VpmRuntime::class.java.classLoader!!,
        )
        module.classLoader = loader
        val entryClass = Class.forName(manifest.entry, true, loader)
        val entry = entryClass.getDeclaredConstructor().newInstance() as ModuleEntry
        module.entry = entry
        if (!module.attached) {
            module.attached = true
            entry.attach(VpmEnvironment(module))
        }
    }

    private fun preloadNativeLibraries(module: VpmModule) {
        val nativeDir = module.nativeDirectory()
        if (!nativeDir.exists()) return
        val libs = nativeDir.listFiles()?.filter { it.name.endsWith(".so") } ?: return
        val byName = libs.associateBy { it.name }
        val ordered = ArrayList<File>()
        val visited = HashSet<String>()
        fun visit(file: File) {
            if (!visited.add(file.name)) return
            val deps = module.manifest.nativeDependencies["lib/$deviceAbi/${file.name}"]
                ?: module.manifest.nativeDependencies[file.name]
                ?: emptyList()
            deps.forEach { dep ->
                byName[dep.substringAfterLast('/')] ?.let { visit(it) }
            }
            ordered.add(file)
        }
        libs.sortedBy { it.name }.forEach { visit(it) }
        for (lib in ordered) {
            val header = ByteArray(64)
            lib.inputStream().use { it.read(header) }
            val machine = VpmPackage.elfMachine(header)
            val expected = VpmPackage.expectedElfMachine(deviceAbi)
            if (machine != expected) {
                throw IllegalStateException("原生库 ${lib.name} 架构不符 e_machine=$machine")
            }
            if (isPieExecutable(lib)) continue
            // 按 nativeDependencies 顺序预加载共享库（恢复 1.0.45 前形态）
            System.load(lib.absolutePath)
            Log.i(TAG, "native lib preloaded ${lib.name}")
        }
    }

    /** PT_INTERP 段存在 = PIE 可执行文件（如 Mihomo 内核），不能 dlopen 预加载。 */
    private fun isPieExecutable(file: File): Boolean {
        return runCatching {
            val bytes = ByteArray(4096)
            val read = file.inputStream().use { it.read(bytes) }
            if (read < 64) return@runCatching false
            val is64 = bytes[4].toInt() == 2
            val phoff: Long
            val phentsize: Int
            val phnum: Int
            if (is64) {
                phoff = readLongLE(bytes, 32)
                phentsize = readShortLE(bytes, 54)
                phnum = readShortLE(bytes, 56)
            } else {
                phoff = readIntLE(bytes, 28).toLong()
                phentsize = readShortLE(bytes, 42)
                phnum = readShortLE(bytes, 44)
            }
            for (i in 0 until phnum) {
                val offset = (phoff + i * phentsize).toInt()
                if (offset + 4 > read) break
                if (readIntLE(bytes, offset) == 3) return@runCatching true // PT_INTERP
            }
            false
        }.getOrDefault(false)
    }

    private fun readShortLE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun readIntLE(bytes: ByteArray, offset: Int): Int =
        readShortLE(bytes, offset) or (readShortLE(bytes, offset + 2) shl 16)

    private fun readLongLE(bytes: ByteArray, offset: Int): Long =
        (readIntLE(bytes, offset).toLong() and 0xffffffffL) or
            (readIntLE(bytes, offset + 4).toLong() shl 32)

    /** 子优先类加载：SDK/Android/宿主公共类走父加载器，模块私有依赖优先自己包。 */
    class VpmClassLoader(
        dexPath: String,
        optimizedDirectory: String,
        librarySearchPath: String?,
        parent: ClassLoader,
    ) : DexClassLoader(dexPath, optimizedDirectory, librarySearchPath, parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            synchronized(this) {
                findLoadedClass(name)?.let {
                    if (resolve) resolveClass(it)
                    return it
                }
                if (!isHostClass(name)) {
                    runCatching { findClass(name) }.getOrNull()?.let {
                        if (resolve) resolveClass(it)
                        return it
                    }
                }
                return super.loadClass(name, resolve)
            }
        }

        private fun isHostClass(name: String): Boolean =
            name.startsWith("j$.") || name.startsWith("java.") || name.startsWith("javax.") ||
                name.startsWith("android.") || name.startsWith("androidx.") ||
                name.startsWith("kotlin.") || name.startsWith("kotlinx.") ||
                name.startsWith("org.json") ||
                name.startsWith("com.fongmi.vodplus.module.") ||
                name.startsWith("com.fongmi.legado.") ||
                name.startsWith("com.github.catvod.crawler.Spider") ||
                name.startsWith("com.github.tvbox.osc.mobile.vpm.") ||
                name.startsWith("com.github.tvbox.osc.mobile.bootstrap.") ||
                name.startsWith("com.github.tvbox.osc.mobile.extension.")
    }

    // ---------- 宿主事件 ----------

    fun onHostReady() {
        if (hostReady) return
        hostReady = true
        modules.values.filter { it.enabled }.forEach { module ->
            module.lifecycleExecutor.execute {
                runCatching { ensureEntry(module) }
                if (module.manifest.lifecycle && !module.hostReadySent) {
                    module.hostReadySent = true
                    runCatching { module.entry?.onHostReady() }
                        .onFailure { Log.e(TAG, "onHostReady ${module.manifest.id}", it) }
                    if (foreground) runCatching { module.entry?.onHostForeground() }
                }
            }
        }
    }

    fun onHostForeground() {
        if (foreground) return
        foreground = true
        modules.values.filter { it.enabled && it.manifest.lifecycle && it.hostReadySent }
            .forEach { module ->
                module.lifecycleExecutor.execute {
                    runCatching { module.entry?.onHostForeground() }
                }
            }
    }

    fun onHostBackground() {
        if (!foreground) return
        foreground = false
        modules.values.filter { it.enabled && it.manifest.lifecycle && it.hostReadySent }
            .forEach { module ->
                module.lifecycleExecutor.execute {
                    runCatching { module.entry?.onHostBackground() }
                }
            }
    }

    fun onTrimMemory(level: Int) {
        modules.values.filter { it.enabled && it.manifest.lifecycle }
            .forEach { module ->
                module.lifecycleExecutor.execute {
                    runCatching { module.entry?.onTrimMemory(level) }
                }
            }
    }

    fun isForeground(): Boolean = foreground

    // ---------- Tab ----------

    data class VpmTabInfo(val module: VpmModule, val tab: ModuleTab)

    fun tabs(): List<VpmTabInfo> {
        val result = ArrayList<VpmTabInfo>()
        for (module in installedModules()) {
            if (!module.enabled) continue
            val entry = module.entry ?: continue
            runCatching { entry.tabs() }.getOrDefault(emptyList()).forEach { tab ->
                result.add(VpmTabInfo(module, tab))
            }
        }
        return result
    }

    // ---------- 环境 / 宿主服务 ----------

    class VpmEnvironment(private val module: VpmModule) : ModuleEnvironment {
        override fun moduleId(): String = module.manifest.id
        override fun abi(): String = VpmRuntime.deviceAbi
        override fun context(): Context = android.view.ContextThemeWrapper(
            VpmModuleContext(VpmRuntime.appContext!!, module),
            com.github.tvbox.osc.mobile.R.style.VpmModuleTheme,
        )
        override fun assetsDirectory(): File = module.assetsDirectory()
        override fun nativeDirectory(): File = module.nativeDirectory()
        override fun dataDirectory(): File = module.dataDir().apply { mkdirs() }
        override fun archive(): File = module.archiveFile()
        override fun host(): HostServices = VpmHostServices(module)

        override fun supports(capability: String): Boolean = when (capability) {
            "lifecycle", "lifecycle.visibility", "tasks", "network.events",
            "vpn.restore", "page.toolbar", "page.edgeToEdge", "dialogs", "menus",
            // 二期核心真接：引擎站源注入 + PageHost.play 直链原生播放器
            "engine", "detail.playback" -> true
            else -> false
        }

        override fun tasks(): ModuleTasks {
            val existing = module.tasks
            if (existing != null && existing.isActive) return existing
            val created = VpmTasks(module)
            module.tasks = created
            return created
        }

        override fun vpn(): VpnRestore = VpmVpnRestore(module)
        override fun proxy(): ProxyHost {
            if (!module.manifest.hasKind("proxy")) {
                throw UnsupportedOperationException("模块未声明 proxy 能力")
            }
            return VpmProxy.hostFor(module)
        }
    }

    /** environment.context()：文件/缓存/SharedPreferences 按模块隔离。 */
    class VpmModuleContext(base: Context, private val module: VpmModule) : ContextWrapper(base) {
        override fun getFilesDir(): File = File(module.dataDir(), "files").apply { mkdirs() }
        override fun getCacheDir(): File = File(module.dataDir(), "cache").apply { mkdirs() }
        override fun getDir(name: String, mode: Int): File =
            File(module.dataDir(), "app_$name").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            baseContext.getSharedPreferences("vpm_${module.manifest.id}_$name", mode)
        override fun getClassLoader(): ClassLoader = module.classLoader ?: super.getClassLoader()
        override fun getAssets(): AssetManager {
            val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
            val addAssetPath = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
            addAssetPath.invoke(assets, module.archiveFile().absolutePath)
            return assets
        }
    }

    class VpmHostServices(private val module: VpmModule) : HostServices {
        override fun log(moduleId: String, message: String) {
            Log.i("VpmModule", "[$moduleId] $message")
        }

        override fun request(
            method: String, url: String,
            headers: Map<String, String>?, body: String?,
        ): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = method.ifBlank { "GET" }
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            headers?.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            connection.disconnect()
            return text
        }

        override fun registerSource(source: ModuleSource) {
            VpmRuntime.sources["${source.moduleId}/${source.instanceId}"] = source
            VpmRuntime.syncSourcesToApiConfig()
            VpmRuntime.bump()
        }

        override fun removeSource(moduleId: String, instanceId: String) {
            VpmRuntime.sources.remove("$moduleId/$instanceId")
            VpmRuntime.syncSourcesToApiConfig()
            VpmRuntime.bump()
        }

        override fun showModulePage(moduleId: String, route: String, instanceId: String) {
            VpmRuntime.mainHandler.post {
                VpmRuntime.navigator?.openModulePage(moduleId, route, instanceId)
            }
        }
    }

    // ---------- ModuleTasks ----------

    class VpmTasks(private val module: VpmModule) : ModuleTasks {
        @Volatile private var active = true
        private val futures = ConcurrentHashMap.newKeySet<Future<*>>()
        private val networkListeners = ConcurrentHashMap.newKeySet<Consumer<Boolean>>()

        override fun isActive(): Boolean = active

        override fun schedule(action: Runnable, delay: Long, unit: TimeUnit): ModuleTasks.Handle {
            checkActive()
            val future = scheduler.schedule({
                if (active) runCatching { action.run() }
                    .onFailure { Log.e(VpmRuntime.TAG, "task ${module.manifest.id}", it) }
            }, delay, unit)
            futures.add(future)
            return handle(future)
        }

        override fun scheduleAtFixedRate(
            action: Runnable, delay: Long, period: Long, unit: TimeUnit,
        ): ModuleTasks.Handle {
            checkActive()
            require(period > 0) { "period must be positive" }
            // fixedDelay 保证同一任务不重叠、错过周期合并
            val future = scheduler.scheduleWithFixedDelay({
                if (active) runCatching { action.run() }
                    .onFailure { Log.e(VpmRuntime.TAG, "periodic task ${module.manifest.id}", it) }
            }, delay, period, unit)
            futures.add(future)
            return handle(future)
        }

        override fun onNetworkChanged(listener: Consumer<Boolean>): ModuleTasks.Handle {
            checkActive()
            networkListeners.add(listener)
            VpmNetwork.subscribe(listener)
            return object : ModuleTasks.Handle {
                override fun cancel() {
                    networkListeners.remove(listener)
                    VpmNetwork.unsubscribe(listener)
                }
            }
        }

        override fun cancelAll() {
            active = false
            futures.forEach { it.cancel(true) }
            futures.clear()
            networkListeners.forEach { VpmNetwork.unsubscribe(it) }
            networkListeners.clear()
        }

        private fun checkActive() {
            if (!active) throw IllegalStateException("模块任务作用域已失效，请重新调用 env.tasks()")
        }

        private fun handle(future: ScheduledFuture<*>): ModuleTasks.Handle =
            object : ModuleTasks.Handle {
                override fun cancel() {
                    future.cancel(false)
                    futures.remove(future)
                }
            }

        companion object {
            private val scheduler = ScheduledThreadPoolExecutor(4) { runnable ->
                Thread(runnable, "vpm-tasks").apply { isDaemon = true }
            }
        }
    }

    object VpmNetwork {
        private val listeners = ConcurrentHashMap.newKeySet<Consumer<Boolean>>()
        @Volatile private var callback: ConnectivityManager.NetworkCallback? = null
        @Volatile private var available = false

        @Synchronized
        fun subscribe(listener: Consumer<Boolean>) {
            listeners.add(listener)
            ensureCallback()
            val current = available
            Thread { runCatching { listener.accept(current) } }.start()
        }

        @Synchronized
        fun unsubscribe(listener: Consumer<Boolean>) {
            listeners.remove(listener)
            if (listeners.isEmpty()) {
                callback?.let { cb ->
                    runCatching {
                        val manager = VpmRuntime.appContext?.getSystemService(ConnectivityManager::class.java)
                        manager?.unregisterNetworkCallback(cb)
                    }
                }
                callback = null
            }
        }

        private fun ensureCallback() {
            if (callback != null) return
            val manager = VpmRuntime.appContext?.getSystemService(ConnectivityManager::class.java) ?: return
            available = manager.activeNetwork?.let { network ->
                manager.getNetworkCapabilities(network)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            } ?: false
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = notifyListeners(true)
                override fun onLost(network: Network) = notifyListeners(false)
            }
            callback = cb
            runCatching {
                manager.registerNetworkCallback(
                    NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build(),
                    cb,
                )
            }
        }

        private fun notifyListeners(value: Boolean) {
            if (available == value) return
            available = value
            listeners.forEach { listener ->
                Thread { runCatching { listener.accept(value) } }.start()
            }
        }
    }

    // ---------- VPN 控制 / 恢复 ----------

    class VpmVpnControl(private val module: VpmModule) : VpnControl {
        override fun start(options: Bundle?, accepted: Consumer<Boolean>?) {
            val activity = VpmRuntime.navigator?.currentActivity()
            if (activity == null) {
                accepted?.accept(false)
                return
            }
            VpmVpnAuth.request(activity) { granted ->
                if (!granted) {
                    accepted?.accept(false)
                    return@request
                }
                VpmVpnCoordinator.start(
                    activity, module.manifest.id, module.manifest.name,
                    { module.entry?.createVpn() }, options ?: Bundle(),
                )
                accepted?.accept(true)
            }
        }

        override fun allowRestore(allow: Boolean): Boolean {
            // 仅可见页面响应用户操作时调用；宿主记录许可，返回 true 后模块再存偏好
            VpmRuntime.prefs().edit().putBoolean("vpn_restore_allow_${module.manifest.id}", allow).apply()
            return true
        }

        override fun stop() {
            // 主动断开取消本轮恢复意愿
            VpmRuntime.prefs().edit().remove("vpn_last_module").apply()
            VpmVpnCoordinator.stopModule(module.manifest.id)
        }

        override fun isRunning(): Boolean = VpmVpnCoordinator.isRunning(module.manifest.id)
    }

    class VpmVpnRestore(private val module: VpmModule) : VpnRestore {
        override fun isAuthorized(): Boolean =
            VpmRuntime.appContext?.let { VpmVpnService.isPrepared(it) } ?: false

        override fun isRunning(): Boolean = VpmVpnCoordinator.isRunning(module.manifest.id)

        override fun isAllowed(): Boolean {
            if (!module.enabled || !module.manifest.hasKind("vpn")) return false
            if (module.manifest.sdk < 12 || !module.manifest.lifecycle) return false
            if (!VpmRuntime.prefs().getBoolean("vpn_restore_allow_${module.manifest.id}", false)) return false
            if (VpmRuntime.prefs().getString("vpn_last_module", "") != module.manifest.id) return false
            return VpmRuntime.prefs().getString("vpn_last_fingerprint", "") == module.manifest.fingerprint
        }

        override fun restore(options: Bundle?): VpnRestore.Result {
            if (!isAllowed()) return VpnRestore.Result.DISABLED
            if (!isAuthorized()) return VpnRestore.Result.NOT_AUTHORIZED
            if (!VpmRuntime.foreground) return VpnRestore.Result.NOT_FOREGROUND
            if (VpmVpnCoordinator.isBusy()) return VpnRestore.Result.BUSY
            val context = VpmRuntime.appContext ?: return VpnRestore.Result.UNAVAILABLE
            VpmVpnCoordinator.start(
                context, module.manifest.id, module.manifest.name,
                { module.entry?.createVpn() }, options ?: Bundle(),
            )
            return VpnRestore.Result.ACCEPTED
        }

        override fun stop() = VpmVpnCoordinator.stopModule(module.manifest.id)
    }

    fun vpnControl(module: VpmModule): VpnControl = VpmVpnControl(module)
    fun environment(module: VpmModule): ModuleEnvironment = VpmEnvironment(module)
}
