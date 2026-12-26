package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orhanobut.hawk.Hawk
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

/**
 * 在线字幕搜刮凭据 + 三源搜刮（SubHD 免密钥 / 射手网 Assrt / OpenSubtitles）。
 *
 * 凭据照 HubAiStore 的写法：AndroidKeyStore AES-GCM 加密后存 Hawk，明文不落盘、不进日志。
 * 搜到的字幕下载到 cacheDir/online-subtitles，解压后挑与当前集匹配的字幕文件，
 * 交给现有外挂字幕引擎（PlayerSession.selectExternalSubtitle）显示。
 */
object OnlineSubtitleStore {
    private const val KEY_ASSRT = "online_sub_assrt_cipher"
    private const val KEY_OPENSUB = "online_sub_opensub_cipher"
    private const val KEY_SUBDL = "online_sub_subdl_cipher"
    private const val KEYSTORE_ALIAS = "online_sub_credentials"

    val configured: Boolean get() = assrtToken().isNotBlank() || openSubKey().isNotBlank() || subDlKey().isNotBlank()

    fun assrtToken(): String = read(KEY_ASSRT)
    fun openSubKey(): String = read(KEY_OPENSUB)
    fun subDlKey(): String = read(KEY_SUBDL)

    fun save(assrt: String, openSub: String, subDl: String) {
        write(KEY_ASSRT, assrt.trim())
        write(KEY_OPENSUB, openSub.trim())
        write(KEY_SUBDL, subDl.trim())
    }

    private fun read(key: String): String {
        val stored = runCatching { Hawk.get<String>(key, "") }.getOrNull().orEmpty()
        if (stored.isBlank()) return ""
        return runCatching { decrypt(stored) }.getOrDefault("")
    }

    private fun write(key: String, plain: String) {
        if (plain.isBlank()) runCatching { Hawk.delete(key) }
        else runCatching { Hawk.put(key, encrypt(plain)) }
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
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val parts = stored.split(":", limit = 2)
        require(parts.size == 2) { "cipher format" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, secretKey(),
            GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)),
        )
        return String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }
}

data class OnlineSubtitleHit(
    val source: String,
    val title: String,
    val detail: String,
    /** SubHD 详情页 id / Assrt id / OpenSubtitles file_id */
    val id: String,
)

private val subClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}

private const val SUB_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): ByteArray {
    val builder = Request.Builder().url(url).header("User-Agent", SUB_UA)
    headers.forEach { (k, v) -> builder.header(k, v) }
    subClient.newCall(builder.build()).execute().use { response ->
        val bytes = response.body()?.bytes() ?: ByteArray(0)
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code()}")
        return bytes
    }
}

private fun httpPostForm(url: String, form: Map<String, String>, referer: String): String {
    val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
    val request = Request.Builder().url(url)
        .header("User-Agent", SUB_UA)
        .header("Referer", referer)
        .header("X-Requested-With", "XMLHttpRequest")
        .post(body)
        .build()
    subClient.newCall(request).execute().use { response ->
        val text = response.body()?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code()}")
        return text
    }
}

private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

/** 从播放标题拆片名与集号：标题形如「片名 · 第3集」 */
internal fun onlineSubQuery(title: String): Pair<String, Int?> {
    val name = title.substringBefore(" · ").trim().ifBlank { title.trim() }
    val episodeText = title.substringAfter(" · ", "")
    val episode = Regex("""(\d{1,4})""").find(episodeText)?.groupValues?.get(1)?.toIntOrNull()
    return name to episode
}

private fun episodeScore(text: String, episode: Int?): Int {
    if (episode == null) return 0
    val patterns = listOf(
        Regex("""(?i)S\d{1,2}E0*$episode(?!\d)"""),
        Regex("""(?i)(?:EP|E)0*$episode(?!\d)"""),
        Regex("""第\s*0*$episode\s*[集话話]"""),
    )
    return if (patterns.any { it.containsMatchIn(text) }) 2 else 0
}

