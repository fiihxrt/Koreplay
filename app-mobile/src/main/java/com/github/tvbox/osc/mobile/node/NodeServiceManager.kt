package com.github.tvbox.osc.mobile.node

import android.content.Context
import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

/**
 * Node 服务管理器：整个进程只启动一次 libnode，跑 service_manager.cjs；
 * 每个爬虫包在独立 Worker Thread 里运行。确认端口冲突时才回收旧 Worker 并重试。
 */
object NodeServiceManager {
    private const val TAG = "NodeServiceManager"
    private const val SERVICE_ID = "nodejs_spider"

    /** 管理端口文件轮询（50ms × 300 = 15s） */
    private const val MANAGER_PORT_ATTEMPTS = 300
    private const val POLL_MS = 50L

    /** 直读 pack 条目的大小上限（npm.tgz 约 2.7MB，留足余量防异常条目撑内存） */
    private const val MAX_RECOVERED_ASSET_BYTES = 64L * 1024 * 1024

    data class ServiceInfo(
        val id: String,
        val port: Int,
        val status: String,
        val workingDir: String?,
        val lastError: String?,
        val startedAt: Long,
    )

    private val jsonMedia = MediaType.parse("application/json; charset=utf-8")!!

    private val controlClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val localClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** 下载 / 远程请求 */
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Volatile private var controlPort = 0
    private val startMutex = Mutex()
    private var managerDir: File? = null

    val isManagerRunning: Boolean get() = controlPort > 0
    private val controlBase: String get() = "http://127.0.0.1:$controlPort"

    fun managerDirPath(context: Context): File =
        File(context.filesDir, "node_service_manager").apply { mkdirs() }

    suspend fun ensureManagerStarted(context: Context) {
        startMutex.withLock {
            if (controlPort > 0 && health(controlPort)) return
            controlPort = 0
            startManager(context)
        }
    }

    private suspend fun startManager(context: Context) {
        val dir = managerDirPath(context)
        managerDir = dir
        copyAssetIfChanged(context, "nodejs/service_manager.cjs", File(dir, "service_manager.cjs"))
        copyAssetIfChanged(context, "nodejs/worker_entry.cjs", File(dir, "worker_entry.cjs"))
        copyAssetIfChanged(context, "nodejs/service-proxy.cjs", File(dir, "service-proxy.cjs"))
        val alreadyRunning = NodeRuntime.isRunning()
        if (!alreadyRunning) File(dir, "service_manager_port.txt").delete()

        val scriptDir = dir.absolutePath.replace('\\', '/')
        val scriptPath = "$scriptDir/service_manager.cjs"
        val code = buildString {
            append("const path = require('path');\n")
            append("const fs = require('fs');\n")
            append("const scriptDir = '").append(scriptDir.replace("'", "\\'")).append("';\n")
            append("try { process.chdir(scriptDir); } catch (e) { console.error('chdir failed:', e.message); }\n")
            append("global.__dirname = scriptDir;\n")
            append("try { require('").append(scriptPath.replace("'", "\\'")).append("'); }\n")
            append("catch (error) { console.error('service manager load failed:', error.message); }\n")
        }
        Log.i(TAG, "starting embedded node runtime")
        val rc = if (alreadyRunning) 0 else NodeRuntime.start(listOf("node", "-e", code))
        if (rc != 0) {
            throw NodeServiceException(NodeRuntime.describeCode(rc))
        }

        val portFile = File(dir, "service_manager_port.txt")
        var port = 0
        for (i in 0 until MANAGER_PORT_ATTEMPTS) {
            if (portFile.exists()) {
                val value = runCatching { portFile.readText().trim().toInt() }.getOrDefault(0)
                if (value > 0) {
                    port = value
                    if (health(value)) break
                }
            }
            if (i == MANAGER_PORT_ATTEMPTS - 1) break
            delay(POLL_MS)
        }
        if (port <= 0 || !health(port)) {
            throw NodeServiceException("Node 运行时启动失败（管理端口未就绪）")
        }
        controlPort = port
        Log.i(TAG, "manager ready on $controlPort")
    }

