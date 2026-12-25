package com.github.tvbox.osc.mobile.ui.player

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/**
 * 字幕翻译：一键把外挂 / 内嵌字幕翻成中文，双语显示（原文在上、译文在下）。
 *
 * 接入点在 cue 文本层（见 PlayerSession.renderCues / renderExternalSubtitle）：
 * 原文先照常上屏，译文异步回来再补一行，不阻塞播放；翻译失败或超时就只留原文。
 * 同一句字幕只请求一次（进程内 LRU 缓存 + 在途去重），切集 / 回退重看直接命中缓存。
 *
 * 翻译后端抽成 [SubtitleTranslateEngine]：配了大模型（设置 → 播放 → AI 大模型）且总开关
 * 开着就走 AI 翻译（译文进 AI 缓存）；没配置回退免费 Google gtx 端点（免 key，
 * 国内直连通常不通 / 很慢，失败走冷却回退原文）。
 */
internal interface SubtitleTranslateEngine {
    /**
     * 把 [text] 翻成简体中文。返回 null 表示翻不了（网络失败、原文已是中文、
     * 译文与原文相同等），调用方回退只显示原文。实现方在 IO 线程被调用，可阻塞。
     */
    suspend fun translate(text: String): String?
}

/** Google Translate 免费 gtx 端点：GET translate_a/single?client=gtx&sl=auto&tl=zh-CN&dt=t&q= */
internal object GoogleGtxTranslateEngine : SubtitleTranslateEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    override suspend fun translate(text: String): String? {
        val url = okhttp3.HttpUrl.Builder()
            .scheme("https")
            .host("translate.googleapis.com")
            .addPathSegments("translate_a/single")
            .addQueryParameter("client", "gtx")
            .addQueryParameter("sl", "auto")
            .addQueryParameter("tl", "zh-CN")
            .addQueryParameter("dt", "t")
            .addQueryParameter("q", text)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android) GDriplay")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body()?.string() ?: return null
            parseGtxResponse(body, text)
        }
    }
}

/**
 * 解析 gtx 响应：`[[["译文片段","原文片段",...],...],null,"en",...]`，
 * 第 0 项是分段数组（每段第 0 个元素是译文），第 2 项是检测到的源语言。
 * 源语言已是中文、或译文拼出来与原文相同，都返回 null（不用补译文行）。
 */
internal fun parseGtxResponse(body: String, original: String): String? {
    val root = JSONArray(body)
    val detected = root.optString(2)
    if (detected.startsWith("zh", ignoreCase = true)) return null
    val segments = root.optJSONArray(0) ?: return null
    val translated = buildString {
        for (i in 0 until segments.length()) {
            val segment = segments.optJSONArray(i) ?: continue
            append(segment.optString(0))
        }
    }.trim()
    if (translated.isEmpty() || translated == original.trim()) return null
    return translated
}

/**
 * 把一条字幕原文清洗成可翻译的纯文本：去掉 ASS 覆盖标签 `{...}`、HTML 标签，
 * `\N` / `\n` 还原成换行，合并多余空白。清洗后为空返回空串。
 */
internal fun cleanSubtitleText(raw: String): String {
    var text = raw
        .replace(Regex("""\{[^}]*\}"""), "")
        .replace("\\N", "\n")
        .replace("\\n", "\n")
        .replace(Regex("""<[^>]+>"""), "")
    // ASS Dialogue 行残留的字段前缀（和 SimpleSubtitleView.formatText 同一条规则）
    text = text.replace(Regex("""^.*?,.*?,.*?,.*?,.*?,.*?,.*?,.*?,.*?,"""), "")
    return text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}

/**
 * 这条（已清洗的）字幕要不要翻：没有字母（纯数字 / 符号 / 音符）不翻；
 * 已经以中文为主（汉字不少于拉丁字母、且没有假名 / 谚文）不翻——
 * 中英双语字幕、纯中文字幕就不会再补一行重复译文。
 */