private fun chineseScore(text: String): Int =
    if (listOf("简体", "简中", "双语", "chs", "zh-cn", "简繁").any { text.contains(it, true) }) 1 else 0

// ---------- 迅雷字幕（免登录） ----------

/** 解析迅雷字幕响应：code=0，data[] 含 url/ext/name/simple_name/languages；id 存直链 */
internal fun parseXunleiSubtitles(body: String): List<OnlineSubtitleHit> {
    val root = JSONObject(body)
    if (root.optInt("code", -1) != 0) return emptyList()
    val data = root.optJSONArray("data") ?: return emptyList()
    return buildList {
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val url = o.optString("url")
            if (url.isBlank()) continue
            val langs = o.optJSONArray("languages")
            val lang = if (langs != null && langs.length() > 0) langs.optString(0) else ""
            add(OnlineSubtitleHit(
                "迅雷字幕",
                o.optString("simple_name").ifBlank { o.optString("name") },
                listOf(lang, o.optString("ext")).filter { it.isNotBlank() }.joinToString(" · "),
                url,
            ))
        }
    }
}

private fun searchXunlei(query: String): List<OnlineSubtitleHit> =
    parseXunleiSubtitles(String(httpGet(
        "https://api-shoulei-ssl.xunlei.com/oracle/subtitle?name=" + enc(query)), Charsets.UTF_8)).take(20)

// ---------- SubHD（免密钥） ----------

