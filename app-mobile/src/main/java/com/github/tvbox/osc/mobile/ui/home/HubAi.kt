package com.github.tvbox.osc.mobile.ui.home

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.tmdb.normalizeAutoBindName
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.orhanobut.hawk.Hawk
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 个人中枢 AI：配置（接口地址 / 密钥 / 模型）+「今天看什么」真推荐。
 *
 * 接口走 OpenAI 兼容的 /chat/completions；推荐只把最近观看与收藏的片名发过去，
 * 不带账号、播放进度等其它信息。密钥用 AndroidKeyStore 的 AES-GCM 密钥加密后存 Hawk，
 * 明文不落盘、不进日志；地址与模型是普通配置，直接存 Hawk。
 */
object HubAiStore {
    private const val KEY_BASE_URL = "hub_ai_base_url"
    private const val KEY_MODEL = "hub_ai_model"
    private const val KEY_API_KEY_CIPHER = "hub_ai_api_key_cipher"
    private const val KEYSTORE_ALIAS = "hub_ai_api_key"
    private const val KEY_PROVIDER = "hub_ai_provider"
    private const val KEY_ENABLED = "hub_ai_enabled"
    private const val KEY_COMPANION = "hub_ai_companion"
    private const val KEY_SUB_SOURCE = "hub_ai_sub_source"
    private const val KEY_SUB_TARGET = "hub_ai_sub_target"
    private const val KEY_SUB_BILINGUAL = "hub_ai_sub_bilingual"
    private const val KEY_CACHE = "hub_ai_cache"

    var baseUrl: String
        get() = runCatching { Hawk.get<String>(KEY_BASE_URL, "") }.getOrNull().orEmpty()
        set(value) { runCatching { Hawk.put(KEY_BASE_URL, value.trim()) } }

    var model: String
        get() = runCatching { Hawk.get<String>(KEY_MODEL, "") }.getOrNull().orEmpty()
        set(value) { runCatching { Hawk.put(KEY_MODEL, value.trim()) } }

    /** 服务商标识：custom / openai / deepseek / openrouter / ollama */
    var provider: String
        get() = runCatching { Hawk.get<String>(KEY_PROVIDER, "custom") }.getOrNull().orEmpty().ifBlank { "custom" }
        set(value) { runCatching { Hawk.put(KEY_PROVIDER, value) } }

    /** AI 总开关：关了伴看与 AI 字幕翻译都不调大模型（字幕回退免费翻译） */
    var enabled: Boolean
        get() = runCatching { Hawk.get<Boolean>(KEY_ENABLED, true) }.getOrNull() ?: true
        set(value) { runCatching { Hawk.put(KEY_ENABLED, value) } }

    /** 观影助手（伴看 · 防剧透）开关 */
    var companionEnabled: Boolean
        get() = runCatching { Hawk.get<Boolean>(KEY_COMPANION, true) }.getOrNull() ?: true
        set(value) { runCatching { Hawk.put(KEY_COMPANION, value) } }

    /** 字幕翻译原文语言：auto / en / ja / ko / fr / de / es */
    var subSourceLang: String
        get() = runCatching { Hawk.get<String>(KEY_SUB_SOURCE, "auto") }.getOrNull().orEmpty().ifBlank { "auto" }
        set(value) { runCatching { Hawk.put(KEY_SUB_SOURCE, value) } }

    /** 字幕翻译译成：zh-CN / zh-TW / en / ja / ko */
    var subTargetLang: String
        get() = runCatching { Hawk.get<String>(KEY_SUB_TARGET, "zh-CN") }.getOrNull().orEmpty().ifBlank { "zh-CN" }
        set(value) { runCatching { Hawk.put(KEY_SUB_TARGET, value) } }

