package com.github.tvbox.osc.mobile.node

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * 配置中心存档。
 * 源侧自己把设置写进接口目录（wexfnwconfig.json / default.db.json），另存文件快照，仅在文件缺失时恢复；
 * queryProfile 返回空对象，不用旧 profile 覆盖接口自己保存的数据库。
 * 手动清空当前接口缓存时一并删除快照。
 */
object NodeProfileStore {
    private const val PROFILE_FILE = "profile.json"
    private const val DB_DIR = "db"

    private val dbFiles = listOf("wexfnwconfig.json", "default.db.json", "config.json", "index.config.js")

    private fun dir(context: Context, url: String): File =
        File(NodeJsApiStore.profileDir(context), NodeJsApiStore.md5(NodeJsApiStore.normalizeUrlForCache(url)))
            .apply { mkdirs() }

    fun load(context: Context, url: String): JsonObject? {
        if (url.isEmpty()) return null
        val file = File(dir(context, url), PROFILE_FILE)
        if (!file.exists()) return null
        return runCatching { JsonParser.parseString(file.readText()).asJsonObject }.getOrNull()
    }

    @Synchronized
    fun save(context: Context, url: String, profile: JsonObject) {
        if (url.isEmpty()) return
        val target = File(dir(context, url), PROFILE_FILE)
        val temp = File(target.parentFile, "$PROFILE_FILE.tmp")
        try {
            temp.writeText(profile.toString())
            if (!temp.renameTo(target)) {
                target.writeText(profile.toString())
                temp.delete()
            }
        } finally { temp.delete() }
    }

    private fun isValidJson(file: File): Boolean =
        file.exists() && file.length() > 0 &&
            runCatching { JsonParser.parseString(file.readText()) }.isSuccess

    /** 把源侧数据库文件复制一份，防止运行时目录被清掉后设置全丢 */
    @Synchronized
    fun snapshotDatabase(context: Context, url: String, runtimeDir: File) {
        if (url.isEmpty() || !runtimeDir.exists()) return
        val target = File(dir(context, url), DB_DIR).apply { mkdirs() }
        dbFiles.forEach { name ->
            val source = File(runtimeDir, name)
            // Never let a half-written/corrupt db overwrite the last good
            // snapshot — that snapshot is the settings recovery path.
            val usable = source.exists() && source.length() > 0 &&
                (!name.endsWith(".json") || isValidJson(source))
            if (usable) {
                runCatching {
                    val temp = File(target, "$name.tmp")
                    source.copyTo(temp, overwrite = true)
                    if (!temp.renameTo(File(target, name))) {
                        source.copyTo(File(target, name), overwrite = true)
                        temp.delete()
                    }
                }
            }
        }
    }

    /**
     * Newest valid snapshot of [name] across every interface profile.
     * Re-picking a local package on edit imports it under a fresh UUID
     * path, so the URL-keyed cache/profile dirs change and settings look
     * wiped; inheriting the most recent valid settings snapshot keeps
     * them. Only used when this interface has no usable db of its own.
     */
    private fun newestSnapshot(context: Context, name: String): File? =
        NodeJsApiStore.profileDir(context).listFiles()
            ?.map { File(File(it, DB_DIR), name) }
            ?.filter { isValidJson(it) }
            ?.maxByOrNull { it.lastModified() }

    /** 运行时目录里的库文件缺失/损坏（被清、半写）时用快照恢复，设置不丢 */
    @Synchronized
    fun restoreDatabaseIfMissing(context: Context, url: String, runtimeDir: File) {
        if (url.isEmpty()) return
        val backup = File(dir(context, url), DB_DIR)
        dbFiles.forEach { name ->
            val target = File(runtimeDir, name)
            val targetUsable = target.exists() && target.length() > 0 &&
                (!name.endsWith(".json") || isValidJson(target))
            if (targetUsable) return@forEach
            val own = File(backup, name)
            val source = when {
                own.exists() && own.length() > 0 &&
                    (!name.endsWith(".json") || isValidJson(own)) -> own
                name.endsWith(".json") -> newestSnapshot(context, name)
                else -> null
            } ?: return@forEach
            runCatching {
                if (target.exists() && target.length() > 0) {
                    // Keep the corrupt file for inspection, never delete it.
                    target.renameTo(File(runtimeDir, "$name.corrupt-${System.currentTimeMillis()}"))
                }
                val temp = File(runtimeDir, "$name.restore.tmp")
                source.copyTo(temp, overwrite = true)
                if (!temp.renameTo(target)) {
                    source.copyTo(target, overwrite = true)
                    temp.delete()
                }
            }
        }
        val local = File(runtimeDir, "wexfnwconfig.json")
        if (!local.exists()) {
            load(context, url)?.get("wexfnwconfig")?.takeIf { it.isJsonObject }?.let {
                NodeRuntimeFiles.atomicWrite(local, it.toString())
            }
        }
    }

    @Synchronized
    fun clear(context: Context, url: String) {
        if (url.isEmpty()) return
        if (!dir(context, url).deleteRecursively()) throw NodeServiceException("无法清空该接口配置快照")
    }
}
