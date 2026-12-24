package com.github.tvbox.osc.mobile.ext.gdmusic

import android.app.Activity
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

private enum class Tab(val label: String) {
    HOME("主页"), LIBRARY("资料库"), STATS("统计"), SEARCH("搜索"), SETTINGS("设置")
}

private val Accent = Color(0xFFE5484D)

@Composable
fun MusicScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MusicStore.init(context); MusicStore.load() }
    var tab by remember { mutableStateOf(Tab.HOME) }
    var platform by remember {
        mutableStateOf(Platform.entries.firstOrNull { it.code == MusicStore.getString("platform", "tx") } ?: Platform.TX)
    }
    var dark by remember { mutableStateOf(MusicStore.getBoolean("dark", false)) }
    var playerStyle by remember {
        mutableStateOf(runCatching { PlayerStyle.valueOf(MusicStore.getString("playerStyle", "CLASSIC")) }
            .getOrDefault(PlayerStyle.CLASSIC))
    }
    // 一次性迁移：更新后播放页样式直接变经典，只迁一次，之后尊重手动选择
    LaunchedEffect(Unit) {
        MusicStore.init(context)
        if (!MusicStore.getBoolean("playerStyleClassicMigrated", false)) {
            MusicStore.putString("playerStyle", PlayerStyle.CLASSIC.name)
            MusicStore.putBoolean("playerStyleClassicMigrated", true)
            playerStyle = PlayerStyle.CLASSIC
        } else {
            playerStyle = runCatching {
                PlayerStyle.valueOf(MusicStore.getString("playerStyle", "CLASSIC"))
            }.getOrDefault(PlayerStyle.CLASSIC)
        }
    }
    var fullscreen by remember { mutableStateOf(MusicStore.getBoolean("fullscreen", true)) }
    var showPlayer by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }

    // 侧滑/系统返回先在插件内退：队列 → 播放页 → 子页签回主页；
    // 只有停在音乐主页时才交回壳子，避免从资料库一侧滑就退出音乐。
    BackHandler(enabled = showQueue || showPlayer || tab != Tab.HOME) {
        when {
            showQueue -> showQueue = false
            showPlayer -> showPlayer = false
            else -> tab = Tab.HOME
        }
    }

    // 首页全屏：照 MusicK 沉浸，藏状态栏，离开恢复
    DisposableEffect(fullscreen) {
        val activity = context as? Activity
        val controller = activity?.window?.insetsController
        if (fullscreen) {
            controller?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsets.Type.statusBars())
        }
        onDispose { controller?.show(WindowInsets.Type.statusBars()) }
    }

    val bg = if (dark) Color(0xFF14161C) else Color(0xFFF7F5F2)
    val fg = if (dark) Color.White else Color(0xFF1A1C22)
    val sub = if (dark) Color(0xFF9AA0AE) else Color(0xFF7A7F8C)
    val card = if (dark) Color(0xFF1E212A) else Color.White

    // 横屏适配照 Apple Music @media landscape：顶栏紧凑，竖屏原样不动。
    // 横屏底部留手势条安全距，底栏字不被切一半（旧写法横屏去底边距贴底被手势条压住）
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    Box(Modifier.fillMaxSize().background(bg).padding(bottom = if (landscape) maxOf(bottomPadding, 10.dp) else bottomPadding)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (landscape) 6.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tab.label, color = fg, fontSize = if (landscape) 22.sp else 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                PlatformSwitch(platform, dark) {
                    platform = it; MusicStore.putString("platform", it.code)
                }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    Tab.HOME -> HomeTab(platform, fg, sub, card) { showPlayer = true }
                    Tab.LIBRARY -> LibraryTab(fg, sub, card) { showPlayer = true }
                    Tab.STATS -> StatsTab(fg, sub, card)
                    Tab.SEARCH -> SearchTab(platform, fg, sub, card) { showPlayer = true }
                    Tab.SETTINGS -> SettingsTab(
                        fg, sub, card, dark, playerStyle, fullscreen,
                        onDark = { dark = it; MusicStore.putBoolean("dark", it) },
                        onStyle = { playerStyle = it; MusicStore.putString("playerStyle", it.name) },
                        onFullscreen = { fullscreen = it; MusicStore.putBoolean("fullscreen", it) },
                    )
                }
            }
            if (MusicPlayer.current != null) {
                MiniPlayer(fg, sub, card, onOpen = { showPlayer = true })
            }
            BottomDock(tab, dark, fg, sub) { tab = it }
        }
        if (showPlayer && MusicPlayer.current != null) {
            PlayerScreen(playerStyle, dark, onClose = { showPlayer = false },
                onQueue = { showQueue = true })
        }
        if (showQueue) {
            QueueSheet(fg, sub, card, dark) { showQueue = false }
        }
    }
}

