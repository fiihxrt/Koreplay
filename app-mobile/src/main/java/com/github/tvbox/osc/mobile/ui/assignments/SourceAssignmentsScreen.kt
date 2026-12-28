package com.github.tvbox.osc.mobile.ui.assignments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.assignments.AssignmentKind
import com.github.tvbox.osc.mobile.data.assignments.SourceAssignments
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import com.github.tvbox.osc.mobile.ui.settings.SettingsEmpty
import com.github.tvbox.osc.mobile.ui.settings.SettingsFootnote
import com.github.tvbox.osc.mobile.ui.settings.SettingsGroupTitle
import com.github.tvbox.osc.mobile.ui.settings.SettingsIntro
import com.github.tvbox.osc.mobile.ui.settings.SettingsRow
import com.github.tvbox.osc.mobile.ui.settings.SettingsTextField
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopAction
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopBar
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import com.github.tvbox.osc.mobile.ui.settings.settingsGroupItem

/** 特殊源归类页签顺序：短剧/小说/漫画/听书/音乐 */
private val AssignmentTabs = listOf(
    AssignmentKind.SHORT,
    AssignmentKind.NOVEL,
    AssignmentKind.COMIC,
    AssignmentKind.AUDIO,
    AssignmentKind.MUSIC,
)

/**
 * 设置 → 特殊源归类：页签切换短剧/小说/漫画/听书/音乐，列表按分类分开；
 * 每类照原单类页形态（已归类 N 个源 + 自动归类段 + 手动归类段）。
 * 自动归类只认站源名前缀；手动列表只有无任何前缀的源。
 * 短剧页签经 SourceAssignments 委托 ShortDramaRepository（同一 Hawk key、同一手动数据）。
 * 背景和壁纸配色由 MobileRoot 的 WallpaperBackground 提供。
 */
@Composable
fun SpecialSourceAssignmentsScreen(onBack: () -> Unit) {
    SourceAssignmentsTabsScreen(initialKind = AssignmentKind.SHORT, onBack = onBack)
}

/** 旧五条单类路由保留内部入口：打开统一页并预选对应页签。 */
@Composable
fun SourceAssignmentsScreen(kind: AssignmentKind, onBack: () -> Unit) {
    SourceAssignmentsTabsScreen(initialKind = kind, onBack = onBack)
}