    /**
     * 双语显示：开=译文在上原文在下一起显示，关=只显示译文。
     * 与 AI 翻译开关互相独立；包一层 Compose 状态，面板里切换即时刷新，
     * 不包状态时点了界面不重组、看起来像和翻译开关互斥。
     */
    private val subBilingualState = mutableStateOf(
        runCatching { Hawk.get<Boolean>(KEY_SUB_BILINGUAL, true) }.getOrNull() ?: true
    )
    var subBilingual: Boolean
        get() = subBilingualState.value
        set(value) {
            subBilingualState.value = value
            runCatching { Hawk.put(KEY_SUB_BILINGUAL, value) }
        }

    /** 本地 Ollama / 局域网地址可不填密钥，其余服务商必须有密钥才算已配置 */
    val configured: Boolean
        get() = baseUrl.isNotBlank() && model.isNotBlank() &&
            (apiKey().isNotBlank() || provider == "ollama" ||
                baseUrl.contains("localhost") || baseUrl.contains("127.0.0.1"))

    val providerLabel: String
        get() = when (provider) {
            "openai" -> "OpenAI"
            "deepseek" -> "DeepSeek"
            "openrouter" -> "OpenRouter"
            "ollama" -> "Ollama 本地"
            else -> "自定义 OpenAI 兼容网关"
        }

    // ---- AI 整理缓存：字幕译文等结果存 Hawk，设置页可看大小、可清除 ----
    private fun cacheMap(): JSONObject =
        runCatching { JSONObject(Hawk.get<String>(KEY_CACHE, "{}").orEmpty()) }.getOrDefault(JSONObject())

    fun cacheGet(key: String): String? = cacheMap().optString(key).takeIf { it.isNotBlank() }

    fun cachePut(key: String, value: String) {
        runCatching {
            val map = cacheMap()
            map.put(key, value)
            // 上限 500 条，超了删最旧的键（JSONObject 保插入序）
            while (map.length() > 500) {
                val first = map.keys().next()
                map.remove(first)
            }
            Hawk.put(KEY_CACHE, map.toString())
        }
    }

    fun cacheSizeBytes(): Long =
        runCatching { Hawk.get<String>(KEY_CACHE, "").orEmpty().toByteArray(Charsets.UTF_8).size.toLong() }
            .getOrDefault(0L)

    fun cacheClear(): Long {
        val freed = cacheSizeBytes()
        runCatching { Hawk.delete(KEY_CACHE) }
        return freed
    }

    fun save(baseUrl: String, model: String, apiKey: String, provider: String = this.provider) {
        this.baseUrl = baseUrl
        this.model = model
        this.provider = provider
        if (apiKey.isBlank()) {
            runCatching { Hawk.delete(KEY_API_KEY_CIPHER) }
        } else {
            runCatching { Hawk.put(KEY_API_KEY_CIPHER, encrypt(apiKey.trim())) }
        }
    }

    fun apiKey(): String {
        val stored = runCatching { Hawk.get<String>(KEY_API_KEY_CIPHER, "") }.getOrNull().orEmpty()
        if (stored.isBlank()) return ""
        return runCatching { decrypt(stored) }.getOrDefault("")
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(body, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val parts = stored.split(":", limit = 2)
        require(parts.size == 2) { "cipher format" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val body = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }
}

data class HubAiPick(val title: String, val reason: String)

/** 拼 chat/completions 地址：填了完整地址就用它，填到 /v1 就补全 */
internal fun hubAiEndpoint(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return when {
        trimmed.endsWith("/chat/completions") -> trimmed
        trimmed.endsWith("/v1") -> "$trimmed/chat/completions"
        else -> "$trimmed/v1/chat/completions"
    }
}

/** 解析模型回复：容忍代码围栏与前后废话，抽出 JSON 数组；解析不出就整段当一条说明 */
internal fun parseHubAiPicks(content: String): List<HubAiPick> {
    val start = content.indexOf('[')
    val end = content.lastIndexOf(']')
    if (start >= 0 && end > start) {
        runCatching {
            val array = JSONArray(content.substring(start, end + 1))
            val picks = buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val title = item.optString("title").trim()
                    if (title.isNotEmpty()) add(HubAiPick(title, item.optString("reason").trim()))
                }
            }
            if (picks.isNotEmpty()) return picks
        }
    }
    val plain = content.trim()
    return if (plain.isEmpty()) emptyList() else listOf(HubAiPick(plain.lineSequence().first().take(60), ""))
}