internal fun parseSubHdSearch(html: String): List<OnlineSubtitleHit> {
    val hits = LinkedHashMap<String, OnlineSubtitleHit>()
    val anchor = Regex("""<a[^>]+href="/a/([A-Za-z0-9]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    for (match in anchor.findAll(html)) {
        val id = match.groupValues[1]
        val text = match.groupValues[2]
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&")
            .replace(Regex("\\s+"), " ").trim()
        if (text.length < 2) continue
        val existing = hits[id]
        if (existing == null || text.length > existing.title.length) {
            hits[id] = OnlineSubtitleHit("SubHD", text, "", id)
        }
    }
    return hits.values.toList()
}

private fun searchSubHd(query: String): List<OnlineSubtitleHit> {
    val html = String(httpGet("https://subhd.tv/search/${enc(query)}"), Charsets.UTF_8)
    return parseSubHdSearch(html).take(20)
}

private fun downloadSubHd(hit: OnlineSubtitleHit): ByteArray {
    val detailUrl = "https://subhd.tv/a/${hit.id}"
    val html = String(httpGet(detailUrl), Charsets.UTF_8)
    val sid = Regex("""sid="([^"]+)"""").find(html)?.groupValues?.get(1)
    val dtoken = Regex("""dtoken1="([^"]+)"""").find(html)?.groupValues?.get(1)
    if (sid != null && dtoken != null) {
        val text = httpPostForm(
            "https://subhd.tv/ajax/down_ajax",
            mapOf("sub_id" to sid, "dtoken1" to dtoken), detailUrl,
        )
        val json = runCatching { JSONObject(text) }.getOrNull()
        val url = json?.optString("url").orEmpty()
            .ifBlank { json?.optJSONObject("data")?.optString("url").orEmpty() }
        if (url.isNotBlank()) {
            return httpGet(if (url.startsWith("http")) url else "https://subhd.tv$url")
        }
    }
    // 验证码挡下载接口时走预览兜底：详情页文件列表的 data-sid / data-fname
    val previewA = Regex("""data-sid="([^"]+)"[^>]*data-fname="([^"]+)"""").find(html)
    val previewB = Regex("""data-fname="([^"]+)"[^>]*data-sid="([^"]+)"""").find(html)
    val dasid = previewA?.groupValues?.get(1) ?: previewB?.groupValues?.get(2)
    val dafname = previewA?.groupValues?.get(2) ?: previewB?.groupValues?.get(1)
    if (dasid != null && dafname != null) {
        val text = httpPostForm(
            "https://subhd.tv/ajax/file_ajax",
            mapOf("dasid" to dasid, "dafname" to dafname), detailUrl,
        )
        val fileData = runCatching { JSONObject(text).optString("filedata") }.getOrDefault("")
        if (fileData.isNotBlank()) {
            return runCatching { Base64.decode(fileData, Base64.DEFAULT) }
                .getOrDefault(fileData.toByteArray(Charsets.UTF_8))
        }
    }
    throw IllegalStateException("SubHD 下载被拦（可能要验证码），换一条或填射手/OpenSubtitles 凭据")
}

// ---------- 射手网 Assrt ----------

private fun searchAssrt(query: String, token: String): List<OnlineSubtitleHit> {
    val url = "https://api.assrt.net/v1/sub/search?token=${enc(token)}&q=${enc(query)}&count=20"
    val json = JSONObject(String(httpGet(url), Charsets.UTF_8))
    val subs = json.optJSONObject("sub")?.optJSONArray("subs") ?: return emptyList()
    return buildList {
        for (i in 0 until subs.length()) {
            val sub = subs.optJSONObject(i) ?: continue
            val id = sub.optInt("id").takeIf { it > 0 }?.toString()
                ?: sub.optString("id").takeIf { it.isNotBlank() } ?: continue
            val title = sub.optString("native_name").ifBlank { sub.optString("videoname") }
                .ifBlank { sub.optString("title") }.ifBlank { "射手字幕 $id" }
            val detail = listOf(sub.optString("lang"), sub.optString("subtype"))
                .filter { it.isNotBlank() }.joinToString(" · ")
            add(OnlineSubtitleHit("射手网", title, detail, id))
        }
    }
}

private fun downloadAssrt(hit: OnlineSubtitleHit, token: String): ByteArray {
    val url = "https://api.assrt.net/v1/sub/detail?token=${enc(token)}&id=${enc(hit.id)}"
    val json = JSONObject(String(httpGet(url), Charsets.UTF_8))
    val sub = json.optJSONObject("sub")?.optJSONArray("subs")?.optJSONObject(0)
        ?: throw IllegalStateException("射手网没有返回下载地址")
    val direct = sub.optString("url")
    if (direct.isNotBlank()) return httpGet(direct)
    val files = sub.optJSONArray("filelist")
    if (files != null && files.length() > 0) {
        // 多文件包逐个下，拼成 zip 形态交给统一解压挑选：这里直接取第一个字幕文件
        for (i in 0 until files.length()) {
            val file = files.optJSONObject(i) ?: continue
            val name = file.optString("f").ifBlank { file.optString("filename") }
            val fileUrl = file.optString("url")
            if (fileUrl.isNotBlank() && isSubtitleName(name.ifBlank { fileUrl })) {
                return httpGet(fileUrl)
            }
        }
        val firstUrl = files.optJSONObject(0)?.optString("url").orEmpty()
        if (firstUrl.isNotBlank()) return httpGet(firstUrl)
    }
    throw IllegalStateException("射手网没有返回下载地址")
}

// ---------- OpenSubtitles ----------

private fun openSubHeaders(key: String) = mapOf(
    "Api-Key" to key,
    "User-Agent" to "GDriplay v1.0",
    "Accept" to "application/json",
)

private fun searchOpenSub(query: String, key: String): List<OnlineSubtitleHit> {
    val url = "https://api.opensubtitles.com/api/v1/subtitles?query=${enc(query)}" +
        "&languages=zh-cn,zh-tw,en&order_by=download_count&order_direction=desc"
    val json = JSONObject(String(httpGet(url, openSubHeaders(key)), Charsets.UTF_8))
    val data = json.optJSONArray("data") ?: return emptyList()
    return buildList {
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val attrs = item.optJSONObject("attributes") ?: continue
            val file = attrs.optJSONArray("files")?.optJSONObject(0) ?: continue
            val fileId = file.optLong("file_id").takeIf { it > 0 } ?: continue
            val title = file.optString("file_name")
                .ifBlank { attrs.optString("release") }.ifBlank { "OpenSubtitles $fileId" }
            add(OnlineSubtitleHit("OpenSubtitles", title, attrs.optString("language"), fileId.toString()))
            if (size >= 20) break
        }
    }
}

private fun downloadOpenSub(hit: OnlineSubtitleHit, key: String): ByteArray {
    val body = RequestBody.create(
        MediaType.parse("application/json"),
        JSONObject().put("file_id", hit.id.toLong()).toString(),
    )
    val builder = Request.Builder().url("https://api.opensubtitles.com/api/v1/download").post(body)
    openSubHeaders(key).forEach { (k, v) -> builder.header(k, v) }
    builder.header("Content-Type", "application/json")
    val link = subClient.newCall(builder.build()).execute().use { response ->
        val text = response.body()?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("OpenSubtitles 下载 HTTP ${response.code()}")
        JSONObject(text).optString("link")
    }
    if (link.isBlank()) throw IllegalStateException("OpenSubtitles 没有返回下载链接")
    return httpGet(link)
}

// ---------- SubDL ----------

private fun searchSubDl(query: String, key: String): List<OnlineSubtitleHit> {
    val url = "https://api.subdl.com/api/v1/subtitles?api_key=" + enc(key) +
        "&film_name=" + enc(query) + "&languages=ZH,EN"
    val json = JSONObject(String(httpGet(url, mapOf("Accept" to "application/json")), Charsets.UTF_8))
    val subs = json.optJSONArray("subtitles") ?: return emptyList()
    return buildList {
        for (i in 0 until subs.length()) {
            val item = subs.optJSONObject(i) ?: continue
            val dlUrl = item.optString("url").takeIf { it.isNotBlank() } ?: continue
            val title = item.optString("release_name").ifBlank { item.optString("name") }
                .ifBlank { "SubDL 字幕" }
            val lang = item.optString("language").ifBlank { item.optString("lang") }
            add(OnlineSubtitleHit("SubDL", title, lang, dlUrl))
            if (size >= 20) break
        }
    }
}

private fun downloadSubDl(hit: OnlineSubtitleHit, key: String): ByteArray {
    val url = if (hit.id.startsWith("http")) hit.id else "https://dl.subdl.com" + hit.id
    // 匿名下载被拦时带 x-api-key 头重试（官方文档的鉴权方式，key 不进 URL）
    return runCatching { httpGet(url) }
        .getOrElse { httpGet(url, mapOf("x-api-key" to key)) }
}

// ---------- 下载落地：解压挑选 + 编码转 UTF-8 ----------

internal fun isSubtitleName(name: String): Boolean {
    val lower = name.lowercase()
    return listOf(".srt", ".ass", ".ssa", ".vtt").any { lower.endsWith(it) }
}

internal fun pickSubtitleFile(files: List<Pair<String, ByteArray>>, episode: Int?): Pair<String, ByteArray>? =
    files.filter { isSubtitleName(it.first) }
        .maxByOrNull { episodeScore(it.first, episode) * 2 + chineseScore(it.first) }

internal fun unzipSubtitles(bytes: ByteArray): List<Pair<String, ByteArray>> {
    val out = mutableListOf<Pair<String, ByteArray>>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
            if (!entry.isDirectory && isSubtitleName(entry.name)) {
                out += entry.name.substringAfterLast('/') to zip.readBytes()
            }
            entry = zip.nextEntry
        }
    }
    return out
}

internal fun subtitleBytesToUtf8(bytes: ByteArray): ByteArray {
    val utf8 = String(bytes, Charsets.UTF_8)
    // UTF-8 解出替换符说明多半是 GBK/GB18030，按中文编码重解
    return if (utf8.contains('�')) {
        String(bytes, Charset.forName("GB18030")).toByteArray(Charsets.UTF_8)
    } else {
        bytes
    }
}

suspend fun searchOnlineSubtitles(title: String): List<OnlineSubtitleHit> = coroutineScope {
    val (query, episode) = onlineSubQuery(title)
    if (query.isBlank()) return@coroutineScope emptyList()
    val assrt = OnlineSubtitleStore.assrtToken()
    val openSub = OnlineSubtitleStore.openSubKey()
    val subDl = OnlineSubtitleStore.subDlKey()
    val jobs = mutableListOf(
        async(Dispatchers.IO) { runCatching { searchXunlei(query) }.getOrDefault(emptyList()) },
        async(Dispatchers.IO) { runCatching { searchSubHd(query) }.getOrDefault(emptyList()) },
    )
    if (assrt.isNotBlank()) {
        jobs += async(Dispatchers.IO) { runCatching { searchAssrt(query, assrt) }.getOrDefault(emptyList()) }
    }
    if (openSub.isNotBlank()) {
        jobs += async(Dispatchers.IO) { runCatching { searchOpenSub(query, openSub) }.getOrDefault(emptyList()) }
    }
    if (subDl.isNotBlank()) {
        jobs += async(Dispatchers.IO) { runCatching { searchSubDl(query, subDl) }.getOrDefault(emptyList()) }
    }
    jobs.awaitAll().flatten()
        .sortedByDescending { episodeScore(it.title, episode) * 2 + chineseScore(it.title + it.detail) }
        .take(40)
}

/** 下载一条在线字幕并落地为本地字幕文件，返回路径（现有外挂引擎直接吃） */
suspend fun downloadOnlineSubtitle(context: Context, hit: OnlineSubtitleHit, title: String): String =
    withContext(Dispatchers.IO) {
        val (_, episode) = onlineSubQuery(title)
        val bytes = when (hit.source) {
            "迅雷字幕" -> httpGet(hit.id)
            "射手网" -> downloadAssrt(hit, OnlineSubtitleStore.assrtToken())
            "OpenSubtitles" -> downloadOpenSub(hit, OnlineSubtitleStore.openSubKey())
            "SubDL" -> downloadSubDl(hit, OnlineSubtitleStore.subDlKey())
            else -> downloadSubHd(hit)
        }
        val picked: Pair<String, ByteArray> = when {
            bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() ->
                pickSubtitleFile(unzipSubtitles(bytes), episode)
                    ?: throw IllegalStateException("压缩包里没有 srt/ass/vtt 字幕")
            bytes.size >= 4 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'a'.code.toByte() ->
                throw IllegalStateException("这条是 RAR 包，暂不支持，换一条")
            else -> (hit.title.substringAfterLast('/').ifBlank { "subtitle.srt" }) to bytes
        }
        val ext = picked.first.substringAfterLast('.', "srt").lowercase()
            .takeIf { it in listOf("srt", "ass", "ssa", "vtt") } ?: "srt"
        val dir = File(context.cacheDir, "online-subtitles").apply { mkdirs() }
        val file = File(dir, "${hit.source}-${hit.id.hashCode()}.$ext")
        file.writeBytes(subtitleBytesToUtf8(picked.second))
        file.absolutePath
    }

// ---------- 设置弹层：在线字幕站凭据（照参照视频） ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineSubtitleCredentialSheet(onDismiss: () -> Unit, onSaved: () -> Unit = {}) {
    var assrt by remember { mutableStateOf(OnlineSubtitleStore.assrtToken()) }
    var openSub by remember { mutableStateOf(OnlineSubtitleStore.openSubKey()) }
    var subDl by remember { mutableStateOf(OnlineSubtitleStore.subDlKey()) }
    val context = LocalContext.current
    fun save() {
        OnlineSubtitleStore.save(assrt, openSub, subDl)
        Toast.makeText(context, "凭据已保存", Toast.LENGTH_SHORT).show()
        onSaved()
        onDismiss()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("在线字幕站凭据", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { save() }) { Text("保存") }
                TextButton(onClick = onDismiss) { Text("✕") }
            }
            Text("仅保存在本机，用于解锁射手网、OpenSubtitles 与 SubDL",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text("SubHD 免密钥可用；下方填写个人免费 Token 可启用射手网、OpenSubtitles 与 SubDL 在线检索。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text("射手网(伪) Assrt API Token (assrt.net 个人中心获取)", fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = assrt, onValueChange = { assrt = it }, singleLine = true,
                placeholder = { Text("32位 Token") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Text("OpenSubtitles REST v1 API Key (opensubtitles.com)", fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = openSub, onValueChange = { openSub = it }, singleLine = true,
                placeholder = { Text("API Key") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Text("SubDL API Key (subdl.com 个人中心获取)", fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = subDl, onValueChange = { subDl = it }, singleLine = true,
                placeholder = { Text("API Key") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("保存凭据", fontSize = 16.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------- 播放器字幕面板：在线搜刮区 ----------

@Composable
fun OnlineSubtitleSearchSection(session: PlayerSession, onPicked: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var hits by remember { mutableStateOf<List<OnlineSubtitleHit>?>(null) }
    var error by remember { mutableStateOf("") }
    var showCredential by remember { mutableStateOf(false) }
    var queryText by remember(session.title) { mutableStateOf(onlineSubQuery(session.title).first) }
    fun doSearch(autoBest: Boolean) {
        searching = true; error = ""
        scope.launch {
            runCatching { searchOnlineSubtitles(queryText) }
                .onSuccess { found ->
                    hits = found
                    if (found.isEmpty()) {
                        error = "没有搜到字幕，换个片名再试；或在设置填 Assrt / OpenSubtitles / SubDL 密钥解锁更多源"
                    } else if (autoBest) {
                        val best = found.first()
                        downloading = best.source + best.id
                        runCatching { downloadOnlineSubtitle(context, best, session.title) }
                            .onSuccess { path ->
                                session.selectExternalSubtitle(path)
                                Toast.makeText(context, "已按片名/集数/语言自动选最佳字幕加载", Toast.LENGTH_SHORT).show()
                                onPicked()
                            }
                            .onFailure { error = it.message ?: "下载失败，手动选一条" }
                        downloading = null
                    }
                }
                .onFailure { error = it.message ?: "搜索失败" }
            searching = false
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        OutlinedTextField(
            value = queryText, onValueChange = { queryText = it }, singleLine = true,
            placeholder = { Text("搜片名") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { doSearch(autoBest = true) }, enabled = !searching) {
                if (searching) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                }
                Text(if (searching) "搜刮中…" else "一键下载最佳字幕")
            }
            Spacer(Modifier.size(8.dp))
            TextButton(onClick = { doSearch(autoBest = false) }, enabled = !searching) { Text("搜刮") }
            TextButton(onClick = { showCredential = true }) {
                Text(if (OnlineSubtitleStore.configured) "凭据已配置" else "填凭据")
            }
        }
        Text(
            text = "内置迅雷字幕 + SubHD 免登录；设置填 Assrt / OpenSubtitles / SubDL 密钥解锁更多源",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        if (error.isNotBlank()) {
            Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 4.dp))
        }
        hits?.forEach { hit ->
            val key = hit.source + hit.id
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(hit.title, fontSize = 13.sp, maxLines = 2)
                    Text(
                        listOf(hit.source, hit.detail).filter { it.isNotBlank() }.joinToString(" · "),
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (downloading == key) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(
                        onClick = {
                            downloading = key; error = ""
                            scope.launch {
                                runCatching { downloadOnlineSubtitle(context, hit, session.title) }
                                    .onSuccess { path ->
                                        session.selectExternalSubtitle(path)
                                        Toast.makeText(context, "字幕已加载", Toast.LENGTH_SHORT).show()
                                        onPicked()
                                    }
                                    .onFailure { error = it.message ?: "下载失败" }
                                downloading = null
                            }
                        },
                        enabled = downloading == null,
                    ) { Text("下载") }
                }
            }
        }
    }
    if (showCredential) {
        OnlineSubtitleCredentialSheet(onDismiss = { showCredential = false })
    }
}
