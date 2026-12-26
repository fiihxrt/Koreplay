package com.github.tvbox.osc.mobile.ui.aisleep

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.home.HubAiStore
import com.github.tvbox.osc.mobile.ui.home.hubAiChat
import com.github.tvbox.osc.mobile.ui.home.parseHubAiPicks
import com.orhanobut.hawk.Hawk
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * AI陪睡（Kimura 2026-12-26 定规格）：
 * 影视陪睡默认国外源（电影→欧美、电视剧→美剧、动漫→日漫），只有明说国产才找国产；
 * 听书陪睡走 GD听书同源酷我听书真人声音，不用系统 TTS 读故事。
 * 自动听视频 + 后台播放，播完停不连播（PlayerSession 陪睡钩子）。
 */

enum class ElfKind(val label: String) {
    Sheep("小羊精灵"),
    Girl("小女孩精灵"),
    Off("关闭"),
}

enum class SleepKind(val label: String) {
    Movie("电影"),
    Tv("电视剧"),
    Anime("动漫"),
    Audiobook("听书"),
}

data class SleepIntent(
    val kind: SleepKind,
    /** true = 用户明说国产；默认 false 走国外源 */
    val domestic: Boolean,
    /** 用户话里剩下的具体要求/关键词（听书搜故事、影视给大模型参考） */
    val keyword: String,
    /** 用户明说的站源名（如「站源我的鸭鸭」）；空 = 没指定，跨源搜 */
    val sourceName: String = "",
) {
    /** 推荐地区口径：默认国外，明说国产才国产 */
    val regionLabel: String
        get() = when {
            domestic -> "国产"
            kind == SleepKind.Movie -> "欧美"
            kind == SleepKind.Tv -> "美剧"
            kind == SleepKind.Anime -> "日漫"
            else -> "听书"
        }
}

/** 解析陪睡指令：类型 + 是否明说国产 + 剩余关键词。纯函数，可桩测。 */
fun parseSleepIntent(raw: String): SleepIntent {
    val text = raw.trim()
    // 指定站源：「站源我的鸭鸭」「在我的鸭鸭里找」「用木偶」——明说就只在该源找
    val sourceName = extractSleepSourceName(text)
    val domestic = listOf("国产", "国内", "国剧", "中国").any { text.contains(it) }
    val kind = when {
        listOf("听书", "有声书", "有声", "讲个故事", "讲故事", "睡前故事", "听故事", "听小说", "小说", "故事")
            .any { text.contains(it) } -> SleepKind.Audiobook
        listOf("动漫", "日漫", "动画", "番剧", "追番").any { text.contains(it) } -> SleepKind.Anime
        listOf("电视剧", "美剧", "韩剧", "英剧", "剧集", "国产剧", "国剧", "追剧")
            .any { text.contains(it) } -> SleepKind.Tv
        else -> SleepKind.Movie
    }
    var keyword = text
    if (sourceName.isNotBlank()) {
        keyword = keyword.replace("站源$sourceName", " ").replace(sourceName, " ")
    }
    listOf(
        "站源", "在里面找", "里面找",
        "推荐一部", "推荐一个", "推荐", "找一部", "找一个", "来一部", "来一个", "放一部", "播一部",
        "陪睡", "睡前", "我想", "我要", "帮我", "给我", "请", "一部", "一个", "的",
        "电影", "电视剧", "动漫", "日漫", "美剧", "韩剧", "国产剧", "国产", "欧美", "听书",
        "讲个故事", "讲故事", "听故事", "故事", "后台播放", "后台听", "后台",
    ).forEach { keyword = keyword.replace(it, " ") }
    keyword = keyword.replace(Regex("\\s+"), " ").trim(' ', '，', '。', '、')
    return SleepIntent(kind, domestic, keyword, sourceName)
}

/**
 * 抽指定站源名：先认已知别名（我的鸭鸭最常用），再认「站源X / 在X里 / 用X」句式。
 * 抽不到返回空（跨源搜）。纯函数，可桩测。
 */