@Composable
private fun PlatformSwitch(platform: Platform, dark: Boolean, onChange: (Platform) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(50))
                .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.White)
                .clickable { open = !open }.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF2FBF9B)))
            Spacer(Modifier.width(7.dp))
            Text(platform.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = if (dark) Color.White else Color(0xFF1A1C22))
            Text("  ▾", fontSize = 13.sp, color = Color(0xFF2FBF9B))
        }
        if (open) {
            Column(
                Modifier.padding(top = 46.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (dark) Color(0xFF23262F) else Color.White)
                    .shadow(8.dp, RoundedCornerShape(14.dp)).padding(6.dp)
            ) {
                Platform.entries.filter { it != Platform.PAN }.forEach { p ->
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .background(if (p == platform) Accent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onChange(p); open = false }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(p.label, fontSize = 15.sp,
                            color = if (p == platform) Accent else if (dark) Color.White else Color(0xFF1A1C22))
                        Spacer(Modifier.width(36.dp))
                        Text("${p.sourceCount}源", fontSize = 13.sp,
                            color = if (dark) Color(0xFF9AA0AE) else Color(0xFF8A8F9C))
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomDock(tab: Tab, dark: Boolean, fg: Color, sub: Color, onTab: (Tab) -> Unit) {
    val icons = mapOf(
        Tab.HOME to Icons.Rounded.Home, Tab.LIBRARY to Icons.Rounded.LibraryMusic,
        Tab.STATS to Icons.Rounded.BarChart, Tab.SEARCH to Icons.Rounded.Search,
        Tab.SETTINGS to Icons.Rounded.Settings,
    )
    Row(
        Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, top = 4.dp, bottom = 4.dp).height(56.dp)
            .shadow(10.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.horizontalGradient(
                    if (dark) listOf(Color(0xFF23262F), Color(0xFF1B1E26))
                    else listOf(Color(0xFFFFF3E2), Color(0xFFE8F6EC), Color(0xFFFFE9EC))
                )
            )
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        Tab.entries.forEach { t ->
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable { onTab(t) }.padding(horizontal = 10.dp, vertical = 2.dp)) {
                Icon(icons[t]!!, t.label, tint = if (t == tab) Accent else sub,
                    modifier = Modifier.size(24.dp))
                Text(t.label, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1,
                    color = if (t == tab) Accent else sub)
            }
        }
    }
}

@Composable
private fun MiniPlayer(fg: Color, sub: Color, card: Color, onOpen: () -> Unit) {
    val song = MusicPlayer.current ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 2.dp).height(58.dp)
            .shadow(8.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(card, Color(0xFFFFE3E6))))
            .clickable { onOpen() }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(song.cover, song.title,
            Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF2A2D36)),
            contentScale = ContentScale.Crop)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Accent, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (MusicPlayer.loading) CircularProgressIndicator(Modifier.size(24.dp), color = Accent)
        IconButton(onClick = { MusicPlayer.toggle() }) {
            Icon(if (MusicPlayer.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                "播放/暂停", tint = fg, modifier = Modifier.size(30.dp))
        }
        IconButton(onClick = { MusicPlayer.next() }) {
            Icon(Icons.Rounded.SkipNext, "下一首", tint = fg, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun SongRow(song: Song, fg: Color, sub: Color, index: Int? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (index != null) {
            Text("${index + 1}", color = if (index < 3) Accent else sub, fontSize = 15.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp))
        }
        AsyncImage(song.cover, song.title,
            Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2D36)),
            contentScale = ContentScale.Crop)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = fg, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${song.artist}${if (song.album.isNotEmpty()) " · ${song.album}" else ""}",
                color = sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(song.platform.label, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Accent.copy(alpha = 0.1f))
                .padding(horizontal = 6.dp, vertical = 2.dp))
        Spacer(Modifier.width(8.dp))
        if (song.durationMs > 0) Text(fmtTime(song.durationMs), color = sub, fontSize = 12.sp)
    }
}

