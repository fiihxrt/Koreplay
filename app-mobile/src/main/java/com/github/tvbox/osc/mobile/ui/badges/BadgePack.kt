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
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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
    /** 自定义包图片的原始远程地址：本地没预下载时按需加载（Coil 缓存），不假图。 */
    val remoteImage: String = "",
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
    /** 安装结果说明（预下载/失败/按需数量），只在刚装完时有值。 */
    val installNote: String = "",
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
    // 内置两套「官方·白色/官方·彩色」各 84 条（规格/字幕/语言相同，平台角标白/彩）；
    // 老设置「官方」与旧彩色/白色/Prism/Aurora 自动落官方·白色
    var packId by mutableStateOf(
        Hawk.get("badge_pack_id", "official-white").let {
            if (it in setOf("official", "engraved-color", "engraved-white", "prism", "aurora")) "official-white" else it
        }
    )
        private set
    /** 双独立开关：左上规格徽章 / 右上平台 Logo，默认都开 */
    var showSpecs by mutableStateOf(Hawk.get("badge_show_specs", true))
        private set
    var showPlatform by mutableStateOf(Hawk.get("badge_show_platform", true))
        private set
    /** 字幕语言徽章开关（第六开关）：与规格/平台独立，默认开 */
    var showSubLang by mutableStateOf(Hawk.get("badge_show_sub_lang", true))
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
    fun updateShowSubLang(v: Boolean) { showSubLang = v; Hawk.put("badge_show_sub_lang", v) }

    val builtins = listOf(
        BadgePackInfo("official-white", "官方·白色", "官方标 84 个 · 平台白色带名角标 · 内置", builtin = true),
        BadgePackInfo("official-color", "官方·彩色", "官方标 84 个 · 平台彩色带名角标 · 内置", builtin = true),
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
        load(context, packId) ?: load(context, "official-white")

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

    /** 自定义包本地图片文件（预下载到的），没有返回 null，调用方改走 remoteImage 按需加载。 */
    fun imageFile(context: Context, pack: LoadedBadgePack, filter: BadgeFilter): File? {
        if (pack.info.builtin || filter.image.isBlank()) return null
        return File(customRoot(context), "${pack.info.id}/images/${filter.image}")
            .takeIf { it.isFile && it.length() > 0 }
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
        .callTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private fun download(url: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", "GDriplay").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("下载失败 HTTP ${resp.code()}")
            return resp.body()?.bytes() ?: throw IllegalStateException("下载内容为空")
        }
    }

    /** 粘贴链接安装：.zip 包或 Nuvio .json 包。失败抛异常，调用方 toast 真报错。 */
    fun installFromUrl(
        context: Context,
        url: String,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): BadgePackInfo {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            throw IllegalArgumentException("链接要以 http:// 或 https:// 开头")
        }
        if (isCancelled()) throw CancellationException("已取消安装")
        val bytes = download(clean)
        return installBytes(context, bytes, sourceUrl = clean, fallbackName = nameFromUrl(clean), onProgress = onProgress, isCancelled = isCancelled)
    }

    fun installFromFile(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): BadgePackInfo =
        installBytes(context, bytes, sourceUrl = "", fallbackName = fileName.substringBeforeLast('.'), onProgress = onProgress, isCancelled = isCancelled)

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
        if (packId == info.id) updatePackId("official-white")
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
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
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
            // 图片：zip 里已有的用本地。远程图只并行预下载播放器规格组（上限 160 张），
            // 其余保留远程地址按需加载（Coil 磁盘缓存）——上千张的包全量预下会卡死导入。
            if (isCancelled()) throw CancellationException("已取消安装")
            val rewritten = JSONArray()
            for (f in filters) {
                val remote = f.remoteImage.ifBlank {
                    f.image.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
                }
                rewritten.put(
                    JSONObject()
                        .put("id", f.id).put("name", f.name).put("pattern", f.pattern)
                        .put("groupId", f.groupId).put("imageURL", f.image)
                        .put("remoteImageURL", remote).put("isEnabled", f.enabled),
                )
            }
            val prefetch = filters
                .filter { canonicalGroup(it.groupId, it.name) in SPEC_GROUPS }
                .mapNotNull { f ->
                    val remote = f.remoteImage.ifBlank {
                        f.image.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
                    }
                    if (remote.isBlank() || f.image.isBlank()) null else remote to File(tmpImages, f.image)
                }
                .filter { !it.second.isFile }
                .distinctBy { it.first }
                .take(160)
            val deferred = filters.count { f ->
                val remote = f.remoteImage.ifBlank {
                    f.image.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
                }
                remote.isNotBlank() && !File(tmpImages, f.image).isFile &&
                    prefetch.none { it.first == remote }
            }
            var downloaded = 0
            var failed = 0
            if (prefetch.isNotEmpty()) {
                onProgress(0, prefetch.size)
                val pool = Executors.newFixedThreadPool(12)
                try {
                    val futures = prefetch.map { (remote, target) ->
                        pool.submit<Boolean> {
                            runCatching { target.writeBytes(download(remote)); true }.getOrDefault(false)
                        }
                    }
                    val deadline = System.currentTimeMillis() + 90_000
                    var done = 0
                    while (done < futures.size) {
                        if (isCancelled()) {
                            futures.forEach { it.cancel(true) }
                            throw CancellationException("已取消安装")
                        }
                        if (System.currentTimeMillis() > deadline) {
                            futures.forEach { if (!it.isDone) it.cancel(true) }
                            break
                        }
                        done = futures.count { it.isDone }
                        onProgress(done, futures.size)
                        if (done < futures.size) Thread.sleep(120)
                    }
                    for (fut in futures) {
                        if (fut.isDone && !fut.isCancelled && runCatching { fut.get() }.getOrDefault(false)) downloaded++
                        else failed++
                    }
                    onProgress(futures.size, futures.size)
                } finally {
                    pool.shutdownNow()
                    pool.awaitTermination(3, TimeUnit.SECONDS)
                }
            }
            val installNote = buildString {
                if (prefetch.isNotEmpty()) append("规格图预下载 $downloaded/${prefetch.size}")
                if (failed > 0) append(if (isEmpty()) "预下载失败 $failed 张" else "，失败 $failed 张")
                if (deferred > 0) append(if (isEmpty()) "其余 $deferred 张按需下载" else "，其余 $deferred 张按需下载")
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
            return BadgePackInfo(id, name, subtitle, builtin = false, sourceUrl = sourceUrl, installNote = installNote)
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
            val rawImage = o.optString("imageURL").ifBlank { o.optString("image") }
            val remote = o.optString("remoteImageURL").ifBlank {
                rawImage.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
            }
            out.add(
                BadgeFilter(
                    id = o.optString("id").ifBlank { "f$i" },
                    name = name,
                    pattern = pattern,
                    groupId = o.optString("groupId").ifBlank { o.optString("group") },
                    image = if (remote.isNotBlank() && rawImage == remote) {
                        rawImage.substringAfterLast('/').substringBefore('?')
                    } else rawImage,
                    enabled = o.optBoolean("isEnabled", true),
                    remoteImage = remote,
                ),
            )
        }
        return out
    }

    /** 播放器规格组（规范名）：预下载与播放器显示只认这几组，额外组只进预览。 */
    private val SPEC_GROUPS = setOf("gr", "gq", "gco", "gv", "ga", "gc", "gp", "subtitle", "language")

    /**
     * 第三方包分组名 → 内置规范组。eplayerx 这类包用 resolution/source/video-codec 等长名，
     * 不映射的话文件名命中会被 match() 全部漏掉。映射不上的（字幕/语言/厂牌/番号等）原样返回，
     * 播放器不显示、完整预览可见。
     */
    fun canonicalGroup(groupId: String, name: String = ""): String = when (groupId.lowercase()) {
        "gr", "resolution" -> "gr"
        "gq", "source", "quality" -> "gq"
        "gco", "video-codec", "codec" -> "gco"
        "gv", "video-tech", "visual", "dv-profile", "bit-depth", "hdr" -> "gv"
        "ga", "audio-tech", "audio", "audio-codec" -> "ga"
        "gc", "audio-channels", "channels" -> "gc"
        "gp", "provider", "platform", "streaming" -> "gp"
        "subtitle", "subtitles", "sub", "caption", "captions" -> "subtitle"
        "language", "lang", "audio-language", "dub", "dubbing" -> "language"
        // eplayerx 等包把平台混在制作组里：名字是平台才算平台组，其余制作组不上播放器
        "release-group", "release_group", "rg" ->
            if (platformCanonical(name).isNotEmpty()) "gp" else groupId
        else -> groupId
    }

    /** 平台名（中英别名）→ canonical 名，认不出返回空。 */
    fun platformCanonical(name: String): String {
        val n = name.trim().lowercase()
        if (n.isEmpty()) return ""
        for ((canonical, aliases) in platformAliases) {
            if (canonical.lowercase() == n || aliases.any { it.lowercase() == n }) return canonical
        }
        return ""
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
        includeSpecs: Boolean = true,
        includeSubLang: Boolean = true,
    ): List<List<BadgeFilter>> {
        val byName = pack.filters.associateBy { it.name.lowercase() }
        // 真实流规格名 → 第三方包徽章名别名（4K→4K Ultra HD、x265→HEVC、Atmos→Dolby Atmos…）
        val aliases = mapOf(
            "4k" to listOf("4k ultra hd", "2160p", "uhd"),
            "1080p" to listOf("1080p full hd", "full hd"),
            "720p" to listOf("720p hd"),
            "480p" to listOf("480p sd"),
            "x265" to listOf("hevc", "h.265", "h265"),
            "x264" to listOf("avc", "h.264", "h264"),
            "atmos" to listOf("dolby atmos"),
            "dd+" to listOf("dolby digital plus", "eac3", "ddp"),
            "dd" to listOf("dolby digital", "ac3"),
            "dts:x" to listOf("dts:x", "dtsx"),
            "dts-hd ma" to listOf("dts-hd master audio"),
            "8k" to listOf("8k"),
            "7.1" to listOf("7.1 audio"),
            "5.1" to listOf("5.1 audio"),
            "2.0" to listOf("2.0 audio", "stereo"),
            "10bit" to listOf("10-bit", "10 bit"),
            "remux" to listOf("remux"),
        )
        fun named(name: String): BadgeFilter? {
            if (name.isBlank()) return null
            byName[name.lowercase()]?.let { return it }
            for (alt in aliases[name.lowercase()].orEmpty()) byName[alt]?.let { return it }
            return null
        }
        // 文件名命中：按包内顺序（即优先级）每组取第一个
        val hitByGroup = LinkedHashMap<String, BadgeFilter>()
        val imaxHit = ArrayList<BadgeFilter>()
        // 字幕可出两个：字幕类型（中字/简中…）+ 封装方式（内封/内嵌/外挂）
        val subPackNames = setOf("内封", "内嵌", "外挂")
        for (f in pack.filters) {
            if (!f.enabled) continue
            val rx = f.regex ?: continue
            if (!rx.containsMatchIn(fileText)) continue
            if (f.name.startsWith("IMAX")) { imaxHit.add(f); continue }
            val cg = canonicalGroup(f.groupId, f.name)
            if (cg !in SPEC_GROUPS) continue // 厂牌/番号等额外组不上播放器，只进预览
            val key = if (cg == "subtitle" && f.name in subPackNames) "subtitle-pack" else cg
            if (key !in hitByGroup) hitByGroup[key] = f
            // 色深单独记一份：HDR + 10Bit 可以同排出现，不被 visual 组首个命中吃掉
            if ((f.groupId.equals("bit-depth", true) || f.name in setOf("12Bit", "10Bit", "8Bit")) && "bitdepth" !in hitByGroup) {
                hitByGroup["bitdepth"] = f
            }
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
        val bitDepth = group("bitdepth")?.takeIf { it.id != visual?.id }
        val provider = if (includeProvider) group("gp") else null
        // 一排：分辨率/片源/编码/色彩/音频/声道/字幕/语言（平台只在 includeProvider 时排头，播放器走右上角标不进排）
        val specRow = if (includeSpecs) {
            listOfNotNull(resolution, quality, codec, visual, bitDepth) +
                imaxHit.take(1) + listOfNotNull(audio, channels)
        } else emptyList()
        val subLangRow = if (includeSubLang) {
            listOfNotNull(group("subtitle"), group("subtitle-pack"), group("language"))
        } else emptyList()
        val clusters = listOf(listOfNotNull(provider) + specRow + subLangRow)
            .filter { it.isNotEmpty() }
        // 去重保序
        val seen = HashSet<String>()
        return clusters.map { c -> c.filter { seen.add(it.id) } }.filter { it.isNotEmpty() }
    }
    // ------------------------------------------------------------ 平台角标

    /** 15 平台：canonical 名 -> 带名角标图 stem（白/彩两套同名，目录按所选包分） */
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
            if (canonicalGroup(f.groupId, f.name) != "gp" || !f.enabled) continue
            val rx = f.regex ?: continue
            if (rx.containsMatchIn(fileText)) return platformCanonical(f.name).ifBlank { f.name }
        }
        return ""
    }

    /** 右上平台角标随所选内置包走白/彩；自定义包用白色带名角标。 */
    fun cornerBitmap(context: Context, canonical: String, packId: String = this.packId): ImageBitmap? {
        val stem = platformStems[canonical] ?: return null
        val dir = if (packId == "official-color") "official-color" else "official-white"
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
