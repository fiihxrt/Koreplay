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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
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
import com.github.tvbox.osc.mobile.ui.live.LiveConfigEditor
import com.github.tvbox.osc.mobile.ui.settings.ApiEditDialog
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

@OptIn(ExperimentalMaterial3Api::class)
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
    var editingCat by remember { mutableStateOf<ApiLine?>(null) }
    var editingLive by remember { mutableStateOf<LiveConfigEntry?>(null) }
    var editingPy by remember { mutableStateOf<LocalScriptSourceStore.Record?>(null) }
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
            ResItem(ResKind.CAT, "cat:" + line.url, line.name,
                if (LocalScriptSourceStore.isAggregate(line.url)) "猫源 · 自定义站源" else if (line.isNode) "猫源 · Node.js" else "猫源",
                line.url, line.url == activeUrl, apiLine = line)
        }
        val live = liveConfigs.map { e ->
            ResItem(ResKind.LIVE, "live:" + e.id, e.name, "直播 · ${e.formatTag}", e.url, e.id == liveCurrent, live = e)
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
                ResItem(ResKind.CUSTOM, "custom:" + r.id, r.name, tag,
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

    fun setCurrent(item: ResItem) {
        when (item.kind) {
            ResKind.CAT -> item.apiLine?.let { line ->
                apiVm.apply(line, activity) { onApplied(); toast("已切换到「${line.name}」") }
            }
            ResKind.LIVE -> item.live?.let { e ->
                LiveConfigStore.setCurrent(e.id); toast("已切换到「${e.name}」")
            }
            ResKind.PY, ResKind.CUSTOM -> item.record?.let { r ->
                scope.launch {
                    withContext(Dispatchers.IO) { LocalScriptSourceStore.pinRecordByKey(r.key) }
                    val agg = apiVm.lines.value.firstOrNull { LocalScriptSourceStore.isAggregate(it.url) }
                    if (agg != null) apiVm.apply(agg, activity, force = true) { onApplied(); toast("已设为当前「${r.name}」") }
                    else apiVm.syncLocalScriptSources(activity, activateIfAvailable = true) { onApplied(); tick++ }
                }
            }
        }
    }

    suspend fun measure(item: ResItem): Long = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        val ok = runCatching {
            val url = item.url.trim()
            when {
                url.startsWith("http://") || url.startsWith("https://") -> {
                    val client = OkHttpClient.Builder()
                        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
                    val req = Request.Builder().url(url).header("Range", "bytes=0-0")
                        .apply { item.live?.ua?.takeIf { it.isNotBlank() }?.let { header("User-Agent", it) } }
                        .build()
                    client.newCall(req).execute().use { it.isSuccessful || it.code() == 416 }
                }
                else -> {
                    val file = LocalConfig.fromApi(url) ?: File(url)
                    file.isFile && file.length() > 0
                }
            }
        }.getOrDefault(false)
        if (ok) (System.nanoTime() - start) / 1_000_000 else -1L
    }

    fun testOne(item: ResItem) {
        if (testing[item.key] == true) return
        testing[item.key] = true
        scope.launch {
            val ms = measure(item)
            latency[item.key] = ms
            ResourcePrefs.putLatency(latency)
            testing[item.key] = false
            toast(if (ms >= 0) "${item.name} 测速：${formatMs(ms)}" else "${item.name} 测速：超时")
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
            lines.firstOrNull { it.url == activeUrl && it.url.startsWith("http") }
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
                avatars[target] = path; ResourcePrefs.putAvatars(avatars); toast("头像已更换")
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
        val ext = Regex("#EXTINF").findAll(text).count()
        if (ext > 0) return ext
        return text.lines().count { Regex("[,，]\\s*(https?|rtmp|rtsp)://").containsMatchIn(it) }
    }
    suspend fun fetchText(url: String, ua: String = ""): String? = withContext(Dispatchers.IO) {
        runCatching {
            val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
            val req = Request.Builder().url(url)
                .apply { if (ua.isNotBlank()) header("User-Agent", ua) }.build()
            client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull()
    }

    // ===== 以下 UI 全部照定版 HTML zi-yuan-ye 重写（尺寸逐项量 HTML CSS）=====
    val accent = Color(0xFFE89B1C)
    fun openAdd(kind: AddKind) {
        showAdd = false; formName = ""; formUrl = ""; formError = null
        pendingUris = emptyList(); pendingSummary = ""
        when (kind) {
            AddKind.CUSTOM -> { customKey = ""; customType = 4; customExt = "" }
            AddKind.LIVE -> {
                liveName = ""; liveUrl = ""; liveUa = ""; liveEpg = ""; liveLogo = ""
                liveLocalName = ""; liveLocalPath = ""; advOpen = false
            }
            else -> Unit
        }
        addKind = kind
    }

    Box(Modifier.fillMaxSize().adaptivePage()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
            // .top / h1 33px / .toolbar 白胶囊 padding 5/6 按钮 40 图标 22
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("资源", fontSize = 33.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 4.dp))
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolBtn(Icons.Rounded.Tune, "资源管理") { showBubble = false; showManage = true }
                    ToolBtn(Icons.Rounded.Search, "搜索") {
                        showSearch = !showSearch; if (!showSearch) query = ""
                    }
                    ToolBtn(Icons.Rounded.Add, "添加资源") { showBubble = false; showAdd = true }
                    ToolBtn(Icons.Rounded.Refresh, "测速") {
                        showBubble = false
                        if (visible.isEmpty()) toast("当前分组没有可测速的源")
                        else { toast("正在测速 ${visible.size} 个源…"); visible.forEach { testOne(it) } }
                    }
                    ToolBtn(Icons.Rounded.MoreHoriz, "更多") { showBubble = !showBubble }
                }
            }
            // .cats margin 20/16 gap 10；.cat 白胶囊 padding 9/18 字 16 计数 15，选中橙
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(top = 20.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showAll) CatChip("全部", items.size, category == null, accent) { category = null }
                ResKind.entries.forEach { kind ->
                    CatChip(kind.label, counts[kind] ?: 0, category == kind, accent) { category = kind }
                }
            }
            if (showSearch) {
                // .searchbar 白胶囊高 44 padding 0/16 gap 8 图标 18 字 15 margin-bottom 14
                Row(
                    Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, tint = Color(0xFF8A8798), modifier = Modifier.size(18.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("搜索资源", fontSize = 15.sp, color = Color(0xFF8A8798))
                        BasicTextField(query, { query = it }, singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (visible.isEmpty()) {
                Text("没有匹配的资源", fontSize = 14.sp, color = Color(0xFF8A8798),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            } else when (layout) {
                ResLayout.GRID -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(bottom = 118.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(visible, key = { it.key }) { item ->
                        ResourceCard(item, latency[item.key], testing[item.key] == true,
                            avatars[item.key], presets[item.key] ?: -1, grid = true, accent = accent,
                            onClick = { setCurrent(item) },
                            onMore = { menuItem = item; confirmDelete = false })
                    }
                }
                ResLayout.LIST -> LazyColumn(
                    contentPadding = PaddingValues(bottom = 118.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(visible, key = { it.key }) { item ->
                        ResourceCard(item, latency[item.key], testing[item.key] == true,
                            avatars[item.key], presets[item.key] ?: -1, grid = false, accent = accent,
                            onClick = { setCurrent(item) },
                            onMore = { menuItem = item; confirmDelete = false })
                    }
                }
                ResLayout.FOLDER -> LazyColumn(
                    contentPadding = PaddingValues(bottom = 118.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    ResKind.entries.forEach { kind ->
                        val group = visible.filter { it.kind == kind }
                        if (group.isNotEmpty()) {
                            item(key = "folder-" + kind.name) {
                                val closed = closedFolders[kind.name] == true
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        closedFolders[kind.name] = !closed
                                    }.padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                                            .background(Color(0xFFF7E3C2)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Folder, null, tint = Color(0xFFD9821E),
                                            modifier = Modifier.size(20.dp))
                                    }
                                    Text(kind.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${group.size} 个", fontSize = 14.sp, color = Color(0xFF8A8798))
                                    Spacer(Modifier.weight(1f))
                                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color(0xFFA5A2B3),
                                        modifier = Modifier.size(18.dp))
                                }
                            }
                            if (closedFolders[kind.name] != true) {
                                items(group, key = { it.key }) { item ->
                                    Box(Modifier.padding(bottom = 10.dp)) {
                                        ResourceCard(item, latency[item.key], testing[item.key] == true,
                                            avatars[item.key], presets[item.key] ?: -1, grid = false, accent = accent,
                                            onClick = { setCurrent(item) },
                                            onMore = { menuItem = item; confirmDelete = false })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showBubble) {
            // .bubble top 74 right 16 白卡 radius 16 padding 13/16 字 14
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding()
                    .padding(top = 74.dp, end = 16.dp)
                    .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable { showBubble = false }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
            ) {
                Column {
                    Text("资源", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "共 ${items.size} 个源 · 猫源 ${counts[ResKind.CAT] ?: 0} · 直播 ${counts[ResKind.LIVE] ?: 0} · Py ${counts[ResKind.PY] ?: 0} · 自定义 ${counts[ResKind.CUSTOM] ?: 0}",
                        fontSize = 14.sp, color = Color(0xFF6D6A7A),
                    )
                }
            }
        }
    }

    // ---------- 添加抽屉（HTML 5 项 + 自定义站源）----------
    if (showAdd) {
        ResDrawer("添加资源", "TVBox · 直播 · 网页 · 本地导入", onDismiss = { showAdd = false }) {
            GLabel("影视源", first = true)
            DrawerGroup {
                AddRow(Icons.Rounded.Layers, Color(0xFF3E8FE0), "TVBox 影视源", "填配置地址，聚合多站源") { openAdd(AddKind.TVBOX) }
                AddRow(Icons.Rounded.LiveTv, accent, "直播频道", "M3U / TXT 直播列表地址") { openAdd(AddKind.LIVE) }
                AddRow(Icons.Rounded.Language, Color(0xFF1FA8A0), "HTML 网页", "填网页地址或导入 .html") { openAdd(AddKind.HTML) }
                AddRow(Icons.Rounded.Code, Color(0xFF8B6FD8), "自定义站源", "T0 / T1 / T4 接口链接") { openAdd(AddKind.CUSTOM) }
            }
            GLabel("从本地导入")
            DrawerGroup {
                AddRow(Icons.Rounded.FolderOpen, Color(0xFF3E8FE0), "导入文件", "py / php / 配置 / 猫源文件夹") { openAdd(AddKind.FILES) }
                AddRow(Icons.Rounded.Folder, Color(0xFF8E8B9C), "从 ZIP 本地包导入", "TVBox 本地包、drpy、猫源包", last = true) { openAdd(AddKind.ZIP) }
            }
        }
    }

    // ---------- 管理抽屉 ----------
    if (showManage) {
        ResDrawer("资源管理", null, onDismiss = { showManage = false }) {
            GLabel("资源排列", first = true)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFECEAF1)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SegBtn(Icons.Rounded.GridView, "网格", layout == ResLayout.GRID, accent, Modifier.weight(1f)) {
                    layout = ResLayout.GRID; Hawk.put("resource_layout", layout.name)
                }
                SegBtn(Icons.AutoMirrored.Rounded.ViewList, "列表", layout == ResLayout.LIST, accent, Modifier.weight(1f)) {
                    layout = ResLayout.LIST; Hawk.put("resource_layout", layout.name)
                }
                SegBtn(Icons.Rounded.Folder, "文件夹", layout == ResLayout.FOLDER, accent, Modifier.weight(1f)) {
                    layout = ResLayout.FOLDER; Hawk.put("resource_layout", layout.name)
                }
            }
            GLabel("分组")
            DrawerGroup {
                ManageRow("显示“全部”分组", null, last = true) {
                    ResSwitch(showAll, accent) {
                        showAll = it; Hawk.put("resource_show_all", it)
                        if (!it && category == null) category = ResKind.CAT
                    }
                }
            }
            Text("开启后分类栏最前面显示“全部”，一次看完所有资源；关闭后只按猫源、直播、Py 分组查看。",
                fontSize = 12.sp, color = Color(0xFF9B98A9),
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 9.dp))
            GLabel("排序")
            DrawerGroup {
                listOf(
                    ResSort.DEFAULT to ("默认排序" to "按配置顺序"),
                    ResSort.LATENCY to ("按延迟" to "从快到慢，未测速的排最后"),
                    ResSort.NAME to ("按名称排序" to "按名字母顺序"),
                ).forEachIndexed { i, (value, texts) ->
                    ManageRow(texts.first, texts.second, last = i == 2,
                        onClick = { sort = value; Hawk.put("resource_sort", value.name) }) {
                        if (sort == value) Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(19.dp))
                    }
                }
            }
            GLabel("订阅更新")
            DrawerGroup {
                ManageRow("每日自动更新订阅", null) {
                    ResSwitch(daily, accent) { daily = it; Hawk.put("resource_daily_update", it) }
                }
                ManageRow(if (refreshing) "正在刷新订阅源…" else "立即刷新订阅源", null,
                    titleColor = Color(0xFFD9821E), last = true,
                    onClick = { if (!refreshing) refreshSubscriptions(manual = true) }) {
                    Text("立即拉取", fontSize = 12.sp, color = Color(0xFF9B98A9))
                }
            }
        }
    }

    // ---------- 卡片三点菜单抽屉 ----------
    menuItem?.let { item ->
        val cur = items.firstOrNull { it.key == item.key } ?: item
        ResDrawer(cur.name, null, onDismiss = { menuItem = null }) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Avatar(cur, avatars[cur.key], presets[cur.key] ?: -1, 52.dp, 15.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cur.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        if (cur.current) CurBadge(accent)
                    }
                    Text(
                        (if (cur.current) "当前使用" else cur.sub) +
                            hostOf(cur.url).takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                        fontSize = 13.sp, color = Color(0xFF8A8798),
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Text(latencyLabel(latency[cur.key], testing[cur.key] == true),
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = latencyColorOf(latency[cur.key], testing[cur.key] == true))
            }
            DrawerGroup {
                AddRow(Icons.Rounded.CheckCircle, accent, "设为当前",
                    if (cur.current) "正在使用" else "切换到这个源") {
                    if (!cur.current) setCurrent(cur)
                }
                AddRow(Icons.Rounded.Edit, Color(0xFF3E8FE0), "编辑",
                    if (cur.kind == ResKind.LIVE) "名称 / 地址 / UA / EPG / 台标" else "名称 / 地址 / 分组") {
                    menuItem = null
                    editItem(cur, { editingCat = it }, { editingLive = it }, { editingPy = it })
                }
                AddRow(Icons.Rounded.Speed, Color(0xFF1FA8A0), "点击测速",
                    when {
                        testing[cur.key] == true -> "测速中…"
                        cur.url.startsWith("http") -> "请求地址计时"
                        else -> "本地源响应计时"
                    }) { testOne(cur) }
                AddRow(Icons.Rounded.Image, Color(0xFFE05D8A), "换头像", "从相册选图", last = true) {
                    avatarTarget = cur.key; avatarPicker.launch(arrayOf("image/*"))
                }
            }
            GLabel("换头像图标")
            DrawerGroup {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PRESET_TILES.forEachIndexed { i, (icon, color) ->
                        val on = avatars[cur.key] == null && (presets[cur.key] ?: -1) == i
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                                .background(color.copy(alpha = 0.18f))
                                .then(if (on) Modifier.border(2.dp, accent, RoundedCornerShape(14.dp)) else Modifier)
                                .clickable {
                                    presets[cur.key] = i
                                    avatars.remove(cur.key); ResourcePrefs.putAvatars(avatars)
                                    val o = JSONObject(); presets.forEach { (k, v) -> o.put(k, v) }
                                    Hawk.put("resource_presets", o.toString())
                                    toast("头像图标已更换")
                                },
                            contentAlignment = Alignment.Center,
                        ) { Icon(icon, null, tint = color, modifier = Modifier.size(25.dp)) }
                    }
                }
            }
            GLabel("危险操作")
            DrawerGroup {
                if (confirmDelete) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("删除「${cur.name}」？", fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFECEAF1))
                                .clickable { confirmDelete = false }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        ) { Text("取消", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFC0392B))
                                .clickable {
                                    menuItem = null; confirmDelete = false
                                    when (cur.kind) {
                                        ResKind.CAT -> cur.apiLine?.let { line ->
                                            if (LocalScriptSourceStore.isAggregate(line.url)) {
                                                apiVm.removeCustomSources(activity) { onApplied(); tick++ }
                                            } else apiVm.remove(line, activity) { onApplied(); tick++ }
                                        }
                                        ResKind.LIVE -> cur.live?.let { LiveConfigStore.delete(it.id); tick++ }
                                        ResKind.PY, ResKind.CUSTOM -> cur.record?.let { r ->
                                            apiVm.deleteCustomSource(activity, r.id) { onApplied(); tick++ }
                                        }
                                    }
                                    toast("已删除「${cur.name}」")
                                }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        ) { Text("删除", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
                    }
                } else {
                    AddRow(Icons.Rounded.Delete, Color(0xFF8E8B9C), "删除", "从资源列表移除",
                        titleColor = Color(0xFFC0392B), last = true) { confirmDelete = true }
                }
            }
        }
    }

    // ---------- 添加表单抽屉 ----------
    when (addKind) {
        AddKind.TVBOX -> ResDrawer("TVBox 影视源", "填配置地址，聚合多站源",
            onDismiss = { addKind = null }, onBack = { addKind = null; showAdd = true }) {
            ResField("名称（可留空）", formName, { formName = it }, "如：我的影视源")
            ResField("配置地址", formUrl, { formUrl = it; formError = null }, "https://…/config.json",
                hint = "添加时会拉取配置校验，并数出里面的站源个数。")
            formError?.let { FormError(it) }
            SaveBtn(if (formBusy) "正在拉取配置…" else "添加影视源", accent, enabled = !formBusy) {
                val url = normUrl(formUrl)
                if (url.isBlank()) { formError = "请填写配置地址"; return@SaveBtn }
                formBusy = true
                scope.launch {
                    val text = fetchText(url)
                    val sites = text?.let {
                        runCatching { JSONObject(it.trim().trimStart('﻿')).optJSONArray("sites")?.length() }.getOrNull()
                    }
                    val name = formName.ifBlank { hostOf(url) }
                    formBusy = false; addKind = null
                    apiVm.save(null, name, url, activity) {
                        onApplied(); tick++
                        toast(when {
                            sites != null -> "已添加「$name」，含 $sites 个站源"
                            text != null -> "已添加「$name」（配置未能解析出站源数）"
                            else -> "已添加「$name」（未能在线拉取校验）"
                        })
                    }
                }
            }
        }
        AddKind.LIVE -> ResDrawer("直播频道", "直播 JSON、m3u / txt 订阅，或含 lives 的 TVBox 配置",
            onDismiss = { addKind = null }, onBack = { addKind = null; showAdd = true }) {
            ResField("名称（可留空）", liveName, { liveName = it }, "如：央视直播")
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DuoBtn(Icons.Rounded.ContentPaste, "粘贴链接", Modifier.weight(1f)) {
                    val text = clipboard.getText()?.text?.trim()
                    if (text.isNullOrBlank()) {
                        formError = "读不到剪贴板，请长按直播列表地址框手动粘贴。"
                        toast("读不到剪贴板，请手动粘贴")
                    } else { liveUrl = text; liveLocalPath = ""; liveLocalName = ""; formError = null; toast("已粘贴链接") }
                }
                DuoBtn(Icons.Rounded.Folder, "本地配置", Modifier.weight(1f)) {
                    liveFilePicker.launch(arrayOf("*/*"))
                }
            }
            ResField("直播列表地址", liveUrl, { liveUrl = it; formError = null }, "https://.../live.m3u",
                hint = "添加时会拉取列表，数出频道个数。")
            if (liveLocalName.isNotBlank()) SummaryBox("已选本地配置 ${liveLocalName}，点下面「添加」导入")
            // 高级选项
            Column(
                Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface),
            ) {
                Row(
                    Modifier.fillMaxWidth().clickable { advOpen = !advOpen }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("高级选项", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("UA、节目单 EPG、台标地址", fontSize = 13.sp, color = Color(0xFF9B98A9),
                            modifier = Modifier.padding(top = 3.dp))
                    }
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color(0xFFA5A2B3),
                        modifier = Modifier.size(18.dp))
                }
                if (advOpen) {
                    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
                        ResField("UA 可选", liveUa, { liveUa = it }, "例如：okhttp/3.15", adv = true)
                        ResField("节目单 EPG 可选", liveEpg, { liveEpg = it }, "http://.../?ch={name}&date={date}", adv = true)
                        ResField("台标 可选", liveLogo, { liveLogo = it }, "https://.../{name}.png", adv = true)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFECEAF1)).padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Info, null, tint = Color(0xFF8A8798), modifier = Modifier.size(17.dp))
                    listOf("JSON", "M3U", "TXT", "本地").forEach { tag ->
                        Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White)
                            .padding(horizontal = 10.dp, vertical = 3.dp)) {
                            Text(tag, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF55525F))
                        }
                    }
                }
                Text("保存前会先拉取一次，识别格式和子线路，并数出频道个数；本地文件在频道页加载时读取。",
                    fontSize = 13.sp, color = Color(0xFF55525F), modifier = Modifier.padding(top = 9.dp))
            }
            formError?.let { FormError(it) }
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable { addKind = null }.padding(vertical = 15.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("取消", fontSize = 16.sp, fontWeight = FontWeight.Medium) }
                Box(
                    Modifier.weight(1.35f).clip(RoundedCornerShape(50)).background(accent)
                        .clickable(enabled = !formBusy) {
                            val url = normUrl(liveUrl)
                            if (url.isBlank() && liveLocalPath.isBlank()) {
                                formError = "请填写直播列表地址，或点本地配置选择文件"; return@clickable
                            }
                            formBusy = true
                            scope.launch {
                                val finalUrl = if (url.isNotBlank()) url else liveLocalPath
                                val text = if (url.isNotBlank()) fetchText(url, liveUa.trim())
                                    else withContext(Dispatchers.IO) {
                                        runCatching { File(liveLocalPath).readText() }.getOrNull()
                                    }
                                val ch = text?.let { countChannels(it) } ?: 0
                                val name = liveName.ifBlank {
                                    if (url.isNotBlank()) hostOf(url) else liveLocalName.substringBeforeLast('.')
                                }
                                val entry = LiveConfigEntry(
                                    id = "live_" + md5(finalUrl + System.currentTimeMillis()),
                                    name = name, url = finalUrl,
                                    ua = liveUa.trim(), epg = liveEpg.trim(), logo = liveLogo.trim(),
                                )
                                LiveConfigStore.upsert(entry); LiveConfigStore.setCurrent(entry.id)
                                formBusy = false; addKind = null; tick++
                                toast(when {
                                    ch > 0 -> "已添加「$name」，共 $ch 个频道"
                                    text != null -> "已添加「$name」（未数出频道）"
                                    else -> "已添加「$name」（未能在线拉取校验）"
                                })
                            }
                        }.padding(vertical = 15.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (formBusy) "正在拉取列表…" else "添加", fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
        AddKind.HTML -> ResDrawer("HTML 网页", "填网页地址，或导入本地 .html 文件",
            onDismiss = { addKind = null }, onBack = { addKind = null; showAdd = true }) {
            ResField("名称（可留空）", formName, { formName = it }, "如：我的网页源")
            ResField("网页地址", formUrl, { formUrl = it; formError = null }, "https://…",
                hint = "本地 .html 文件从下面导入，不用填地址。")
            PickBtn(Icons.Rounded.Description, Color(0xFF1FA8A0), "导入 .html 文件",
                "从本机选择一个 .html / .htm 文件") { htmlPicker.launch(arrayOf("text/html", "*/*")) }
            if (formUrl.startsWith("file://")) SummaryBox("已选 ${formUrl.substringAfterLast('/')}，点下面「添加网页」导入")
            formError?.let { FormError(it) }
            SaveBtn("添加网页", accent) {
                val url = formUrl.trim()
                if (url.isBlank()) { formError = "请填写网页地址，或先导入 .html 文件"; return@SaveBtn }
                val name = formName.ifBlank { hostOf(url) }
                addKind = null
                apiVm.addCustomHttpSource(activity, name, "html_" + md5(url).take(12), url, siteType = 7) { ok ->
                    tick++; if (ok) onApplied()
                    toast(if (ok) "已添加网页「$name」" else "添加失败")
                }
            }
        }
        AddKind.FILES -> ResDrawer("导入文件", "py / php / TVBox 配置 / 猫源文件夹",
            onDismiss = { addKind = null }, onBack = { addKind = null; showAdd = true }) {
            PickBtn(Icons.Rounded.Description, Color(0xFF3E8FE0), "选择文件",
                "可多选：.py / .php / .json 配置 / .js") { pickFiles() }
            PickBtn(Icons.Rounded.Folder, accent, "选择猫源文件夹",
                "整个猫源包文件夹（含 index.js）从这里导入") {
                localConfig.onModeChange(LocalConfigImporter.Mode.COPY)
                localConfig.chooseFolder()
            }
            if (pendingSummary.isNotBlank()) SummaryBox(pendingSummary)
            if (pendingUris.isEmpty() && formUrl.isNotBlank()) {
                SummaryBox("猫源文件夹 ${formName}，点下面「导入」导入")
            }
            formError?.let { FormError(it) }
            SaveBtn("导入", accent, enabled = pendingUris.isNotEmpty() || formUrl.isNotBlank()) {
                if (pendingUris.isNotEmpty()) doImportFiles()
                else {
                    val name = formName.ifBlank { hostOf(formUrl) }
                    val url = formUrl.trim(); addKind = null; formUrl = ""
                    apiVm.save(null, name, url, activity) { onApplied(); tick++; toast("已导入猫源文件夹「$name」") }
                    localConfig.onSaved(url)
                }
            }
        }
        AddKind.ZIP -> ResDrawer("从 ZIP 本地包导入", "TVBox 本地包、drpy、猫源包",
            onDismiss = { addKind = null }, onBack = { addKind = null; showAdd = true }) {
            PickBtn(Icons.Rounded.Folder, Color(0xFF8E8B9C), "选择 ZIP 包",
                "导入时读取包内文件清单校验") {
                localConfig.onModeChange(LocalConfigImporter.Mode.COPY)
                localConfig.choose()
            }
            if (formUrl.isNotBlank()) SummaryBox("已选 ${formName}，点下面「导入 ZIP 包」导入")
            formError?.let { FormError(it) }
            SaveBtn("导入 ZIP 包", accent, enabled = formUrl.isNotBlank() && !localConfig.busy) {
                val name = formName.ifBlank { hostOf(formUrl) }
                val url = formUrl.trim(); addKind = null; formUrl = ""
                apiVm.save(null, name, url, activity) { onApplied(); tick++; toast("已导入「$name」") }
                localConfig.onSaved(url)
            }
        }
        AddKind.CUSTOM -> SettingsFormDialog(
            icon = Icons.Rounded.Code, iconColor = SettingsTint.Purple,
            title = "自定义站源", subtitle = "填写一个 HTTP 接口地址，支持 T0 / T1 / T4",
            confirmText = "添加",
            onConfirm = {
                if (formName.isBlank() || customKey.isBlank() || formUrl.isBlank()) {
                    formError = "请填写名称、key 和接口地址"; return@SettingsFormDialog
                }
                val name = formName.trim()
                addKind = null
                apiVm.addCustomHttpSource(
                    activity, name, customKey.trim(), formUrl.trim(), siteType = customType,
                    ext = customExt.trim().takeIf { it.isNotBlank() },
                ) { ok ->
                    tick++; if (ok) onApplied()
                    toast(if (ok) "已添加自定义站源「$name」" else "自定义站源参数无效或已存在")
                }
            },
            onDismiss = { addKind = null },
        ) {
            SettingsFormField("源名称", formName, { formName = it; formError = null },
                placeholder = "给站源起一个名字", required = true)
            SettingsFormField("源 key", customKey, { customKey = it; formError = null },
                placeholder = "唯一标识，不可与其它站源重复", required = true)
            SettingsFormField("站源 API", formUrl, { formUrl = it; formError = null },
                placeholder = "https://…", error = formError, required = true,
                singleLine = false, maxLines = 3)
            CustomTypeSelector(customType, accent) { customType = it }
            SettingsFormField("ext 扩展参数", customExt, { customExt = it },
                placeholder = "可填 JSON 或文本参数（可选）", singleLine = false, maxLines = 3)
        }
        null -> Unit
    }

    editingCat?.let { line ->
        ApiEditDialog(original = line, onDismiss = { editingCat = null }, onConfirm = { name, url ->
            editingCat = null
            apiVm.save(line, name, url, activity) { onApplied(); tick++; toast("已更新接口") }
        })
    }
    editingLive?.let { entry ->
        LiveConfigEditor(original = entry, onDismiss = { editingLive = null }, onSave = { updated, _ ->
            LiveConfigStore.upsert(updated); editingLive = null; tick++; toast("已更新直播源")
        })
    }
    editingPy?.let { record ->
        var name by remember(record.id) { mutableStateOf(record.name) }
        var key by remember(record.id) { mutableStateOf(record.key) }
        var api by remember(record.id) { mutableStateOf(record.apiUrl.orEmpty()) }
        var ext by remember(record.id) { mutableStateOf(record.ext.orEmpty()) }
        var type by remember(record.id) { mutableIntStateOf(record.siteType ?: 4) }
        val isHttp = record.path.isBlank()
        SettingsFormDialog(
            icon = Icons.Rounded.Code, iconColor = SettingsTint.Purple,
            title = if (isHttp) "编辑自定义站源" else "编辑站源",
            subtitle = if (isHttp) "修改接口地址与扩展参数" else record.path,
            confirmText = "保存",
            onConfirm = {
                if (name.isBlank() || key.isBlank() || (isHttp && api.isBlank())) {
                    toast("名称、key 和接口地址不能为空"); return@SettingsFormDialog
                }
                editingPy = null
                apiVm.updateCustomSource(
                    activity,
                    record.copy(
                        name = name.trim(), key = key.trim(),
                        apiUrl = if (isHttp) api.trim() else record.apiUrl,
                        siteType = if (isHttp) type else record.siteType,
                        ext = ext.trim().takeIf { it.isNotBlank() },
                    ),
                ) { ok ->
                    tick++; if (ok) onApplied(); toast(if (ok) "已保存" else "保存失败")
                }
            },
            onDismiss = { editingPy = null },
        ) {
            SettingsFormField("源名称", name, { name = it }, required = true)
            SettingsFormField("源 key", key, { key = it },
                placeholder = "唯一标识，不可与其它站源重复", required = true)
            if (isHttp) {
                SettingsFormField("站源 API", api, { api = it }, placeholder = "https://…",
                    required = true, singleLine = false, maxLines = 3)
                if (type in listOf(0, 1, 4)) CustomTypeSelector(type, accent) { type = it }
            }
            SettingsFormField("ext 扩展参数", ext, { ext = it },
                placeholder = "可填 JSON 或文本参数（可选）", singleLine = false, maxLines = 3)
        }
    }
}

