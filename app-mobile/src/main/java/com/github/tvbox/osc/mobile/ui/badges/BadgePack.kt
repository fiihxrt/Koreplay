package com.github.tvbox.osc.mobile.ui.badges

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap
import com.orhanobut.hawk.Hawk
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** 一条徽章规则（Nuvio Fusion 格式：正则 + 图片）。 */
data class BadgeFilter(
    val id: String,
    val name: String,
    val pattern: String,
    val groupId: String,
    val image: String,
    val enabled: Boolean = true,
) {
    val regex: Regex? by lazy {
        runCatching {
            // Nuvio 正则带 (?i) 前缀；Kotlin Regex 直接支持内联标志
            Regex(pattern)
        }.getOrNull()
    }
}

data class BadgePackInfo(
    val id: String,
    val name: String,
    val subtitle: String,
    val builtin: Boolean,
    val sourceUrl: String = "",
)

data class LoadedBadgePack(
    val info: BadgePackInfo,
    val filters: List<BadgeFilter>,
)

/** 播放器真实流信息（轨道），补文件名里没有的规格。 */
data class BadgeStreamInfo(
    val resolution: String = "",   // 4K / 1080p / 720p
    val videoCodec: String = "",   // x265 / x264 / AV1
    val audioCodec: String = "",   // AAC / Atmos / TrueHD / DTS:X / DD+ ...
    val channels: String = "",     // 2.0 / 5.1 / 7.1
    val visual: String = "",       // Dolby Vision / HDR10+ / HDR10 / HDR / 10Bit
)

object BadgeStore {
    var enabled by mutableStateOf(Hawk.get("badge_enabled", true))
        private set
    var inPlayer by mutableStateOf(Hawk.get("badge_in_player", true))
        private set
    var followControls by mutableStateOf(Hawk.get("badge_follow_controls", false))
        private set
    // 只留刻字带彩（默认）+ 刻字白色；旧 Prism/Aurora 已删除，老设置自动切带彩
    var packId by mutableStateOf(
        Hawk.get("badge_pack_id", "engraved-color").let {
            if (it == "prism" || it == "aurora") "engraved-color" else it
        }
    )
        private set
    /** 双独立开关：左上规格徽章 / 右上平台 Logo，默认都开 */
    var showSpecs by mutableStateOf(Hawk.get("badge_show_specs", true))
        private set
    var showPlatform by mutableStateOf(Hawk.get("badge_show_platform", true))
        private set
    /** 自定义包增删后自增，设置页列表靠它刷新 */
    var revision by mutableIntStateOf(0)
        private set

    fun updateEnabled(v: Boolean) { enabled = v; Hawk.put("badge_enabled", v) }
    fun updateInPlayer(v: Boolean) { inPlayer = v; Hawk.put("badge_in_player", v) }
    fun updateFollowControls(v: Boolean) { followControls = v; Hawk.put("badge_follow_controls", v) }
    fun updatePackId(v: String) { packId = v; Hawk.put("badge_pack_id", v) }
    fun updateShowSpecs(v: Boolean) { showSpecs = v; Hawk.put("badge_show_specs", v) }
    fun updateShowPlatform(v: Boolean) { showPlatform = v; Hawk.put("badge_show_platform", v) }

    val builtins = listOf(
        BadgePackInfo("engraved-color", "刻字带彩", "透明描边彩字 · 官方平台角标 · GDriplay 自制", builtin = true),
        BadgePackInfo("engraved-white", "刻字白色", "透明描边白字 · 白色平台角标 · GDriplay 自制", builtin = true),
    )

    fun currentName(context: Context): String =
        list(context).firstOrNull { it.id == packId }?.name ?: builtins[0].name

    fun list(context: Context): List<BadgePackInfo> = builtins + customPacks(context)

    private fun customRoot(context: Context) = File(context.filesDir, "badge-packs")