internal fun shouldTranslateSubtitle(text: String): Boolean {
    var cjk = 0
    var latin = 0
    var kanaOrHangul = 0
    for (ch in text) {
        when {
            ch in '぀'..'ヿ' || ch in '가'..'힣' -> kanaOrHangul++
            ch in '一'..'鿿' -> cjk++
            ch.isLetter() -> latin++
        }
    }
    if (cjk + latin + kanaOrHangul == 0) return false
    if (kanaOrHangul > 0) return true
    // 已有一行是中文行（中英双语字幕的英文行往往更长，整体比例会误判）：不翻
    val hasChineseLine = text.lines().any { line ->
        val lineCjk = line.count { it in '一'..'鿿' }
        val lineLatin = line.count { it.isLetter() && it !in '一'..'鿿' }
        lineCjk >= 2 && lineCjk * 2 >= lineLatin
    }
    if (hasChineseLine) return false
    return cjk < latin || cjk == 0
}

/** 大模型翻译后端：已配置且总开关开才用，否则回退免费 gtx */
internal object AiSubtitleTranslateEngine : SubtitleTranslateEngine {
    override suspend fun translate(text: String): String? {
        val store = com.github.tvbox.osc.mobile.ui.home.HubAiStore
        return if (store.configured && store.enabled) {
            com.github.tvbox.osc.mobile.ui.home.hubAiTranslateSubtitle(text)
        } else {
            GoogleGtxTranslateEngine.translate(text)
        }
    }
}

internal object SubtitleTranslator {

    /** 当前翻译后端；换接口时替换这里，缓存与去重逻辑不用动。 */
    @Volatile
    var engine: SubtitleTranslateEngine = AiSubtitleTranslateEngine

    /** 清内存译文缓存（设置页清 AI 缓存时调） */
    fun clearCache() {
        synchronized(lock) {
            cache.clear()
            cooldownUntilMs = 0L
        }
    }

    private const val CACHE_MAX = 2_000

    /** 失败冷却：后端不通时别每条字幕都发请求，冷却期内直接回退原文。 */
    private const val FAILURE_COOLDOWN_MS = 30_000L

    private val lock = Any()

    /** 译文缓存（清洗后原文 -> 译文），访问序 LRU，进程内有效。 */
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) =
            size > CACHE_MAX
    }

    /** 在途请求：同一句字幕只发一次，回来后通知所有等待方。 */
    private val pending = HashMap<String, MutableList<(String) -> Unit>>()

    @Volatile
    private var cooldownUntilMs = 0L

    /** 已缓存的译文；没有返回 null（不触发请求）。 */
    fun cached(cleanedText: String): String? = synchronized(lock) { cache[cleanedText] }

    /**
     * 异步翻译一条已清洗的字幕。命中缓存立刻回调；否则在 [scope]（IO）发请求，
     * 成功后回调译文，失败不回调（调用方保持原文）并进入失败冷却。
     * [onTranslated] 在 IO 线程被调用，调用方自己切主线程刷新画面。
     */
    fun request(cleanedText: String, scope: CoroutineScope, onTranslated: (String) -> Unit) {
        if (cleanedText.isEmpty() || !shouldTranslateSubtitle(cleanedText)) return
        synchronized(lock) { cache[cleanedText] }?.let {
            onTranslated(it)
            return
        }
        synchronized(lock) {
            pending[cleanedText]?.let {
                it += onTranslated
                return
            }
            if (System.currentTimeMillis() < cooldownUntilMs) return
            pending[cleanedText] = mutableListOf(onTranslated)
        }
        val job = scope.launch {
            val translated = try {
                engine.translate(cleanedText)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val waiters = synchronized(lock) {
                if (translated != null) {
                    cache[cleanedText] = translated
                } else {
                    cooldownUntilMs = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
                }
                pending.remove(cleanedText).orEmpty()
            }
            if (translated != null) waiters.forEach { runCatching { it(translated) } }
        }
        // 会话释放取消了 scope 时清掉在途登记，免得这句字幕在进程内再也翻不了
        job.invokeOnCompletion { cause ->
            if (cause != null) synchronized(lock) { pending.remove(cleanedText) }
        }
    }
}