private suspend fun fetchHubAiPicks(historyTitles: List<String>, favoriteTitles: List<String>, excludeTitles: List<String> = emptyList()): List<HubAiPick> =
    withContext(Dispatchers.IO) {
        val prompt = buildString {
            append("根据我最近看的和收藏的片子，推荐 6 部今天适合看的影视。")
            append("只返回 JSON 数组，每项 {\"title\":\"片名\",\"reason\":\"一句话理由\"}，不要其它文字。")
            if (historyTitles.isNotEmpty()) append("\n最近观看：").append(historyTitles.joinToString("、"))
            if (favoriteTitles.isNotEmpty()) append("\n收藏：").append(favoriteTitles.joinToString("、"))
            if (historyTitles.isEmpty() && favoriteTitles.isEmpty()) append("\n没有观看记录，按口碑热门推荐。")
            if (excludeTitles.isNotEmpty()) append("\n不要再推荐这些：").append(excludeTitles.joinToString("、"))
        }
        val body = JSONObject()
            .put("model", HubAiStore.model)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user").put("content", prompt),
                ),
            )
            .put("temperature", 0.7)
            .toString()
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(hubAiEndpoint(HubAiStore.baseUrl))
            .header("Authorization", "Bearer ${HubAiStore.apiKey()}")
            .post(RequestBody.create(MediaType.parse("application/json"), body))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body()?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("接口返回 ${response.code()}：${text.take(200)}")
            }
            val content = JSONObject(text)
                .optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
            if (content.isBlank()) throw IllegalStateException("接口没有返回内容")
            parseHubAiPicks(content)
        }
    }


private fun hubAiClient(readSeconds: Long = 60) = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(readSeconds, TimeUnit.SECONDS)
    .build()

private fun hubAiRequest(url: String): Request.Builder {
    val builder = Request.Builder().url(url)
    val key = HubAiStore.apiKey()
    if (key.isNotBlank()) builder.header("Authorization", "Bearer $key")
    return builder
}

/** 通用 chat/completions：观影助手、字幕翻译、测试连接共用；只发调用方给的文本 */
suspend fun hubAiChat(system: String, user: String, temperature: Double = 0.7): String =
    withContext(Dispatchers.IO) {
        val messages = JSONArray()
        if (system.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", system))
        }
        messages.put(JSONObject().put("role", "user").put("content", user))
        val body = JSONObject()
            .put("model", HubAiStore.model)
            .put("messages", messages)
            .put("temperature", temperature)
            .toString()
        val request = hubAiRequest(hubAiEndpoint(HubAiStore.baseUrl))
            .post(RequestBody.create(MediaType.parse("application/json"), body))
            .build()
        hubAiClient().newCall(request).execute().use { response ->
            val text = response.body()?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("接口返回 ${response.code()}：${text.take(200)}")
            }
            val content = JSONObject(text)
                .optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty().trim()
            if (content.isBlank()) throw IllegalStateException("接口没有返回内容")
            content
        }
    }

/** 测试连接：发一句最短的话，通了返回模型回复片段 */
suspend fun hubAiTestConnection(): String = hubAiChat("", "只回复两个字：正常", 0.0)

/** 获取模型列表：GET /models，兼容 OpenAI 兼容网关 */
suspend fun hubAiFetchModels(): List<String> = withContext(Dispatchers.IO) {
    val trimmed = HubAiStore.baseUrl.trim().trimEnd('/')
    val url = when {
        trimmed.endsWith("/chat/completions") -> trimmed.removeSuffix("/chat/completions") + "/models"
        trimmed.endsWith("/v1") -> "$trimmed/models"
        else -> "$trimmed/v1/models"
    }
    hubAiClient(30).newCall(hubAiRequest(url).get().build()).execute().use { response ->
        val text = response.body()?.string().orEmpty()
        if (!response.isSuccessful) {
            throw IllegalStateException("接口返回 ${response.code()}：${text.take(200)}")
        }
        val data = JSONObject(text).optJSONArray("data") ?: JSONArray()
        buildList {
            for (i in 0 until data.length()) {
                val id = data.optJSONObject(i)?.optString("id").orEmpty().trim()
                if (id.isNotEmpty()) add(id)
            }
        }.distinct().sorted()
    }
}