// ===== HTML zi-yuan-ye 组件（尺寸照 CSS）=====

private val PRESET_TILES = listOf(
    Icons.Rounded.Layers to Color(0xFFD9821E),
    Icons.Rounded.LiveTv to Color(0xFF5FA463),
    Icons.Rounded.Tv to Color(0xFF8577C9),
    Icons.Rounded.Book to Color(0xFFD29A35),
    Icons.Rounded.Link to Color(0xFFD45D8A),
    Icons.Rounded.Movie to Color(0xFFD29A35),
)

private fun kindTile(kind: ResKind): Pair<ImageVector, Color> = when (kind) {
    ResKind.CAT -> Icons.Rounded.Layers to Color(0xFFD9821E)
    ResKind.LIVE -> Icons.Rounded.LiveTv to Color(0xFF5FA463)
    ResKind.PY -> Icons.Rounded.Book to Color(0xFFD29A35)
    ResKind.CUSTOM -> Icons.Rounded.Link to Color(0xFFD45D8A)
}

private fun latencyLabel(ms: Long?, testing: Boolean): String = when {
    testing -> "测速中…"
    ms == null -> "未测速"
    ms < 0 -> "超时"
    else -> formatMs(ms)
}

private fun latencyColorOf(ms: Long?, testing: Boolean): Color = when {
    testing || ms == null -> Color(0xFF8A8798)
    ms < 0 -> Color(0xFFC0392B)
    ms < 1000 -> Color(0xFF2E7D4F)
    else -> Color(0xFFB96A12)
}