fun extractSleepSourceName(text: String): String {
    val aliases = listOf(
        "我的鸭鸭", "鸭鸭影视", "GDrile热播", "热播", "木偶", "玩偶", "蜡笔", "闪电",
        "多多", "欧歌", "花卷", "蜗牛", "人人", "观影", "红果", "哔哩",
    )
    // 明说站源语境才认别名，避免片名里带词误判
    val hasSourceContext = listOf("站源", "在", "用", "从", "里找", "里面").any { text.contains(it) }
    if (hasSourceContext) {
        aliases.firstOrNull { text.contains(it) }?.let { return it }
    }
    val patterns = listOf(
        Regex("站源[：:\\s]*([^\\s，,。；;]+)"),
        Regex("在([^\\s，,。；;]{2,10}?)(?:里|里面|中)(?:找|搜|播|放)?"),
        Regex("用([^\\s，,。；;]{2,10}?)(?:找|搜|播|放)"),
    )
    for (pattern in patterns) {
        val hit = pattern.find(text)?.groupValues?.get(1)?.trim().orEmpty()
        if (hit.isNotBlank() && hit !in listOf("站源", "里面", "这里")) return hit
    }
    return ""
}

object AiSleepStore {
    private const val KEY_ELF = "ai_sleep_elf"
    private const val KEY_ENABLED = "ai_sleep_enabled"
    private const val KEY_POS_X = "ai_sleep_elf_x"
    private const val KEY_POS_Y = "ai_sleep_elf_y"

    /** 3D精灵选择：小羊 / 小女孩 / 关闭，自由切换，持久化 */
    var elf by mutableStateOf(
        runCatching { ElfKind.valueOf(Hawk.get<String>(KEY_ELF, ElfKind.Sheep.name)) }
            .getOrDefault(ElfKind.Sheep),
    )
        private set

    fun chooseElf(kind: ElfKind) {
        elf = kind
        runCatching { Hawk.put(KEY_ELF, kind.name) }
    }

    /** AI陪睡总开关（AI大模型设置页「陪睡」分区） */
    var enabled by mutableStateOf(runCatching { Hawk.get<Boolean>(KEY_ENABLED, true) }.getOrDefault(true))
        private set

    fun chooseEnabled(value: Boolean) {
        enabled = value
        runCatching { Hawk.put(KEY_ENABLED, value) }
        if (!value) {
            armedTitle = ""
            playingTitle = ""
        }
    }

    /** 精灵拖动位置（屏幕比例 0..1），持久化 */
    var posX by mutableStateOf(runCatching { Hawk.get<Float>(KEY_POS_X, 0.86f) }.getOrDefault(0.86f))
        private set
    var posY by mutableStateOf(runCatching { Hawk.get<Float>(KEY_POS_Y, 0.72f) }.getOrDefault(0.72f))
        private set

    fun savePos(x: Float, y: Float) {
        posX = x.coerceIn(0f, 1f)
        posY = y.coerceIn(0f, 1f)
        runCatching {
            Hawk.put(KEY_POS_X, posX)
            Hawk.put(KEY_POS_Y, posY)
        }
    }

    /** 已下令陪睡、等播放器起播的片名；起播时 PlayerSession 消费 */
    @Volatile
    var armedTitle: String = ""
        private set

    /** 正在陪睡播放的片名（精灵闭眼睡觉态）；空 = 没在陪睡 */
    var playingTitle by mutableStateOf("")
        private set

    fun arm(title: String) {
        armedTitle = title
    }

    fun clearArm() {
        armedTitle = ""
    }

    /**
     * 播放器起播时问一次：有陪睡下令就接管这一播（听视频+后台+播完停）。
     * 只接管下令后的第一播，普通点播不受影响。
     */
    fun consumeArmForPlay(): Boolean {
        if (armedTitle.isBlank()) return false
        playingTitle = armedTitle
        armedTitle = ""
        return true
    }

    /** 陪睡播完/被停：精灵醒过来 */
    fun finished() {
        playingTitle = ""
        armedTitle = ""
    }

