package com.github.tvbox.osc.mobile.ui.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 离线下载：详情页合集行下载图标选集下载；网盘直链 Range 断点续传，
 * m3u8 分片顺序下载合并（含 AES-128 解密），进度/暂停/继续/删除，
 * 自定义存储位置（系统文件夹选择器，含 SD 卡），换位置旧文件仍可播可删。
 */

enum class DownloadStatus { Queued, Downloading, Paused, Done, Failed }

data class DownloadTask(
    val id: String,
    val title: String,
    val episodeName: String,
    val pic: String,
    val url: String,
    val headers: Map<String, String>,
    /** file:// 路径或 content:// SAF 文档 Uri */
    val fileUri: String,
    val fileName: String,
    /** 剧名文件夹 Uri（新任务有；旧任务为空，旧路径仍可播可删不迁移） */
    val folderUri: String = "",
    val isM3u8: Boolean,
    var status: DownloadStatus = DownloadStatus.Queued,
    var downloadedBytes: Long = 0L,
    var totalBytes: Long = 0L,
    /** m3u8 已完成分片数（断点续传跳过） */
    var segmentsDone: Int = 0,
    var segmentsTotal: Int = 0,
    var error: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    val progress: Float
        get() = when {
            status == DownloadStatus.Done -> 1f
            isM3u8 && segmentsTotal > 0 -> segmentsDone.toFloat() / segmentsTotal
            totalBytes > 0 -> (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            else -> 0f
        }
}

object OfflineDownloads {
    private const val KEY_TASKS = "offline_download_tasks"
    private const val KEY_TREE = "offline_download_tree_uri"
    private const val MAX_CONCURRENT = 2

    var tasks by mutableStateOf<List<DownloadTask>>(emptyList())
        private set
    var storageLabel by mutableStateOf("壳子文件夹（默认）")
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()
    private var appContext: Context? = null
    private var loaded = false

    fun init(context: Context) {
        appContext = context.applicationContext
        if (loaded) return
        loaded = true
        tasks = loadTasks().map {
            // 上次进程被杀时正在下的，标记暂停可继续
            if (it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued) {
                it.copy(status = DownloadStatus.Paused)
            } else it
        }
        storageLabel = treeUri()?.let { "自定义文件夹" } ?: "壳子文件夹（默认）"
    }

    private fun ctx(): Context = requireNotNull(appContext) { "OfflineDownloads 未初始化" }

    fun treeUri(): Uri? =
        runCatching { Hawk.get<String>(KEY_TREE, "") }.getOrDefault("")
            .takeIf { it.isNotBlank() }?.let { Uri.parse(it) }

    /** 自定义存储位置：系统文件夹选择器选任意位置（含 SD 卡），新下载存新处 */
    fun setTreeUri(uri: Uri?) {
        val context = ctx()
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            Hawk.put(KEY_TREE, uri.toString())
            storageLabel = "自定义文件夹"
        } else {
            Hawk.delete(KEY_TREE)
            storageLabel = "壳子文件夹（默认）"
        }
    }

    private fun defaultDir(): File {
        val context = ctx()
        val dir = context.getExternalFilesDir("downloads") ?: File(context.filesDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifBlank { "video" }

    private fun extensionOf(url: String, isM3u8: Boolean): String {
        if (isM3u8) return "ts"
        val path = runCatching { URI(url).path }.getOrDefault("")
        val ext = path.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("mp4", "mkv", "ts", "mov", "avi", "flv", "webm", "m4v", "mp3", "m4a")) ext else "mp4"
    }

    /** 建任务并开始下载；同名文件自动加序号不覆盖 */
    fun enqueue(
        title: String,
        episodeName: String,
        pic: String,
        url: String,
        headers: Map<String, String>,
    ): DownloadTask? {
        val context = ctx()
        val isM3u8 = url.contains(".m3u8", ignoreCase = true)
        val base = sanitize(if (episodeName.isBlank() || episodeName == title) title else "$title-$episodeName")
        val ext = extensionOf(url, isM3u8)
        var fileName = "$base.$ext"
        val tree = treeUri()
        val fileUri: String
        var folderUri = ""
        // 存储结构：先建剧名文件夹，文件放里面（自定义位置与默认位置一样）
        val folderName = sanitize(title)
        if (tree != null) {
            // SAF 自定义位置（含 SD 卡）：找/建剧名文件夹
            val folder = findOrCreateSafFolder(context, tree, folderName) ?: return null
            folderUri = folder.toString()
            var created: Uri? = null
            var attempt = 0
            while (created == null && attempt < 20) {
                attempt++
                val name = if (attempt == 1) fileName else "$base ($attempt).$ext"
                created = runCatching {
                    DocumentsContract.createDocument(
                        context.contentResolver, folder, "video/*", name,
                    )
                }.getOrNull()
                if (created != null) fileName = name
            }
            if (created == null) return null
            fileUri = created.toString()
        } else {
            val folder = File(defaultDir(), folderName)
            if (!folder.exists()) folder.mkdirs()
            folderUri = Uri.fromFile(folder).toString()
            var file = File(folder, fileName)
            var attempt = 1
            while (file.exists()) {
                attempt++
                fileName = "$base ($attempt).$ext"
                file = File(folder, fileName)
            }
            fileUri = Uri.fromFile(file).toString()
        }
        val task = DownloadTask(
            id = UUID.randomUUID().toString(),
            title = title, episodeName = episodeName, pic = pic,
            url = url, headers = headers, fileUri = fileUri, fileName = fileName,
            folderUri = folderUri, isM3u8 = isM3u8,
        )
        tasks = listOf(task) + tasks
        persist()
        pump()
        return task
    }

    fun pause(id: String) {
        jobs.remove(id)?.cancel()
        update(id) { it.copy(status = DownloadStatus.Paused) }
        pump()
    }

    fun resume(id: String) {
        update(id) { it.copy(status = DownloadStatus.Queued, error = "") }
        pump()
    }

    fun remove(id: String) {
        jobs.remove(id)?.cancel()
        val task = tasks.firstOrNull { it.id == id } ?: return
        deleteFile(task)
        tasks = tasks.filterNot { it.id == id }
        persist()
        pump()
    }

    /** SAF 里找同名剧名文件夹，没有就建（DocumentsContract 目录文档） */
    private fun findOrCreateSafFolder(context: Context, tree: Uri, folderName: String): Uri? {
        val resolver = context.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(tree)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeDocId)
        runCatching {
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null, null, null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1).orEmpty()
                    val mime = cursor.getString(2).orEmpty()
                    if (name == folderName &&
                        mime == DocumentsContract.Document.MIME_TYPE_DIR
                    ) {
                        return DocumentsContract.buildDocumentUriUsingTree(
                            tree, cursor.getString(0),
                        )
                    }
                }
            }
        }
        return runCatching {
            DocumentsContract.createDocument(
                resolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, treeDocId),
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName,
            )
        }.getOrNull()
    }

    /** 批量删除（二级多选）：连文件一起删 */
    fun removeMany(ids: Set<String>) {
        if (ids.isEmpty()) return
        ids.forEach { jobs.remove(it)?.cancel() }
        tasks.filter { it.id in ids }.forEach { deleteFile(it) }
        tasks = tasks.filterNot { it.id in ids }
        persist()
        pump()
    }

    /** 整部删除：该剧全部集连文件删，剧名文件夹空了连文件夹一起删 */
    fun removeGroup(title: String) {
        val group = tasks.filter { it.title == title }
        if (group.isEmpty()) return
        group.forEach { jobs.remove(it.id)?.cancel() }
        group.forEach { deleteFile(it) }
        // 文件夹清理：SAF 按 folderUri 删目录文档；本地删空目录（旧任务无 folderUri 时按父目录）
        group.map { it.folderUri }.filter { it.isNotBlank() }.distinct().forEach { folder ->
            runCatching {
                val uri = Uri.parse(folder)
                if (uri.scheme == "content") {
                    DocumentsContract.deleteDocument(ctx().contentResolver, uri)
                } else {
                    uri.path?.let { File(it).delete() } // 只删空目录，非空自动失败不误删
                }
            }
        }
        tasks = tasks.filterNot { it.title == title }
        persist()
        pump()
    }

    private fun deleteFile(task: DownloadTask) {
        val uri = Uri.parse(task.fileUri)
        runCatching {
            if (uri.scheme == "content") {
                DocumentsContract.deleteDocument(ctx().contentResolver, uri)
            } else {
                uri.path?.let { File(it).delete() }
            }
        }
    }

    /** 已用空间（所有任务文件实际大小） */
    fun usedBytes(): Long = tasks.sumOf { task ->
        val uri = Uri.parse(task.fileUri)
        runCatching {
            if (uri.scheme == "content") {
                ctx().contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            } else {
                uri.path?.let { File(it).length() } ?: 0L
            }
        }.getOrDefault(0L).coerceAtLeast(0L)
    }

    private fun update(id: String, change: (DownloadTask) -> DownloadTask) {
        tasks = tasks.map { if (it.id == id) change(it) else it }
        persist()
    }

    private fun pump() {
        val running = jobs.values.count { it.isActive }
        if (running >= MAX_CONCURRENT) return
        val next = tasks.firstOrNull { it.status == DownloadStatus.Queued } ?: return
        start(next)
        if (jobs.values.count { it.isActive } < MAX_CONCURRENT) pump()
    }

    private fun start(task: DownloadTask) {
        update(task.id) { it.copy(status = DownloadStatus.Downloading, error = "") }
        DownloadService.start(ctx())
        jobs[task.id] = scope.launch {
            try {
                val current = tasks.first { it.id == task.id }
                if (current.isM3u8) downloadM3u8(current) else downloadDirect(current)
                update(task.id) { it.copy(status = DownloadStatus.Done, error = "") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 暂停/删除走这里，状态已由 pause/remove 设置
            } catch (e: Exception) {
                update(task.id) {
                    it.copy(status = DownloadStatus.Failed, error = e.message ?: "下载失败")
                }
            } finally {
                jobs.remove(task.id)
                if (tasks.none { it.status == DownloadStatus.Downloading }) {
                    DownloadService.stop(ctx())
                }
                pump()
            }
        }
    }

    private fun openOutput(task: DownloadTask, append: Boolean): OutputStream {
        val uri = Uri.parse(task.fileUri)
        return if (uri.scheme == "content") {
            val resolver = ctx().contentResolver
            // SAF 追加写 "wa"，不支持的提供方回退截断重写
            (if (append) runCatching { resolver.openOutputStream(uri, "wa") }.getOrNull() else null)
                ?: resolver.openOutputStream(uri, "wt")
                ?: throw IllegalStateException("无法打开存储位置")
        } else {
            val file = File(requireNotNull(uri.path))
            file.parentFile?.mkdirs()
            FileOutputStream(file, append)
        }
    }

    private fun currentFileLength(task: DownloadTask): Long {
        val uri = Uri.parse(task.fileUri)
        return runCatching {
            if (uri.scheme == "content") {
                ctx().contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            } else {
                uri.path?.let { File(it).length() } ?: 0L
            }
        }.getOrDefault(0L).coerceAtLeast(0L)
    }

    private fun connect(url: String, headers: Map<String, String>, rangeFrom: Long = 0L): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        headers.forEach { (k, v) -> runCatching { conn.setRequestProperty(k, v) } }
        if (headers.keys.none { it.equals("User-Agent", true) }) {
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36",
            )
        }
        if (rangeFrom > 0) conn.setRequestProperty("Range", "bytes=$rangeFrom-")
        return conn
    }

    /** 网盘直链：Range 断点续传，服务器不支持 Range 时从头下 */
    private fun downloadDirect(task: DownloadTask) {
        var done = currentFileLength(task)
        val conn = connect(task.url, task.headers, done)
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("下载失败 HTTP $code（直链可能已过期，回详情重新下载）")
        }
        val append = code == 206 && done > 0
        if (!append) done = 0L
        val total = if (conn.contentLengthLong > 0) done + conn.contentLengthLong else task.totalBytes
        update(task.id) { it.copy(downloadedBytes = done, totalBytes = total) }
        conn.inputStream.use { input ->
            openOutput(task, append).use { output ->
                val buffer = ByteArray(256 * 1024)
                var lastPersist = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    val now = System.currentTimeMillis()
                    if (now - lastPersist > 800) {
                        lastPersist = now
                        val snapshot = done
                        update(task.id) { it.copy(downloadedBytes = snapshot) }
                    }
                }
            }
        }
        val finalDone = done
        update(task.id) {
            it.copy(downloadedBytes = finalDone, totalBytes = if (it.totalBytes > 0) it.totalBytes else finalDone)
        }
    }

    private fun fetchText(url: String, headers: Map<String, String>): String {
        val conn = connect(url, headers)
        if (conn.responseCode !in 200..299) {
            val code = conn.responseCode
            conn.disconnect()
            throw IllegalStateException("播放列表获取失败 HTTP $code")
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun resolveUrl(base: String, ref: String): String =
        runCatching { URI(base).resolve(ref).toString() }.getOrDefault(ref)

    /** m3u8：主列表选最高码率，分片顺序合并，AES-128 解密，断点跳过已下分片 */
    private fun downloadM3u8(task: DownloadTask) {
        var playlistUrl = task.url
        var text = fetchText(playlistUrl, task.headers)
        if (text.contains("#EXT-X-STREAM-INF")) {
            var bestBandwidth = -1L
            var bestUrl: String? = null
            val lines = text.lines()
            for (i in lines.indices) {
                val line = lines[i].trim()
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val bandwidth = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim()
                    if (next != null && bandwidth >= bestBandwidth) {
                        bestBandwidth = bandwidth
                        bestUrl = resolveUrl(playlistUrl, next)
                    }
                }
            }
            if (bestUrl != null) {
                playlistUrl = bestUrl
                text = fetchText(playlistUrl, task.headers)
            }
        }
        val segments = mutableListOf<String>()
        var keyUrl: String? = null
        var keyIv: ByteArray? = null
        var mediaSequence = 0L
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") ->
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                line.startsWith("#EXT-X-KEY:") -> {
                    if (line.contains("METHOD=AES-128")) {
                        keyUrl = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                            ?.let { resolveUrl(playlistUrl, it) }
                        keyIv = Regex("""IV=0x([0-9a-fA-F]+)""").find(line)?.groupValues?.get(1)
                            ?.let { hex ->
                                ByteArray(16) { idx ->
                                    hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
                                }
                            }
                    } else if (line.contains("METHOD=NONE")) {
                        keyUrl = null
                        keyIv = null
                    }
                }
                line.isNotBlank() && !line.startsWith("#") -> segments.add(resolveUrl(playlistUrl, line))
            }
        }
        if (segments.isEmpty()) throw IllegalStateException("播放列表没有分片")
        val keyBytes = keyUrl?.let { url ->
            val conn = connect(url, task.headers)
            if (conn.responseCode !in 200..299) throw IllegalStateException("解密密钥获取失败")
            conn.inputStream.use { it.readBytes() }
        }
        val startIndex = if (currentFileLength(task) > 0) task.segmentsDone.coerceIn(0, segments.size) else 0
        update(task.id) { it.copy(segmentsTotal = segments.size, segmentsDone = startIndex) }
        openOutput(task, append = startIndex > 0).use { output ->
            var bytes = currentFileLength(task)
            for (index in startIndex until segments.size) {
                val conn = connect(segments[index], task.headers)
                if (conn.responseCode !in 200..299) {
                    val code = conn.responseCode
                    conn.disconnect()
                    throw IllegalStateException("分片 ${index + 1}/${segments.size} 下载失败 HTTP $code")
                }
                var data = conn.inputStream.use { it.readBytes() }
                if (keyBytes != null) {
                    val iv = keyIv ?: ByteArray(16).also { ivBytes ->
                        var seq = mediaSequence + index
                        for (i in 15 downTo 0) {
                            ivBytes[i] = (seq and 0xff).toByte()
                            seq = seq shr 8
                        }
                    }
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
                    data = cipher.doFinal(data)
                }
                output.write(data)
                bytes += data.size
                val doneCount = index + 1
                val snapshotBytes = bytes
                if (doneCount % 5 == 0 || doneCount == segments.size) {
                    update(task.id) {
                        it.copy(segmentsDone = doneCount, downloadedBytes = snapshotBytes)
                    }
                }
            }
            update(task.id) { it.copy(downloadedBytes = bytes, totalBytes = bytes) }
        }
    }

    private fun persist() {
        runCatching {
            val array = JSONArray()
            tasks.forEach { task ->
                array.put(
                    JSONObject()
                        .put("id", task.id).put("title", task.title)
                        .put("episodeName", task.episodeName).put("pic", task.pic)
                        .put("url", task.url)
                        .put("headers", JSONObject(task.headers))
                        .put("fileUri", task.fileUri).put("fileName", task.fileName)
                        .put("folderUri", task.folderUri)
                        .put("isM3u8", task.isM3u8).put("status", task.status.name)
                        .put("downloadedBytes", task.downloadedBytes)
                        .put("totalBytes", task.totalBytes)
                        .put("segmentsDone", task.segmentsDone)
                        .put("segmentsTotal", task.segmentsTotal)
                        .put("error", task.error).put("createdAt", task.createdAt),
                )
            }
            Hawk.put(KEY_TASKS, array.toString())
        }
    }

    private fun loadTasks(): List<DownloadTask> {
        val raw = runCatching { Hawk.get<String>(KEY_TASKS, "") }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                val headersObj = obj.optJSONObject("headers") ?: JSONObject()
                val headers = mutableMapOf<String, String>()
                headersObj.keys().forEach { key -> headers[key] = headersObj.optString(key) }
                DownloadTask(
                    id = obj.optString("id"), title = obj.optString("title"),
                    episodeName = obj.optString("episodeName"), pic = obj.optString("pic"),
                    url = obj.optString("url"), headers = headers,
                    fileUri = obj.optString("fileUri"), fileName = obj.optString("fileName"),
                    folderUri = obj.optString("folderUri"),
                    isM3u8 = obj.optBoolean("isM3u8"),
                    status = runCatching {
                        DownloadStatus.valueOf(obj.optString("status"))
                    }.getOrDefault(DownloadStatus.Paused),
                    downloadedBytes = obj.optLong("downloadedBytes"),
                    totalBytes = obj.optLong("totalBytes"),
                    segmentsDone = obj.optInt("segmentsDone"),
                    segmentsTotal = obj.optInt("segmentsTotal"),
                    error = obj.optString("error"),
                    createdAt = obj.optLong("createdAt"),
                )
            }
        }.getOrDefault(emptyList())
    }
}

/** 下载前台服务：退桌面继续下，通知栏显示进度 */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "离线下载", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val active = OfflineDownloads.tasks.count { it.status == DownloadStatus.Downloading }
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("GDriplay 离线下载")
            .setContentText(if (active > 0) "正在下载 $active 个" else "下载中")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    companion object {
        private const val CHANNEL = "offline_download"
        private const val NOTIFICATION_ID = 4711

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, DownloadService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, DownloadService::class.java)) }
        }
    }
}