private fun normUrl(u: String): String {
    val t = u.trim()
    return if (t.isNotEmpty() && !Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE).containsMatchIn(t)) {
        "https://$t"
    } else t
}

@Composable
private fun ToolBtn(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun CatChip(label: String, count: Int, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(50))
            .background(if (selected) accent else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(label, fontSize = 16.sp, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface)
        Text("$count", fontSize = 15.sp, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun CurBadge(accent: Color) {
    Box(
        Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).background(accent)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) { Text("当前", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
}

@Composable
private fun Avatar(item: ResItem, path: String?, preset: Int, size: androidx.compose.ui.unit.Dp, radius: androidx.compose.ui.unit.Dp) {
    val bitmap = remember(path) {
        path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    if (bitmap != null) {
        Image(bitmap, contentDescription = item.name, contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(RoundedCornerShape(radius)))
    } else {
        val (icon, color) = if (preset in PRESET_TILES.indices) PRESET_TILES[preset] else kindTile(item.kind)
        Box(
            Modifier.size(size).clip(RoundedCornerShape(radius)).background(color.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = color, modifier = Modifier.size(size * 0.52f)) }
    }
}

@Composable
private fun ResourceCard(
    item: ResItem,
    latencyMs: Long?,
    testing: Boolean,
    avatarPath: String?,
    preset: Int,
    grid: Boolean,
    accent: Color,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    val cardBg = Color(0xFFECEAF1)
    val latText = latencyLabel(latencyMs, testing)
    val latColor = latencyColorOf(latencyMs, testing)
    if (grid) {
        // .card radius 20 padding 13/12/12；head tile 46 gap 8 name 15 sub 14 mt 9；
        // lat mt 16 字 15；foot mt 9 字 12；more 46 图标 18 右上
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cardBg)
                .then(if (item.current) Modifier.border(2.dp, accent, RoundedCornerShape(20.dp)) else Modifier)
                .clickable(onClick = onClick)
                .padding(start = 12.dp, end = 12.dp, top = 13.dp, bottom = 12.dp),
        ) {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Avatar(item, avatarPath, preset, 46.dp, 13.dp)
                    Column(Modifier.weight(1f).padding(end = 30.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.name, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false))
                            if (item.current) CurBadge(accent)
                        }
                        Text(if (item.current) "当前使用" else item.sub, fontSize = 14.sp,
                            color = Color(0xFF3D3D47), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 9.dp))
                    }
                }
                Text(latText, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = latColor,
                    modifier = Modifier.padding(top = 16.dp))
                Row(
                    Modifier.padding(top = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Layers, null, tint = Color(0xFF2A2A33), modifier = Modifier.size(14.dp))
                    val host = hostOf(item.url)
                    if (host.isNotBlank()) {
                        Spacer(Modifier.width(5.dp))
                        Icon(Icons.Rounded.Search, null, tint = Color(0xFF2A2A33), modifier = Modifier.size(14.dp))
                        Text(host, fontSize = 12.sp, color = Color(0xFF33333D), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    } else {
                        Text(item.sub, fontSize = 12.sp, color = Color(0xFF33333D), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-11).dp)
                    .size(46.dp).clip(CircleShape).clickable(onClick = onMore),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MoreHoriz, "${item.name} 更多操作",
                    tint = Color(0xFF2A2A33), modifier = Modifier.size(18.dp))
            }
        }
    } else {
        // .rowcard radius 18 padding 12/14 gap 12 tile 46 name 16 meta 13 mt 3 lat 14 more 46/20
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cardBg)
                .then(if (item.current) Modifier.border(2.dp, accent, RoundedCornerShape(18.dp)) else Modifier)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Avatar(item, avatarPath, preset, 46.dp, 12.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.name, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    if (item.current) CurBadge(accent)
                }
                Text(
                    (if (item.current) "当前使用" else item.sub) +
                        hostOf(item.url).takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                    fontSize = 13.sp, color = Color(0xFF6D6A7A), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp),
                )
            }
            Text(latText, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = latColor)
            Box(
                Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onMore),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MoreHoriz, "${item.name} 更多操作",
                    tint = Color(0xFF2A2A33), modifier = Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResDrawer(
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 26.dp),
        ) {
            // .dhead padding 8/20/6（抽屉内边距 16，标题再缩 4）h2 21 dsub 13.5 x 38
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (onBack != null) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFE9E7F0))
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronRight, "返回", tint = Color(0xFF55525F),
                            modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) {
                        Text(subtitle, fontSize = 13.sp, color = Color(0xFF8A8798),
                            modifier = Modifier.padding(top = 5.dp))
                    }
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFE9E7F0))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "关闭", tint = Color(0xFF55525F), modifier = Modifier.size(17.dp))
                }
            }
            content()
        }
    }
}