/**
 * AI 字幕翻译：一条外文字幕翻成简体中文，结果进 AI 缓存（同句不重复请求、不重复计费）。
 * 译文与原文相同返回 null，调用方回退只显示原文。
 */
suspend fun hubAiTranslateSubtitle(text: String): String? {
    val cacheKey = "sub|zh-CN|$text"
    HubAiStore.cacheGet(cacheKey)?.let { return it }
    val translated = hubAiChat(
        system = "你是字幕翻译。把用户给的外文字幕翻成简体中文，只输出译文本身，不要解释、不要引号。",
        user = text,
        temperature = 0.2,
    ).trim().trim('"', '“', '”')
    if (translated.isBlank() || translated == text.trim()) return null
    HubAiStore.cachePut(cacheKey, translated)
    return translated
}

/**
 * 观影助手问答：只传片名、集数和问题，不传账号/进度/播放地址。
 * 系统提示锁死防剧透：只讲当前集及之前，后面剧情一律不说。
 */
suspend fun hubAiCompanionAsk(title: String, episode: String, question: String): String {
    val where = if (episode.isBlank()) "《$title》" else "《$title》$episode"
    return hubAiChat(
        system = "你是观影助手，陪用户看$where。严格防剧透：只讲当前集及之前已经发生的内容，" +
            "后面集数的剧情、结局、反转一律不透露，用户追问也只说「后面会揭晓」。" +
            "回答简洁口语化，人物关系说清谁是谁；不确定的就说不确定，不要编。",
        user = question,
        temperature = 0.6,
    )
}

/** AI 配置页：接口地址 / 模型 / 密钥，保存即生效；密钥留空保存 = 清除密钥 */
@Composable
fun HubAiConfigDialog(onDismiss: () -> Unit) {
    var baseUrl by remember { mutableStateOf(HubAiStore.baseUrl) }
    var model by remember { mutableStateOf(HubAiStore.model) }
    var apiKey by remember { mutableStateOf(HubAiStore.apiKey()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI 配置") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("填 OpenAI 兼容接口，「今天看什么」按最近观看和收藏的片名推荐（只传片名）。密钥加密存在本机，不上传。")
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("接口地址") },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型") },
                    placeholder = { Text("gpt-4o-mini") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("密钥") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                HubAiStore.save(baseUrl, model, apiKey)
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 今天看什么（2027-01-01 定版优化）：深色毛玻璃弹窗 + 海报卡 + 骨架屏。
 * 推荐仍真调现有 AI 接口；海报/评分/年份/类型用 TMDB 同名精确命中补齐
 * （归一完全一致且唯一才用，查不到留空不编、不挂错剧）。点卡走原 onPick
 * 进详情聚合（查不到退搜索）；「就看第一部」直达第一部同一链路；「换一批」
 * 重新请求并排除上一批片名。弹窗是壳子原生页，主题只发 openAiToday 事件。 */
private data class HubAiCard(
    val pick: HubAiPick,
    val poster: String = "",
    val rating: Double? = null,
    val year: String = "",
    val mediaType: String = "",
    val genres: List<String> = emptyList(),
    val genreIds: List<Int> = emptyList(),
)

private val HUB_AI_GENRES = mapOf(
    12 to "冒险", 14 to "奇幻", 16 to "动画", 18 to "剧情", 27 to "恐怖",
    28 to "动作", 35 to "喜剧", 36 to "历史", 37 to "西部", 53 to "惊悚",
    80 to "犯罪", 99 to "纪录", 878 to "科幻", 9648 to "悬疑", 10402 to "音乐",
    10749 to "爱情", 10751 to "家庭", 10752 to "战争", 10759 to "动作冒险",
    10762 to "儿童", 10763 to "新闻", 10764 to "真人秀", 10765 to "科幻奇幻",
    10766 to "肥皂剧", 10767 to "脱口秀", 10768 to "战争政治",
)

private suspend fun enrichHubAiPicks(picks: List<HubAiPick>): List<HubAiCard> = coroutineScope {
    picks.map { pick ->
        async {
            val wanted = normalizeAutoBindName(pick.title)
            val base = wanted.replace(Regex("""(第[一二三四五六七八九十0-9]+季|s[0-9]+)$"""), "")
            val hit = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(8_000L) { TmdbApi.searchMulti(pick.title) }
            }.getOrNull()?.results.orEmpty()
                .filter { it.id > 0 && (it.mediaType == "movie" || it.mediaType == "tv") }
                .distinctBy { it.mediaType to it.id }
                .filter { item ->
                    listOfNotNull(item.title, item.name, item.originalTitle, item.originalName)
                        .map { normalizeAutoBindName(it) }
                        .any { it == wanted || (base.isNotEmpty() && base != wanted && it == base) }
                }
                .singleOrNull()
            if (hit == null) HubAiCard(pick) else HubAiCard(
                pick = pick,
                poster = TmdbApi.getImageUrl(hit.posterPath, "w342"),
                rating = hit.voteAverage?.takeIf { it > 0 },
                year = hit.date?.take(4).orEmpty(),
                mediaType = hit.mediaType.orEmpty(),
                genres = hit.genreIds.orEmpty().mapNotNull { HUB_AI_GENRES[it] }.take(2),
                genreIds = hit.genreIds.orEmpty(),
            )
        }
    }.awaitAll()
}

@Composable
private fun HubAiSkeletonCard(alpha: Float) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(width = 62.dp, height = 92.dp).clip(RoundedCornerShape(10.dp))
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth(0.55f).height(16.dp).clip(RoundedCornerShape(6.dp))
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)))
            Box(Modifier.fillMaxWidth(0.4f).height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)))
            Box(Modifier.fillMaxWidth(0.85f).height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)))
        }
    }
}

