package com.github.tvbox.osc.mobile.ui.resources

import android.app.Activity
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.LocalScriptSourceStore
import com.github.tvbox.osc.mobile.data.live.LiveConfigEntry
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import com.github.tvbox.osc.mobile.ui.local.LocalConfig
import com.github.tvbox.osc.mobile.ui.local.LocalConfigImporter
import com.github.tvbox.osc.mobile.ui.local.rememberLocalConfigActions
import com.github.tvbox.osc.mobile.ui.local.rememberLocalScriptMultiPicker
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormField
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private enum class ResKind(val label: String) { CAT("猫源"), LIVE("直播"), PY("Py"), CUSTOM("自定义") }
private enum class ResLayout { GRID, LIST, FOLDER }
private enum class ResSort { DEFAULT, LATENCY, NAME }
private enum class AddKind { TVBOX, LIVE, HTML, FILES, ZIP, CUSTOM }

private data class ResItem(
    val kind: ResKind,
    val key: String,
    val name: String,
    val sub: String,
    val url: String,
    val current: Boolean,
    val apiLine: ApiLine? = null,
    val live: LiveConfigEntry? = null,
    val record: LocalScriptSourceStore.Record? = null,
    val count: Int = 1,
)

private object ResourcePrefs {
    private fun json(key: String): JSONObject =
        runCatching { JSONObject(Hawk.get(key, "{}") ?: "{}") }.getOrDefault(JSONObject())
    fun latency(): MutableMap<String, Long> {
        val o = json("resource_latency"); val m = mutableMapOf<String, Long>()
        o.keys().forEach { m[it] = o.optLong(it, -2) }; return m
    }
    fun putLatency(map: Map<String, Long>) {
        val o = JSONObject(); map.forEach { (k, v) -> o.put(k, v) }
        Hawk.put("resource_latency", o.toString())
    }
    fun avatars(): MutableMap<String, String> {
        val o = json("resource_avatars"); val m = mutableMapOf<String, String>()
        o.keys().forEach { m[it] = o.optString(it) }; return m
    }
    fun putAvatars(map: Map<String, String>) {
        val o = JSONObject(); map.forEach { (k, v) -> o.put(k, v) }
        Hawk.put("resource_avatars", o.toString())
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ResourceScreen(onApplied: () -> Unit, apiVm: ApiConfigViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = context as Activity
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val lines by apiVm.lines.collectAsStateWithLifecycle()
    val activeUrl by apiVm.activeUrl.collectAsStateWithLifecycle()
    val liveConfigs by LiveConfigStore.configs.collectAsStateWithLifecycle()
    val liveCurrent by LiveConfigStore.currentId.collectAsStateWithLifecycle()

    var tick by remember { mutableIntStateOf(0) }
    var category by remember { mutableStateOf<ResKind?>(null) }
    var query by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showManage by remember { mutableStateOf(false) }
    var addKind by remember { mutableStateOf<AddKind?>(null) }
    var layout by remember { mutableStateOf(runCatching { ResLayout.valueOf(Hawk.get("resource_layout", "GRID")) }.getOrDefault(ResLayout.GRID)) }
    var sort by remember { mutableStateOf(runCatching { ResSort.valueOf(Hawk.get("resource_sort", "DEFAULT")) }.getOrDefault(ResSort.DEFAULT)) }
    var showAll by remember { mutableStateOf(Hawk.get("resource_show_all", true)) }
    var daily by remember { mutableStateOf(Hawk.get("resource_daily_update", false)) }
    val latency = remember { mutableStateMapOf<String, Long>().apply { putAll(ResourcePrefs.latency()) } }
    val avatars = remember { mutableStateMapOf<String, String>().apply { putAll(ResourcePrefs.avatars()) } }
    val testing = remember { mutableStateMapOf<String, Boolean>() }
    var editingItem by remember { mutableStateOf<ResItem?>(null) }
    var editName by remember { mutableStateOf("") }
    var editUrl by remember { mutableStateOf("") }
    var editKind by remember { mutableStateOf(ResKind.CAT) }
    var editUa by remember { mutableStateOf("") }
    var editEpg by remember { mutableStateOf("") }
    var editLogo by remember { mutableStateOf("") }
    var editKey by remember { mutableStateOf("") }
    var editExt by remember { mutableStateOf("") }
    var editType by remember { mutableIntStateOf(4) }
    var deleting by remember { mutableStateOf<ResItem?>(null) }
    var avatarTarget by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    // TVBox / ZIP 表单状态（本地配置选择回填）
    var formName by remember { mutableStateOf("") }
    var formUrl by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var customKey by remember { mutableStateOf("") }
    var customType by remember { mutableIntStateOf(4) }
    var customExt by remember { mutableStateOf("") }
    var menuItem by remember { mutableStateOf<ResItem?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showBubble by remember { mutableStateOf(false) }
    val closedFolders = remember { mutableStateMapOf<String, Boolean>() }
    val presets = remember { mutableStateMapOf<String, Int>().apply {
        val o = runCatching { JSONObject(Hawk.get("resource_presets", "{}") ?: "{}") }.getOrDefault(JSONObject())
        o.keys().forEach { put(it, o.optInt(it, -1)) }
    } }
    // 直播表单（照 HTML：名称/粘贴链接/本地配置/地址/高级 UA·EPG·台标）
    var liveName by remember { mutableStateOf("") }
    var liveUrl by remember { mutableStateOf("") }
    var liveUa by remember { mutableStateOf("") }
    var liveEpg by remember { mutableStateOf("") }
    var liveLogo by remember { mutableStateOf("") }
    var liveLocalName by remember { mutableStateOf("") }
    var liveLocalPath by remember { mutableStateOf("") }
    var advOpen by remember { mutableStateOf(false) }
    var formBusy by remember { mutableStateOf(false) }
    var pendingUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingSummary by remember { mutableStateOf("") }
    val localConfig = rememberLocalConfigActions("选择配置文件") { api, name ->
        formUrl = api; formError = null
        if (formName.isBlank()) formName = name
    }

    val items = remember(lines, activeUrl, liveConfigs, liveCurrent, tick) {
        val cat = lines.map { line ->
            ResItem(ResKind.CAT, "cat:" + line.url, line.name, "猫源",
                line.url, line.url == activeUrl, apiLine = line)
        }
        val live = liveConfigs.map { e ->
            ResItem(ResKind.LIVE, "live:" + e.id, e.name, "直播", e.url, e.id == liveCurrent, live = e)
        }
        val records = LocalScriptSourceStore.records()
        val py = records
            .filter { it.type == "py" || it.type == "php" }
            .map { r -> ResItem(ResKind.PY, "py:" + r.id, r.name, "Py", r.path.ifBlank { r.apiUrl.orEmpty() }, false, record = r) }
        // 自定义站源 T0/T1/T4（+HTML 网页/JS 脚本）也进资源页，照接口配置里的自定义站源同一份数据
        val custom = records
            .filter { it.type !in setOf("py", "php") }
            .map { r ->
                val tag = when {
                    r.siteType == 0 -> "自定义 · T0 XML"
                    r.siteType == 1 -> "自定义 · T1 JSON"
                    r.siteType == 7 -> "自定义 · HTML 网页"
                    r.path.isBlank() -> "自定义 · T${r.siteType ?: 4} HTTP"
                    else -> "自定义 · ${r.type.uppercase()}"
                }
                ResItem(ResKind.CUSTOM, "custom:" + r.id, r.name, "自定义",
                    r.apiUrl.orEmpty().ifBlank { r.path }, false, record = r)
            }
        cat + live + py + custom
    }
    val counts = ResKind.entries.associateWith { k -> items.count { it.kind == k } }
    val visible = items
        .filter { category == null || it.kind == category }
        .filter { query.isBlank() || it.name.contains(query, true) || it.url.contains(query, true) }
        .let { list ->
            when (sort) {
                ResSort.DEFAULT -> list
                ResSort.NAME -> list.sortedBy { it.name.lowercase() }
                ResSort.LATENCY -> list.sortedBy { latency[it.key]?.takeIf { v -> v >= 0 } ?: Long.MAX_VALUE }
            }
        }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    // 测速口径：http 真发 Range 请求计到响应头；本地/Node 包不许拿
    // 文件存在冒充 0ms——当前包探本地服务 /config，探不到就是失败，
    // 不是当前的本地包没启动显示「未启动」灰色，不启动它测速。
    suspend fun measure(item: ResItem): Long = withContext(Dispatchers.IO) {
        val url = item.url.trim()
        val target = when {
            url.startsWith("http://") || url.startsWith("https://") -> url
            item.current -> "http://127.0.0.1:36987/config"
            else -> return@withContext -2L
        }
        val start = System.nanoTime()
        val ok = runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
            val req = Request.Builder().url(target).header("Range", "bytes=0-0")
                .apply { item.live?.ua?.takeIf { it.isNotBlank() }?.let { header("User-Agent", it) } }
                .build()
            client.newCall(req).execute().use { it.isSuccessful || it.code() == 416 }
        }.getOrDefault(false)
        if (ok) maxOf(1L, (System.nanoTime() - start) / 1_000_000) else -1L
    }

    fun testOne(item: ResItem) {
        if (testing[item.key] == true) return
        testing[item.key] = true
        scope.launch {
            val ms = measure(item)
            latency[item.key] = ms
            ResourcePrefs.putLatency(latency)
            testing[item.key] = false
            toast(when { ms >= 0 -> "${item.name} 测速：${formatMs(ms)}"; ms == -2L -> "${item.name} 未启动，切换为当前后再测"; else -> "${item.name} 测速：超时" })
        }
    }

    fun refreshSubscriptions(manual: Boolean) {
        if (refreshing) return
        refreshing = true
        scope.launch {
            val targets = items.filter { it.url.startsWith("http") }
            val sem = Semaphore(4)
            val results = targets.map { item -> async { sem.withPermit { item.key to measure(item) } } }.awaitAll()
            results.forEach { (k, v) -> latency[k] = v }
            ResourcePrefs.putLatency(latency)
            Hawk.put("resource_last_refresh", System.currentTimeMillis())
            // 当前接口/直播订阅真刷新：接口重拉配置，直播通知频道页重载
            // 完成时按壳子当前接口复核：测速期间用户可能已切本地包，
            // 拿旧 activeUrl force apply 会把当前接口切回去并停掉本地
            // 包 Node worker（本地包不能用）。当前是本地包不重拉。
            val curUrl = apiVm.activeUrl.value
            lines.firstOrNull { it.url == curUrl && it.url.startsWith("http") }
                ?.let { apiVm.apply(it, activity, force = true) { onApplied() } }
            LiveConfigStore.bump()
            refreshing = false
            val ok = results.count { it.second >= 0 }
            if (manual) toast("订阅已刷新：$ok/${results.size} 可达")
        }
    }

    LaunchedEffect(Unit) {
        apiVm.refresh()
        if (daily && System.currentTimeMillis() - Hawk.get("resource_last_refresh", 0L) > 24 * 3600_000L) {
            refreshSubscriptions(manual = false)
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = avatarTarget; avatarTarget = null
        if (uri != null && target != null) scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.filesDir, "resource-avatars").apply { mkdirs() }
                    val file = File(dir, md5(target) + ".img")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { input.copyTo(it) }
                    } ?: error("empty")
                    file.absolutePath
                }.getOrNull()
            }
            if (path != null) {
                avatars[target] = path; ResourcePrefs.putAvatars(avatars); tick++; toast("头像已更换")
            } else toast("头像读取失败")
        }
    }

    val htmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(context, uri) ?: "page.html"
                    val dir = File(context.filesDir, "html-sources").apply { mkdirs() }
                    val file = File(dir, md5(uri.toString()) + "-" + name)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { input.copyTo(it) }
                    } ?: error("empty")
                    file to name.substringBeforeLast('.')
                }.getOrNull()
            }
            if (copied != null) {
                formUrl = "file://" + copied.first.absolutePath
                if (formName.isBlank()) formName = copied.second
                formError = null
            } else toast("HTML 文件读取失败")
        }
    }

    val pickFiles = rememberLocalScriptMultiPicker { uris ->
        pendingUris = uris
        pendingSummary = "已选 ${uris.size} 个文件：" + uris.joinToString("、") { displayName(context, it) ?: it.lastPathSegment.orEmpty() }
        formError = null
    }
    fun doImportFiles() {
        val uris = pendingUris
        if (uris.isEmpty()) { formError = "先选择文件或猫源文件夹"; return }
        val scripts = mutableListOf<Uri>(); val configs = mutableListOf<Uri>()
        uris.forEach { uri ->
            val name = (displayName(context, uri) ?: "").lowercase()
            if (name.endsWith(".py") || name.endsWith(".js")) scripts += uri else configs += uri
        }
        if (scripts.isNotEmpty()) apiVm.importLocalScripts(activity, scripts) { count ->
            tick++; if (count > 0) { onApplied(); toast("已导入 $count 个站源") }
        }
        if (configs.isNotEmpty()) scope.launch {
            val importer = LocalConfigImporter(context)
            var done = 0
            configs.forEach { uri ->
                runCatching { importer.importFile(uri, LocalConfigImporter.Mode.COPY) }
                    .onSuccess { cfg -> done++; apiVm.save(null, cfg.name, cfg.api, activity) { onApplied() } }
            }
            tick++
            toast(if (done > 0) "已导入 $done 个配置" else "配置导入失败")
        }
        pendingUris = emptyList(); pendingSummary = ""; addKind = null
    }
    val liveFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(context, uri) ?: "live.m3u"
                    val dir = File(context.filesDir, "live-sources").apply { mkdirs() }
                    val file = File(dir, md5(uri.toString()) + "-" + name)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { input.copyTo(it) }
                    } ?: error("empty")
                    file to name
                }.getOrNull()
            }
            if (copied != null) {
                liveLocalPath = copied.first.absolutePath; liveLocalName = copied.second
                liveUrl = ""; formError = null
                if (liveName.isBlank()) liveName = copied.second.substringBeforeLast('.')
            } else toast("本地配置读取失败")
        }
    }
    fun countChannels(text: String): Int {
        // toList().size, not Sequence.count(): the published host 1.0.35
        // build R8-stripped SequencesKt.count(Sequence), so ui 1.0.36
        // importing it was rejected on device (2026-12-26). toList is in
        // that host's exports.
        val ext = Regex("#EXTINF").findAll(text).toList().size
        if (ext > 0) return ext
        return text.lines().count { Regex("[,，]\\s*(https?|rtmp|rtsp)://").containsMatchIn(it) }
    }
    suspend fun fetchText(url: String, ua: String = ""): String? = withContext(Dispatchers.IO) {
        runCatching {
            val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
            val req = Request.Builder().url(url)
                .apply { if (ua.isNotBlank()) header("User-Agent", ua) }.build()
            client.newCall(req).execute().use { if (it.isSuccessful) it.body()?.string() else null }
        }.getOrNull()
    }

    // ===== HTML zi-yuan-ye 原件打包 WebView + Native 桥接真数据 =====
    // 抽屉改原生 ModalBottomSheet 承载（ui 1.0.42）：主 WebView 只画主体，
    // sheet 内第二 WebView 加载同一 HTML 抽屉模式。网页 fixed 抽屉盖网格
    // +壳子推数据组合真机交替闪/文字拉伸（1.0.41 冻结背景未治），原生
    // sheet 是原生图层，与之前原生版一样稳，内容仍是定版 HTML 一模一样。
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var drawerWebView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var drawerReady by remember { mutableStateOf(false) }
    var sheetName by remember { mutableStateOf<String?>(null) }
    var sheetMenuId by remember { mutableStateOf<String?>(null) }
    var sheetSession by remember { mutableIntStateOf(0) }
    var sheetHeightDp by remember { mutableStateOf(520f) }
    var searchOpen by remember { mutableStateOf(false) }
    fun js(code: String) { webView?.post { webView?.evaluateJavascript(code, null) } }
    fun jsDrawer(code: String) { drawerWebView?.post { drawerWebView?.evaluateJavascript(code, null) } }
    fun jsToast(msg: String) {
        val code = "window.__toast && __toast(${JSONObject.quote(msg)})"
        if (sheetName != null) jsDrawer(code) else js(code)
    }
    fun closeDrawerJs() {
        sheetName = null
        jsDrawer("window.__closeDrawer && __closeDrawer()")
    }

    fun setCurrent(item: ResItem) {
        when (item.kind) {
            ResKind.CAT -> {
                val line = item.apiLine
                if (line != null) apiVm.apply(line, activity) { onApplied(); closeDrawerJs(); tick++; toast("已切换到「${line.name}」") }
                else jsToast("「${item.name}」没有可切换的接口地址")
            }
            ResKind.LIVE -> {
                val e = item.live
                if (e != null) { LiveConfigStore.setCurrent(e.id); closeDrawerJs(); tick++; toast("已切换到「${e.name}」") }
                else jsToast("「${item.name}」没有可切换的直播配置")
            }
            ResKind.PY, ResKind.CUSTOM -> {
                val r = item.record
                if (r == null) jsToast("「${item.name}」没有可切换的站源记录")
                else
                scope.launch {
                    withContext(Dispatchers.IO) { LocalScriptSourceStore.pinRecordByKey(r.key) }
                    val agg = apiVm.lines.value.firstOrNull { LocalScriptSourceStore.isAggregate(it.url) }
                    if (agg != null) apiVm.apply(agg, activity, force = true) { onApplied(); toast("已设为当前「${r.name}」") }
                    else apiVm.syncLocalScriptSources(activity, activateIfAvailable = true) { onApplied(); tick++ }
                }
            }
        }
    }

    val presetIcons = listOf(
        "layers" to "t-orange", "play" to "t-green", "tv" to "t-purple",
        "book" to "t-yellow", "link" to "t-pink", "clapper" to "t-yellow",
    )
    fun stateJson(): String {
        val arr = org.json.JSONArray()
        items.forEach { item ->
            val ms = latency[item.key]
            val (icon, tile) = presets[item.key]?.let { presetIcons.getOrNull(it) } ?: when (item.kind) {
                ResKind.CAT -> "layers" to "t-orange"
                ResKind.LIVE -> "play" to "t-green"
                ResKind.PY -> "book" to "t-yellow"
                ResKind.CUSTOM -> "link" to "t-pink"
            }
            val avatarPath = avatars[item.key]
            val avatar = avatarPath?.let { p ->
                runCatching {
                    val f = File(p); if (!f.isFile || f.length() > 2_000_000) null
                    else "data:image/*;base64," + android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
                }.getOrNull()
            }
            arr.put(JSONObject().apply {
                put("id", item.key)
                put("cat", when (item.kind) {
                    ResKind.CAT -> "cat"; ResKind.LIVE -> "live"; ResKind.PY -> "py"; ResKind.CUSTOM -> "custom"
                })
                put("name", item.name); put("sub", item.sub)
                put("icon", icon); put("tile", tile)
                put("current", item.current)
                put("lat", when { ms == null -> "未测速"; ms == -2L -> "未启动"; ms < 0 -> "超时"; else -> formatMs(ms) })
                put("latCls", when { ms == null || ms == -2L -> "gray"; ms < 0 -> "red"; ms < 1000 -> "green"; else -> "orange" })
                if (ms != null && ms >= 0) put("ms", ms) else put("ms", JSONObject.NULL)
                put("host", hostOf(item.url).takeIf { item.url.startsWith("http") } ?: "")
                put("url", item.url)
                put("avatar", avatar ?: JSONObject.NULL)
                put("ua", item.live?.ua ?: ""); put("epg", item.live?.epg ?: ""); put("logo", item.live?.logo ?: "")
                put("key", item.record?.key ?: ""); put("ext", item.record?.ext ?: "")
                put("siteType", item.record?.siteType ?: 4)
                put("isRecord", item.record != null)
                put("isHttpRecord", item.record != null && item.record.path.isBlank())
            })
        }
        return JSONObject().apply {
            put("items", arr)
            put("settings", JSONObject().apply {
                put("layout", layout.name.lowercase())
                put("sort", sort.name.lowercase())
                put("showAll", showAll); put("daily", daily)
            })
        }.toString()
    }
    // 数据没变不重复推；主页面与抽屉页各自去重，ready 时强制推防空白
    val lastMainJson = remember { arrayOfNulls<String>(1) }
    val lastDrawerJson = remember { arrayOfNulls<String>(1) }
    fun pushState(force: Boolean = false) {
        val json = stateJson()
        val code = "window.__applyState && __applyState(${JSONObject.quote(json)})"
        if (force || json != lastMainJson[0]) { lastMainJson[0] = json; js(code) }
        if (drawerReady && (force || json != lastDrawerJson[0])) { lastDrawerJson[0] = json; jsDrawer(code) }
    }
    // 底部栏避让：壳子底部栏实际占高（含间隙/系统栏，MobileRoot 的
    // LocalBottomNavigationInset）传给页面 --bottom-padding，抽屉和列表
    // 底部不再被底部栏压住。取不到时照 MobileRoot 兜底 116dp。
    val bottomClearance = com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(116.dp)
    val bottomClearanceState = rememberUpdatedState(bottomClearance)
    // 静止抖动修复：避让值没变不重复推，setProperty 会改抽屉/列表布局，
    // inset 反复变化（系统栏/输入法/showNav）时整页跟着跳。
    val lastBottomPx = remember { intArrayOf(-1) }
    fun pushBottomPadding() {
        val px = kotlin.math.round(bottomClearanceState.value.value).toInt()
        if (px == lastBottomPx[0]) return
        lastBottomPx[0] = px
        js("document.documentElement.style.setProperty('--bottom-padding','${px}px')")
    }

    fun deleteItem(item: ResItem) {
        when (item.kind) {
            ResKind.CAT -> if (item.apiLine == null) jsToast("「${item.name}」没有可删除的接口") else item.apiLine.let { line ->
                if (LocalScriptSourceStore.isAggregate(line.url)) {
                    apiVm.removeCustomSources(activity) { onApplied(); tick++ }
                } else apiVm.remove(line, activity) { onApplied(); tick++ }
            }
            ResKind.LIVE -> if (item.live == null) jsToast("「${item.name}」没有可删除的直播配置") else item.live.let { LiveConfigStore.delete(it.id); tick++ }
            ResKind.PY, ResKind.CUSTOM -> if (item.record == null) jsToast("「${item.name}」没有可删除的站源记录") else item.record.let { r ->
                apiVm.deleteCustomSource(activity, r.id) { onApplied(); tick++ }
            }
        }
        jsToast("已删除「${item.name}」")
    }

    fun handleAction(action: String, o: JSONObject) {
        fun item() = items.firstOrNull { it.key == o.optString("id") }
        if (action in setOf("setCurrent", "testOne", "delete", "preset", "avatar", "editSave") && item() == null) {
            jsToast("这个源已不在列表里，刷新后再试"); return
        }
        when (action) {
            "ready" -> { lastBottomPx[0] = -1; pushBottomPadding(); pushState(force = true) }
            "drawer" -> {
                if (o.optBoolean("open")) {
                    if (sheetName == null) {
                        sheetSession++
                        sheetMenuId = o.optString("menuId").takeIf { it.isNotBlank() }
                    }
                    sheetName = o.optString("name").takeIf { it.isNotBlank() } ?: sheetName
                } else sheetName = null
            }
            "drawerHeight" -> {
                val px = o.optDouble("px", 0.0).toFloat()
                if (px > 0f) sheetHeightDp = px
            }
            "search" -> searchOpen = o.optBoolean("open")
            "setCurrent" -> item()?.let { setCurrent(it) }
            "testOne" -> item()?.let { it2 ->
                val quiet = o.optBoolean("quiet")
                scope.launch {
                    val ms = measure(it2)
                    latency[it2.key] = ms; ResourcePrefs.putLatency(latency)
                    val lat = when { ms >= 0 -> formatMs(ms); ms == -2L -> "未启动"; else -> "超时" }
                    val cls = when { ms == -2L -> "gray"; ms < 0 -> "red"; ms < 1000 -> "green"; else -> "orange" }
                    val code = "window.__latency && __latency(${JSONObject.quote(it2.key)},${if (ms >= 0) ms else "null"}," +
                        "${JSONObject.quote(lat)},${JSONObject.quote(cls)},$quiet)"
                    js(code); jsDrawer(code)
                }
            }
            "delete" -> item()?.let { deleteItem(it) }
            "preset" -> item()?.let { it2 ->
                presets[it2.key] = o.optInt("index")
                avatars.remove(it2.key); ResourcePrefs.putAvatars(avatars)
                val p = JSONObject(); presets.forEach { (k, v) -> p.put(k, v) }
                Hawk.put("resource_presets", p.toString()); tick++
                jsToast("头像图标已更换")
            }
            "avatar" -> item()?.let { avatarTarget = it.key; avatarPicker.launch(arrayOf("image/*")) }
            "editSave" -> item()?.let { it2 ->
                val name = o.optString("name").trim()
                // 本地/Node 包地址不许 normUrl 拼 https:// 写坏记录
                val rawUrl = o.optString("url").trim()
                val url = if (it2.kind == ResKind.CAT && it2.apiLine?.isNode == true) it2.url
                    else normUrl(rawUrl)
                when {
                    name.isBlank() -> jsToast("名称不能为空")
                    it2.record != null && it2.record.path.isNotBlank() && url != it2.url ->
                        jsToast("本地源地址不能改")
                    it2.record != null && o.optString("key").isBlank() -> jsToast("源 key 不能为空")
                    else -> {
                        closeDrawerJs()
                        when (it2.kind) {
                            ResKind.CAT -> {
                                val line = it2.apiLine
                                if (line != null) apiVm.save(line, name, url, activity) { onApplied(); tick++; jsToast("已保存「$name」") }
                                else jsToast("「${it2.name}」没有可保存的接口")
                            }
                            ResKind.LIVE -> it2.live?.let { e ->
                                LiveConfigStore.upsert(e.copy(name = name, url = url,
                                    ua = o.optString("ua").trim(), epg = o.optString("epg").trim(),
                                    logo = o.optString("logo").trim()))
                                tick++; jsToast("已保存「$name」")
                            }
                            ResKind.PY, ResKind.CUSTOM -> it2.record?.let { r ->
                                apiVm.updateCustomSource(activity, r.copy(
                                    name = name, key = o.optString("key").trim(),
                                    apiUrl = if (r.path.isBlank()) url else r.apiUrl,
                                    siteType = if (r.path.isBlank()) o.optInt("siteType", 4) else r.siteType,
                                    ext = o.optString("ext").trim().takeIf { it.isNotBlank() },
                                )) { ok -> tick++; if (ok) onApplied(); jsToast(if (ok) "已保存「$name」" else "保存失败") }
                            }
                        }
                    }
                }
            }
            "addTvbox" -> {
                val url = normUrl(o.optString("url")); val nameIn = o.optString("name").trim()
                scope.launch {
                    val text = fetchText(url)
                    val sites = text?.let {
                        runCatching { JSONObject(it.trim().trimStart('﻿')).optJSONArray("sites")?.length() }.getOrNull()
                    }
                    val name = nameIn.ifBlank { hostOf(url) }
                    closeDrawerJs()
                    apiVm.save(null, name, url, activity) {
                        onApplied(); tick++
                        jsToast(when {
                            sites != null -> "已添加「$name」，含 $sites 个站源"
                            text != null -> "已添加「$name」（配置未能解析出站源数）"
                            else -> "已添加「$name」（未能在线拉取校验）"
                        })
                    }
                }
            }
            "addLive" -> {
                val url = normUrl(o.optString("url")); val nameIn = o.optString("name").trim()
                if (url.isBlank() && liveLocalPath.isBlank()) {
                    jsToast("请填写直播列表地址，或点本地配置选择文件")
                } else scope.launch {
                    val finalUrl = url.ifBlank { liveLocalPath }
                    val text = if (url.isNotBlank()) fetchText(url, o.optString("ua").trim())
                        else withContext(Dispatchers.IO) { runCatching { File(liveLocalPath).readText() }.getOrNull() }
                    val ch: Int = text?.let { countChannels(it) } ?: 0
                    val name = nameIn.ifBlank {
                        if (url.isNotBlank()) hostOf(url) else liveLocalName.substringBeforeLast('.')
                    }
                    val entry = LiveConfigEntry(
                        id = "live_" + md5(finalUrl + System.currentTimeMillis()),
                        name = name, url = finalUrl,
                        ua = o.optString("ua").trim(), epg = o.optString("epg").trim(),
                        logo = o.optString("logo").trim(),
                    )
                    LiveConfigStore.upsert(entry); LiveConfigStore.setCurrent(entry.id)
                    liveLocalPath = ""; liveLocalName = ""; closeDrawerJs(); tick++
                    jsToast(when {
                        ch > 0 -> "已添加「$name」，共 $ch 个频道"
                        text != null -> "已添加「$name」（未数出频道）"
                        else -> "已添加「$name」（未能在线拉取校验）"
                    })
                }
            }
            "addHtml" -> {
                val url = o.optString("url").trim().ifBlank { formUrl.trim() }
                val nameIn = o.optString("name").trim()
                if (url.isBlank()) jsToast("请填写网页地址，或先导入 .html 文件")
                else {
                    val name = nameIn.ifBlank { formName.ifBlank { hostOf(url) } }
                    closeDrawerJs(); formUrl = ""; formName = ""
                    apiVm.addCustomHttpSource(activity, name, "html_" + md5(url).take(12), url, siteType = 7) { ok ->
                        tick++; if (ok) onApplied()
                        jsToast(if (ok) "已添加网页「$name」" else "添加失败")
                    }
                }
            }
            "addCustom" -> {
                val name = o.optString("name").trim()
                closeDrawerJs()
                apiVm.addCustomHttpSource(activity, name, o.optString("key").trim(),
                    o.optString("url").trim(), siteType = o.optInt("siteType", 4),
                    ext = o.optString("ext").trim().takeIf { it.isNotBlank() }) { ok ->
                    tick++; if (ok) onApplied()
                    jsToast(if (ok) "已添加自定义站源「$name」" else "自定义站源参数无效或已存在")
                }
            }
            "pick" -> when (o.optString("kind")) {
                "live" -> liveFilePicker.launch(arrayOf("*/*"))
                "html" -> htmlPicker.launch(arrayOf("text/html", "*/*"))
                "files" -> pickFiles()
                "folder" -> { localConfig.onModeChange(LocalConfigImporter.Mode.COPY); localConfig.chooseFolder() }
                "zip" -> { localConfig.onModeChange(LocalConfigImporter.Mode.COPY); localConfig.choose() }
                else -> jsToast("不支持的导入方式")
            }
            "submitFiles" -> {
                closeDrawerJs()
                if (pendingUris.isNotEmpty()) doImportFiles()
                else if (formUrl.isNotBlank()) {
                    val name = formName.ifBlank { hostOf(formUrl) }
                    val url = formUrl.trim(); formUrl = ""; formName = ""
                    apiVm.save(null, name, url, activity) { onApplied(); tick++; jsToast("已导入猫源文件夹「$name」") }
                    localConfig.onSaved(url)
                } else jsToast("先选择文件或猫源文件夹")
            }
            "submitZip" -> {
                closeDrawerJs()
                if (formUrl.isBlank()) jsToast("先选择 ZIP 包")
                else {
                    val name = formName.ifBlank { hostOf(formUrl) }
                    val url = formUrl.trim(); formUrl = ""; formName = ""
                    apiVm.save(null, name, url, activity) { onApplied(); tick++; jsToast("已导入「$name」") }
                    localConfig.onSaved(url)
                }
            }
            "paste" -> {
                val text = clipboard.getText()?.text?.trim()
                if (text.isNullOrBlank()) jsDrawer("window.__pasteFail && __pasteFail()")
                else { liveLocalPath = ""; liveLocalName = ""; jsDrawer("window.__paste && __paste(${JSONObject.quote(text)})") }
            }
            "manage" -> {
                o.optString("layout").takeIf { it.isNotBlank() }?.let {
                    layout = runCatching { ResLayout.valueOf(it.uppercase()) }.getOrDefault(ResLayout.GRID)
                    Hawk.put("resource_layout", layout.name)
                }
                o.optString("sort").takeIf { it.isNotBlank() }?.let {
                    sort = runCatching { ResSort.valueOf(it.uppercase()) }.getOrDefault(ResSort.DEFAULT)
                    Hawk.put("resource_sort", sort.name)
                }
                if (o.has("showAll")) { showAll = o.optBoolean("showAll"); Hawk.put("resource_show_all", showAll) }
                if (o.has("daily")) { daily = o.optBoolean("daily"); Hawk.put("resource_daily_update", daily) }
            }
            "refreshSub" -> refreshSubscriptions(manual = true)
        }
    }

    // 桥转发必须用最新 handleAction：WebView 是 remember 常驻的，桥若直接
    // 捕获首帧 handleAction，里面的 items 是首帧旧列表，后加/后刷新的源
    // 点「设为当前」item() 查不到静默无反应（测速/编辑是 HTML 本地 UI，
    // 看着正常）。rememberUpdatedState 每帧更新到最新闭包。
    val latestHandleAction by rememberUpdatedState<(String, JSONObject) -> Unit> { a, o -> handleAction(a, o) }
    LaunchedEffect(items, layout, sort, showAll, daily) { pushState() }
    LaunchedEffect(bottomClearance) { pushBottomPadding() }
    LaunchedEffect(pendingSummary) {
        if (pendingSummary.isNotBlank()) jsDrawer("window.__pending && __pending(${JSONObject.quote(pendingSummary)})")
    }
    LaunchedEffect(formUrl, formName) {
        if (formUrl.isNotBlank()) {
            val label = if (formUrl.startsWith("file://")) "已选 ${formUrl.substringAfterLast('/')}，点下面添加导入"
                else "已选 ${formName.ifBlank { formUrl }}，点下面导入"
            jsDrawer("window.__pending && __pending(${JSONObject.quote(label)})")
        }
    }
    LaunchedEffect(liveLocalName) {
        if (liveLocalName.isNotBlank()) {
            jsDrawer("window.__pending && __pending(${JSONObject.quote("已选本地配置 $liveLocalName，点下面「添加」导入")})")
        }
    }
    // 逐步返回：form 回 add（sheet 内切换不关）、其他抽屉关 sheet、
    // 搜索打开先关搜索，都没有交壳子（BackHandler 不启用）。
    androidx.activity.compose.BackHandler(enabled = sheetName != null || searchOpen) {
        when {
            sheetName == "form" -> jsDrawer("window.__back && __back()")
            sheetName != null -> closeDrawerJs()
            searchOpen -> js("window.__back && __back()")
        }
    }

    // 主/抽屉两个 WebView 同一份嵌入 HTML、同一桥。不要改回 assets：
    // ui 1.0.37 loadUrl android_asset 只看本体 APK 报 ERR_FILE_NOT_FOUND，
    // 1.0.38 assets.open 真机抛异常，插件包 assets 读不到，两次实测。
    fun createResourceWebView(ctx: android.content.Context, isDrawer: Boolean): android.webkit.WebView {
        return android.webkit.WebView(ctx).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(android.graphics.Color.parseColor("#F4F3F8"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.loadWithOverviewMode = false
            settings.useWideViewPort = false
            settings.setSupportZoom(false)
            // 照 GD漫画 ComicScreen：固定 textZoom 防系统字体缩放重排，
            // 嵌套滚动让壳子 hideOnScroll / sheet 下滑正常感知滚动。
            settings.textZoom = 100
            isNestedScrollingEnabled = true
            webViewClient = object : android.webkit.WebViewClient() {
                override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                    if (isDrawer) {
                        drawerReady = true
                        pushState(force = true)
                    }
                }
            }
            addJavascriptInterface(object {
                @android.webkit.JavascriptInterface
                fun action(name: String, json: String) {
                    activity.runOnUiThread {
                        latestHandleAction(name, runCatching { JSONObject(json) }.getOrDefault(JSONObject()))
                    }
                }
            }, "Native")
            val html = runCatching {
                val gz = android.util.Base64.decode(
                    ResourceAssets.INDEX_GZ_B64.joinToString(""),
                    android.util.Base64.DEFAULT,
                )
                java.util.zip.GZIPInputStream(gz.inputStream())
                    .readBytes().toString(Charsets.UTF_8)
            }.getOrNull()
            if (html != null) {
                loadDataWithBaseURL(
                    "file:///android_asset/resources/", html,
                    "text/html", "utf-8", null,
                )
            } else {
                loadDataWithBaseURL(
                    null,
                    "<meta charset=utf-8><body style='font-family:sans-serif;padding:24px'>" +
                        "<h3>资源页加载失败</h3><p>资源页嵌入件解码失败，" +
                        "请更新界面插件后重试。</p></body>",
                    "text/html", "utf-8", null,
                )
            }
        }
    }

    // 抽屉 WebView 常驻复用：sheet 每次打开挂同一实例，状态/表单不丢，
    // 打开时 __enterDrawerMode 切到对应抽屉并推最新 state。
    val drawerWebViewInstance = remember {
        createResourceWebView(context, isDrawer = true).also { drawerWebView = it }
    }
    LaunchedEffect(sheetSession, drawerReady) {
        val name = sheetName
        if (name != null && drawerReady && sheetSession > 0) {
            pushState(force = true)
            val menu = sheetMenuId?.let { JSONObject.quote(it) } ?: "null"
            jsDrawer("window.__enterDrawerMode && __enterDrawerMode(${JSONObject.quote(name)},$menu)")
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFFF4F3F8)).statusBarsPadding()) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx -> createResourceWebView(ctx, isDrawer = false).also { webView = it } },
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (sheetName != null) {
        val screenHeightDp = LocalConfiguration.current.screenHeightDp.toFloat()
        val targetHeight = sheetHeightDp.coerceIn(240f, screenHeightDp * 0.9f)
        val animatedHeight by androidx.compose.animation.core.animateDpAsState(
            targetValue = targetHeight.dp,
            animationSpec = androidx.compose.animation.core.tween(240),
            label = "resourceSheetHeight",
        )
        ModalBottomSheet(
            onDismissRequest = { closeDrawerJs() },
            // 照壳子原生抽屉写法（CategorySheet/MobileRoot）：skipPartiallyExpanded
            // 去两段式，dragHandle=null 用 HTML 自己的 grab 条，避免两根条。
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFFF4F3F8),
            dragHandle = null,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(animatedHeight)
                    .imePadding(),
            ) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = {
                        (drawerWebViewInstance.parent as? android.view.ViewGroup)
                            ?.removeView(drawerWebViewInstance)
                        drawerWebViewInstance
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private fun formatMs(ms: Long): String = if (ms >= 1000) "%.1fs".format(ms / 1000.0) else "${ms}ms"

private fun hostOf(url: String): String {
    val clean = url.trim()
    if (clean.isEmpty()) return ""
    val host = runCatching { Uri.parse(clean).host }.getOrNull()
    return host ?: clean.substringAfterLast('/').ifBlank { clean }
}

private fun displayName(context: android.content.Context, uri: Uri): String? {
    if (uri.scheme == "file") return uri.path?.substringAfterLast('/')
    val cursor = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
    }.getOrNull()
    cursor?.use { if (it.moveToFirst()) return it.getString(0) }
    return uri.lastPathSegment?.substringAfterLast('/')
}

private fun md5(value: String): String =
    MessageDigest.getInstance("MD5").digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }

private fun normUrl(raw: String): String {
    val u = raw.trim()
    return if (u.isEmpty() || u.startsWith("http://") || u.startsWith("https://") || u.startsWith("/") || u.startsWith("file:")) u else "https://$u"
}