@Composable
private fun GLabel(text: String, first: Boolean = false) {
    Text(text, fontSize = 13.sp, color = Color(0xFF8A8798),
        modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = if (first) 6.dp else 16.dp, bottom = 8.dp))
}

@Composable
private fun DrawerGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface),
        content = content,
    )
}

@Composable
private fun AddRow(
    icon: ImageVector,
    color: Color,
    name: String,
    desc: String,
    titleColor: Color = Color.Unspecified,
    last: Boolean = false,
    onClick: () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(color),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                color = if (titleColor == Color.Unspecified) MaterialTheme.colorScheme.onSurface else titleColor)
            Text(desc, fontSize = 13.sp, color = Color(0xFF9B98A9), maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFFC4C1D1), modifier = Modifier.size(16.dp))
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFF0EEF5)))
    }
}

@Composable
private fun ManageRow(
    title: String,
    desc: String?,
    titleColor: Color = Color.Unspecified,
    last: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    color = if (titleColor == Color.Unspecified) MaterialTheme.colorScheme.onSurface else titleColor)
                if (desc != null) {
                    Text(desc, fontSize = 12.sp, color = Color(0xFF9B98A9),
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
            trailing()
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFF0EEF5)))
    }
}

@Composable
private fun SegBtn(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.clip(RoundedCornerShape(11.dp))
            .background(if (selected) accent else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = if (selected) Color.White else Color(0xFF55525F), modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else Color(0xFF55525F))
    }
}

