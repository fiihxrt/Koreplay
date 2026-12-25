package com.github.tvbox.osc.mobile.ui.home

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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

    var baseUrl: String
        get() = runCatching { Hawk.get<String>(KEY_BASE_URL, "") }.getOrNull().orEmpty()
        set(value) { runCatching { Hawk.put(KEY_BASE_URL, value.trim()) } }

    var model: String
        get() = runCatching { Hawk.get<String>(KEY_MODEL, "") }.getOrNull().orEmpty()
        set(value) { runCatching { Hawk.put(KEY_MODEL, value.trim()) } }

    val configured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank() && apiKey().isNotBlank()

    fun save(baseUrl: String, model: String, apiKey: String) {
        this.baseUrl = baseUrl
        this.model = model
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

private suspend fun fetchHubAiPicks(historyTitles: List<String>, favoriteTitles: List<String>): List<HubAiPick> =
    withContext(Dispatchers.IO) {
        val prompt = buildString {
            append("根据我最近看的和收藏的片子，推荐 6 部今天适合看的影视。")
            append("只返回 JSON 数组，每项 {\"title\":\"片名\",\"reason\":\"一句话理由\"}，不要其它文字。")
            if (historyTitles.isNotEmpty()) append("\n最近观看：").append(historyTitles.joinToString("、"))
            if (favoriteTitles.isNotEmpty()) append("\n收藏：").append(favoriteTitles.joinToString("、"))
            if (historyTitles.isEmpty() && favoriteTitles.isEmpty()) append("\n没有观看记录，按口碑热门推荐。")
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
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("接口返回 ${response.code}：${text.take(200)}")
            }
            val content = JSONObject(text)
                .optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
            if (content.isBlank()) throw IllegalStateException("接口没有返回内容")
            parseHubAiPicks(content)
        }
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

/** 今天看什么：真调配置好的接口推荐，点片名去本地多源搜索；没配置先去配置 */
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
    var picks by remember { mutableStateOf<List<HubAiPick>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    val configured = HubAiStore.configured
    LaunchedEffect(attempt, configured) {
        if (!configured) return@LaunchedEffect
        loading = true
        error = ""
        runCatching { fetchHubAiPicks(historyTitles, favoriteTitles) }
            .onSuccess { picks = it }
            .onFailure { error = it.message ?: "请求失败" }
        loading = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("今天看什么 · AI 找片") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    !configured -> Text("AI 接口还没配置。填好接口地址、模型和密钥后，这里按本机最近观看和收藏片单推荐（只传片名）。")
                    loading -> Row(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text("正在按你的片单挑片…")
                    }
                    error.isNotEmpty() -> Text("推荐失败：$error")
                    picks.isEmpty() -> Text("接口没有给出推荐，换个模型或再试一次。")
                    else -> picks.forEach { pick ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(pick.title) }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(pick.title)
                            if (pick.reason.isNotEmpty()) Text(pick.reason)
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                !configured -> TextButton(onClick = onOpenConfig) { Text("去配置") }
                error.isNotEmpty() || (!loading && picks.isEmpty()) ->
                    TextButton(onClick = { attempt++ }) { Text("重试") }
                else -> TextButton(onClick = onDismiss) { Text("知道了") }
            }
        },
        dismissButton = {
            if (!configured || error.isNotEmpty()) {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}