@Composable
private fun HomeTab(platform: Platform, fg: Color, sub: Color, card: Color, onPlay: () -> Unit) {
    var hot by remember { mutableStateOf<List<Song>>(emptyList()) }
    var rising by remember { mutableStateOf<List<Song>>(emptyList()) }
    var fresh by remember { mutableStateOf<List<Song>>(emptyList()) }
    var hotName by remember { mutableStateOf("热歌榜") }
    var recName by remember { mutableStateOf("飙升榜") }
    var freshName by remember { mutableStateOf("新歌榜") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var channelLoading by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // 切平台立即清旧海报重拉该平台榜单（照网页版随站源切换）
    LaunchedEffect(platform) {
        hot = emptyList(); rising = emptyList(); fresh = emptyList()
        loading = true; error = null
        runCatching {
            val c = MusicApi.homeCharts(platform)
            hot = c.hot; rising = c.rec; fresh = c.fresh
            hotName = c.hotName; recName = c.recName; freshName = c.freshName
            if (hot.isEmpty() && rising.isEmpty() && fresh.isEmpty())
                error = "${platform.label}榜单加载失败，检查网络后切回重试"
        }.onFailure { error = "${platform.label}榜单加载失败：${it.message ?: ""}" }
        loading = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Text("现在就听", color = fg, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (error != null) Text(error!!, color = Accent, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 20.dp))
            if (loading) {
                Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(hot.take(10)) { song ->
                    Column(Modifier.width(168.dp).clickable {
                        MusicPlayer.playList(hot, hot.indexOf(song)); onPlay()
                    }) {
                        Box {
                            AsyncImage(song.cover, song.title,
                                Modifier.fillMaxWidth().aspectRatio(1.25f)
                                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2D36)),
                                contentScale = ContentScale.Crop)
                            Text(hotName, color = Color.White, fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp).clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.35f))
                                    .padding(horizontal = 10.dp, vertical = 3.dp))
                        }
                        Text(song.title, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp))
                        Text(song.artist, color = sub, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        }
        item {
            Text("为你推荐 · $recName", color = fg, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(rising.take(12)) { song ->
                    Column(Modifier.width(128.dp).clickable {
                        MusicPlayer.playList(rising, rising.indexOf(song)); onPlay()
                    }) {
                        AsyncImage(song.cover, song.title,
                            Modifier.fillMaxWidth().aspectRatio(1f)
                                .clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A2D36)),
                            contentScale = ContentScale.Crop)
                        Text(song.title, color = fg, fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        Text(song.artist, color = sub, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
        item {
            Text("频道", color = fg, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
            // 频道点开用当前平台真搜对应热门组队列播放，不拿新歌榜冒充
            val channels = listOf(
                Triple("热歌", Color(0xFFF0567A), "热门歌曲"),
                Triple("流行", Color(0xFF7B5CF0), "流行歌曲"),
                Triple("情歌", Color(0xFFF2789F), "情歌"),
                Triple("欧美", Color(0xFF4A7DFF), "欧美热门"),
                Triple("日本", Color(0xFF22335C), "日本热门"),
                Triple("韩国", Color(0xFFE4572E), "韩国热门"),
            )
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                channels.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (name, color, keyword) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                                        .background(color)
                                        .clickable(enabled = channelLoading == null) {
                                            channelLoading = name; error = null
                                            scope.launch {
                                                val songs = runCatching {
                                                    MusicApi.search(platform, keyword)
                                                }.getOrDefault(emptyList())
                                                channelLoading = null
                                                if (songs.isNotEmpty()) {
                                                    MusicPlayer.playList(songs, 0); onPlay()
                                                } else {
                                                    error = "${platform.label}$name 频道没取到歌曲，换个平台试试"
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (channelLoading == name) {
                                        CircularProgressIndicator(color = Color.White)
                                    } else {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(name, color = Color.White, fontSize = 24.sp,
                                                fontWeight = FontWeight.Bold)
                                            Text("CHANNEL", color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp)
                                        }
                                    }
                                }
                                Text(name, color = fg, fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 5.dp))
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(freshName, color = fg, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
        }
        itemsIndexed(fresh.take(30)) { i, song ->
            SongRow(song, fg, sub, i) { MusicPlayer.playList(fresh, i); onPlay() }
        }
    }
}

@Composable
private fun SearchTab(platform: Platform, fg: Color, sub: Color, card: Color, onPlay: () -> Unit) {
    var keyword by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun doSearch() {
        if (keyword.isBlank()) return
        loading = true; error = null
        scope.launch {
            runCatching { results = MusicApi.search(platform, keyword.trim()) }
                .onFailure { error = "搜索失败：${it.message ?: ""}" }
            loading = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword, onValueChange = { keyword = it },
                placeholder = { Text("在${platform.label}搜歌名、歌手", color = sub) },
                singleLine = true, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { doSearch() }),
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.clip(RoundedCornerShape(50)).background(Accent)
                .clickable { doSearch() }.padding(horizontal = 20.dp, vertical = 13.dp)) {
                Text("搜索", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (loading) Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Accent)
        }
        error?.let { Text(it, color = Accent, fontSize = 14.sp, modifier = Modifier.padding(20.dp)) }
        if (!loading && results.isEmpty() && error == null) {
            Text("切平台在右上角，搜到的歌点开直接播", color = sub, fontSize = 14.sp,
                modifier = Modifier.padding(20.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(results) { i, song ->
                SongRow(song, fg, sub) { MusicPlayer.playList(results, i); onPlay() }
            }
        }
    }
}

@Composable
private fun LibraryTab(fg: Color, sub: Color, card: Color, onPlay: () -> Unit) {
    // 照猫包 Apple Music 资料库：五条分类行 + 最近播放默认展开。
    // 网盘歌单接猫包 v298 /ampan298（光鸭「音乐」文件夹真实歌单）。
    var expanded by remember { mutableStateOf(setOf("recent")) }
    fun toggle(key: String) {
        expanded = if (key in expanded) expanded - key else expanded + key
    }
    var pan by remember { mutableStateOf<MusicApi.PanPlaylistsResult?>(null) }
    var panLoading by remember { mutableStateOf(true) }
    var panSongs by remember { mutableStateOf<Map<String, List<Song>>>(emptyMap()) }
    var panOpen by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        pan = MusicApi.panPlaylists()
        panLoading = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        librarySection(
            key = "liked", icon = Icons.Rounded.Favorite, title = "喜欢的音乐",
            songs = MusicStore.favorites.toList(), emptyText = "还没有喜欢的音乐，播放页点爱心收藏",
            expanded = "liked" in expanded, fg = fg, sub = sub,
            onToggle = { toggle("liked") }, onPlay = onPlay,
        )
        librarySection(
            key = "likedPlaylists", icon = Icons.Rounded.MusicNote, title = "喜欢的歌单",
            songs = emptyList(), emptyText = "还没有喜欢的歌单",
            expanded = "likedPlaylists" in expanded, fg = fg, sub = sub,
            onToggle = { toggle("likedPlaylists") }, onPlay = onPlay,
        )
        // 网盘歌单行（数量=真实歌单数）
        item(key = "panPlaylists-header") {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable {
                        toggle("panPlaylists")
                        if ("panPlaylists" in expanded) scope.launch {
                            panLoading = true
                            pan = MusicApi.panPlaylists(force = true)
                            panLoading = false
                        }
                    }.padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Cloud, "网盘歌单", tint = Accent, modifier = Modifier.size(25.dp))
                    Spacer(Modifier.width(18.dp))
                    Text("网盘歌单", color = fg, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text("${pan?.playlists?.size ?: 0}", color = sub, fontSize = 16.sp)
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        if ("panPlaylists" in expanded) Icons.Rounded.KeyboardArrowDown
                        else Icons.Rounded.ChevronRight,
                        "展开", tint = sub, modifier = Modifier.size(19.dp),
                    )
                }
                LibraryDivider(sub)
            }
        }
        if ("panPlaylists" in expanded) {
            when {
                panLoading -> item(key = "pan-loading") {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = Accent)
                        Spacer(Modifier.width(10.dp))
                        Text("正在读光鸭「音乐」文件夹…", color = sub, fontSize = 14.sp)
                    }
                    LibraryDivider(sub)
                }
                pan?.logged != true -> item(key = "pan-unlogged") {
                    Text(
                        if (pan?.error?.isNotEmpty() == true) pan!!.error
                        else "光鸭未登录，去接口控制台光鸭页签扫码登录后回来",
                        color = sub, fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                    LibraryDivider(sub)
                }
                pan!!.restoring -> item(key = "pan-restoring") {
                    Text("正在转存音乐歌单到你的光鸭，稍等再展开", color = sub, fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                    LibraryDivider(sub)
                }
                pan!!.playlists.isEmpty() -> item(key = "pan-empty") {
                    Text("光鸭里还没有「音乐」文件夹歌单", color = sub, fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                    LibraryDivider(sub)
                }
                else -> {
                    items(pan!!.playlists, key = { "panpl-${it.id}" }) { pl ->
                        Column {
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    panOpen = if (panOpen == pl.id) null else pl.id
                                    if (panOpen == pl.id && panSongs[pl.id] == null) scope.launch {
                                        panSongs = panSongs + (pl.id to MusicApi.panSongs(pl.id))
                                    }
                                }.padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(pl.cover, pl.name,
                                    Modifier.size(58.dp).clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF2A2D36)),
                                    contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(pl.name, color = fg, fontSize = 16.sp, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    Text("${pl.count} 首", color = sub, fontSize = 13.sp)
                                }
                                Icon(
                                    if (panOpen == pl.id) Icons.Rounded.KeyboardArrowDown
                                    else Icons.Rounded.ChevronRight,
                                    "展开", tint = sub, modifier = Modifier.size(19.dp),
                                )
                            }
                            LibraryDivider(sub)
                        }
                        if (panOpen == pl.id) {
                            val songs = panSongs[pl.id]
                            if (songs == null) {
                                Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(18.dp), color = Accent)
                                    Spacer(Modifier.width(10.dp))
                                    Text("加载歌曲…", color = sub, fontSize = 14.sp)
                                }
                            } else if (songs.isEmpty()) {
                                Text("这个歌单里没有歌曲", color = sub, fontSize = 14.sp,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
                            } else {
                                songs.forEachIndexed { i, song ->
                                    LibrarySongRow(song, fg, sub) {
                                        MusicPlayer.playList(songs, i); onPlay()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        librarySection(
            key = "recent", icon = Icons.Rounded.History, title = "最近播放",
            songs = MusicStore.history.toList(), emptyText = "还没有播放记录",
            expanded = "recent" in expanded, fg = fg, sub = sub,
            onToggle = { toggle("recent") }, onPlay = onPlay,
        )
        librarySection(
            key = "downloaded", icon = Icons.Rounded.Download, title = "已下载",
            songs = emptyList(), emptyText = "还没有已下载的音乐",
            expanded = "downloaded" in expanded, fg = fg, sub = sub,
            onToggle = { toggle("downloaded") }, onPlay = onPlay,
        )
    }
}

private fun LazyListScope.librarySection(
    key: String,
    icon: ImageVector,
    title: String,
    songs: List<Song>,
    emptyText: String,
    expanded: Boolean,
    fg: Color,
    sub: Color,
    onToggle: () -> Unit,
    onPlay: () -> Unit,
) {
    item(key = "$key-header") {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { onToggle() }
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, title, tint = Accent, modifier = Modifier.size(25.dp))
                Spacer(Modifier.width(18.dp))
                Text(title, color = fg, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text("${songs.size}", color = sub, fontSize = 16.sp)
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.ChevronRight,
                    if (expanded) "收起" else "展开", tint = sub, modifier = Modifier.size(19.dp),
                )
            }
            LibraryDivider(sub)
        }
    }
    if (expanded) {
        if (songs.isEmpty()) {
            item(key = "$key-empty") {
                Text(emptyText, color = sub, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                LibraryDivider(sub)
            }
        } else {
            itemsIndexed(songs, key = { _, song -> "$key-${song.key}" }) { i, song ->
                LibrarySongRow(song, fg, sub) {
                    MusicPlayer.playList(songs, i); onPlay()
                }
            }
        }
    }
}

@Composable
private fun LibraryDivider(sub: Color) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(0.7.dp)
        .background(sub.copy(alpha = 0.18f)))
}

@Composable
private fun LibrarySongRow(song: Song, fg: Color, sub: Color, onClick: () -> Unit) {
    val fav = MusicStore.isFavorite(song)
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { onClick() }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(song.cover, song.title,
                Modifier.size(58.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2D36)),
                contentScale = ContentScale.Crop)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, color = fg, fontSize = 16.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (badgeBg, badgeFg) = when (song.platform) {
                        Platform.TX -> Color(0xFFDFF5EA) to Color(0xFF14966F)
                        Platform.WY -> Color(0xFFFFE3E6) to Accent
                        Platform.KG -> Color(0xFFE1EEFF) to Color(0xFF2F6FDE)
                        Platform.KW -> Color(0xFFFFEEDD) to Color(0xFFD97706)
                        Platform.MG -> Color(0xFFFFE3E6) to Color(0xFFED4141)
                        Platform.QS -> Color(0xFFDFF5F1) to Color(0xFF149E8C)
                        Platform.PAN -> Color(0xFFE1EEFF) to Color(0xFF2F6FDE)
                    }
                    Text(song.platform.label, color = badgeFg, fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(badgeBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${song.artist}${if (song.album.isNotEmpty()) " · ${song.album}" else ""}",
                        color = sub, fontSize = 13.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (song.durationMs > 0) {
                Text(fmtTime(song.durationMs), color = sub, fontSize = 13.sp)
                Spacer(Modifier.width(14.dp))
            }
            Icon(
                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (fav) "取消收藏" else "收藏",
                tint = if (fav) Accent else sub,
                modifier = Modifier.size(25.dp).clip(CircleShape)
                    .clickable { MusicStore.toggleFavorite(song) }.padding(1.dp),
            )
        }
        LibraryDivider(sub)
    }
}

@Composable
private fun StatsTab(fg: Color, sub: Color, card: Color) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StatCard("累计播放", "${MusicStore.totalPlays} 首", fg, sub, card)
        StatCard("累计听歌", "${MusicStore.totalSeconds / 60} 分钟", fg, sub, card)
        StatCard("收藏", "${MusicStore.favorites.size} 首", fg, sub, card)
        StatCard("最近播放", "${MusicStore.history.size} 首", fg, sub, card)
        Text("统计只存在本机", color = sub, fontSize = 13.sp)
    }
}