@Composable
private fun ResSwitch(checked: Boolean, accent: Color, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.size(width = 50.dp, height = 30.dp).clip(RoundedCornerShape(50))
            .background(if (checked) accent else Color(0xFFD8D5E2))
            .clickable { onChange(!checked) },
    ) {
        Box(
            Modifier.offset(x = if (checked) 23.dp else 3.dp, y = 3.dp)
                .size(24.dp).clip(CircleShape).background(Color.White),
        )
    }
}

@Composable
private fun ResField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    hint: String? = null,
    adv: Boolean = false,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 11.dp)) {
        Text(label, fontSize = 13.sp,
            color = if (adv) MaterialTheme.colorScheme.onSurface else Color(0xFF8A8798),
            fontWeight = if (adv) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 7.dp))
        Box(
            Modifier.fillMaxWidth().heightIn(min = 47.dp).clip(RoundedCornerShape(14.dp))
                .background(if (adv) Color(0xFFF4F3F8) else MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = Color(0xFF9B98A9))
            BasicTextField(value, onChange, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth())
        }
        if (hint != null) {
            Text(hint, fontSize = 12.sp, color = Color(0xFF9B98A9),
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp))
        }
    }
}

@Composable
private fun SaveBtn(text: String, accent: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = if (enabled) 1f else 0.45f))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
}