    /** 正在陪睡的播放器注册的停止回调（影视 PlayerSession / 听书 AiSleepAudio） */
    @Volatile
    private var stopper: (() -> Unit)? = null

    fun registerStopper(stop: () -> Unit) {
        stopper = stop
    }

    fun clearStopper(stop: (() -> Unit)? = null) {
        if (stop == null || stopper === stop) stopper = null
    }

    /**
     * 停止陪睡：立刻停播（影视/听书都停）、清陪睡状态、精灵退出睡觉态。
     * 上次陪睡记录保留，「继续陪睡」还能续。
     */
    fun requestStop() {
        val stop = stopper
        stopper = null
        runCatching { stop?.invoke() }
        finished()
    }

    /** 上次陪睡（继续陪睡优先续这个；播完清掉） */
    data class LastSleep(
        val kind: SleepKind,
        val title: String,
        val sourceKey: String = "",
        val vodId: String = "",
        val pic: String = "",
        val audioUrl: String = "",
        val episodeName: String = "",
        val cover: String = "",
        val positionMs: Long = 0L,
    )

    private const val KEY_LAST = "ai_sleep_last"
    private var lastPosSavedAt = 0L

    fun saveLastSleep(last: LastSleep) {
        runCatching {
            Hawk.put(
                KEY_LAST,
                listOf(
                    last.kind.name, last.title, last.sourceKey, last.vodId, last.pic,
                    last.audioUrl, last.episodeName, last.cover, last.positionMs.toString(),
                ).joinToString("\u0001"),
            )
        }
    }

    fun lastSleep(): LastSleep? {
        val raw = runCatching { Hawk.get<String>(KEY_LAST, "") }.getOrDefault("")
        if (raw.isBlank()) return null
        val parts = raw.split("\u0001")
        if (parts.size < 9) return null
        val kind = runCatching { SleepKind.valueOf(parts[0]) }.getOrNull() ?: return null
        if (parts[1].isBlank()) return null
        return LastSleep(
            kind = kind, title = parts[1], sourceKey = parts[2], vodId = parts[3],
            pic = parts[4], audioUrl = parts[5], episodeName = parts[6], cover = parts[7],
            positionMs = parts[8].toLongOrNull() ?: 0L,
        )
    }

    /** 陪睡播放中节流存进度（10 秒一次），继续陪睡从这里续 */
    fun updateLastPosition(positionMs: Long) {
        val now = System.currentTimeMillis()
        if (now - lastPosSavedAt < 10_000L) return
        lastPosSavedAt = now
        val last = lastSleep() ?: return
        saveLastSleep(last.copy(positionMs = positionMs))
    }

    /** 陪睡播完：清上次记录，继续陪睡改走最近观看 */
    fun finishLastSleep() {
        runCatching { Hawk.delete(KEY_LAST) }
        finished()
    }
}

/**
 * 陪睡候选片名：配了大模型走大模型（AI总开关关了不调），
 * 没配走 TMDB discover 真数据按地区口径挑，不造假片名。
 */
/** 陪睡候选：片名 + 一句理由（海报卡展示） */
data class SleepCandidate(val title: String, val reason: String)