    private fun customPacks(context: Context): List<BadgePackInfo> {
        val root = customRoot(context)
        val dirs = root.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val meta = File(dir, "meta.json")
            if (!meta.isFile) return@mapNotNull null
            runCatching {
                val o = JSONObject(meta.readText())
                BadgePackInfo(
                    id = dir.name,
                    name = o.optString("name").ifBlank { dir.name },
                    subtitle = o.optString("subtitle").ifBlank { "自定义徽章包" },
                    builtin = false,
                    sourceUrl = o.optString("sourceUrl"),
                )
            }.getOrNull()
        }.sortedBy { it.name }
    }

    private val packCache = HashMap<String, LoadedBadgePack>()

    fun load(context: Context, id: String): LoadedBadgePack? {
        packCache[id]?.let { return it }
        val info = list(context).firstOrNull { it.id == id } ?: return null
        val text = if (info.builtin) {
            readAsset(context, "badges/$id.json")?.toString(Charsets.UTF_8)
        } else {
            File(customRoot(context), "$id/pack.json").takeIf { it.isFile }?.readText()
        } ?: return null
        val filters = parseFilters(text)
        if (filters.isEmpty()) return null
        return LoadedBadgePack(info, filters).also { packCache[id] = it }
    }

    fun loadCurrent(context: Context): LoadedBadgePack? =
        load(context, packId) ?: load(context, "engraved-color")

    /** 内置包图片走挂载 assets（照 RatingMarks 写法），自定义包读本机文件。 */
    fun bitmap(context: Context, pack: LoadedBadgePack, filter: BadgeFilter): ImageBitmap? {
        val key = pack.info.id + "/" + filter.image
        bitmapCache[key]?.let { return it }
        val bytes = if (pack.info.builtin) {
            readAsset(context, "badges/${pack.info.id}/${filter.image}")
        } else {
            val f = File(customRoot(context), "${pack.info.id}/images/${filter.image}")
            if (f.isFile) f.readBytes() else null
        } ?: return null
        val bmp = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull() ?: return null
        bitmapCache[key] = bmp
        return bmp
    }

    private val bitmapCache = HashMap<String, ImageBitmap>()

    private fun readAsset(context: Context, path: String): ByteArray? {
        val mounted = CapabilityBootstrap.assets()
        val candidates = listOfNotNull(mounted, context.applicationContext.assets).distinct()
        for (assets in candidates) {
            val bytes = runCatching { assets.open(path).use { it.readBytes() } }.getOrNull()
            if (bytes != null) return bytes
        }
        return null
    }

    // ------------------------------------------------------------ 自定义包安装

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private fun download(url: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", "GDriplay").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("下载失败 HTTP ${resp.code()}")
            return resp.body()?.bytes() ?: throw IllegalStateException("下载内容为空")
        }
    }

    /** 粘贴链接安装：.zip 包或 Nuvio .json 包。失败抛异常，调用方 toast 真报错。 */
    fun installFromUrl(context: Context, url: String): BadgePackInfo {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            throw IllegalArgumentException("链接要以 http:// 或 https:// 开头")
        }
        val bytes = download(clean)
        return installBytes(context, bytes, sourceUrl = clean, fallbackName = nameFromUrl(clean))
    }

    fun installFromFile(context: Context, bytes: ByteArray, fileName: String): BadgePackInfo =
        installBytes(context, bytes, sourceUrl = "", fallbackName = fileName.substringBeforeLast('.'))

    fun update(context: Context, info: BadgePackInfo): BadgePackInfo {
        if (info.sourceUrl.isBlank()) throw IllegalStateException("这个包是文件导入的，没有更新地址")
        val bytes = download(info.sourceUrl)
        return installBytes(context, bytes, sourceUrl = info.sourceUrl, fallbackName = info.name, forceId = info.id)
    }

    fun delete(context: Context, info: BadgePackInfo) {
        if (info.builtin) return
        File(customRoot(context), info.id).deleteRecursively()
        packCache.remove(info.id)
        bitmapCache.keys.removeAll { it.startsWith(info.id + "/") }
        if (packId == info.id) updatePackId("engraved-color")
        revision++
    }

    private fun nameFromUrl(url: String): String =
        url.substringBefore('?').substringAfterLast('/').substringBeforeLast('.')
            .ifBlank { "自定义徽章包" }

    private fun installBytes(
        context: Context,
        bytes: ByteArray,
        sourceUrl: String,
        fallbackName: String,
        forceId: String? = null,
    ): BadgePackInfo {
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        val id = forceId ?: ("custom-" + sha1(sourceUrl.ifBlank { fallbackName + bytes.size }).take(10))
        val dir = File(customRoot(context), id)
        val imagesDir = File(dir, "images")
        // 先装到临时目录，全部成功再换上，失败不留半成品
        val tmp = File(customRoot(context), "$id.tmp")
        tmp.deleteRecursively()
        val tmpImages = File(tmp, "images").apply { mkdirs() }
        try {
            val jsonText: String
            if (isZip) {
                var manifest: String? = null
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name.substringAfterLast('/')
                        if (!entry.isDirectory && name.isNotBlank()) {
                            val data = zip.readBytes()
                            when {
                                name.equals("manifest.json", true) || (manifest == null && name.endsWith(".json", true)) ->
                                    manifest = data.toString(Charsets.UTF_8)
                                name.matches(Regex("(?i).*\\.(webp|png|jpg|jpeg|gif)$")) ->
                                    File(tmpImages, name).writeBytes(data)
                            }
                        }
                        entry = zip.nextEntry
                    }
                }
                jsonText = manifest ?: throw IllegalArgumentException("zip 里没有 manifest.json 徽章规则")
            } else {
                jsonText = bytes.toString(Charsets.UTF_8)
            }
            val root = runCatching { JSONObject(jsonText) }.getOrNull()
                ?: throw IllegalArgumentException("徽章包 JSON 解析失败")
            val filters = parseFilters(jsonText)
            if (filters.isEmpty()) throw IllegalArgumentException("徽章包里没有可用的徽章规则")
            // 图片：zip 里已有的用本地；json 包按 imageURL 下载缓存到本机
            val rewritten = JSONArray()
            var downloaded = 0
            for (f in filters) {
                val local = f.image.substringAfterLast('/').substringBefore('?')
                val target = File(tmpImages, local)
                if (!target.isFile && (f.image.startsWith("http://") || f.image.startsWith("https://"))) {
                    runCatching { target.writeBytes(download(f.image)); downloaded++ }
                }
                rewritten.put(
                    JSONObject()
                        .put("id", f.id).put("name", f.name).put("pattern", f.pattern)
                        .put("groupId", f.groupId).put("imageURL", local).put("isEnabled", f.enabled),
                )
            }
            val packJson = JSONObject()
                .put("groups", root.optJSONArray("groups") ?: JSONArray())
                .put("filters", rewritten)
            File(tmp, "pack.json").writeText(packJson.toString())
            val name = root.optString("name").ifBlank { root.optString("title") }.ifBlank { fallbackName }
            val author = root.optString("author")
            val version = root.optString("version")
            val subtitle = listOf("自定义", author, version.takeIf { it.isNotBlank() }?.let { "v$it" })
                .filter { !it.isNullOrBlank() }.joinToString(" · ")
            File(tmp, "meta.json").writeText(
                JSONObject().put("name", name).put("subtitle", subtitle).put("sourceUrl", sourceUrl).toString(),
            )
            dir.deleteRecursively()
            if (!tmp.renameTo(dir)) throw IllegalStateException("保存徽章包失败")
            packCache.remove(id)
            bitmapCache.keys.removeAll { it.startsWith(id + "/") }
            revision++
            return BadgePackInfo(id, name, subtitle, builtin = false, sourceUrl = sourceUrl)
        } catch (e: Exception) {
            tmp.deleteRecursively()
            throw e
        }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

    fun parseFilters(jsonText: String): List<BadgeFilter> {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("filters") ?: root.optJSONArray("badges") ?: return emptyList()
        val out = ArrayList<BadgeFilter>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val pattern = o.optString("pattern").ifBlank { o.optString("regex") }
            val name = o.optString("name")
            if (pattern.isBlank() || name.isBlank()) continue
            out.add(
                BadgeFilter(
                    id = o.optString("id").ifBlank { "f$i" },
                    name = name,
                    pattern = pattern,
                    groupId = o.optString("groupId").ifBlank { o.optString("group") },
                    image = o.optString("imageURL").ifBlank { o.optString("image") },
                    enabled = o.optBoolean("isEnabled", true),
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------ 匹配与排序

    /**
     * 分组簇：平台 ｜ 分辨率+片源+编码 ｜ 色彩+音频 ｜ 声道。
     * 文件名跑正则，真实流补/覆盖规格，同组只出最高档。
     */
    fun match(
        pack: LoadedBadgePack,
        fileText: String,
        stream: BadgeStreamInfo,
        includeProvider: Boolean = true,
    ): List<List<BadgeFilter>> {
        val byName = pack.filters.associateBy { it.name.lowercase() }
        fun named(name: String): BadgeFilter? = byName[name.lowercase()]
        // 文件名命中：按包内顺序（即优先级）每组取第一个
        val hitByGroup = LinkedHashMap<String, BadgeFilter>()
        val imaxHit = ArrayList<BadgeFilter>()
        for (f in pack.filters) {
            if (!f.enabled) continue
            val rx = f.regex ?: continue
            if (!rx.containsMatchIn(fileText)) continue
            if (f.name.startsWith("IMAX")) { imaxHit.add(f); continue }
            if (f.name == "SDR") continue
            if (f.groupId !in hitByGroup) hitByGroup[f.groupId] = f
        }
        fun group(id: String) = hitByGroup[id]
        // 真实流覆盖
        val resolution = named(stream.resolution) ?: group("gr")
        val quality = group("gq")
        val codec = named(stream.videoCodec) ?: group("gco")
        var visual = named(stream.visual) ?: group("gv")
        var audio = named(stream.audioCodec) ?: group("ga")
        // 组合徽章（Atmos + Vision 等）已含杜比视界，不再单独出 Visual
        if (audio != null && audio.name.contains("+ Vision")) {
            if (visual?.name == "Dolby Vision") visual = null
        } else if (visual?.name == "Dolby Vision" && audio != null) {
            // 文件名/流里两者都有时优先组合图
            named(audio.name + " + Vision")?.let { audio = it; visual = null }
        }
        val channels = named(stream.channels) ?: group("gc")
        val provider = if (includeProvider) group("gp") else null
        val clusters = listOf(
            listOfNotNull(provider),
            listOfNotNull(resolution, quality, codec),
            listOfNotNull(visual) + imaxHit.take(1) + listOfNotNull(audio),
            listOfNotNull(channels),
        ).filter { it.isNotEmpty() }
        // 去重保序
        val seen = HashSet<String>()
        return clusters.map { c -> c.filter { seen.add(it.id) } }.filter { it.isNotEmpty() }
    }
    // ------------------------------------------------------------ 平台角标

    /** 15 平台：canonical 名 -> 角标图 stem（官方 logo 原色透明图） */
    val platformStems = linkedMapOf(
        "Netflix" to "p-netflix", "Prime Video" to "p-prime", "Apple TV+" to "p-appletv",
        "Disney+" to "p-disney", "HBO Max" to "p-max", "Hulu" to "p-hulu",
        "Peacock" to "p-peacock", "Paramount+" to "p-paramount", "Crave" to "p-crave",
        "Crunchyroll" to "p-crunchyroll", "爱奇艺" to "p-iqiyi", "腾讯视频" to "p-tencent",
        "优酷" to "p-youku", "芒果TV" to "p-mango", "哔哩哔哩" to "p-bilibili",
    )

    private val platformAliases = listOf(
        "腾讯视频" to listOf("腾讯视频", "tencent video", "tencent", "wetv"),
        "爱奇艺" to listOf("爱奇艺", "iqiyi", "iQIYI"),
        "优酷" to listOf("优酷", "youku"),
        "芒果TV" to listOf("芒果tv", "芒果 TV", "mango tv", "mgtv", "湖南卫视"),
        "哔哩哔哩" to listOf("哔哩哔哩", "bilibili", "b站"),
        "Netflix" to listOf("netflix"),
        "Prime Video" to listOf("prime video", "amazon prime", "amazon"),
        "Apple TV+" to listOf("apple tv+", "apple tv", "appletv"),
        "Disney+" to listOf("disney+", "disney plus", "disney"),
        "HBO Max" to listOf("hbo max", "max", "hbo"),
        "Hulu" to listOf("hulu"),
        "Peacock" to listOf("peacock"),
        "Paramount+" to listOf("paramount+", "paramount plus", "paramount"),
        "Crave" to listOf("crave"),
        "Crunchyroll" to listOf("crunchyroll"),
    )

    /** 厂牌名（TMDB networks[0]）映射 15 平台，映射不上返回空。 */
    fun platformForStudio(studioName: String): String {
        val s = studioName.trim().lowercase()
        if (s.isEmpty()) return ""
        for ((canonical, aliases) in platformAliases) {
            if (aliases.any { it.lowercase() == s }) return canonical
        }
        for ((canonical, aliases) in platformAliases) {
            if (aliases.any { it.length >= 3 && s.contains(it.lowercase()) }) return canonical
        }
        return ""
    }

    /** 文件名正则命中的平台（厂牌没有时兜底）。 */
    fun platformForFileText(pack: LoadedBadgePack, fileText: String): String {
        for (f in pack.filters) {
            if (f.groupId != "gp" || !f.enabled) continue
            val rx = f.regex ?: continue
            if (rx.containsMatchIn(fileText)) return f.name
        }
        return ""
    }

    fun cornerBitmap(context: Context, canonical: String, white: Boolean = false): ImageBitmap? {
        val stem = platformStems[canonical] ?: return null
        val dir = if (white) "platform-corner-white" else "platform-corner"
        val key = "corner/$dir/$stem"
        bitmapCache[key]?.let { return it }
        val bytes = readAsset(context, "badges/$dir/$stem.webp") ?: return null
        val bmp = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull() ?: return null
        bitmapCache[key] = bmp
        return bmp
    }
}

@Composable
fun rememberBadgeBitmap(pack: LoadedBadgePack, filter: BadgeFilter): ImageBitmap? {
    val context = LocalContext.current
    return remember(pack.info.id, filter.id, BadgeStore.revision) {
        BadgeStore.bitmap(context, pack, filter)
    }
}