@Composable
private fun StatCard(title: String, value: String, fg: Color, sub: Color, card: Color) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(card)
        .padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = sub, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SettingsTab(
    fg: Color, sub: Color, card: Color, dark: Boolean,
    style: PlayerStyle, fullscreen: Boolean,
    onDark: (Boolean) -> Unit, onStyle: (PlayerStyle) -> Unit, onFullscreen: (Boolean) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            SettingBlock("外观", "浅色 / 暗色", fg, sub, card) {
                Segment(listOf("浅色" to !dark, "暗色" to dark), fg, card) { i -> onDark(i == 1) }
            }
        }
        item {
            SettingBlock("播放页样式", "经典卡片 / 沉浸海报 / 唱片（唱臂+唱盘）", fg, sub, card) {
                Segment(PlayerStyle.entries.map { it.label to (it == style) }, fg, card) { i ->
                    onStyle(PlayerStyle.entries[i])
                }
            }
        }
        item {
            SettingBlock("首页全屏", "隐藏状态栏，边缘滑动临时露出", fg, sub, card) {
                Segment(listOf("开启" to fullscreen, "关闭" to !fullscreen), fg, card) { i ->
                    onFullscreen(i == 0)
                }
            }
        }
        item {
            SettingBlock("播放模式", "当前：${MusicPlayer.mode.label}，播放页左下角也能切", fg, sub, card) {
                Segment(PlayMode.entries.map { it.label to (it == MusicPlayer.mode) }, fg, card) { i ->
                    MusicPlayer.mode = PlayMode.entries[i]
                }
            }
        }
    }
}

