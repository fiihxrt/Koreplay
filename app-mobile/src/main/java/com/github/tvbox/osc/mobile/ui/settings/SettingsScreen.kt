package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding

import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.orhanobut.hawk.Hawk
import com.github.tvbox.osc.mobile.ui.wallpaper.hasValidWallpaper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页：大标题 + 分组列表（内容源 / 播放 / 字幕 / 个性化 / 插件 / 服务与存储 / 其他） */
@Composable
fun SettingsScreen(
    onEditApi: () -> Unit,
    onLiveConfig: () -> Unit = {},
    onOpenPluginTab: (String) -> Unit = {},
    onAbout: () -> Unit,
    onTmdbConfig: () -> Unit = {},
    onExtensionEntry: (com.github.tvbox.osc.mobile.extension.SettingsEntry) -> Unit = {},
    onWallpaperSetting: () -> Unit = {},
    onShortDramaSources: () -> Unit = {},
    onComicSources: () -> Unit = {},
    onMusicSources: () -> Unit = {},
    onNovelSources: () -> Unit = {},
    onAudioSources: () -> Unit = {},
    onThemeSetting: () -> Unit = {},
    onRfwTheme: () -> Unit = {},
    onNavigationSetting: () -> Unit = {},
    onDanmakuStyleSetting: () -> Unit = {},
    onPlaybackSetting: () -> Unit = {},
    onChangelog: () -> Unit = {},
    onCacheCleared: () -> Unit = {},
    onCacheManage: () -> Unit = {},
    onOfflineDownloads: () -> Unit = {},
    onLogSettings: () -> Unit = {},
    onPluginManager: () -> Unit = {},
    onVpmManager: () -> Unit = {},
    onBackupSync: () -> Unit = {},
    onAiSetting: () -> Unit = {},
    onBadgePack: () -> Unit = {},
) {
    // 首页DIY 的主题文件读取与解析提前在后台做掉，第一次点进去不用现场解析十几套主题
    val rfwPrewarmContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(600)
        com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.prewarm(rfwPrewarmContext)
    }
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeConfig by ThemeState.config.collectAsStateWithLifecycle()
    // 从弹幕外观页返回时设置页重新组合，读一次当前快照版本刷新副标题
    val danmakuStyleVersion = com.github.tvbox.osc.player.danmu.DanmuStyle.current().version
    // 字幕板块的字号 / 上移 / 颜色 / 描边与播放器字幕面板共用同一组 Hawk 键（见 PlayerSession）：
    // 每次重组现读，在播放器里改过返回设置页也能看到新值；本页改完靠 tick 触发重组现读
    var subtitleStyleTick by remember { mutableIntStateOf(0) }
    val subtitleStyle = subtitleStyleTick.let { readSubtitleStylePrefs() }
    fun updateSubtitleStyle(write: () -> Unit) {
        write()
        subtitleStyleTick++
    }
    val wallpaperState by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state
        .collectAsStateWithLifecycle()
    var cacheSize by remember { mutableStateOf<String?>(null) }
    var showDisclaimer by remember { mutableStateOf(false) }
    var showOnlineSubCredential by remember { mutableStateOf(false) }
    var showSubtitleCalibrator by remember { mutableStateOf(false) }
    var showSubtitleDelay by remember { mutableStateOf(false) }
    val subStore = com.github.tvbox.osc.mobile.ui.player.SubtitleStyleStore
    var onlineSubTick by remember { mutableIntStateOf(0) }
    val tmdbConfigured = remember { com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured }
    var installedPluginCount by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        // 和「存储与缓存」页同一份统计（同样的目录归类、同样的单位换算），两边数字对得上
        cacheSize = runCatching {
            formatBytes(com.github.tvbox.osc.mobile.cache.CacheCenter.scan(context).total)
        }.getOrNull()
        installedPluginCount = withContext(Dispatchers.IO) {
            com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller.installedPlugins(context).size
        }
    }

    // 扩展插件登记的设置项：order < 0 排在该组本体行前面，其余排在后面；
    // 不认识的分组标题各自成组，放在「其他」前面
    val extensionEntries = remember { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.settingsEntries }
    val knownGroups = setOf("内容源", "播放", "字幕", "个性化", "插件", "服务与存储", "其他")
    // 自写插件（GD漫画/GD音乐/GD小说/GD刷刷/GD听书/汇璟，以后新增 gd* 自写插件自动进「插件」分类；
    // 推荐/周历等非自写 tab 不进；插件卸载后 tab 不登记，行自然不出现）
    fun isSelfWrittenPlugin(id: String) = id.startsWith("gd") || id.startsWith("huijing")
    val pluginTabs = remember {
        com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.navTabs
            .filter { isSelfWrittenPlugin(it.id) }
    }
    // 自写插件在「插件」分类已有 tab 行，它登记的设置行（如个性化组里的 GD漫画/GD音乐…）不再重复显示
    fun extensionRows(group: String, before: Boolean) = extensionEntries.filter {
        it.group == group && (it.order < 0) == before && !isSelfWrittenPlugin(it.id)
    }
    /** 本体最后一行后面还有扩展行时，它要画分隔线 */
    fun hasTrailing(group: String) = extensionRows(group, before = false).isNotEmpty()
    @Composable
    fun ExtensionRows(group: String, before: Boolean) {
        val entries = extensionRows(group, before)
        entries.forEachIndexed { index, entry ->
            SettingsRow(
                icon = entry.icon,
                iconColor = entry.iconColor,
                title = entry.title,
                value = entry.value(),
                onClick = { onExtensionEntry(entry) },
                divider = before || index < entries.lastIndex,
            )
        }
    }

    val layout = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()
    // 宽屏（横屏/平板/折叠屏展开）分组排成左右两栏，竖屏保持单列
    val twoColumns = layout.widthDp >= 720
    val settingsScroll = rememberScrollState()
    com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop(settingsScroll)
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .tabContentPadding()
            .verticalScroll(settingsScroll)
            .padding(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(
                    132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            )
            .then(if (twoColumns) Modifier else Modifier.readableWidth()),
    ) {
        Text(
            "设置",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
        )

        val contentGroups: @Composable () -> Unit = {
            SettingsGroup("内容源") {
                ExtensionRows("内容源", before = true)
                SettingsRow(icon = Icons.Rounded.Link, iconColor = SettingsTint.Blue, title = "接口配置", onClick = onEditApi)
                SettingsRow(icon = Icons.Rounded.LiveTv, iconColor = SettingsTint.Red, title = "直播配置", onClick = onLiveConfig)
                SettingsRow(icon = Icons.Rounded.VideoLibrary, iconColor = SettingsTint.Orange, title = "短剧源归类", onClick = onShortDramaSources)
                SettingsRow(icon = Icons.Outlined.Book, iconColor = SettingsTint.Purple, title = "漫画源归类", onClick = onComicSources)
                SettingsRow(icon = Icons.Rounded.LibraryMusic, iconColor = SettingsTint.Pink, title = "音乐源归类", onClick = onMusicSources)
                SettingsRow(icon = Icons.Outlined.Book, iconColor = SettingsTint.Teal, title = "小说源归类", onClick = onNovelSources)
                SettingsRow(icon = Icons.Rounded.Headphones, iconColor = SettingsTint.Orange, title = "听书源归类", onClick = onAudioSources)
                SettingsRow(icon = Icons.Rounded.Movie, iconColor = SettingsTint.Teal, title = "TMDB 配置",
                    value = if (tmdbConfigured) "已配置" else "未配置",
                    onClick = onTmdbConfig,
                    divider = hasTrailing("内容源"),
                )
                ExtensionRows("内容源", before = false)
            }

            SettingsGroup("播放") {
                ExtensionRows("播放", before = true)
                SettingsRow(icon = Icons.Rounded.SmartDisplay, iconColor = SettingsTint.Green, title = "播放设置", value = playbackSubtitle(), onClick = onPlaybackSetting)
                SettingsRow(icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Pink, title = "弹幕外观",
                    value = remember(danmakuStyleVersion) { com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle() },
                    onClick = onDanmakuStyleSetting,
                    divider = hasTrailing("播放"),
                )
                SettingsRow(icon = Icons.Rounded.AutoAwesome, iconColor = SettingsTint.Purple, title = "AI 大模型",
                    value = if (com.github.tvbox.osc.mobile.ui.home.HubAiStore.configured)
                        "已配置 · ${com.github.tvbox.osc.mobile.ui.home.HubAiStore.model}" else "未配置",
                    onClick = onAiSetting)
                SettingsRow(icon = Icons.Rounded.Star, iconColor = SettingsTint.Purple, title = "徽章包",
                    value = com.github.tvbox.osc.mobile.ui.badges.BadgeStore.currentName(context),
                    onClick = onBadgePack)
                ExtensionRows("播放", before = false)
            }
        }
        val otherGroups: @Composable () -> Unit = {
            // 单列时排在「播放」之后、「个性化」之前；宽屏双栏时在右栏顶部，和左栏高度更接近
            SettingsGroup(
                "字幕",
                footer = "与播放器字幕设置同一份，改一处另一处即时一致。AI 翻译在播放器字幕面板里一键开关。",
            ) {
                ExtensionRows("字幕", before = true)
                SettingsRow(
                    icon = Icons.Rounded.Tune,
                    iconColor = SettingsTint.Purple,
                    title = "字幕样式与预览调校",
                    value = "${subStore.size} / ${subStore.bottomDp}dp",
                    onClick = { showSubtitleCalibrator = true },
                )
                SettingsRow(
                    icon = Icons.Rounded.Subtitles,
                    iconColor = SettingsTint.Green,
                    title = "字幕延迟",
                    value = if (subStore.delayMs == 0L) "0" else "+${subStore.delayMs / 1000.0}秒".replace(".0秒", "秒"),
                    onClick = { showSubtitleDelay = true },
                )
                SettingsRow(
                    icon = Icons.Rounded.Subtitles,
                    iconColor = SettingsTint.Blue,
                    title = "在线字幕搜刮凭据",
                    value = onlineSubTick.let {
                        if (com.github.tvbox.osc.mobile.ui.player.OnlineSubtitleStore.configured)
                            "已配置" else "未配置"
                    },
                    onClick = { showOnlineSubCredential = true },
                    divider = hasTrailing("字幕"),
                )
                SettingsSwitchRow(
                    title = "字幕描边",
                    subtitle = "给字幕加描边，亮背景下更清楚",
                    checked = subStore.stroke,
                    onCheckedChange = { on -> subStore.stroke = on },
                )
                ExtensionRows("字幕", before = false)
            }

            SettingsGroup("个性化") {
                ExtensionRows("个性化", before = true)
                SettingsRow(icon = Icons.Rounded.Palette, iconColor = SettingsTint.Purple, title = "主题与外观", value = themeSubtitle(themeConfig), onClick = onThemeSetting)
                SettingsRow(icon = Icons.Rounded.DashboardCustomize, iconColor = SettingsTint.Pink, title = "首页DIY",
                    onClick = onRfwTheme,
                )
                SettingsRow(icon = Icons.Rounded.ViewWeek, iconColor = SettingsTint.Teal, title = "底部导航栏",
                    value = if (themeConfig.navigation.enabled) {
                        "${themeConfig.navigation.layout.label} · ${themeConfig.navigation.material.label}"
                    } else {
                        "跟随主题"
                    },
                    onClick = onNavigationSetting,
                )
                SettingsRow(icon = Icons.Rounded.Wallpaper, iconColor = SettingsTint.Indigo, title = "壁纸背景", value = wallpaperSubtitle(wallpaperState), onClick = onWallpaperSetting,
                    divider = hasTrailing("个性化"),
                )
                ExtensionRows("个性化", before = false)
            }

            SettingsGroup("插件") {
                ExtensionRows("插件", before = true)
                pluginTabs.forEach { tab ->
                    SettingsRow(
                        icon = tab.icon,
                        iconColor = SettingsTint.Purple,
                        title = pluginDisplayName(tab.id, tab.label),
                        value = pluginDescription(tab.id),
                        onClick = { onOpenPluginTab("ext:" + tab.id) },
                    )
                }
                SettingsRow(icon = Icons.Rounded.Extension, iconColor = SettingsTint.Purple, title = "VPM 模块",
                    value = "影视＋ .vpm 插件导入与管理",
                    onClick = onVpmManager,
                )
                SettingsRow(icon = Icons.Rounded.Extension, iconColor = SettingsTint.Green, title = "插件管理",
                    value = installedPluginCount?.let { "$it 个已安装 · 独立更新" } ?: "读取中…",
                    onClick = onPluginManager,
                    divider = hasTrailing("插件"),
                )
                ExtensionRows("插件", before = false)
            }

            SettingsGroup("服务与存储") {
                ExtensionRows("服务与存储", before = true)
                SettingsRow(icon = Icons.Rounded.Backup, iconColor = SettingsTint.Blue, title = "备份与同步",
                    value = "本地备份 · WebDAV", onClick = onBackupSync)
                SettingsRow(icon = Icons.Rounded.Download, iconColor = SettingsTint.Green, title = "离线下载",
                    value = "已完成 · 进度 · 自定义存储位置", onClick = onOfflineDownloads)
                SettingsRow(icon = Icons.Rounded.CleaningServices, iconColor = SettingsTint.Teal, title = "存储与缓存",
                    value = cacheSize ?: "计算中…",
                    onClick = onCacheManage,
                )
                SettingsRow(icon = Icons.Rounded.BugReport, iconColor = SettingsTint.Red, title = "日志与诊断",
                    value = "崩溃日志 · 问题排查",
                    onClick = onLogSettings,
                    divider = hasTrailing("服务与存储"),
                )
                ExtensionRows("服务与存储", before = false)
            }

            extensionEntries.filter { !isSelfWrittenPlugin(it.id) }
                .map { it.group }.distinct().filter { it !in knownGroups }.forEach { group ->
                SettingsGroup(group) {
                    val entries = extensionEntries.filter { it.group == group && !isSelfWrittenPlugin(it.id) }
                    entries.forEachIndexed { index, entry ->
                        SettingsRow(
                            icon = entry.icon,
                            iconColor = entry.iconColor,
                            title = entry.title,
                            value = entry.value(),
                            onClick = { onExtensionEntry(entry) },
                            divider = index < entries.lastIndex,
                        )
                    }
                }
            }
        }
        val tailGroups: @Composable () -> Unit = {
            SettingsGroup("其他") {
                ExtensionRows("其他", before = true)
                SettingsRow(icon = Icons.Rounded.History, iconColor = SettingsTint.Cyan, title = "更新日志",
                    value = "v${versionName(context)}",
                    onClick = onChangelog,
                )
                SettingsRow(icon = Icons.Rounded.Gavel, iconColor = SettingsTint.Brown, title = "免责声明", onClick = { showDisclaimer = true })
                SettingsRow(icon = Icons.Rounded.Info, iconColor = SettingsTint.Blue, title = "关于 Koreplay",
                    value = "v${versionName(context)}",
                    onClick = onAbout,
                    divider = hasTrailing("其他"),
                )
                ExtensionRows("其他", before = false)
            }
        }

        if (twoColumns) {
            // 右栏本来就比左栏长，「其他」挪到左边，两栏高度差不多
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) {
                    contentGroups()
                    tailGroups()
                }
                Column(Modifier.weight(1f)) { otherGroups() }
            }
        } else {
            contentGroups()
            otherGroups()
            tailGroups()
        }
    }

    if (showDisclaimer) {
        DisclaimerDialog(onDismiss = { showDisclaimer = false })
    }
    if (showSubtitleCalibrator) {
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black)
        ) {
            com.github.tvbox.osc.mobile.ui.player.SubtitleStyleCalibrator {
                showSubtitleCalibrator = false
            }
        }
    }
    if (showSubtitleDelay) {
        AlertDialog(
            onDismissRequest = { showSubtitleDelay = false },
            title = { Text("字幕延迟") },
            text = {
                Column {
                    listOf(0L, 500L, 1000L, 2000L, 3000L, 5000L).forEach { ms ->
                        TextButton(onClick = {
                            subStore.delayMs = ms
                            showSubtitleDelay = false
                        }) {
                            Text(
                                (if (subStore.delayMs == ms) "✓ " else "") +
                                    if (ms == 0L) "0" else "+${ms / 1000.0}秒".replace(".0秒", "秒")
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDelay = false }) { Text("取消") }
            },
        )
    }
    if (showOnlineSubCredential) {
        com.github.tvbox.osc.mobile.ui.player.OnlineSubtitleCredentialSheet(
            onDismiss = { showOnlineSubCredential = false },
            onSaved = { onlineSubTick++ },
        )
    }
}

/** 字幕样式快照：键名、默认值和范围与播放器字幕面板（PlayerSession）完全一致，两边改的是同一份 */
private data class SubtitleStylePrefs(
    val size: Int,
    val offsetPercent: Int,
    val color: Int,
    val stroke: Boolean,
)

private fun readSubtitleStylePrefs(): SubtitleStylePrefs {
    // 上移量没存过时沿用旧的位置档位（低 / 中 / 高 = 0% / 10% / 20%），和 PlayerSession 同一条规则
    val legacyOffset = when (Hawk.get<Int>("mobile_sub_pos", 0)) {
        1 -> 10
        2 -> 20
        else -> 0
    }
    return SubtitleStylePrefs(
        size = Hawk.get<Int>("mobile_sub_text_size", 24).coerceIn(12, 72),
        offsetPercent = Hawk.get<Int>("mobile_sub_offset_percent", legacyOffset).coerceIn(0, 60),
        color = Hawk.get<Int>("mobile_sub_color", 0).coerceIn(0, 2),
        stroke = Hawk.get<Boolean>("mobile_sub_stroke", false),
    )
}

/** 壁纸入口副标题：已启用 · 类型 / 未启用 */
private fun wallpaperSubtitle(
    state: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
): String =
    if (state.enabled && state.hasValidWallpaper) "已启用 · ${state.type.label}" else "未启用"

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")

/** 插件分类行说明：原个性化组 GD 行的说明文字移到这里，不只写已安装。 */
private fun pluginDescription(id: String): String = when {
    id.startsWith("gdcomic") -> "神漫画/鸭鸭/瓜子/拷贝/漫小肆/包子/绅士"
    id.startsWith("gdmusic") -> "web 版 Apple Music"
    id.startsWith("gdnovel") -> "笔下文学/笔趣阁/明智屋/顶点小说/努努书坊"
    id.startsWith("gdshua") -> "红果短剧/抖音精选"
    id.startsWith("gdting") -> "酷我听书/懒人听书"
    id.startsWith("huijing") -> "抖推/剧场/阅漫/听书/音乐"
    else -> ""
}

/** 设置「插件」分类显示名：自写插件用 GD 名，其余用插件自己的 tab 名。 */
private fun pluginDisplayName(id: String, label: String): String = when {
    id.startsWith("gdcomic") -> "GD漫画"
    id.startsWith("gdmusic") -> "GD音乐"
    id.startsWith("gdnovel") -> "GD小说"
    id.startsWith("gdshua") -> "GD刷刷"
    id.startsWith("gdting") -> "GD听书"
    id.startsWith("huijing") -> "汇璟"
    else -> label
}