    /** 启动 / 重启 worker，返回端口（0 表示 worker 未及时上报，调用方继续探测） */
    suspend fun startService(
        context: Context,
        scriptPath: String,
        workingDir: String,
        env: Map<String, String>,
        id: String = SERVICE_ID,
    ): Int {
        ensureManagerStarted(context)
        val payload = JsonObject().apply {
            addProperty("id", id)
            addProperty("scriptPath", scriptPath)
            addProperty("workingDir", workingDir)
            add("env", com.google.gson.Gson().toJsonTree(env))
        }
        val request = Request.Builder()
            .url("$controlBase/start")
            .post(RequestBody.create(jsonMedia, payload.toString()))
            .build()
        controlClient.newCall(request).execute().use { response ->
            val text = response.body()?.string().orEmpty()
            val json = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            if (!response.isSuccessful || json?.get("success")?.asBoolean != true) {
                val error = json?.get("error")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: "HTTP ${response.code()}"
                throw NodeServiceException("启动 Node 服务失败：$error")
            }
            val port = json.get("port")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            if (port > 0) return port
        }
        return pollServicePort(id)
    }

    suspend fun stopService(id: String = SERVICE_ID) {
        if (controlPort <= 0) return
            val body = JsonObject().apply { addProperty("id", id) }
            val request = Request.Builder()
                .url("$controlBase/stop")
                .post(RequestBody.create(jsonMedia, body.toString()))
                .build()
            // Manager shutdown grace is 3.5s + up to 2.5s terminate; the
            // control call must outlast it or the caller retries while the
            // old worker still holds its ports.
            controlClient.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
                .newCall(request).execute().use { response ->
                val result = JsonParser.parseString(response.body()?.string().orEmpty()).asJsonObject
                if (!response.isSuccessful || result.get("success")?.asBoolean != true) {
                    throw NodeServiceException("停止 Node 服务失败：HTTP ${response.code()}")
                }
                Log.i(TAG, "stopService $id -> ${response.code()}")
            }
    }