@Composable
private fun SourceAssignmentsTabsScreen(initialKind: AssignmentKind, onBack: () -> Unit) {
    val revision by SourceAssignments.sourceRevision.collectAsStateWithLifecycle()
    val dramaRevision by com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
        .sourceRevision.collectAsStateWithLifecycle()
    var selectedKindName by rememberSaveable(initialKind) { mutableStateOf(initialKind.name) }
    val kind = runCatching { AssignmentKind.valueOf(selectedKindName) }
        .getOrDefault(AssignmentKind.SHORT)
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(revision, dramaRevision) { SourceAssignments.allSources() }
    val selected = remember(revision, dramaRevision, kind) {
        SourceAssignments.sources(kind).map { it.key }.toSet()
    }
    val automatic = remember(all, kind) { all.filter { SourceAssignments.isAutomatic(kind, it) } }
    // 手动列表只有无任何前缀的源：有前缀源只归它前缀那一类，不混进其它类
    val manual = remember(all) { all.filterNot { SourceAssignments.hasAnyPrefix(it) } }
    val manualCount = manual.count { it.key in selected }
    val keyword = query.trim()
    val visibleAutomatic = automatic.filter { keyword.isEmpty() || it.name.contains(keyword, ignoreCase = true) }
    val visibleManual = manual.filter { keyword.isEmpty() || it.name.contains(keyword, ignoreCase = true) }
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    // 浅色普通页明确声明深色图标；深色主题、壁纸文字模式使用各自对应的图标亮度
    SystemBarIconClaim(lightIcons = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isDarkTone())

    val searchField: @Composable (Modifier) -> Unit = { m ->
        SettingsTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索站源",
            leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(20.dp)) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") } }
            } else {
                null
            },
            modifier = m,
        )
    }
    if (com.github.tvbox.osc.mobile.ui.settings.settingsWide()) {
        // 宽屏：左栏搜索、统计和自动归类，右栏手动归类排成卡片网格，一屏能看到几十个源
        Column(Modifier.fillMaxSize().horizontalSafePadding().imePadding()) {
            SettingsTopBar(title = "特殊源归类", onBack = onBack) {
                SettingsTopAction("重置手动", onClick = { SourceAssignments.clearManual(kind) }, enabled = manualCount > 0)
            }
            Column(
                Modifier.weight(1f).readableWidth(com.github.tvbox.osc.mobile.ui.settings.SettingsWideWidth).padding(horizontal = 20.dp),
            ) {
            AssignmentKindTabs(kind) { selectedKindName = it.name }
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    Modifier.weight(0.38f).fillMaxHeight().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                ) {
                    searchField(Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(14.dp))
                    AssignmentStats(selected.size, automatic.size, manualCount)
                    SettingsFootnote("站源名以 " + kind.prefixLabel + " 开头时自动归类" + kind.label + "；无任何前缀（[短]/[说]/[画]/[听]/[书]/[音]）的源可在右边手动加入；只对当前接口生效。")
                    if (visibleAutomatic.isNotEmpty()) {
                        SettingsGroupTitle("自动归类 · ${visibleAutomatic.size}")
                        visibleAutomatic.forEachIndexed { index, source ->
                            AssignmentRow(kind, source, selected = true, automatic = true, first = index == 0, last = index == visibleAutomatic.lastIndex) {}
                        }
                        SettingsFootnote("由源自身识别，始终保留")
                    }
                }
                Column(Modifier.weight(0.62f).fillMaxHeight()) {
                    when {
                        visibleManual.isNotEmpty() -> {
                            SettingsGroupTitle("手动归类 · 已加入 $manualCount / ${visibleManual.size}")
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(220.dp),
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(
                                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                                ),
                            ) {
                                items(visibleManual, key = { "manual:${it.key}" }) { source ->
                                    val on = source.key in selected
                                    ManualSourceCard(kind, source, on) { SourceAssignments.setManual(kind, source, !on) }
                                }
                            }
                        }
                        all.isEmpty() -> SettingsEmpty(Icons.Rounded.VideoLibrary, "当前接口暂无可归类的源")
                        visibleAutomatic.isEmpty() -> SettingsEmpty(Icons.Rounded.Search, "没有匹配的站源", action = "清空搜索", onAction = { query = "" })
                        else -> SettingsEmpty(Icons.Rounded.Search, "没有可以手动加入的站源")
                    }
                }
            }
            }
        }
        return
    }

    // 竖屏：整页单列
    Column(Modifier.fillMaxSize().adaptivePage().imePadding()) {
        SettingsTopBar(title = "特殊源归类", onBack = onBack) {
            SettingsTopAction("重置手动", onClick = { SourceAssignments.clearManual(kind) }, enabled = manualCount > 0)
        }
        AssignmentKindTabs(kind, Modifier.padding(horizontal = 16.dp)) { selectedKindName = it.name }
        SettingsTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索站源",
            leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(20.dp)) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") } }
            } else {
                null
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
        ) {
            item(key = "summary") {
                SettingsIntro(
                    "已归类 ${selected.size} 个源（自动 ${automatic.size} · 手动 $manualCount）。" +
                        "站源名以 " + kind.prefixLabel + " 开头时自动归类" + kind.label +
                        "；无任何前缀（[短]/[说]/[画]/[听]/[书]/[音]）的源可手动加入；只对当前接口生效。",
                )
            }
            if (visibleAutomatic.isNotEmpty()) {
                item(key = "automatic") { SettingsGroupTitle("自动归类 · ${visibleAutomatic.size}") }
                itemsIndexed(visibleAutomatic, key = { _, it -> "automatic:${it.key}" }) { index, source ->
                    AssignmentRow(
                        kind = kind,
                        source = source,
                        selected = true,
                        automatic = true,
                        first = index == 0,
                        last = index == visibleAutomatic.lastIndex,
                    ) {}
                }
                item(key = "automatic-foot") { SettingsFootnote("由源自身识别，始终保留") }
            }
            if (visibleManual.isNotEmpty()) {
                item(key = "manual") { SettingsGroupTitle("手动归类 · ${visibleManual.size}") }
                itemsIndexed(visibleManual, key = { _, it -> "manual:${it.key}" }) { index, source ->
                    AssignmentRow(
                        kind = kind,
                        source = source,
                        selected = source.key in selected,
                        automatic = false,
                        first = index == 0,
                        last = index == visibleManual.lastIndex,
                    ) { SourceAssignments.setManual(kind, source, it) }
                }
            }
            if (visibleAutomatic.isEmpty() && visibleManual.isEmpty()) {
                item(key = "empty") {
                    if (all.isEmpty()) {
                        SettingsEmpty(Icons.Rounded.VideoLibrary, "当前接口暂无可归类的源")
                    } else {
                        SettingsEmpty(Icons.Rounded.Search, "没有匹配的站源", action = "清空搜索", onAction = { query = "" })
                    }
                }
            }
        }
    }
}

