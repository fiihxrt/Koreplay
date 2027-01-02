@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.github.tvbox.osc.mobile.ui.resource

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.ApiStatus
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.data.live.LiveConfigEntry
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.data.resource.ResourceLibraryStore
import com.github.tvbox.osc.mobile.data.resource.ResourcePrefs
import com.github.tvbox.osc.mobile.data.resource.ResourceSort
import com.github.tvbox.osc.mobile.data.resource.resourceAutoGroup
import com.github.tvbox.osc.mobile.data.resource.resourceGroupOf
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.local.LocalConfigImporter
import com.github.tvbox.osc.mobile.ui.local.rememberLocalConfigActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

private enum class ResourceKind { API, LIVE }

private data class ResourceCardData(
    val id: String,
    val kind: ResourceKind,
    val name: String,
    val url: String,
    val group: String,
    val active: Boolean,
    val hidden: Boolean,
    val subtitle: String,
    val serverCount: Int,
    val apiLine: ApiLine? = null,
    val liveEntry: LiveConfigEntry? = null,
)

@Composable
fun ResourceLibraryScreen(
    apiVm: ApiConfigViewModel,
    homeState: HomeUiState,
    onApplied: () -> Unit,
    onSwitchSite: (String) -> Unit,
    onOpenApiConfig: () -> Unit,
    onOpenLiveConfig: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? Activity
    val lines by apiVm.lines.collectAsState()
    val activeUrl by apiVm.activeUrl.collectAsState()
    val apiStatus by apiVm.status.collectAsState()
    val liveConfigs by LiveConfigStore.configs.collectAsState()
    val liveCurrentId by LiveConfigStore.currentId.collectAsState()
    val prefs by ResourceLibraryStore.prefs.collectAsState()
    val landscape = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE

    var selectedGroup by remember { mutableStateOf("全部") }
    var showAddMenu by remember { mutableStateOf(false) }
    var showTopMenu by remember { mutableStateOf(false) }
    var batchMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSort by remember { mutableStateOf(false) }
    var showManageGroups by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ResourceCardData?>(null) }
    var adding by remember { mutableStateOf(false) }
    var menuCard by remember { mutableStateOf<ResourceCardData?>(null) }
    var iconCard by remember { mutableStateOf<ResourceCardData?>(null) }
    var groupCard by remember { mutableStateOf<ResourceCardData?>(null) }
    var deleteCard by remember { mutableStateOf<ResourceCardData?>(null) }
    var hideCard by remember { mutableStateOf<ResourceCardData?>(null) }
    var batchDelete by remember { mutableStateOf(false) }
    var manageSites by remember { mutableStateOf(false) }
    var pendingManageUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(lines, liveConfigs) {
        lines.forEach { ResourceLibraryStore.touchAdded("api:" + it.url) }
        liveConfigs.forEach { ResourceLibraryStore.touchAdded("live:" + it.id) }
    }
    LaunchedEffect(pendingManageUrl, activeUrl, homeState.sites) {
        if (pendingManageUrl != null && pendingManageUrl == activeUrl && homeState.sites.isNotEmpty()) {
            pendingManageUrl = null
            manageSites = true
        }
    }
    LaunchedEffect(apiStatus) {
        when (val status = apiStatus) {
            is ApiStatus.Ok -> {
                Toast.makeText(context, status.message, Toast.LENGTH_SHORT).show()
                apiVm.clearStatus()
            }
            is ApiStatus.Fail -> {
                Toast.makeText(context, status.message, Toast.LENGTH_LONG).show()
                apiVm.clearStatus()
            }
            else -> Unit
        }
    }

    val allCards = remember(lines, activeUrl, liveConfigs, liveCurrentId, prefs, homeState.sites) {
        val apiCards = lines.map { line ->
            val id = "api:" + line.url
            val active = line.url == activeUrl
            val disabled = if (active) ResourceLibraryStore.disabledSiteKeys(line.url).size else 0
            ResourceCardData(
                id = id,
                kind = ResourceKind.API,
                name = line.name.ifBlank { "未命名接口" },
                url = line.url,
                group = resourceGroupOf(id, line.url, prefs),
                active = active,
                hidden = id in prefs.hiddenIds,
                subtitle = if (active) "${(homeState.sites.size - disabled).coerceAtLeast(0)} 个站点"
                else resourceAutoGroup(line.url),
                serverCount = if (active) homeState.sites.size else 0,
                apiLine = line,
            )
        }
        val liveCards = liveConfigs.map { entry ->
            val id = "live:" + entry.id
            ResourceCardData(
                id = id,
                kind = ResourceKind.LIVE,
                name = entry.name.ifBlank { "直播源" },
                url = entry.url,
                group = resourceGroupOf(id, entry.url, prefs),
                active = entry.id == liveCurrentId,
                hidden = id in prefs.hiddenIds,
                subtitle = when {
                    entry.fromApi -> "接口自带直播"
                    entry.variants.isNotEmpty() -> "${entry.variants.size} 条直播线路"
                    else -> entry.formatTag + " 直播"
                },
                serverCount = entry.variants.size,
                liveEntry = entry,
            )
        }
        sortCards(apiCards + liveCards, prefs)
    }
    val groups = remember(prefs) {
        listOf("全部", "TVBox", "CatVod") + prefs.customGroups.filter {
            prefs.showPrivacy || it !in prefs.hiddenGroups
        }
    }
    val visibleCards = allCards.filter { card ->
        (selectedGroup == "全部" || card.group == selectedGroup) &&
            (prefs.showPrivacy || !card.hidden) &&
            (prefs.showPrivacy || card.group !in prefs.hiddenGroups)
    }

    fun switchCard(card: ResourceCardData) {
        if (batchMode) {
            selectedIds = if (card.id in selectedIds) selectedIds - card.id else selectedIds + card.id
            return
        }
        ResourceLibraryStore.touchPlayed(card.id)
        when (card.kind) {
            ResourceKind.API -> {
                val line = card.apiLine ?: return
                if (activity == null) return
                apiVm.apply(line, activity) { onApplied() }
            }
            ResourceKind.LIVE -> {
                card.liveEntry?.let { LiveConfigStore.setCurrent(it.id) }
                Toast.makeText(context, "已切换直播源", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun deleteCards(cards: List<ResourceCardData>) {
        cards.forEach { card ->
            ResourceLibraryStore.forget(card.id)
            when (card.kind) {
                ResourceKind.API -> {
                    val line = card.apiLine ?: return@forEach
                    if (activity != null) apiVm.remove(line, activity) { onApplied() }
                }
                ResourceKind.LIVE -> card.liveEntry?.let { LiveConfigStore.delete(it.id) }
            }
        }
        selectedIds = emptySet()
        batchMode = false
    }

    Box(
        Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(scheme.primaryContainer.copy(alpha = 0.45f), scheme.background, scheme.background),
                ),
            )
            .tabContentPadding(ignoreVisibility = true),
    ) {
        Column(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = if (landscape) 36.dp else 18.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (batchMode) "已选 ${selectedIds.size}" else "资源库",
                    color = scheme.onBackground,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                )
                if (batchMode) {
                    TextButton(onClick = {
                        selectedIds = if (selectedIds.size == visibleCards.size) emptySet()
                        else visibleCards.map { it.id }.toSet()
                    }) {
                        Text(if (selectedIds.size == visibleCards.size && visibleCards.isNotEmpty()) "取消全选" else "全选")
                    }
                    TextButton(onClick = { batchMode = false; selectedIds = emptySet() }) { Text("完成") }
                } else {
                    Surface(
                        color = scheme.surface.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(50),
                        shadowElevation = 2.dp,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                IconButton(onClick = { showAddMenu = true }) {
                                    Icon(Icons.Rounded.Add, "添加资源", tint = scheme.onSurface)
                                }
                                DropdownMenu(
                                    expanded = showAddMenu,
                                    onDismissRequest = { showAddMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("订阅与本地 → IPTV / TVBox") },
                                        leadingIcon = { Icon(Icons.Rounded.LiveTv, null) },
                                        onClick = { showAddMenu = false; adding = true },
                                    )
                                }
                            }
                            IconButton(onClick = {
                                apiVm.refresh()
                                onApplied()
                                Toast.makeText(context, "正在刷新资源和站点数", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Rounded.Refresh, "刷新", tint = scheme.onSurface)
                            }
                            Box {
                                IconButton(onClick = { showTopMenu = true }) {
                                    Icon(Icons.Rounded.MoreHoriz, "更多", tint = scheme.onSurface)
                                }
                                DropdownMenu(
                                    expanded = showTopMenu,
                                    onDismissRequest = { showTopMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Column { Text("批量管理"); Text("查看状态、选择和管理资源", fontSize = 12.sp, color = scheme.onSurfaceVariant) } },
                                        onClick = { showTopMenu = false; batchMode = true; selectedIds = emptySet() },
                                    )
                                    DropdownMenuItem(
                                        text = { Column { Text("排序"); Text("手动排序", fontSize = 12.sp, color = scheme.onSurfaceVariant) } },
                                        leadingIcon = { Icon(Icons.Rounded.SwapVert, null) },
                                        onClick = { showTopMenu = false; showSort = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (prefs.showPrivacy) "收起隐私资源" else "查看隐私资源") },
                                        leadingIcon = {
                                            Icon(
                                                if (prefs.showPrivacy) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                null,
                                            )
                                        },
                                        onClick = {
                                            showTopMenu = false
                                            ResourceLibraryStore.setShowPrivacy(!prefs.showPrivacy)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("管理分组") },
                                        leadingIcon = { Icon(Icons.Outlined.Folder, null) },
                                        onClick = { showTopMenu = false; showManageGroups = true },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                groups.forEach { group ->
                    val selected = group == selectedGroup
                    val count = if (group == "全部") allCards.count { prefs.showPrivacy || !it.hidden }
                    else allCards.count { it.group == group && (prefs.showPrivacy || !it.hidden) }
                    Surface(
                        color = if (selected) scheme.primary else scheme.surface,
                        contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                        shape = RoundedCornerShape(50),
                        shadowElevation = if (selected) 2.dp else 0.dp,
                        modifier = Modifier.clickable { selectedGroup = group },
                    ) {
                        Text(
                            "$group $count",
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                        )
                    }
                }
            }

            val loadingStatus = apiStatus as? ApiStatus.Loading
            if (loadingStatus != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(loadingStatus.step, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }

            if (visibleCards.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Folder, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(52.dp))
                        Text(
                            "此分组暂无资源",
                            color = scheme.onSurfaceVariant,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        FilledTonalButton(onClick = { adding = true }, modifier = Modifier.padding(top = 16.dp)) {
                            Text("添加 IPTV / TVBox")
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (landscape) 4 else 2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 16.dp, bottom = if (batchMode) 170.dp else 118.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visibleCards, key = { it.id }) { card ->
                        ResourceCard(
                            card = card,
                            prefs = prefs,
                            batchMode = batchMode,
                            selected = card.id in selectedIds,
                            manualSort = prefs.sort == ResourceSort.MANUAL && !batchMode,
                            onClick = { switchCard(card) },
                            onMenu = { menuCard = card },
                            onMoveUp = { moveCard(card, -1, lines, liveConfigs, apiVm) },
                            onMoveDown = { moveCard(card, 1, lines, liveConfigs, apiVm) },
                        )
                    }
                }
            }
        }

        if (batchMode) {
            Surface(
                color = scheme.surface,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                shadowElevation = 8.dp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 82.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            ResourceLibraryStore.setHidden(selectedIds, true)
                            selectedIds = emptySet()
                        },
                        enabled = selectedIds.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) { Text("隐藏") }
                    OutlinedButton(
                        onClick = {
                            ResourceLibraryStore.setHidden(selectedIds, false)
                            selectedIds = emptySet()
                        },
                        enabled = selectedIds.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) { Text("显示") }
                    Button(
                        onClick = { batchDelete = true },
                        enabled = selectedIds.isNotEmpty(),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = scheme.error,
                            contentColor = scheme.onError,
                            disabledContainerColor = scheme.surfaceVariant,
                            disabledContentColor = scheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.weight(1f),
                    ) { Text("移除") }
                }
            }
        }
    }

    menuCard?.let { card ->
        CardMenuSheet(
            card = card,
            onDismiss = { menuCard = null },
            onEdit = { menuCard = null; editing = card },
            onIcon = { menuCard = null; iconCard = card },
            onHideToggle = {
                menuCard = null
                if (card.hidden) ResourceLibraryStore.setHidden(card.id, false)
                else if (prefs.hideTipDismissed) ResourceLibraryStore.setHidden(card.id, true)
                else hideCard = card
            },
            onManageSites = {
                menuCard = null
                if (card.kind == ResourceKind.API) {
                    if (card.active) manageSites = true
                    else {
                        pendingManageUrl = card.url
                        switchCard(card)
                    }
                }
            },
            onGroup = { menuCard = null; groupCard = card },
            onDelete = { menuCard = null; deleteCard = card },
        )
    }
    if (adding || editing != null) {
        ResourceEditSheet(
            card = editing,
            prefs = prefs,
            onDismiss = { adding = false; editing = null },
            onSaveApi = { original, name, url, group, live ->
                if (activity != null) {
                    apiVm.save(original, name, url, activity) { onApplied() }
                    ResourceLibraryStore.setGroup("api:$url", group.takeIf { it != resourceAutoGroup(url) })
                    live?.let { LiveConfigStore.upsert(it) }
                }
                adding = false
                editing = null
                selectedGroup = group
            },
            onSaveLive = { entry, group ->
                LiveConfigStore.upsert(entry)
                ResourceLibraryStore.setGroup("live:" + entry.id, group.takeIf { it != resourceAutoGroup(entry.url) })
                adding = false
                editing = null
                selectedGroup = group
            },
            onDelete = { card ->
                adding = false
                editing = null
                deleteCard = card
            },
            onCustomSite = { name, key, api, type, ext, header, done ->
                if (activity != null) {
                    apiVm.addCustomHttpSource(activity, name, key, api, type, ext, header) { ok ->
                        if (ok) onApplied()
                        done(ok)
                    }
                } else done(false)
            },
        )
    }
    iconCard?.let { card ->
        IconSheet(
            card = card,
            prefs = prefs,
            onDismiss = { iconCard = null },
        )
    }
    groupCard?.let { card ->
        GroupSheet(
            card = card,
            prefs = prefs,
            onDismiss = { groupCard = null },
            onPick = { group ->
                ResourceLibraryStore.setGroup(
                    card.id,
                    group.takeIf { it != resourceAutoGroup(card.url) },
                )
                groupCard = null
                selectedGroup = group
            },
        )
    }
    if (showSort) {
        SortSheet(
            current = prefs.sort,
            onDismiss = { showSort = false },
            onPick = { ResourceLibraryStore.setSort(it); showSort = false },
        )
    }
    if (showManageGroups) {
        ManageGroupsSheet(
            prefs = prefs,
            cards = allCards,
            onDismiss = { showManageGroups = false },
        )
    }
    if (manageSites) {
        ManageSitesSheet(
            apiUrl = activeUrl,
            sites = homeState.sites,
            activeKey = homeState.sourceKey,
            onDismiss = { manageSites = false },
            onSave = { disabled ->
                ResourceLibraryStore.setDisabledSiteKeys(activeUrl, disabled)
                manageSites = false
                onApplied()
            },
        )
    }
    hideCard?.let { card ->
        var noMore by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { hideCard = null },
            title = { Text("隐藏源") },
            text = {
                Column {
                    Text("隐藏后，可在资源库右上角的菜单中选择“查看隐私资源”，重新查看和管理。")
                    Row(
                        Modifier.padding(top = 12.dp).clickable { noMore = !noMore },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = noMore, onCheckedChange = { noMore = it })
                        Text("不再显示")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (noMore) ResourceLibraryStore.setHideTipDismissed(true)
                    ResourceLibraryStore.setHidden(card.id, true)
                    hideCard = null
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { hideCard = null }) { Text("取消") }
            },
        )
    }
    deleteCard?.let { card ->
        AlertDialog(
            onDismissRequest = { deleteCard = null },
            title = { Text("删除 ${card.name}") },
            text = { Text("同时删除这个源的本地频道和影片收藏。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteCard = null
                    deleteCards(listOf(card))
                }) { Text("删除", color = scheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCard = null }) { Text("取消") }
            },
        )
    }
    if (batchDelete) {
        AlertDialog(
            onDismissRequest = { batchDelete = false },
            title = { Text("移除 ${selectedIds.size} 个资源") },
            text = { Text("同时删除这些源的本地频道和影片收藏。") },
            confirmButton = {
                TextButton(onClick = {
                    batchDelete = false
                    deleteCards(allCards.filter { it.id in selectedIds })
                }) { Text("移除", color = scheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { batchDelete = false }) { Text("取消") }
            },
        )
    }
}