    /**
     * 闲置常驻暂停/恢复：非当前常驻实例的后台定时器停住（数据保留内存，
     * 切回瞬间恢复不重启），当前接口全速。播放/请求连接期间创建的定时器
     * 在 worker 内豁免，切走不断播放。
     */
    suspend fun setServicePaused(id: String, paused: Boolean) {
        if (controlPort <= 0) return
        val body = JsonObject().apply { addProperty("id", id) }
        val request = Request.Builder()
            .url("$controlBase/${if (paused) "pause" else "resume"}")
            .post(RequestBody.create(jsonMedia, body.toString()))
            .build()
        localClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw NodeServiceException("${if (paused) "暂停" else "恢复"} Node 服务失败：HTTP ${response.code()}")
            }
            Log.i(TAG, "${if (paused) "pause" else "resume"}Service $id -> ${response.code()}")
        }
    }

    /** 停止除 keepId 外的所有 Worker，清理切换接口时遗留的端口占用。 */
    suspend fun stopOtherServices(keepId: String) {
        listServices()
            .map { it.id }
            .filter { it.isNotBlank() && it != keepId }
            .distinct()
            .forEach { id ->
                runCatching { stopService(id) }
                    .onFailure { Log.w(TAG, "stop stale service $id failed: ${it.message}") }
                runCatching { waitForWorkerStop(id) }
            }
    }

    suspend fun listServices(): List<ServiceInfo> {
        if (controlPort <= 0) return emptyList()
        return runCatching {
            val request = Request.Builder().url("$controlBase/list").get().build()
            localClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val root = JsonParser.parseString(response.body()?.string()).asJsonObject
                val array = root.getAsJsonArray("services") ?: return emptyList()
                array.mapNotNull { element ->
                    val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    ServiceInfo(
                        id = obj.get("id")?.asString.orEmpty(),
                        port = obj.get("port")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
                        status = obj.get("status")?.asString.orEmpty(),
                        workingDir = obj.get("workingDir")?.takeIf { it.isJsonPrimitive }?.asString,
                        lastError = obj.get("lastError")?.takeIf { it.isJsonPrimitive }?.asString,
                        startedAt = obj.get("startedAt")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0,
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun serviceStatus(id: String = SERVICE_ID): ServiceInfo? =
        listServices().firstOrNull { it.id == id }

    suspend fun getServicePort(id: String = SERVICE_ID): Int? =
        serviceStatus(id)?.takeIf { it.status == "running" && it.port > 0 }?.port

    suspend fun serviceLogs(id: String = SERVICE_ID, limit: Int = 200): List<String> {
        if (controlPort <= 0) return emptyList()
        return runCatching {
            val request = Request.Builder().url("$controlBase/logs?id=$id&limit=$limit").get().build()
            localClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val root = JsonParser.parseString(response.body()?.string()).asJsonObject
                root.getAsJsonArray("lines")?.map { it.asString } ?: emptyList()
            }
        }.getOrDefault(emptyList())
    }

    suspend fun health(): JsonObject? = if (controlPort <= 0) null else healthJson(controlPort)

    /** 管理器自己的日志（libnode 启动阶段的错误只能落在这里） */
    fun managerLog(context: Context, maxLines: Int = 80): List<String> {
        val file = File(managerDirPath(context), "manager.log")
        if (!file.exists()) return emptyList()
        return runCatching { file.readLines().takeLast(maxLines) }.getOrDefault(emptyList())
    }

    private fun health(port: Int): Boolean = healthJson(port) != null

    private fun healthJson(port: Int): JsonObject? {
        if (port <= 0) return null
        return runCatching {
            val request = Request.Builder().url("http://127.0.0.1:$port/health").get().build()
            localClient.newBuilder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .build()
                .newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return null
                    JsonParser.parseString(response.body()?.string()).asJsonObject
                }
        }.getOrNull()
    }

    private suspend fun pollServicePort(id: String): Int {
        repeat(50) {
            getServicePort(id)?.let { return it }
            delay(100)
        }
        return 0
    }

    /**
     * 读插件资产，兜底链：assets.open → 已有非空副本（返回 null 表示保留副本）
     * → [recoverAsset] 重挂当前插件 asset pack 重试 / 直读磁盘 pack 条目。
     * 运行中更新插件未重启时启动时挂载的 asset pack 失效，assets.open 会抛
     * FileNotFoundException（message 只有路径）；新实例目录没有已有副本时
     * 靠 recover 兜住，不让一次挂载失效打失败接口切换。全落空才抛人话错误。
     */
    internal fun readAssetOrKeepExisting(
        assetPath: String,
        target: File,
        openAsset: () -> ByteArray,
        recoverAsset: (() -> ByteArray?)? = null,
    ): ByteArray? {
        val bytes = runCatching { openAsset() }.getOrNull()
        if (bytes != null && bytes.isNotEmpty()) return bytes
        if (target.isFile && target.length() > 0) return null
        val recovered = recoverAsset?.let { runCatching { it() }.getOrNull() }
        if (recovered != null && recovered.isNotEmpty()) return recovered
        throw NodeServiceException("Node 运行时插件文件读不到，请重启应用后再切接口")
    }

    /**
     * 资产挂载失效时的恢复读取：先把磁盘上当前已安装插件的 asset pack
     * 重新 addAssetPath 挂到 Application AssetManager 上重试 open（启动时
     * CapabilityBootstrap.mountAssets 只挂一次，运行中更新插件后挂载指向
     * 旧 pack）；仍读不到就直接从 pack 文件（zip）里读 assets/<path> 条目，
     * 不依赖 AssetManager。pack 位置与 bootstrap 的启动缓存一致：
     * noBackupFilesDir/capabilities/plugin-v2/cache/<插件>-<abi>/assets.zip。
     */
    fun recoverAssetBytes(context: Context, assetPath: String): ByteArray? {
        val appContext = context.applicationContext
        val packs = assetPackFiles(appContext)
        if (packs.isEmpty()) return null
        remountAssetPacks(appContext, packs)
        runCatching { appContext.assets.open(assetPath).use { it.readBytes() } }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                Log.w(TAG, "asset $assetPath recovered by remounting plugin asset pack")
                return it
            }
        return readAssetFromPacks(packs, assetPath)?.also {
            Log.w(TAG, "asset $assetPath recovered from on-disk plugin asset pack (${it.size} bytes)")
        }
    }

    /** 磁盘上已安装插件的 asset pack，node 插件优先（nodejs/* 资产只在它里面）。 */
    internal fun assetPackFiles(context: Context): List<File> {
        val cacheRoot = File(context.noBackupFilesDir, "capabilities/plugin-v2/cache")
        val packs = cacheRoot.listFiles { file -> file.isDirectory }
            ?.map { File(it, "assets.zip") }
            ?.filter { it.isFile && it.length() > 0 }
            .orEmpty()
        return packs.sortedWith(compareBy({ !it.parentFile.name.startsWith("node-") }, { it.parentFile.name }))
    }

    private fun remountAssetPacks(context: Context, packs: List<File>) {
        val addPath = runCatching {
            android.content.res.AssetManager::class.java.getMethod("addAssetPath", String::class.java)
        }.getOrNull() ?: return
        for (pack in packs) {
            runCatching { addPath.invoke(context.assets, pack.absolutePath) }
                .onFailure { Log.w(TAG, "remount asset pack failed ${pack.parentFile.name}: ${it.message}") }
        }
    }

    /** 直接从 asset pack（zip）读条目，绕开失效的 AssetManager 挂载。 */
    internal fun readAssetFromPacks(packs: List<File>, assetPath: String): ByteArray? {
        for (pack in packs) {
            val bytes = runCatching {
                ZipFile(pack).use { zip ->
                    val entry = zip.getEntry("assets/$assetPath") ?: zip.getEntry(assetPath)
                        ?: return@use null
                    if (entry.size > MAX_RECOVERED_ASSET_BYTES) return@use null
                    zip.getInputStream(entry).use { it.readBytes() }
                }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) return bytes
        }
        return null
    }

    /** 资产只在内容变化时写盘 */
    fun copyAssetIfChanged(context: Context, assetPath: String, target: File) {
        val bytes = readAssetOrKeepExisting(
            assetPath,
            target,
            { context.applicationContext.assets.open(assetPath).use { it.readBytes() } },
            { recoverAssetBytes(context, assetPath) },
        )
        if (bytes == null) {
            Log.w(TAG, "asset $assetPath unreadable, keeping existing ${target.name} (${target.length()} bytes)")
            return
        }
        if (target.exists() && target.length() == bytes.size.toLong() && target.readBytes().contentEquals(bytes)) return
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            target.writeBytes(bytes)
            temp.delete()
        }
        Log.i(TAG, "asset $assetPath updated (${bytes.size} bytes)")
    }

    suspend fun waitForWorkerStop(id: String = SERVICE_ID) {
        // 'shutdown' only means termination was requested; the worker may
        // still hold its ports. Wait for a terminal status (or removal).
        repeat(60) {
            val info = serviceStatus(id)
            if (info == null || info.status == "stopped" || info.status == "error" ||
                info.status == "not-running"
            ) return
            delay(100)
        }
        Log.w(TAG, "waitForWorkerStop $id timed out, status=${serviceStatus(id)?.status}")
    }

    fun isConnectionRefused(error: Throwable): Boolean =
        error is IOException && (error.message?.contains("refused") == true ||
            error.message?.contains("Failed to connect") == true)
}

class NodeServiceException(message: String) : Exception(message)