/**
 * 分类页签：照详情页 DetailTabRow 写法（等宽挤排全露、文字+指示条区分选中），
 * 选中色用设置页强调色。五类固定，不滑动。
 */
@Composable
private fun AssignmentKindTabs(
    selected: AssignmentKind,
    modifier: Modifier = Modifier,
    onSelect: (AssignmentKind) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    Row(modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.Top) {
        AssignmentTabs.forEach { tab ->
            val isSelected = tab == selected
            Column(
                Modifier
                    .weight(1f)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(tab) }),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = tab.label,
                        fontSize = 14.sp,
                        maxLines = 1,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) accent else scheme.onSurfaceVariant,
                    )
                }
                Box(
                    Modifier
                        .padding(bottom = 4.dp)
                        .width(18.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (isSelected) accent else Color.Transparent),
                )
            }
        }
    }
}

/** 宽屏左栏顶部的三格统计 */
@Composable
private fun AssignmentStats(total: Int, automatic: Int, manual: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf("已归类" to total, "自动" to automatic, "手动" to manual).forEachIndexed { i, (label, value) ->
            com.github.tvbox.osc.mobile.ui.settings.SettingsSurface(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        "$value",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (i == 0) settingsAccent() else scheme.onSurface,
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    )
                    Text(label, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 宽屏右栏的手动归类卡片：选中时描强调色边 */
@Composable
private fun ManualSourceCard(kind: AssignmentKind, source: SourceBean, selected: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    com.github.tvbox.osc.mobile.ui.settings.SettingsSurface(selected = selected, onClick = onToggle) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(source.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(if (selected) "已加入" + kind.label else "点击加入" + kind.label, fontSize = 11.5.sp, color = if (selected) accent else scheme.onSurfaceVariant, maxLines = 1)
            }
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = accent,
                    checkmarkColor = when {
                        accent == scheme.primary -> scheme.onPrimary
                        accent.luminance() > 0.5f -> Color.Black
                        else -> Color.White
                    },
                    uncheckedColor = scheme.onSurfaceVariant,
                ),
                modifier = Modifier.padding(end = 4.dp),
            )
        }
    }
}

@Composable
private fun AssignmentRow(
    kind: AssignmentKind,
    source: SourceBean,
    selected: Boolean,
    automatic: Boolean,
    first: Boolean,
    last: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    SettingsRow(
        title = source.name,
        subtitle = if (automatic) "自动归类" else if (selected) "已加入" + kind.label else "点击加入" + kind.label,
        divider = !last,
        modifier = Modifier.fillMaxWidth().settingsGroupItem(first, last),
        onClick = if (automatic) null else ({ onCheckedChange(!selected) }),
        trailing = {
            if (automatic) {
                Icon(Icons.Rounded.CheckCircle, "已自动归类", tint = accent, modifier = Modifier.size(22.dp))
            } else {
                Checkbox(
                    checked = selected,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = accent,
                        // 壁纸上强调色就是壁纸文字色（纯白或纯黑），勾按亮度取反
                        checkmarkColor = when {
                            accent == scheme.primary -> scheme.onPrimary
                            accent.luminance() > 0.5f -> Color.Black
                            else -> Color.White
                        },
                        uncheckedColor = scheme.onSurfaceVariant,
                    ),
                )
            }
        },
    )
}