private fun sortCards(cards: List<ResourceCardData>, prefs: ResourcePrefs): List<ResourceCardData> =
    when (prefs.sort) {
        ResourceSort.MANUAL -> cards
        ResourceSort.ADDED_ASC -> cards.sortedBy { prefs.addedAt[it.id] ?: Long.MAX_VALUE }
        ResourceSort.ADDED_DESC -> cards.sortedByDescending { prefs.addedAt[it.id] ?: 0L }
        ResourceSort.SERVERS_ASC -> cards.sortedBy { it.serverCount }
        ResourceSort.SERVERS_DESC -> cards.sortedByDescending { it.serverCount }
        ResourceSort.PLAYED_ASC -> cards.sortedBy { prefs.lastPlayedAt[it.id] ?: Long.MAX_VALUE }
        ResourceSort.PLAYED_DESC -> cards.sortedByDescending { prefs.lastPlayedAt[it.id] ?: 0L }
    }

private fun moveCard(
    card: ResourceCardData,
    delta: Int,
    lines: List<ApiLine>,
    liveConfigs: List<LiveConfigEntry>,
    apiVm: ApiConfigViewModel,
) {
    when (card.kind) {
        ResourceKind.API -> {
            val index = lines.indexOfFirst { it.url == card.url }
            if (index >= 0) apiVm.move(index, index + delta)
        }
        ResourceKind.LIVE -> {
            val index = liveConfigs.indexOfFirst { it.id == card.liveEntry?.id }
            if (index >= 0) LiveConfigStore.move(index, index + delta)
        }
    }
}