@Composable
fun HubAiTodayDialog(
    historyTitles: List<String>,
    favoriteTitles: List<String>,
    onPick: (String) -> Unit,
    onOpenConfig: () -> Unit,
    onDismiss: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var cards by remember { mutableStateOf<List<HubAiCard>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("全部") }
    val configured = HubAiStore.configured
    LaunchedEffect(attempt, configured) {
        if (!configured) return@LaunchedEffect
        loading = true
        error = ""
        val exclude = if (attempt == 0) emptyList() else cards.map { it.pick.title }
        runCatching { enrichHubAiPicks(fetchHubAiPicks(historyTitles, favoriteTitles, exclude)) }
            .onSuccess { cards = it; filter = "全部" }
            .onFailure { error = it.message ?: "请求失败" }
        loading = false
    }
    val shown = cards.filter { card ->
        when (filter) {
            "电影" -> card.mediaType == "movie"
            "剧集" -> card.mediaType == "tv"
            "动画" -> 16 in card.genreIds
            "高分" -> (card.rating ?: 0.0) >= 8.0
            else -> true
        }
    }
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val gold = scheme.primary
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp)
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
            color = scheme.surface,
            contentColor = scheme.onSurface,
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("今天看什么", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "按你的最近观看和收藏挑的 · AI 找片",
                            color = scheme.onSurfaceVariant, fontSize = 13.sp,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = scheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("全部", "电影", "剧集", "动画", "高分").forEach { name ->
                        val selected = filter == name
                        Box(
                            Modifier.clip(CircleShape)
                                .background(if (selected) gold else scheme.surfaceVariant)
                                .clickable { filter = name }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                name, fontSize = 14.sp,
                                color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when {
                        !configured -> Text(
                            "AI 接口还没配置。填好接口地址、模型和密钥后，这里按本机最近观看和收藏片单推荐（只传片名）。",
                            color = scheme.onSurfaceVariant,
                        )
                        loading -> {
                            val transition = rememberInfiniteTransition(label = "hubAiSkeleton")
                            val alpha by transition.animateFloat(
                                initialValue = 0.45f, targetValue = 1f,
                                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                                label = "hubAiSkeletonAlpha",
                            )
                            repeat(3) { HubAiSkeletonCard(alpha) }
                            Text("正在按你的片单挑片…", color = scheme.onSurfaceVariant, fontSize = 13.sp)
                        }
                        error.isNotEmpty() -> Text("推荐失败：$error", color = scheme.error)
                        cards.isEmpty() -> Text("接口没有给出推荐，换个模型或再试一次。")
                        shown.isEmpty() -> Text("这一类暂时没有，换个分类或换一批。", color = scheme.onSurfaceVariant)
                        else -> shown.forEach { card ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                    .background(scheme.surfaceVariant.copy(alpha = 0.55f))
                                    .border(1.dp, scheme.outlineVariant, RoundedCornerShape(18.dp))
                                    .clickable(enabled = picking.isEmpty()) {
                                        picking = card.pick.title
                                        onPick(card.pick.title)
                                    }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (card.poster.isNotBlank()) {
                                    SubcomposeAsyncImage(
                                        model = rememberPicModel(card.poster),
                                        contentDescription = card.pick.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(width = 62.dp, height = 92.dp)
                                            .clip(RoundedCornerShape(10.dp)),
                                        loading = {
                                            Box(Modifier.fillMaxSize().background(scheme.surfaceVariant))
                                        },
                                        error = {
                                            Box(
                                                Modifier.fillMaxSize().background(scheme.surfaceVariant),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(Icons.Rounded.Movie, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = 0.5f))
                                            }
                                        },
                                    )
                                } else {
                                    Box(
                                        Modifier.size(width = 62.dp, height = 92.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(scheme.surfaceVariant),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = 0.5f))
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        if (picking == card.pick.title) "${card.pick.title}（正在找…）" else card.pick.title,
                                        fontSize = 17.sp, fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = buildList {
                                        card.rating?.let { add("TMDB %.1f".format(it)) }
                                        when (card.mediaType) {
                                            "movie" -> add("电影")
                                            "tv" -> add("剧集")
                                        }
                                        if (card.year.isNotBlank()) add(card.year)
                                        addAll(card.genres)
                                    }
                                    if (meta.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (card.rating != null) {
                                                Icon(
                                                    Icons.Rounded.Star, contentDescription = null,
                                                    tint = gold, modifier = Modifier.size(14.dp),
                                                )
                                                Spacer(Modifier.width(3.dp))
                                            }
                                            Text(
                                                meta.joinToString(" · "),
                                                color = scheme.onSurfaceVariant, fontSize = 13.sp,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (card.pick.reason.isNotEmpty()) {
                                        Text(
                                            "推荐理由：${card.pick.reason}",
                                            color = gold, fontSize = 13.sp, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Box(
                                    Modifier.size(42.dp).clip(CircleShape)
                                        .background(scheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "播放", tint = scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                when {
                    !configured -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消", color = scheme.onSurfaceVariant) }
                        Button(
                            onClick = onOpenConfig, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = scheme.onPrimary),
                        ) { Text("去配置", fontWeight = FontWeight.Bold) }
                    }
                    error.isNotEmpty() || (!loading && cards.isEmpty()) -> Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消", color = scheme.onSurfaceVariant) }
                        Button(
                            onClick = { attempt++ }, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = scheme.onPrimary),
                        ) { Text("重试", fontWeight = FontWeight.Bold) }
                    }
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { if (!loading) attempt++ },
                            enabled = !loading && picking.isEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("换一批", color = scheme.onSurfaceVariant)
                        }
                        Button(
                            onClick = {
                                val first = shown.firstOrNull() ?: cards.firstOrNull()
                                if (first != null && picking.isEmpty()) {
                                    picking = first.pick.title
                                    onPick(first.pick.title)
                                }
                            },
                            enabled = !loading && cards.isNotEmpty() && picking.isEmpty(),
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = scheme.onPrimary),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("就看第一部", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