@Composable
private fun SettingBlock(title: String, desc: String, fg: Color, sub: Color, card: Color,
                         content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(card).padding(18.dp)) {
        Text(title, color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(desc, color = sub, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun Segment(options: List<Pair<String, Boolean>>, fg: Color, card: Color, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(Color.Gray.copy(alpha = 0.14f)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, (label, selected) ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                .background(if (selected) Accent else Color.Transparent)
                .clickable { onPick(i) }.padding(vertical = 11.dp),
                contentAlignment = Alignment.Center) {
                Text(label, color = if (selected) Color.White else fg, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun QueueSheet(fg: Color, sub: Color, card: Color, dark: Boolean, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable { onClose() }) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(480.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(if (dark) Color(0xFF1E212A) else Color.White)
                .clickable(enabled = false) {},
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = fg)
                Spacer(Modifier.width(8.dp))
                Text("播放队列 ${MusicPlayer.queue.size} 首", color = fg, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "关闭", tint = sub) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(MusicPlayer.queue.toList()) { i, song ->
                    Row(Modifier.fillMaxWidth()
                        .background(if (i == MusicPlayer.currentIndex) Accent.copy(alpha = 0.1f) else Color.Transparent)
                        .clickable { MusicPlayer.playAt(i) }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(song.cover, song.title,
                            Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2D36)),
                            contentScale = ContentScale.Crop)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, color = if (i == MusicPlayer.currentIndex) Accent else fg,
                                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = sub, fontSize = 12.sp, maxLines = 1)
                        }
                        if (i == MusicPlayer.currentIndex) {
                            Icon(if (MusicPlayer.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                null, tint = Accent)
                        }
                    }
                }
            }
        }
    }
}