@Composable
private fun ResourceCard(
    card: ResourceCardData,
    prefs: ResourcePrefs,
    batchMode: Boolean,
    selected: Boolean,
    manualSort: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val icon = prefs.icons[card.id]
    Surface(
        color = scheme.surface,
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 2.dp,
        modifier = Modifier.height(136.dp)
            .border(
                if (card.active) 2.dp else 1.dp,
                if (card.active) scheme.primary else scheme.outlineVariant,
                RoundedCornerShape(22.dp),
            )
            .combinedClickable(onClick = onClick, onLongClick = onMenu),
    ) {
        Box(Modifier.fillMaxSize().padding(14.dp)) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(46.dp)
                            .clip(if (prefs.circularIcons) CircleShape else RoundedCornerShape(13.dp))
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!icon.isNullOrBlank()) {
                            AsyncImage(
                                model = icon,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                if (card.kind == ResourceKind.LIVE) Icons.Rounded.LiveTv else Icons.Rounded.Movie,
                                null,
                                tint = scheme.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (batchMode) {
                        Box(
                            Modifier.size(26.dp).clip(CircleShape)
                                .background(if (selected) scheme.onSurface else Color.Transparent)
                                .border(1.5.dp, scheme.outline, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Icon(Icons.Rounded.Check, null, tint = scheme.surface, modifier = Modifier.size(17.dp))
                        }
                    } else {
                        IconButton(onClick = onMenu, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.MoreVert, "资源菜单", tint = scheme.onSurfaceVariant)
                        }
                    }
                }
                Text(
                    card.name,
                    color = scheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Text(
                    card.subtitle,
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (card.hidden) {
                Text(
                    "已隐藏",
                    color = scheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .clip(RoundedCornerShape(50)).background(scheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            if (manualSort) {
                Row(Modifier.align(Alignment.BottomStart)) {
                    IconButton(onClick = onMoveUp, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "上移", tint = scheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onMoveDown, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "下移", tint = scheme.onSurfaceVariant)
                    }
                }
            }
            if (card.active) {
                Text(
                    "当前使用",
                    color = scheme.onPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .clip(RoundedCornerShape(50)).background(scheme.primary)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SheetTitle(title: String, subtitle: String = "", onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onSurface)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
            }
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SheetRow(
    title: String,
    subtitle: String = "",
    icon: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) { icon() }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (danger) scheme.error else scheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = scheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun CardMenuSheet(
    card: ResourceCardData,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onIcon: () -> Unit,
    onHideToggle: () -> Unit,
    onManageSites: () -> Unit,
    onGroup: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            SheetTitle(card.name, card.url, onDismiss)
            SheetRow("编辑源", icon = { Icon(Icons.Rounded.Edit, null, tint = scheme.primary) }, onClick = onEdit)
            SheetRow("修改图标", icon = { Icon(Icons.Rounded.Image, null, tint = scheme.primary) }, onClick = onIcon)
            SheetRow(
                if (card.hidden) "取消隐藏源" else "隐藏源",
                icon = {
                    Icon(
                        if (card.hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                        null,
                        tint = scheme.primary,
                    )
                },
                onClick = onHideToggle,
            )
            if (card.kind == ResourceKind.API) {
                SheetRow(
                    "管理站点",
                    "默认全部开启",
                    icon = { Icon(Icons.Rounded.Movie, null, tint = scheme.primary) },
                    onClick = onManageSites,
                )
            }
            SheetRow(
                "分组",
                card.group,
                icon = { Icon(Icons.Outlined.Folder, null, tint = scheme.primary) },
                onClick = onGroup,
            )
            SheetRow(
                "删除源",
                icon = { Icon(Icons.Rounded.Delete, null, tint = scheme.error) },
                danger = true,
                onClick = onDelete,
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SortSheet(
    current: ResourceSort,
    onDismiss: () -> Unit,
    onPick: (ResourceSort) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            SheetTitle("排序", "点哪项按哪项排，手动排序用卡片上的上下箭头", onDismiss)
            ResourceSort.entries.forEach { sort ->
                SheetRow(
                    sort.label,
                    trailing = {
                        if (sort == current) Icon(Icons.Rounded.Check, null, tint = scheme.primary)
                        else Icon(Icons.Rounded.SwapVert, null, tint = scheme.onSurfaceVariant)
                    },
                    onClick = { onPick(sort) },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GroupSheet(
    card: ResourceCardData,
    prefs: ResourcePrefs,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var showNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val groups = listOf("TVBox", "CatVod") + prefs.customGroups
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            SheetTitle("分组", card.name, onDismiss)
            groups.forEach { group ->
                SheetRow(
                    group,
                    trailing = {
                        if (group == card.group) Icon(Icons.Rounded.Check, null, tint = scheme.primary)
                    },
                    onClick = { onPick(group) },
                )
            }
            SheetRow(
                "＋ 新建分组",
                icon = { Icon(Icons.Rounded.Add, null, tint = scheme.primary) },
                onClick = { showNew = true },
            )
            Spacer(Modifier.height(16.dp))
        }
    }
    if (showNew) {
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("新建分组") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it; error = false },
                    label = { Text("分组名称") },
                    isError = error,
                    supportingText = if (error) ({ Text("名称不能为空或已存在") }) else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (ResourceLibraryStore.addGroup(newName)) {
                        showNew = false
                        onPick(newName.trim())
                    } else error = true
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ManageGroupsSheet(
    prefs: ResourcePrefs,
    cards: List<ResourceCardData>,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var actionGroup by remember { mutableStateOf<String?>(null) }
    var renameGroup by remember { mutableStateOf<String?>(null) }
    var deleteGroup by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf(false) }
    val groups = listOf("TVBox", "CatVod") + prefs.customGroups

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            SheetTitle("管理分组", "眼睛控制分组是否显示", onDismiss)
            groups.forEach { group ->
                val hidden = group in prefs.hiddenGroups
                SheetRow(
                    group,
                    "${cards.count { it.group == group }} 个资源",
                    icon = { Icon(Icons.Outlined.Folder, null, tint = scheme.primary) },
                    trailing = {
                        IconButton(onClick = { ResourceLibraryStore.setGroupHidden(group, !hidden) }) {
                            Icon(
                                if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                if (hidden) "显示分组" else "隐藏分组",
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = { if (group in prefs.customGroups) actionGroup = group },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    actionGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { actionGroup = null },
            title = { Text(group) },
            text = {
                Column {
                    SheetRow("重命名分组", onClick = {
                        actionGroup = null
                        renameGroup = group
                        renameText = group
                    })
                    SheetRow("删除分组", danger = true, onClick = {
                        actionGroup = null
                        deleteGroup = group
                    })
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { actionGroup = null }) { Text("取消") } },
        )
    }
    renameGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { renameGroup = null },
            title = { Text("重命名分组") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it; renameError = false },
                    label = { Text("分组名称") },
                    isError = renameError,
                    supportingText = if (renameError) ({ Text("名称不能为空或已存在") }) else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (ResourceLibraryStore.renameGroup(group, renameText)) renameGroup = null
                    else renameError = true
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameGroup = null }) { Text("取消") } },
        )
    }
    deleteGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { deleteGroup = null },
            title = { Text("删除 $group？") },
            text = { Text("分组中的资源将恢复自动分类。") },
            confirmButton = {
                TextButton(onClick = {
                    ResourceLibraryStore.deleteGroup(group)
                    deleteGroup = null
                }) { Text("删除", color = scheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteGroup = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun ManageSitesSheet(
    apiUrl: String,
    sites: List<com.github.tvbox.osc.mobile.data.SiteItem>,
    activeKey: String,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var disabled by remember(apiUrl) {
        mutableStateOf(ResourceLibraryStore.disabledSiteKeys(apiUrl))
    }
    val visible = sites.filter {
        query.isBlank() || it.name.contains(query, ignoreCase = true) ||
            it.key.contains(query, ignoreCase = true)
    }
    val enabledCount = sites.count { it.key !in disabled }
    val allEnabled = disabled.isEmpty()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = scheme.surface,
            contentColor = scheme.onSurface,
            shape = RoundedCornerShape(28.dp),
            shadowElevation = 10.dp,
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.88f),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
                SheetTitle(
                    "管理站点",
                    "已启用 $enabledCount/${sites.size} · 隐藏站点同时从浏览、搜索、在看和收藏中隐藏",
                    onDismiss,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("筛选站点名称") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空") } }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (allEnabled) "全部已开启" else "已关闭 ${disabled.size} 个",
                        color = scheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        disabled = if (allEnabled) sites.map { it.key }.toSet() else emptySet()
                    }) { Text(if (allEnabled) "取消全选" else "全选") }
                }
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.weight(1f).padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(visible, key = { it.key }) { site ->
                        val enabled = site.key !in disabled
                        Surface(
                            color = scheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                disabled = if (enabled) disabled + site.key else disabled - site.key
                            },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        site.name,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (site.key == activeKey) "当前站点" else site.key,
                                        color = scheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { checked ->
                                        disabled = if (checked) disabled - site.key else disabled + site.key
                                    },
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
                    Button(onClick = { onSave(disabled) }, modifier = Modifier.weight(1f)) { Text("保存") }
                }
            }
        }
    }
}

@Composable
private fun ResourceEditSheet(
    card: ResourceCardData?,
    prefs: ResourcePrefs,
    onDismiss: () -> Unit,
    onSaveApi: (ApiLine?, String, String, String, LiveConfigEntry?) -> Unit,
    onSaveLive: (LiveConfigEntry, String) -> Unit,
    onDelete: (ResourceCardData) -> Unit,
    onCustomSite: (String, String, String, Int, String, String, (Boolean) -> Unit) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var localMode by remember(card) {
        mutableStateOf(card?.url?.startsWith("clan://") == true || card?.url?.startsWith("file://") == true)
    }
    var name by remember(card) { mutableStateOf(card?.name.orEmpty()) }
    var url by remember(card) { mutableStateOf(card?.url.orEmpty()) }
    var group by remember(card, prefs) { mutableStateOf(card?.group ?: "TVBox") }
    var groupTouched by remember { mutableStateOf(card != null) }
    var liveEnabled by remember(card) { mutableStateOf(card?.kind == ResourceKind.LIVE) }
    var liveName by remember(card) { mutableStateOf(if (card?.kind == ResourceKind.LIVE) card.name else "") }
    var liveUrl by remember(card) { mutableStateOf(if (card?.kind == ResourceKind.LIVE) card.url else "") }
    var moreOpen by remember { mutableStateOf(false) }
    var ua by remember(card) { mutableStateOf(card?.liveEntry?.ua.orEmpty()) }
    var epg by remember(card) { mutableStateOf(card?.liveEntry?.epg.orEmpty()) }
    var logo by remember(card) { mutableStateOf(card?.liveEntry?.logo.orEmpty()) }
    var showCustomSite by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val apiLocal = rememberLocalConfigActions("选择点播配置文件") { api, fileName ->
        url = api
        if (name.isBlank()) name = fileName
        if (!groupTouched) group = resourceAutoGroup(api)
    }
    val liveLocal = rememberLocalConfigActions("选择直播配置文件") { api, fileName ->
        liveUrl = api
        if (liveName.isBlank()) liveName = fileName
    }

    LaunchedEffect(url) {
        if (!groupTouched && url.isNotBlank()) group = resourceAutoGroup(url)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 760.dp)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (card == null) "添加 IPTV / TVBox" else "编辑 IPTV / TVBox",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = scheme.onSurface,
                    )
                    Text(
                        "地址以 index.js.md5 结尾进 CatVod，api.json 结尾进 TVBox",
                        color = scheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                IconButton(onClick = { showCustomSite = true }) {
                    // 上下两个半弧、左右断开、中间一横
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(width = 22.dp, height = 11.dp)
                                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                .border(2.dp, scheme.primary, RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                .align(Alignment.TopCenter),
                        )
                        Box(
                            Modifier.size(width = 22.dp, height = 11.dp)
                                .clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
                                .border(2.dp, scheme.primary, RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
                                .align(Alignment.BottomCenter),
                        )
                        Box(Modifier.width(14.dp).height(2.dp).background(scheme.primary))
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(false to "订阅地址", true to "本地文件").forEach { (local, label) ->
                    val selected = localMode == local
                    Surface(
                        color = if (selected) scheme.primary else scheme.surfaceVariant,
                        contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).clickable { localMode = local },
                    ) {
                        Text(
                            label,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 11.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称（自动识别可选）") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )

            Text("分组", color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (listOf("TVBox", "CatVod") + prefs.customGroups).forEach { item ->
                    val selected = group == item
                    Surface(
                        color = if (selected) scheme.primary else scheme.surfaceVariant,
                        contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable { group = item; groupTouched = true },
                    ) {
                        Text(
                            item,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            if (!localMode) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; error = "" },
                    label = { Text("地址") },
                    placeholder = { Text("https://…/api.json 或 …/index.js.md5") },
                    singleLine = false,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                )
            } else {
                Surface(
                    color = scheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            "支持 JSON、Python、PHP、JS、HTML、FWD、REX、M3U、TXT、ZIP 等格式",
                            color = scheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                        if (url.isNotBlank()) {
                            Text(
                                url,
                                color = scheme.onSurface,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        LocalModeRow(apiLocal.mode, apiLocal.onModeChange)
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilledTonalButton(
                                onClick = apiLocal.choose,
                                enabled = !apiLocal.busy,
                                modifier = Modifier.weight(1f),
                            ) { Text("选择本地文件") }
                            OutlinedButton(
                                onClick = apiLocal.choose,
                                enabled = !apiLocal.busy,
                                modifier = Modifier.weight(1f),
                            ) { Text("选择整个文件夹") }
                        }
                        Text(
                            "选择整个文件夹会连同依赖文件一起读取；含 index.js.md5 自动进 CatVod。",
                            color = scheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("添加直播源", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("IPTV 直播配置", color = scheme.onSurfaceVariant, fontSize = 12.sp)
                }
                Switch(checked = liveEnabled, onCheckedChange = { liveEnabled = it })
            }
            if (liveEnabled) {
                OutlinedTextField(
                    value = liveName,
                    onValueChange = { liveName = it },
                    label = { Text("直播源名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
                if (!localMode) {
                    OutlinedTextField(
                        value = liveUrl,
                        onValueChange = { liveUrl = it },
                        label = { Text("直播源地址") },
                        singleLine = false,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    )
                } else {
                    if (liveUrl.isNotBlank()) {
                        Text(
                            liveUrl,
                            color = scheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    LocalModeRow(liveLocal.mode, liveLocal.onModeChange)
                    FilledTonalButton(
                        onClick = liveLocal.choose,
                        enabled = !liveLocal.busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    ) { Text("选择本地文件") }
                }
            }

            Text(
                if (moreOpen) "收起更多选项" else "更多选项",
                color = scheme.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(50)).clickable { moreOpen = !moreOpen }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
            if (moreOpen) {
                OutlinedTextField(
                    value = ua,
                    onValueChange = { ua = it },
                    label = { Text("UA") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = epg,
                    onValueChange = { epg = it },
                    label = { Text("节目单 EPG") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
                OutlinedTextField(
                    value = logo,
                    onValueChange = { logo = it },
                    label = { Text("台标") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }

            if (error.isNotBlank()) {
                Text(error, color = scheme.error, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
            Button(
                onClick = {
                    val cleanUrl = url.trim()
                    val cleanLiveUrl = liveUrl.trim()
                    when {
                        card?.kind == ResourceKind.LIVE && !liveEnabled && cleanUrl.isBlank() ->
                            error = "请填写地址或打开直播源"
                        liveEnabled && cleanLiveUrl.isBlank() && cleanUrl.isBlank() ->
                            error = "请填写直播源地址"
                        cleanUrl.isBlank() && !liveEnabled ->
                            error = "请填写地址或选择本地文件"
                        else -> {
                            val liveEntry = if (liveEnabled && cleanLiveUrl.isNotBlank()) {
                                LiveConfigEntry(
                                    id = card?.liveEntry?.id ?: ("live_" + cleanLiveUrl.hashCode().toUInt().toString(16)),
                                    name = liveName.ifBlank { name.ifBlank { "直播源" } },
                                    url = cleanLiveUrl,
                                    ua = ua.trim(),
                                    epg = epg.trim(),
                                    logo = logo.trim(),
                                    formatHint = card?.liveEntry?.formatHint.orEmpty(),
                                    variants = card?.liveEntry?.variants.orEmpty(),
                                    fromApi = card?.liveEntry?.fromApi ?: false,
                                )
                            } else null
                            if (cleanUrl.isNotBlank() && card?.kind != ResourceKind.LIVE) {
                                apiLocal.onSaved(cleanUrl)
                                onSaveApi(
                                    card?.apiLine,
                                    name.ifBlank { "未命名接口" },
                                    cleanUrl,
                                    group,
                                    liveEntry,
                                )
                            } else if (liveEntry != null) {
                                liveLocal.onSaved(cleanLiveUrl)
                                onSaveLive(liveEntry, group)
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(50.dp),
            ) { Text("保存", fontWeight = FontWeight.Bold) }

            if (card != null) {
                Text(
                    "删除源",
                    color = scheme.error,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(50)).clickable { onDelete(card) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
        }
    }

    if (showCustomSite) {
        CustomSiteSheet(
            onDismiss = { showCustomSite = false },
            onAdd = { siteName, key, api, type, ext, header ->
                onCustomSite(siteName, key, api, type, ext, header) { ok ->
                    Toast.makeText(
                        context,
                        if (ok) "自定义站源已添加" else "添加失败，检查名称、key 和 API",
                        Toast.LENGTH_SHORT,
                    ).show()
                    if (ok) showCustomSite = false
                }
            },
        )
    }
}

@Composable
private fun LocalModeRow(
    mode: LocalConfigImporter.Mode,
    onModeChange: (LocalConfigImporter.Mode) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 12.dp)) {
        Text("本地读取方式", color = scheme.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            listOf(
                LocalConfigImporter.Mode.LINK to "关联原文件",
                LocalConfigImporter.Mode.COPY to "导入副本",
            ).forEach { (value, label) ->
                val selected = mode == value
                Surface(
                    color = if (selected) scheme.primary else scheme.surface,
                    contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).clickable { onModeChange(value) },
                ) {
                    Text(
                        label,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(vertical = 9.dp),
                    )
                }
            }
        }
        Text(
            if (mode == LocalConfigImporter.Mode.LINK) {
                "关联原文件：直接读取原位置，文件改了刷新就能用。"
            } else {
                "导入副本：复制到应用内，原文件删了也能用，更新需重新导入。"
            },
            color = scheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 7.dp),
        )
    }
}

@Composable
private fun CustomSiteSheet(
    onDismiss: () -> Unit,
    onAdd: (String, String, String, Int, String, String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var api by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(4) }
    var ext by remember { mutableStateOf("") }
    var header by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 720.dp)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            SheetTitle("添加自定义站源", "保存后进自定义站源接口", onDismiss)
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("源名称") }, singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )
            OutlinedTextField(
                value = key, onValueChange = { key = it },
                label = { Text("源 key") }, singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            OutlinedTextField(
                value = api, onValueChange = { api = it },
                label = { Text("站源 API") }, singleLine = false,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(0 to "T0", 1 to "T1", 4 to "T4").forEach { (value, label) ->
                    val selected = type == value
                    Surface(
                        color = if (selected) scheme.primary else scheme.surfaceVariant,
                        contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).clickable { type = value },
                    ) {
                        Text(
                            label,
                            fontWeight = FontWeight.Bold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }
            OutlinedTextField(
                value = ext, onValueChange = { ext = it },
                label = { Text("ext 扩展参数") }, singleLine = false,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            OutlinedTextField(
                value = header, onValueChange = { header = it },
                label = { Text("header 请求头") }, singleLine = false,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            if (error.isNotBlank()) {
                Text(error, color = scheme.error, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
                Button(
                    onClick = {
                        if (name.isBlank() || key.isBlank() || api.isBlank()) {
                            error = "源名称、源 key、站源 API 都要填"
                        } else {
                            onAdd(name.trim(), key.trim(), api.trim(), type, ext.trim(), header.trim())
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("添加") }
            }
        }
    }
}

@Composable
private fun IconSheet(
    card: ResourceCardData,
    prefs: ResourcePrefs,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAdd by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var packUrl by remember { mutableStateOf("") }
    var loadingPack by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val value = uri.toString()
            ResourceLibraryStore.addMyIcon(value)
            ResourceLibraryStore.setIcon(card.id, value)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("修改图标", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                    Text(card.name, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, "图标菜单", tint = scheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("圆形图标") },
                            trailingIcon = {
                                Switch(
                                    checked = prefs.circularIcons,
                                    onCheckedChange = { ResourceLibraryStore.setCircularIcons(it) },
                                )
                            },
                            onClick = { ResourceLibraryStore.setCircularIcons(!prefs.circularIcons) },
                        )
                        DropdownMenuItem(
                            text = { Text("添加图标") },
                            onClick = { showMenu = false; showAdd = true },
                        )
                        DropdownMenuItem(
                            text = { Text("恢复默认图标") },
                            onClick = {
                                showMenu = false
                                ResourceLibraryStore.setIcon(card.id, null)
                            },
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant)
                }
            }

            Text("我的图标", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                prefs.myIcons.forEach { icon ->
                    val selected = prefs.icons[card.id] == icon
                    Box(
                        Modifier.size(64.dp)
                            .clip(if (prefs.circularIcons) CircleShape else RoundedCornerShape(18.dp))
                            .background(scheme.surfaceVariant)
                            .border(
                                if (selected) 2.dp else 0.dp,
                                if (selected) scheme.primary else Color.Transparent,
                                if (prefs.circularIcons) CircleShape else RoundedCornerShape(18.dp),
                            )
                            .clickable { ResourceLibraryStore.setIcon(card.id, icon) },
                    ) {
                        AsyncImage(
                            model = icon,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Box(
                    Modifier.size(64.dp)
                        .clip(if (prefs.circularIcons) CircleShape else RoundedCornerShape(18.dp))
                        .background(scheme.surfaceVariant)
                        .clickable { showAdd = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Add, null, tint = scheme.primary)
                        Text("添加图标", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("添加图标包") },
            text = {
                Column {
                    OutlinedTextField(
                        value = packUrl,
                        onValueChange = { packUrl = it },
                        label = { Text("图标包 JSON 链接") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SheetRow(
                        "从本地图片添加",
                        icon = { Icon(Icons.Outlined.Folder, null, tint = scheme.primary) },
                        onClick = {
                            showAdd = false
                            imagePicker.launch(arrayOf("image/*"))
                        },
                    )
                    if (loadingPack) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("正在读取图标包…", modifier = Modifier.padding(start = 10.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = packUrl.isNotBlank() && !loadingPack,
                    onClick = {
                        loadingPack = true
                        scope.launch {
                            val icons = withContext(Dispatchers.IO) { fetchIconPack(packUrl.trim()) }
                            loadingPack = false
                            if (icons.isEmpty()) {
                                Toast.makeText(context, "图标包读取失败", Toast.LENGTH_SHORT).show()
                            } else {
                                icons.forEach { ResourceLibraryStore.addMyIcon(it) }
                                showAdd = false
                                Toast.makeText(context, "已添加 ${icons.size} 个图标", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                ) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("取消") } },
        )
    }
}

private fun fetchIconPack(url: String): List<String> = runCatching {
    val text = URL(url).openStream().bufferedReader().use { it.readText() }
    val result = mutableListOf<String>()
    fun collect(value: Any?) {
        when (value) {
            is String -> if (value.startsWith("http")) result += value
            is JSONArray -> for (i in 0 until value.length()) collect(value.opt(i))
            is JSONObject -> {
                listOf("icon", "url", "image", "src", "logo").forEach { key ->
                    value.optString(key).takeIf { it.startsWith("http") }?.let { result += it }
                }
                val keys = value.keys()
                while (keys.hasNext()) collect(value.opt(keys.next()))
            }
        }
    }
    val trimmed = text.trim()
    if (trimmed.startsWith("[")) collect(JSONArray(trimmed)) else collect(JSONObject(trimmed))
    result.distinct()
}.getOrDefault(emptyList())