suspend fun sleepCandidates(
    intent: SleepIntent,
    userText: String,
    historyTitles: List<String> = emptyList(),
    favoriteTitles: List<String> = emptyList(),
): List<SleepCandidate> {
    if (HubAiStore.configured && HubAiStore.enabled) {
        val region = when {
            intent.domestic -> "国产（中国大陆）"
            intent.kind == SleepKind.Movie -> "欧美（美国/英国/法国/德国等）"
            intent.kind == SleepKind.Tv -> "美剧（美国，至多英剧）"
            intent.kind == SleepKind.Anime -> "日漫（日本动画）"
            else -> ""
        }
        val prompt = buildString {
            append("用户睡前想听一部${intent.kind.label}陪睡，原话：「$userText」。")
            append("硬性规则：只推荐$region 的${intent.kind.label}，不要推荐其它地区的。")
            append("陪睡选片偏安静治愈、剧情、喜剧、日常，节奏舒缓；")
            append("不推恐怖、惊悚、血腥、大场面动作片，睡前听着不能吓人也不能太吵。")
            if (intent.keyword.isNotBlank()) append("用户额外要求：${intent.keyword}，尽量满足。")
            if (intent.sourceName.isNotBlank()) {
                append("用户指定只在站源「${intent.sourceName}」里找，优先推热门、经典、完结的，冷门老番库里大概率没有。")
            }
            val avoid = (historyTitles + favoriteTitles).distinct().take(40)
            if (avoid.isNotEmpty()) {
                append("避开用户最近观看和收藏里已有的，不要重复推：")
                append(avoid.joinToString("、"))
                append("。")
            }
            append("推荐 6 部。")
            append("只返回 JSON 数组，每项 {\"title\":\"中文片名\",\"reason\":\"一句话理由\"}，不要其它文字。")
        }
        val reply = hubAiChat(
            system = "你是 AI陪睡选片助手，只按用户给的地区与类型规则选片，不自作主张换地区。",
            user = prompt,
            temperature = 0.8,
        )
        val avoidSet = (historyTitles + favoriteTitles).map { it.trim() }.toSet()
        val picks = parseHubAiPicks(reply)
            .filter { it.title.isNotBlank() && it.title.trim() !in avoidSet }
            .distinctBy { it.title.trim() }
            .map { SleepCandidate(it.title.trim(), it.reason.ifBlank { "安静治愈，适合睡前听" }) }
        if (picks.isNotEmpty()) return picks
        throw IllegalStateException("大模型没有给出片名")
    }
    return tmdbSleepTitles(intent, historyTitles + favoriteTitles)
        .map { SleepCandidate(it, "${intent.regionLabel}${intent.kind.label}，节奏舒缓适合睡前听") }
}

/** 未配大模型兜底：TMDB discover 按地区/类型真挑片 */
private suspend fun tmdbSleepTitles(intent: SleepIntent, avoidTitles: List<String> = emptyList()): List<String> {
    val filters = LinkedHashMap<String, String>()
    // 陪睡口径：避恐怖(27)/惊悚(53)，偏剧情/喜剧/家庭/日常
    filters["without_genres"] = "27,53"
    when (intent.kind) {
        SleepKind.Movie -> {
            filters["with_origin_country"] = if (intent.domestic) "CN" else "US|GB|FR|DE|CA|AU"
            filters["vote_count.gte"] = "300"
            filters["vote_average.gte"] = "7"
        }
        SleepKind.Tv -> {
            filters["with_origin_country"] = if (intent.domestic) "CN" else "US|GB"
            filters["vote_count.gte"] = "200"
            filters["vote_average.gte"] = "7.5"
        }
        SleepKind.Anime -> {
            filters["with_genres"] = "16"
            filters["with_origin_country"] = if (intent.domestic) "CN" else "JP"
            filters["vote_count.gte"] = "100"
        }
        SleepKind.Audiobook -> return emptyList()
    }
    // 每天换一页，同一天里多次下令也轮着挑，不总推同一部
    val daySeed = (System.currentTimeMillis() / 86_400_000L).toInt()
    val page = 1 + ((daySeed + intent.kind.ordinal * 7 + System.nanoTime().toInt().mod(3)) % 5 + 5) % 5
    val response = TmdbApi.discover(isMovie = intent.kind == SleepKind.Movie, filters = filters, page = page)
    val avoidSet = avoidTitles.map { it.trim() }.toSet()
    val titles = response.results
        .map { it.displayTitle.trim() }
        .filter { it.isNotBlank() && it != "未知" && it !in avoidSet }
        .distinct()
        .shuffled()
    if (titles.isEmpty()) throw IllegalStateException("TMDB 没有挑到合适的${intent.regionLabel}${intent.kind.label}")
    return titles.take(8)
}

/** 听书陪睡选中的一集（酷我听书真人声音，与 GD听书同源） */
data class SleepAudioPick(
    val albumTitle: String,
    val episodeName: String,
    val url: String,
    val cover: String,
)

