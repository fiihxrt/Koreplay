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
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.github.tvbox.osc.mobile.ui.settings.ConfigSourceActions
import com.github.tvbox.osc.mobile.ui.settings.LocalConfigReadMode
import com.github.tvbox.osc.mobile.ui.settings.SettingsBadge
import com.github.tvbox.osc.mobile.ui.settings.SettingsEmpty
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormField
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormHint
import com.github.tvbox.osc.mobile.ui.settings.SettingsIconTile
import com.github.tvbox.osc.mobile.ui.settings.SettingsSurface
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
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
    var customHeader by remember { mutableStateOf("") }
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

    val importFiles = rememberLocalScriptMultiPicker { uris ->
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
                    .onSuccess { cfg ->
                        done++
                        apiVm.save(null, cfg.name, cfg.api, activity) { onApplied() }
                    }
            }
            tick++
            toast(if (done > 0) "已导入 $done 个配置" else "配置导入失败")
        }
        addKind = null
    }

    Column(Modifier.fillMaxSize().adaptivePage()) {
        // 顶栏：标题 + 白色胶囊图标组（管理/搜索/添加/测速）
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("资源", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(50))
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { showManage = true }) { Icon(Icons.Rounded.Tune, "资源管理") }
                IconButton(onClick = { showSearch = !showSearch; if (!showSearch) query = "" }) { Icon(Icons.Rounded.Search, "搜索") }
                IconButton(onClick = { showAdd = true }) { Icon(Icons.Rounded.Add, "添加资源") }
                IconButton(onClick = { refreshSubscriptions(manual = true) }) {
                    Icon(Icons.Rounded.Refresh, "测速刷新")
                }
            }
        }
        if (showSearch) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("搜索资源名称或地址") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(14.dp),
            )
        }
        // 分类胶囊
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showAll) CategoryChip("全部 ${items.size}", category == null) { category = null }
            ResKind.entries.forEach { kind ->
                CategoryChip("${kind.label} ${counts[kind] ?: 0}", category == kind) { category = kind }
            }
        }

        if (visible.isEmpty()) {
            SettingsEmpty(
                icon = Icons.Outlined.Layers, title = "暂无资源",
                detail = "点右上角 + 添加 TVBox、直播、HTML 网页、文件或 ZIP 本地包",
                action = "添加资源", onAction = { showAdd = true },
                modifier = Modifier.padding(top = 40.dp),
            )
        } else when (layout) {
            ResLayout.GRID -> LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 128.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visible, key = { it.key }) { item ->
                    ResourceCard(item, latency[item.key], testing[item.key] == true, avatars[item.key], grid = true,
                        onClick = { setCurrent(item) },
                        onSetCurrent = { setCurrent(item) },
                        onEdit = { editItem(item, { editingCat = it }, { editingLive = it }, { editingPy = it }) },
                        onTest = { testOne(item) },
                        onAvatar = { avatarTarget = item.key; avatarPicker.launch(arrayOf("image/*")) },
                        onDelete = { deleting = item })
                }
            }
            ResLayout.LIST -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 128.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visible, key = { it.key }) { item ->
                    ResourceCard(item, latency[item.key], testing[item.key] == true, avatars[item.key], grid = false,
                        onClick = { setCurrent(item) },
                        onSetCurrent = { setCurrent(item) },
                        onEdit = { editItem(item, { editingCat = it }, { editingLive = it }, { editingPy = it }) },
                        onTest = { testOne(item) },
                        onAvatar = { avatarTarget = item.key; avatarPicker.launch(arrayOf("image/*")) },
                        onDelete = { deleting = item })
                }
            }
            ResLayout.FOLDER -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 128.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                ResKind.entries.forEach { kind ->
                    val group = visible.filter { it.kind == kind }
                    if (group.isNotEmpty()) {
                        item(key = "folder-" + kind.name) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                Icon(Icons.Rounded.Folder, null, tint = settingsAccent(), modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("${kind.label} · ${group.size}", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            }
                        }
                        items(group.chunked(2), key = { kind.name + it.first().key }) { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { item ->
                                    Box(Modifier.weight(1f)) {
                                        ResourceCard(item, latency[item.key], testing[item.key] == true, avatars[item.key], grid = true,
                                            onClick = { setCurrent(item) },
                                            onSetCurrent = { setCurrent(item) },
                                            onEdit = { editItem(item, { editingCat = it }, { editingLive = it }, { editingPy = it }) },
                                            onTest = { testOne(item) },
                                            onAvatar = { avatarTarget = item.key; avatarPicker.launch(arrayOf("image/*")) },
                                            onDelete = { deleting = item })
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        ModalBottomSheet(onDismissRequest = { showAdd = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
                Text("添加资源", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text("TVBox · 直播 · 网页 · 本地导入", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                AddRow(Icons.Rounded.Layers, SettingsTint.Blue, "TVBox 影视源", "填配置地址，聚合多站源") {
                    showAdd = false; formName = ""; formUrl = ""; formError = null; addKind = AddKind.TVBOX
                }
                AddRow(Icons.Rounded.LiveTv, SettingsTint.Orange, "直播频道", "M3U / TXT 直播列表地址") {
                    showAdd = false; addKind = AddKind.LIVE
                }
                AddRow(Icons.Rounded.Language, SettingsTint.Teal, "HTML 网页", "填网页地址或导入 .html") {
                    showAdd = false; formName = ""; formUrl = ""; formError = null; addKind = AddKind.HTML
                }
                AddRow(Icons.Rounded.Code, SettingsTint.Purple, "自定义站源", "T0 / T1 / T4 接口链接") {
                    showAdd = false; formName = ""; formUrl = ""; formError = null
                    customKey = ""; customType = 4; customExt = ""; customHeader = ""
                    addKind = AddKind.CUSTOM
                }
                Spacer(Modifier.height(8.dp))
                Text("从本地导入", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AddRow(Icons.Rounded.FolderOpen, SettingsTint.Blue, "导入文件", "py / php / 配置 / 猫源文件夹") {
                    showAdd = false; addKind = AddKind.FILES
                }
                AddRow(Icons.Rounded.Folder, SettingsTint.Gray, "从 ZIP 本地包导入", "TVBox 本地包、drpy、猫源包") {
                    showAdd = false; formName = ""; formUrl = ""; formError = null; addKind = AddKind.ZIP
                }
            }
        }
    }

    if (showManage) {
        ModalBottomSheet(onDismissRequest = { showManage = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp).padding(bottom = 32.dp),
            ) {
                Text("资源管理", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(14.dp))
                Text("排列方式", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ManageChip(Icons.Rounded.GridView, "网格", layout == ResLayout.GRID) {
                        layout = ResLayout.GRID; Hawk.put("resource_layout", layout.name)
                    }
                    ManageChip(Icons.AutoMirrored.Rounded.ViewList, "列表", layout == ResLayout.LIST) {
                        layout = ResLayout.LIST; Hawk.put("resource_layout", layout.name)
                    }
                    ManageChip(Icons.Rounded.Folder, "文件夹", layout == ResLayout.FOLDER) {
                        layout = ResLayout.FOLDER; Hawk.put("resource_layout", layout.name)
                    }
                }
                ManageSwitch("显示“全部”分组", "分类栏最前面显示全部", showAll) {
                    showAll = it; Hawk.put("resource_show_all", it)
                    if (!it && category == null) category = ResKind.CAT
                }
                Spacer(Modifier.height(10.dp))
                Text("排序", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(ResSort.DEFAULT to "默认顺序", ResSort.LATENCY to "按延迟（快到慢，未测速最后）", ResSort.NAME to "按名称")
                    .forEach { (value, label) ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable { sort = value; Hawk.put("resource_sort", value.name) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, Modifier.weight(1f), fontSize = 14.sp)
                            if (sort == value) Icon(Icons.Rounded.CheckCircle, null, tint = settingsAccent(), modifier = Modifier.size(20.dp))
                        }
                    }
                Spacer(Modifier.height(10.dp))
                Text("订阅更新", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ManageSwitch("每日自动更新订阅", "打开资源页时距上次超过一天自动刷新", daily) {
                    daily = it; Hawk.put("resource_daily_update", it)
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !refreshing) { refreshSubscriptions(manual = true) }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = settingsAccent(), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (refreshing) "正在刷新订阅源…" else "立即刷新订阅源", fontSize = 14.sp)
                }
            }
        }
    }

    when (addKind) {
        AddKind.TVBOX, AddKind.ZIP -> {
            val zip = addKind == AddKind.ZIP
            SettingsFormDialog(
                icon = if (zip) Icons.Rounded.Folder else Icons.Rounded.Layers,
                iconColor = if (zip) SettingsTint.Gray else SettingsTint.Blue,
                title = if (zip) "从 ZIP 本地包导入" else "TVBox 影视源",
                subtitle = if (zip) "TVBox 本地包、drpy、猫源包" else "填配置地址，聚合多站源",
                confirmText = "添加", confirmEnabled = !localConfig.busy,
                onConfirm = {
                    if (formUrl.isBlank()) { formError = "填写配置地址，或者选择本地文件"; return@SettingsFormDialog }
                    val name = formName.ifBlank { hostOf(formUrl) }
                    addKind = null
                    apiVm.save(null, name, formUrl.trim(), activity) { onApplied(); tick++; toast("已添加「$name」") }
                    localConfig.onSaved(formUrl.trim())
                },
                onDismiss = { addKind = null },
            ) {
                SettingsFormField("名称", formName, { formName = it }, placeholder = "不填按地址自动起名")
                Column {
                    SettingsFormField("配置地址", formUrl, { formUrl = it; formError = null },
                        placeholder = "https://… 或本地路径", error = formError, required = true,
                        singleLine = false, maxLines = 3)
                    LocalConfigReadMode(localConfig.mode, localConfig.onModeChange,
                        enabled = !localConfig.busy, modifier = Modifier.padding(top = 14.dp))
                    ConfigSourceActions(
                        modifier = Modifier.padding(top = 10.dp), localEnabled = !localConfig.busy,
                        onPaste = {
                            val text = clipboard.getText()?.text?.trim()
                            if (text.isNullOrBlank()) toast("剪贴板为空") else { formUrl = text; formError = null }
                        },
                        onLocal = localConfig.choose,
                    )
                }
                SettingsFormHint(
                    if (zip) "选择猫源 .zip 压缩包，自动解包并认 index.js.md5 入口。"
                    else "支持 TVBox 配置链接、Node.js 接口和本地配置包。",
                    tags = listOf("ZIP 猫源包", "JSON", "Node.js", "本地"),
                )
            }
        }
        AddKind.LIVE -> LiveConfigEditor(
            original = null,
            onDismiss = { addKind = null },
            onSave = { entry, _ ->
                LiveConfigStore.upsert(entry); LiveConfigStore.setCurrent(entry.id)
                addKind = null; tick++; toast("已添加直播源")
            },
        )
        AddKind.HTML -> SettingsFormDialog(
            icon = Icons.Rounded.Language, iconColor = SettingsTint.Teal,
            title = "HTML 网页", subtitle = "填网页地址，或导入本地 .html 文件",
            confirmText = "添加",
            onConfirm = {
                if (formUrl.isBlank()) { formError = "填写网页地址，或者选择 .html 文件"; return@SettingsFormDialog }
                val name = formName.ifBlank { hostOf(formUrl) }
                val url = formUrl.trim()
                addKind = null
                apiVm.addCustomHttpSource(activity, name, "html_" + md5(url).take(12), url, siteType = 7) { ok ->
                    tick++; if (ok) onApplied()
                    toast(if (ok) "已添加网页「$name」" else "添加失败")
                }
            },
            onDismiss = { addKind = null },
        ) {
            SettingsFormField("名称", formName, { formName = it }, placeholder = "例如：我的网页")
            Column {
                SettingsFormField("网页地址", formUrl, { formUrl = it; formError = null },
                    placeholder = "https://…", error = formError, required = true, singleLine = false, maxLines = 3)
                ConfigSourceActions(
                    modifier = Modifier.padding(top = 10.dp),
                    onPaste = {
                        val text = clipboard.getText()?.text?.trim()
                        if (text.isNullOrBlank()) toast("剪贴板为空") else { formUrl = text; formError = null }
                    },
                    onLocal = { htmlPicker.launch(arrayOf("text/html", "*/*")) },
                )
            }
            SettingsFormHint("添加后在首页站源列表里点开，全屏打开网页。", tags = listOf("HTML", "本地"))
        }
        AddKind.FILES -> SettingsFormDialog(
            icon = Icons.Rounded.FolderOpen, iconColor = SettingsTint.Blue,
            title = "导入文件", subtitle = "py / php / TVBox 配置 / 猫源文件夹",
            confirmText = "关闭", dismissText = null,
            onConfirm = { addKind = null }, onDismiss = { addKind = null },
        ) {
            AddRow(Icons.Rounded.Code, SettingsTint.Amber, "选择文件", "可多选 py / js / php / 配置文件") { importFiles() }
            AddRow(Icons.Rounded.Folder, SettingsTint.Orange, "选择猫源文件夹", "整个猫源包文件夹（含 index.js）从这里导入") {
                addKind = AddKind.TVBOX; formName = ""; formUrl = ""; formError = null
                localConfig.chooseFolder()
            }
            SettingsFormHint("py / js 进自定义站源聚合；配置文件作为一条接口添加；猫源文件夹自动认 index.js.md5 入口。")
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
                    header = customHeader.trim().takeIf { it.isNotBlank() },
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
            Column {
                SettingsFormField("站源 API", formUrl, { formUrl = it; formError = null },
                    placeholder = "https://…", error = formError, required = true,
                    singleLine = false, maxLines = 3)
                ConfigSourceActions(
                    modifier = Modifier.padding(top = 10.dp),
                    onPaste = {
                        val text = clipboard.getText()?.text?.trim()
                        if (text.isNullOrBlank()) toast("剪贴板为空") else { formUrl = text; formError = null }
                    },
                    onLocal = { toast("自定义站源填接口链接，本地文件走导入文件") },
                )
            }
            CustomTypeSelector(customType) { customType = it }
            SettingsFormField("ext 扩展参数", customExt, { customExt = it },
                placeholder = "可填 JSON 或文本参数（可选）", singleLine = false, maxLines = 3)
            SettingsFormField("header 请求头", customHeader, { customHeader = it },
                placeholder = "{\"User-Agent\":\"...\"}（可选）", singleLine = false, maxLines = 3)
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
        var header by remember(record.id) { mutableStateOf(record.header.orEmpty()) }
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
                        header = header.trim().takeIf { it.isNotBlank() },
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
                if (type in listOf(0, 1, 4)) CustomTypeSelector(type) { type = it }
            }
            SettingsFormField("ext 扩展参数", ext, { ext = it },
                placeholder = "可填 JSON 或文本参数（可选）", singleLine = false, maxLines = 3)
            SettingsFormField("header 请求头", header, { header = it },
                placeholder = "{\"User-Agent\":\"...\"}（可选）", singleLine = false, maxLines = 3)
        }
    }

    deleting?.let { item ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { deleting = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("删除资源") },
                text = { Text("确定要删除「${item.name}」吗？") },
                confirmButton = {
                    TextButton(onClick = {
                        deleting = null
                        when (item.kind) {
                            ResKind.CAT -> item.apiLine?.let { line ->
                                if (LocalScriptSourceStore.isAggregate(line.url)) {
                                    apiVm.removeCustomSources(activity) { onApplied(); tick++ }
                                } else apiVm.remove(line, activity) { onApplied(); tick++ }
                            }
                            ResKind.LIVE -> item.live?.let { LiveConfigStore.delete(it.id); tick++ }
                            ResKind.PY, ResKind.CUSTOM -> item.record?.let { r ->
                                apiVm.deleteCustomSource(activity, r.id) { onApplied(); tick++ }
                            }
                        }
                        toast("已删除「${item.name}」")
                    }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
            )
        }
    }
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

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = settingsAccent()
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) accent else MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AddRow(icon: ImageVector, color: Color, name: String, desc: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconTile(icon, color, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ManageChip(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = settingsAccent()
    Row(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, color = if (selected) accent else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ManageSwitch(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ResourceCard(
    item: ResItem,
    latencyMs: Long?,
    testing: Boolean,
    avatarPath: String?,
    grid: Boolean,
    onClick: () -> Unit,
    onSetCurrent: () -> Unit,
    onEdit: () -> Unit,
    onTest: () -> Unit,
    onAvatar: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val (icon, color) = when (item.kind) {
        ResKind.CAT -> Icons.Rounded.Layers to SettingsTint.Orange
        ResKind.LIVE -> Icons.Rounded.LiveTv to SettingsTint.Green
        ResKind.PY -> Icons.Rounded.Code to SettingsTint.Purple
        ResKind.CUSTOM -> Icons.Rounded.Link to SettingsTint.Teal
    }
    val latencyText = when {
        testing -> "测速中…"
        latencyMs == null -> "未测速"
        latencyMs < 0 -> "超时"
        else -> formatMs(latencyMs)
    }
    val latencyColor = when {
        testing || latencyMs == null -> scheme.onSurfaceVariant
        latencyMs < 0 -> scheme.error
        latencyMs < 800 -> SettingsTint.Green
        else -> SettingsTint.Orange
    }
    SettingsSurface(selected = item.current, onClick = onClick) {
        if (grid) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(item, avatarPath, icon, color)
                        Spacer(Modifier.weight(1f))
                        CardMoreMenu(menu, { menu = it }, onSetCurrent, onEdit, onTest, onAvatar, onDelete)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (item.current) {
                            Spacer(Modifier.width(5.dp))
                            SettingsBadge("当前")
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(item.sub, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(hostOf(item.url), fontSize = 11.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(latencyText, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = latencyColor)
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(item, avatarPath, icon, color)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (item.current) {
                            Spacer(Modifier.width(5.dp))
                            SettingsBadge("当前")
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        listOf(item.sub, hostOf(item.url)).filter { it.isNotBlank() }.joinToString(" · "),
                        fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(latencyText, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = latencyColor)
                CardMoreMenu(menu, { menu = it }, onSetCurrent, onEdit, onTest, onAvatar, onDelete)
            }
        }
    }
}

@Composable
private fun CardMoreMenu(
    menu: Boolean,
    onMenuChange: (Boolean) -> Unit,
    onSetCurrent: () -> Unit,
    onEdit: () -> Unit,
    onTest: () -> Unit,
    onAvatar: () -> Unit,
    onDelete: () -> Unit,
) {
    Box {
        IconButton(onClick = { onMenuChange(true) }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.MoreVert, "更多操作",
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        BaseThemeOverlay {
            DropdownMenu(expanded = menu, onDismissRequest = { onMenuChange(false) }) {
                DropdownMenuItem(
                    text = { Text("设为当前") },
                    leadingIcon = { Icon(Icons.Rounded.CheckCircle, null) },
                    onClick = { onMenuChange(false); onSetCurrent() })
                DropdownMenuItem(
                    text = { Text("编辑") },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                    onClick = { onMenuChange(false); onEdit() })
                DropdownMenuItem(
                    text = { Text("点击测速") },
                    leadingIcon = { Icon(Icons.Rounded.Speed, null) },
                    onClick = { onMenuChange(false); onTest() })
                DropdownMenuItem(
                    text = { Text("换头像") },
                    leadingIcon = { Icon(Icons.Rounded.Image, null) },
                    onClick = { onMenuChange(false); onAvatar() })
                DropdownMenuItem(
                    text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { onMenuChange(false); onDelete() })
            }
        }
    }
}
@Composable
private fun Avatar(item: ResItem, path: String?, icon: ImageVector, color: Color) {
    val bitmap = remember(path) {
        path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    if (bitmap != null) {
        Image(bitmap, contentDescription = item.name, contentScale = ContentScale.Crop,
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
    } else {
        SettingsIconTile(icon, color, 36.dp)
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
private fun CustomTypeSelector(selected: Int, onSelect: (Int) -> Unit) {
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
                            .background(if (active) scheme.primary else scheme.onSurface.copy(alpha = 0.05f))
                            .border(1.dp, if (active) scheme.primary else scheme.outlineVariant.copy(alpha = 0.7f),
                                RoundedCornerShape(12.dp))
                            .clickable { onSelect(value) }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            color = if (active) scheme.onPrimary else scheme.onSurface)
                        Text(desc, fontSize = 11.sp,
                            color = if (active) scheme.onPrimary.copy(alpha = 0.8f) else scheme.onSurfaceVariant)
                    }
                }
        }
    }
}