@Composable
private fun PickBtn(icon: ImageVector, color: Color, name: String, desc: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(bottom = 11.dp)
            .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(21.dp)) }
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, fontSize = 12.sp, color = Color(0xFF9B98A9), modifier = Modifier.padding(top = 2.dp))
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFFC4C1D1), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun DuoBtn(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 68.dp).clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF7E3C2)).clickable(onClick = onClick)
            .padding(top = 13.dp, bottom = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = Color(0xFFC97F0E), modifier = Modifier.size(23.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFC97F0E))
    }
}

@Composable
private fun SummaryBox(text: String) {
    Box(
        Modifier.fillMaxWidth().padding(bottom = 11.dp).clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFECEAF1)).padding(horizontal = 14.dp, vertical = 12.dp),
    ) { Text(text, fontSize = 13.sp, color = Color(0xFF3D3D47)) }
}

@Composable
private fun FormError(text: String) {
    Text(text, fontSize = 13.sp, color = Color(0xFFC0392B),
        modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 10.dp))
}

private fun editItem(
    item: ResItem,
    cat: (ApiLine) -> Unit,
    live: (LiveConfigEntry) -> Unit,
    py: (LocalScriptSourceStore.Record) -> Unit,
) {
    when (item.kind) {
        ResKind.CAT -> item.apiLine?.let(cat)
        ResKind.LIVE -> item.live?.let(live)
        ResKind.PY, ResKind.CUSTOM -> item.record?.let(py)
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

/** 站源类型选择器：T0 / T1 / T4（照接口配置自定义站源写法）。 */
@Composable
private fun CustomTypeSelector(selected: Int, accent: Color, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Text("站源类型", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Triple(0, "T0", "XML"), Triple(1, "T1", "JSON"), Triple(4, "T4", "HTTP"))
                .forEach { (value, title, desc) ->
                    val active = selected == value
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(if (active) accent else scheme.onSurface.copy(alpha = 0.05f))
                            .border(1.dp, if (active) accent else scheme.outlineVariant.copy(alpha = 0.7f),
                                RoundedCornerShape(12.dp))
                            .clickable { onSelect(value) }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            color = if (active) Color.White else scheme.onSurface)
                        Text(desc, fontSize = 11.sp,
                            color = if (active) Color.White.copy(alpha = 0.8f) else scheme.onSurfaceVariant)
                    }
                }
        }
    }
}