private val sleepHttp = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()

private suspend fun sleepGetText(url: String): String = withContext(Dispatchers.IO) {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        .header("Referer", "https://www.kuwo.cn/")
        .build()
    sleepHttp.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IllegalStateException("听书源返回 ${response.code()}")
        response.body()?.string().orEmpty()
    }
}

/**
 * 听书陪睡：酷我听书搜故事专辑 → 第一集音频直链。
 * 酷我返回 JS 字面量（单引号），按 GD听书 HTML 同口径正则抽字段。
 * 专辑逐个试，取不到直链换下一本，不卡死。
 */
suspend fun sleepAudiobookPick(keyword: String): SleepAudioPick {
    val word = keyword.ifBlank { "睡前故事" }
    val searchUrl = "https://search.kuwo.cn/r.s?client=kt&rformat=json&encoding=utf8" +
        "&ft=music&itemset=web_2013&all=${URLEncoder.encode(word, "UTF-8")}&pn=0&rn=50"
    val searchText = sleepGetText(searchUrl)
    val coverRegex = Regex("""'web_albumpic_short':'([^']*)'""")
    val albums = ArrayList<Triple<String, String, String>>()
    val seen = HashSet<String>()
    // abslist 每条一段，按 ALBUMID 切段再抽，避免跨条串字段
    searchText.split("'ALBUMID':").drop(1).forEach { segment ->
        val id = Regex("""^'(\d+)'""").find(segment)?.groupValues?.get(1) ?: return@forEach
        if (!seen.add(id)) return@forEach
        val title = Regex("""'ALBUM':'([^']*)'""").find(segment)?.groupValues?.get(1).orEmpty()
        if (title.isBlank()) return@forEach
        val coverShort = coverRegex.find(segment)?.groupValues?.get(1).orEmpty()
        val cover = if (coverShort.isNotBlank()) "https://img1.kuwo.cn/star/albumcover/$coverShort" else ""
        albums.add(Triple(id, title, cover))
    }
    if (albums.isEmpty()) throw IllegalStateException("听书源没搜到「$word」")
    var lastError = ""
    for ((albumId, albumTitle, cover) in albums.take(6)) {
        try {
            // 实测 pn=0 正序第一页，首条即第一集；musicrid 是纯数字，name 在同一条目内
            val listText = sleepGetText(
                "https://search.kuwo.cn/r.s?stype=albuminfo&rformat=json&encoding=utf8" +
                    "&albumid=$albumId&pn=0&rn=100",
            )
            val tracks = Regex("""'musicrid':'(\d+)'.{0,400}?'name':'([^']*)'""", RegexOption.DOT_MATCHES_ALL)
                .findAll(listText)
                .map { it.groupValues[1] to it.groupValues[2].replace("&nbsp;", " ") }
                .toList()
            val first = tracks.firstOrNull() ?: throw IllegalStateException("专辑没有章节")
            val playUrl = sleepGetText(
                "https://antiserver.kuwo.cn/anti.s?type=convert_url&format=mp3&response=url&rid=MUSIC_${first.first}",
            ).trim()
            if (!playUrl.startsWith("http")) throw IllegalStateException("取播放地址失败")
            return SleepAudioPick(
                albumTitle = albumTitle,
                episodeName = first.second.ifBlank { "第1集" },
                url = playUrl,
                cover = cover,
            )
        } catch (e: Exception) {
            lastError = e.message ?: "取集失败"
        }
    }
    throw IllegalStateException("听书几本都取不到播放地址：$lastError")
}

/** 系统 TTS 只报短句（片名/状态），长故事不朗读（Kimura 定：睡前故事语音不行不做） */
object SleepTts {
    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var ready = false

    fun speak(context: Context, text: String) {
        val app = context.applicationContext
        val engine = tts
        if (engine != null && ready) {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ai-sleep")
            return
        }
        if (engine != null) return
        tts = TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.CHINA
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ai-sleep")
            }
        }
    }
}
