package com.github.tvbox.osc.mobile.ext.huijing

import android.app.Activity
import com.orhanobut.hawk.Hawk
import androidx.activity.compose.BackHandler
import android.content.pm.ActivityInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator
import com.github.tvbox.osc.mobile.extension.shortdrama.DramaEpisodeGrid
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// 聚多星原版视觉参数：深底 #0a0a0e、强调 #ff2b54、底栏整宽 rgba(10,10,14,.96)
private val Bg = Color(0xFF0A0A0E)
private val Card = Color(0xFF1C1C25) // 原版 --card
private val Line = Color(0xFF26262F)
private val Dim = Color(0xFF9A9AA8) // 原版 --dim
private val Accent = Color(0xFFFF2B54)

object HuijingStore {
    private var prefs: android.content.SharedPreferences? = null
    val history = mutableStateListOf<String>()
    val favorites = mutableStateListOf<String>()
    private var loaded = false
    fun init(context: Context) {
        if (prefs == null) prefs = context.getSharedPreferences("huijing", Context.MODE_PRIVATE)
        if (!loaded) {
            loaded = true
            history.addAll(load("history")); favorites.addAll(load("favorites"))
        }
    }
    private fun load(key: String): List<String> {
        val arr = runCatching { JSONArray(prefs?.getString(key, "[]") ?: "[]") }.getOrDefault(JSONArray())
        return List(arr.length()) { arr.optString(it) }.filter { it.isNotEmpty() }
    }
    private fun save(key: String, list: List<String>) {
        prefs?.edit()?.putString(key, JSONArray(list).toString())?.apply()
    }
    fun addHistory(title: String) {
        if (title.isBlank()) return
        history.remove(title); history.add(0, title)
        while (history.size > 100) history.removeAt(history.lastIndex)
        save("history", history)
    }
    fun toggleFavorite(title: String) {
        if (favorites.contains(title)) favorites.remove(title) else favorites.add(0, title)
        save("favorites", favorites)
    }
    val defaultCats = listOf("推荐", "精选", "游戏", "影视", "美食", "音乐", "二次元", "知识", "小剧场", "生活 vlog", "体育", "旅行", "汽车", "美妆穿搭", "动物", "亲子", "三农", "公开课")
    val cats = mutableStateListOf<String>()
    var dyCookie by mutableStateOf("")
    var dyFullscreen by mutableStateOf(false)
    var detailOpen by mutableStateOf(false) // 详情页打开时藏抖音/红果顶部汇璟标题防重叠
    var comicReaderOpen by mutableStateOf(false) // 漫画阅读页藏汇璟底栏，图铺满
    // 倍速全局记住：滑到下一部/下一条保持所选倍速（旧写法 remember(id) 每部重置 1.0）
    var playSpeed by mutableStateOf(1f)
    fun updatePlaySpeed(v: Float) {
        playSpeed = v
        prefs?.edit()?.putFloat("playSpeed", v)?.apply()
    }
    fun loadCats() {
        if (cats.isEmpty()) {
            val saved = load("dyCats")
            cats.addAll(saved.ifEmpty { defaultCats })
        }
        dyCookie = prefs?.getString("dyCookie", "") ?: ""
        playSpeed = prefs?.getFloat("playSpeed", 1f) ?: 1f
    }
    fun saveCats() = save("dyCats", cats)
    fun updateDyCookie(c: String) {
        dyCookie = c
        prefs?.edit()?.putString("dyCookie", c)?.apply()
    }
}

private enum class HjMode(val label: String, val sub: String) {
    DRAMA("刷剧", "抖音 · 红果 · 剧场"),
    READ("阅听", "阅读 · 漫画 · 听书"),
    MUSIC("音乐", "推荐 · 榜单 · 歌单 · 搜索"),
}

private enum class HjTab(val label: String, val icon: ImageVector) {
    DOUYIN("抖音", Icons.Outlined.Explore),
    JUTUI("红果", Icons.Outlined.Explore),
    THEATRE("剧场", Icons.Outlined.GridView),
    READ("阅读", Icons.Outlined.Book),
    COMIC("漫画", Icons.Outlined.Book),
    AUDIO("听书", Icons.Outlined.Headphones),
    MUSIC("音乐", Icons.Outlined.LibraryMusic),
    MINE("我的", Icons.Outlined.Person),
}

@Composable
fun HuijingScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { HuijingStore.init(context); HjLog.add("ui", "进入汇璟") }
    var mode by remember { mutableStateOf<HjMode?>(null) }
    var tab by remember { mutableStateOf(HjTab.DOUYIN) }
    // 侧滑/系统返回先在插件内退（照 GD音乐写法）：抽屉/详情/播放页由内层
    // BackHandler 先关（后组合先触发），再到这里回欢迎页（插件主页）；
    // 只有停在欢迎页（mode==null，handler 禁用）才交回壳子回猫源主页。
    // 旧写法汇璟内一个 BackHandler 都没有，红果页侧滑直接被壳子接走。
    BackHandler(enabled = mode != null) {
        HuijingStore.dyFullscreen = false
        HjLog.add("ui", "返回欢迎页 tab=$tab")
        mode = null
    }
    // 沉浸全屏：进汇璟藏状态栏，退出恢复。旧写法只在首次组合藏一次，系统/壳子
    // 把栏显示回来（切页签、回前台、边缘滑动）后永不重藏，通知栏就一直挂着。
    // 改为进页、切模式/页签、回前台各藏一次（事件触发、非每帧强藏，不卡滑动）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        // 穿透 ContextWrapper 找 Activity 藏系统栏（旧写法 as? Activity 在插件
        // 包装层拿不到，藏栏静默不执行）。窗口挖孔模式不动（连修几次没对已回退）：
        // 左边白边根因是壳子 tabContentPadding 给插件页加横向安全区，见 MobileRoot。
        val activity = context.findHjActivity()
        val window = activity?.window
        val controller = window?.insetsController
        fun applyWindow() {
            controller?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            // 状态栏+导航栏一起藏（照原生 ShortDramaPlayer hide systemBars）：
            // 只藏状态栏时横屏底部留一条白色导航栏白横，画面贴不了底。
            controller?.hide(WindowInsets.Type.systemBars())
        }
        applyWindow()
        HjLog.add("ui", "隐藏状态栏 controller=${controller != null} activity=${activity != null}")
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) applyWindow()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller?.show(WindowInsets.Type.systemBars())
            HjLog.add("ui", "恢复状态栏")
        }
    }
    LaunchedEffect(mode, tab) {
        val controller = context.findHjActivity()?.window?.insetsController
        controller?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsets.Type.systemBars())
    }
    if (mode == null) {
        // 欢迎页照原版 CSS：径向红光+三色光晕、标题34字距8渐变、模式卡22圆角玻璃、图标52渐变
        // 横屏适配（规矩：插件都要适配横屏、竖屏不动）：欢迎页此前没横屏分支，
        // 内容固定约509dp、横屏高约390dp装不下卡片被切。横屏缩小图标/标题/间距、
        // 三卡横排，总高进390dp内；竖屏原样。
        val welcomeLandscape = LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        Box(Modifier.fillMaxSize().background(Bg)) {
            Box(Modifier.size(250.dp).align(Alignment.TopStart).clip(CircleShape)
                .background(Color(0xFFFF2B54).copy(alpha = 0.28f)))
            Box(Modifier.size(210.dp).align(Alignment.CenterEnd).clip(CircleShape)
                .background(Color(0xFF7C4DFF).copy(alpha = 0.24f)))
            Box(Modifier.size(190.dp).align(Alignment.BottomStart).clip(CircleShape)
                .background(Color(0xFF00BFA5).copy(alpha = 0.18f)))
            Column(
                Modifier.fillMaxSize().padding(bottom = bottomPadding, start = 22.dp, end = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(if (welcomeLandscape) 44.dp else 72.dp).clip(RoundedCornerShape(if (welcomeLandscape) 13.dp else 18.dp)).background(Accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(if (welcomeLandscape) 26.dp else 42.dp)) }
                Spacer(Modifier.height(if (welcomeLandscape) 6.dp else 14.dp))
                Text(
                    "汇 璟", fontSize = if (welcomeLandscape) 24.sp else 34.sp, fontWeight = FontWeight.ExtraBold,
                    style = androidx.compose.ui.text.TextStyle(
                        brush = Brush.linearGradient(
                            listOf(Color.White, Color(0xFFFFC2D1), Color(0xFFFF5C7C)),
                        ),
                    ),
                )
                Spacer(Modifier.height(if (welcomeLandscape) 3.dp else 8.dp))
                Text("刷 剧 · 阅 听 · 音 乐", color = Color.White.copy(alpha = 0.62f), fontSize = if (welcomeLandscape) 11.sp else 13.sp)
                Spacer(Modifier.height(if (welcomeLandscape) 14.dp else 34.dp))
                // 横屏三卡横排、竖屏三卡竖排（同一批卡、同一点击）
                val cardRow: @Composable () -> Unit = {
                HjMode.entries.forEach { m ->
                    Row(
                        (if (welcomeLandscape) Modifier.width(((LocalConfiguration.current.screenWidthDp - 44 - 30) / 3).dp) else Modifier.fillMaxWidth()).padding(vertical = 6.dp, horizontal = if (welcomeLandscape) 5.dp else 0.dp).clip(RoundedCornerShape(22.dp))
                            .background(Color.White.copy(alpha = 0.07f)).clickable {
                                mode = m
                                tab = when (m) {
                                    HjMode.DRAMA -> HjTab.DOUYIN
                                    HjMode.READ -> HjTab.READ
                                    HjMode.MUSIC -> HjTab.MUSIC
                                }
                            }.padding(horizontal = if (welcomeLandscape) 12.dp else 18.dp, vertical = if (welcomeLandscape) 12.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        val grad = when (m) {
                            HjMode.DRAMA -> listOf(Color(0xFFFF2B54), Color(0xFFFF7A45))
                            HjMode.READ -> listOf(Color(0xFF00BFA5), Color(0xFF0091EA))
                            HjMode.MUSIC -> listOf(Color(0xFFAB47BC), Color(0xFFFF4081))
                        }
                        Box(
                            Modifier.size(if (welcomeLandscape) 40.dp else 52.dp).clip(RoundedCornerShape(if (welcomeLandscape) 13.dp else 17.dp))
                                .background(Brush.linearGradient(grad)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                when (m) {
                                    HjMode.DRAMA -> Icons.Rounded.PlayArrow
                                    HjMode.READ -> Icons.Outlined.Book
                                    HjMode.MUSIC -> Icons.Outlined.LibraryMusic
                                },
                                m.label, tint = Color.White, modifier = Modifier.size(if (welcomeLandscape) 21.dp else 27.dp),
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(m.label, color = Color.White, fontSize = if (welcomeLandscape) 16.sp else 19.sp, fontWeight = FontWeight.ExtraBold)
                            Text(m.sub, color = Color.White.copy(alpha = 0.6f), fontSize = if (welcomeLandscape) 10.sp else 12.sp)
                        }
                        if (!welcomeLandscape) Text("›", color = Color.White.copy(alpha = 0.55f), fontSize = 20.sp)
                    }
                }
                }
                if (welcomeLandscape) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { cardRow() }
                else Column(Modifier.fillMaxWidth()) { cardRow() }
                Spacer(Modifier.height(if (welcomeLandscape) 10.dp else 22.dp))
                Text("选择一个模式进入 · 声音随点按解锁", color = Color.White.copy(alpha = 0.42f), fontSize = 11.sp)
            }
        }
        return
    }
    val tabs = when (mode) {
        HjMode.DRAMA -> listOf(HjTab.DOUYIN, HjTab.JUTUI, HjTab.THEATRE, HjTab.MINE)
        HjMode.READ -> listOf(HjTab.READ, HjTab.COMIC, HjTab.AUDIO, HjTab.MINE)
        else -> emptyList()
    }
    // 横屏适配照 Apple Music @media landscape：刷剧横屏藏底栏让画面铺满，竖屏恢复底栏
    val rootConfig = LocalConfiguration.current
    val landscape = rootConfig.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    Column(Modifier.fillMaxSize().background(Bg).padding(bottom = if (HuijingStore.dyFullscreen || HuijingStore.comicReaderOpen || landscape) 0.dp else bottomPadding)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                HjTab.DOUYIN -> DouyinPane(0)
                HjTab.JUTUI -> DouyinPane(1)
                HjTab.THEATRE -> TheatrePane()
                HjTab.READ -> HjReadPane()
                HjTab.COMIC -> HjComicPane()
                HjTab.AUDIO -> AudioPane()
                HjTab.MUSIC -> HjMusicPane()
                HjTab.MINE -> MinePane { mode = null }
            }
        }
        if (tabs.isNotEmpty() && !HuijingStore.dyFullscreen && !HuijingStore.comicReaderOpen && !(landscape && mode == HjMode.DRAMA)) Row(
            Modifier.fillMaxWidth().background(Color(0xF50A0A0E)).padding(top = 7.dp, bottom = 6.dp),
        ) {
            tabs.forEach { t ->
                val on = t == tab
                Column(
                    Modifier.weight(1f).clickable { tab = t },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(t.icon, t.label, tint = if (on) Color.White else Dim, modifier = Modifier.size(21.dp))
                    Text(
                        t.label, fontSize = 10.sp,
                        color = if (on) Color.White else Dim,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadPane() {
    Column(Modifier.fillMaxSize().background(Bg)) {
        SearchBar("搜书名 / 作者") { }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "阅读数据源未接通（番茄小说接口待适配），先看漫画/听书",
                color = Dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}

@Composable
private fun LoadingError(loading: Boolean, error: String?, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(color = Accent)
            error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, color = Dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 32.dp))
                Spacer(Modifier.height(14.dp))
                Text(
                    "重试", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                        .clickable { onRetry() }.padding(horizontal = 28.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchBar(hint: String, onSearch: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            q, { q = it }, placeholder = { Text(hint, color = Dim, fontSize = 14.sp) },
            singleLine = true, modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedContainerColor = Card, unfocusedContainerColor = Card,
                focusedBorderColor = Accent, unfocusedBorderColor = Line,
            ),
        )
        Text(
            "搜索", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                .clickable { if (q.isNotBlank()) onSearch(q.trim()) }
                .padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

// ---------------- 抖推：抖音竖屏流 / 聚推 ----------------
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DouyinPane(initialMode: Int = 0) {
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    val videos = remember { mutableStateListOf<HuijingApi.DyVideo>() }
    var loadingMore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var dramas by remember { mutableStateOf<List<HuijingApi.Drama>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var cat by remember { mutableStateOf("推荐") }
    var manage by remember { mutableStateOf(false) }
    var webFeed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { HuijingStore.loadCats() }
    BackHandler(enabled = manage) { manage = false }
    LaunchedEffect(mode, reload, cat) {
        loading = true; error = null; webFeed = false
        if (mode == 0) videos.clear()
        runCatching {
            if (mode == 0) videos.addAll(HuijingApi.douyinFeed(cat))
            else dramas = HuijingApi.hongguoHome().second
        }.onFailure {
            HjLog.add("hongguo", "聚推失败 ${it.javaClass.simpleName} ${it.message}")
            if (mode != 0) error = "聚推加载失败：${it.message ?: ""}\n确认猫包已加载（接口里选猫源并打开一次），日志在我的→诊断日志"
        }
        if (mode != 0 && dramas.isEmpty() && error == null) {
            error = "聚推暂无短剧海报（猫包红果返回空）\n确认猫包已加载，日志在我的→诊断日志"
            HjLog.add("hongguo", "聚推返回空")
        }
        // 原生拼 HTTP 拿不到（签名/风控）就走官方页拦截：jingxuan 官方 JS 签名后拦 feed 响应
        if (mode == 0 && videos.isEmpty()) {
            webFeed = true
        } else {
            loading = false
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // 隐藏 WebView 全尺寸垫底（真实视口官方 JS 才发 feed），上层不透明遮罩盖住
        if (webFeed && mode == 0) {
            DyWebFeedLoader(
                category = cat,
                onVideos = { videos.clear(); videos.addAll(it); webFeed = false; loading = false; error = null },
                onError = { webFeed = false; loading = false; error = it + "\n日志在：我的 → 诊断日志，复制发回可定位" },
            )
            Box(Modifier.fillMaxSize().background(Color.Black))
        }
        when {
            loading || error != null -> LoadingError(loading, error) { reload++ }
            mode == 0 -> DyFeed(videos) {
                // 快到底提前续拉：去重追加，不打断当前播放
                if (!loadingMore) {
                    loadingMore = true
                    scope.launch {
                        runCatching {
                            val more = HuijingApi.douyinFeed(cat)
                            val known = videos.map { it.id }.toSet()
                            val fresh = more.filter { it.id !in known }
                            videos.addAll(fresh)
                            HjLog.add("dy", "续拉 +${fresh.size} 共${videos.size}")
                        }.onFailure { HjLog.add("dy", "续拉失败 ${it.message}") }
                        loadingMore = false
                    }
                }
            }
            else -> DramaFeed(dramas)
        }
        val paneLandscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (!HuijingStore.dyFullscreen && !HuijingStore.detailOpen && !(paneLandscape && mode != 0)) Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = if (paneLandscape) 4.dp else 12.dp)) {
            // 顶部「汇璟」标题去掉（Kimura 定）：只留类目行
            if (mode == 0) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(HuijingStore.cats) { name ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                name, fontSize = 15.sp,
                                color = if (cat == name) Color.White else Color.White.copy(alpha = 0.6f),
                                fontWeight = if (cat == name) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.combinedClickable(
                                    onClick = { cat = name },
                                    onLongClick = { manage = true },
                                ),
                            )
                            if (cat == name) Box(
                                Modifier.padding(top = 4.dp).width(20.dp).height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)).background(Accent),
                            )
                        }
                    }
                }
            }
        }
        if (manage) CatManageSheet { manage = false }
    }
}

@Composable
private fun CatManageSheet(onClose: () -> Unit) {
    var newCat by remember { mutableStateOf("") }
    var tip by remember { mutableStateOf<String?>(null) }
    fun addCat() {
        val n = newCat.trim()
        when {
            n.isEmpty() -> tip = "先填关键词"
            HuijingStore.cats.contains(n) -> tip = "类目「$n」已存在"
            else -> {
                HuijingStore.cats.add(n); HuijingStore.saveCats(); newCat = ""
                tip = "已添加「$n」，顶部类目里点它按关键词拉流"
                HjLog.add("dy", "新增类目 $n 共${HuijingStore.cats.size}")
            }
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable { onClose() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.78f)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(Card).clickable { }.padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("自定义类目", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("恢复默认", color = Dim, fontSize = 13.sp, modifier = Modifier.clickable {
                    HuijingStore.cats.clear(); HuijingStore.cats.addAll(HuijingStore.defaultCats); HuijingStore.saveCats()
                    tip = "已恢复默认类目"
                })
                Spacer(Modifier.width(16.dp))
                Text("完成", color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onClose() })
            }
            Spacer(Modifier.height(12.dp))
            // 新增置顶：填关键词添加为类目（已删的默认类目也能这样加回）
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    newCat, { newCat = it }, placeholder = { Text("填关键词新增类目，如：钓鱼", color = Dim, fontSize = 14.sp) },
                    singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(50),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedContainerColor = Bg, unfocusedContainerColor = Bg,
                        focusedBorderColor = Accent, unfocusedBorderColor = Line,
                    ),
                )
                Text(
                    "添加", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                        .clickable { addCat() }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
            tip?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Dim, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(HuijingStore.cats.toList()) { i, name ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("↑", color = Dim, fontSize = 16.sp, modifier = Modifier.clickable {
                            if (i > 0) { HuijingStore.cats.removeAt(i); HuijingStore.cats.add(i - 1, name); HuijingStore.saveCats() }
                        }.padding(horizontal = 10.dp))
                        Text("↓", color = Dim, fontSize = 16.sp, modifier = Modifier.clickable {
                            if (i < HuijingStore.cats.lastIndex) { HuijingStore.cats.removeAt(i); HuijingStore.cats.add(i + 1, name); HuijingStore.saveCats() }
                        }.padding(horizontal = 10.dp))
                        Text("删除", color = Accent, fontSize = 13.sp, modifier = Modifier.clickable {
                            HuijingStore.cats.removeAt(i); HuijingStore.saveCats()
                            tip = "已删除「$name」，在上面填关键词可加回"
                        }.padding(start = 8.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                }
            }
        }
    }
}

/** 红色进度条与壳子播放器迷你进度条设置同步：Hawk mobile_btm_progress
 * 0总是显示/1仅全屏隐藏/2总是隐藏（照原生 showPlayerMiniProgress 语义）。 */
private fun hjShowProgress(fullscreen: Boolean): Boolean {
    val mode = runCatching { Hawk.get<Int>("mobile_btm_progress", 0) }.getOrDefault(0)
    return mode == 0 || (mode == 1 && !fullscreen)
}

@Composable
private fun ActionRail(
    avatar: String,
    liked: Boolean,
    speed: Float,
    onLike: () -> Unit,
    commentCount: Long = 0,
    likeCount: Long = 0,
    favCount: Long = 0,
    onAvatar: () -> Unit = {},
    onComment: () -> Unit = {},
    onSpeed: () -> Unit,
    onFullscreen: () -> Unit,
) {
    // 形态向抖音对齐补头像/倍速；间距以红果原页为准不改：right:8 垂直居中 gap:11、图标35字12、全屏32字12。
    // 点赞=当前集 digged_count、评论=comment_count、收藏=追剧 followed_cnt（猫包v305透传），无真数显文字不造假。
    var fav by remember { mutableStateOf(false) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            Modifier.size(50.dp).clip(CircleShape).background(Color(0xFF333333)).clickable { onAvatar() },
            contentAlignment = Alignment.Center,
        ) {
            if (avatar.isNotEmpty()) AsyncImage(avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "点赞",
                tint = if (liked) Accent else Color.White, modifier = Modifier.size(35.dp).clickable { onLike() },
            )
            Text(if (likeCount > 0) formatCount(likeCount) else "点赞", color = Color.White, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.clickable { onComment() }) {
            Icon(Icons.Rounded.ChatBubble, "评论", tint = Color.White, modifier = Modifier.size(35.dp))
            Text(if (commentCount > 0) formatCount(commentCount) else "评论", color = Color.White, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                Icons.Rounded.Star, "收藏",
                tint = if (fav) Color(0xFFFACB2D) else Color.White,
                modifier = Modifier.size(35.dp).clickable { fav = !fav },
            )
            Text(if (favCount > 0) formatCount(favCount) else "收藏", color = if (fav) Color(0xFFFACB2D) else Color.White, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onSpeed() }) {
            Text("${speed}x", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            Text("倍速", color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp)
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.clickable { onFullscreen() },
        ) {
            Icon(Icons.Rounded.Fullscreen, "全屏", tint = Color.White, modifier = Modifier.size(32.dp))
            Text("全屏", color = Color.White, fontSize = 12.sp)
        }
    }
}
private fun formatCount(n: Long): String = when {
    n >= 10000 -> String.format("%.1f万", n / 10000.0)
    n > 0 -> n.toString()
    else -> "0"
}


/**
 * 单条播放器（抖音/聚推共用）：Media3 ExoPlayer + TextureView，三页播放器池
 * （照 manjees/compose-reels 的 ExoPlayer pooling + 本包 ShortDrama 预载预算）。
 * 猫源红果是壳子原生播放器单条点播、无邻页竞争所以丝滑；竖滑 feed 必须给邻页
 * 预载设预算，否则预加载反过来拖卡当前页。首帧前由封面图遮盖不黑屏。
 * 画面原始比例完整显示不裁切，不拉伸变形：
 * TextureView 默认把画面拉伸填满视图，故用变换矩阵按真实宽高 fit 缩小、空边留黑。
 * （不用 SurfaceView 放大布局裁边：旧 Android 上 SurfaceView 不被父级裁剪，会溢出到相邻页。）
 */
private class DyPlayer(
    context: Context,
    private var url: String,
    knownWidth: Int = 0,
    knownHeight: Int = 0,
    private val tag: String = "dy",
) {
    val view = TextureView(context).apply { isClickable = false; isFocusable = false; if (knownWidth <= 0 || knownHeight <= 0) alpha = 0f }
    private val loadControl = xyz.doikki.videoplayer.exo.ShortDramaLoadControl()
    private val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setLoadControl(loadControl)
        .build()
    private var prepareStarted = false
    private var released = false
    private var wantPlay = false
    private var speed = 1f
    var videoW = knownWidth
        private set
    var videoH = knownHeight
        private set
    val isLandscape: Boolean get() = videoW > videoH && videoH > 0
    var onFirstFrame: (() -> Unit)? = null
    /** 播完回调：抖音翻下一条、红果切下一集。旧写法 REPEAT_MODE_ONE 单集循环，
     *  播完永远重复当前条/当前集（Kimura 真机）。改不循环，播完交上层切下一条。 */
    var onEnded: (() -> Unit)? = null

    init {
        exo.repeatMode = Player.REPEAT_MODE_OFF
        exo.playWhenReady = false
        exo.setVideoTextureView(view)
        exo.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val rotated = videoSize.unappliedRotationDegrees == 90 || videoSize.unappliedRotationDegrees == 270
                val w = if (rotated) videoSize.height else videoSize.width
                val h = if (rotated) videoSize.width else videoSize.height
                if (w > 0 && h > 0 && (w != videoW || h != videoH)) {
                    videoW = w; videoH = h
                    HjLog.add(tag, "视频尺寸 ${w}x$h")
                    applyCrop()
                }
            }
            override fun onRenderedFirstFrame() { refreshCrop(); onFirstFrame?.invoke() }
            override fun onPlaybackStateChanged(playbackState: Int) {
                // 只当前正在播的页播完才切下一条；预载页/已滑走页不触发
                if (playbackState == Player.STATE_ENDED && wantPlay && !released) {
                    HjLog.add(tag, "播完，自动下一条/下一集")
                    onEnded?.invoke()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                HjLog.add(tag, "播放错误 ${error.errorCodeName} ${error.message}")
            }
        })
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                if (!released) runCatching { exo.setVideoTextureView(view) }
                applyCrop()
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                applyCrop()
            }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (!released) runCatching { exo.clearVideoTextureView(view) }
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        // 重力感应旋转铺满：旋转后视图尺寸变了必须按新宽高重算变换矩阵。
        // 旧写法只在 surface 尺寸回调里算，那时 view.width/height 还是旋转前旧值，
        // 矩阵按竖屏算、横屏画面缩成一条（点全屏好了、横拿铺满没好根因）。
        view.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if (r - l != orr - ol || b - t != ob - ot) {
                HjLog.add(tag, "视图尺寸 ${r - l}x${b - t} 视频 ${videoW}x$videoH")
                applyCrop()
            }
        }
    }

    /** 延迟预备：只当前页和下一页 prepare，预载态缓冲预算 2 秒/4MB 封顶不抢当前页。 */
    fun prepare() {
        if (prepareStarted || released || url.isEmpty()) return
        prepareStarted = true
        runCatching {
            exo.setMediaItem(MediaItem.fromUri(url))
            exo.prepare()
        }.onFailure { HjLog.add(tag, "预备失败 ${it.javaClass.simpleName} ${it.message}") }
    }

    /**
     * 原地切流（切集）：同一 ExoPlayer + 同一 TextureView 换 MediaItem 重新 prepare。
     * 旧写法流变就新建 DyPlayer，但 AndroidView 的 factory 只跑一次，画面仍挂旧
     * TextureView、旧播放器已被 release，切集后画面冻结不动（真机实证）。
     */
    fun switchTo(newUrl: String) {
        if (released || newUrl.isEmpty() || newUrl == url) return
        url = newUrl
        prepareStarted = true
        videoW = 0; videoH = 0
        view.alpha = 0f // 新流尺寸未定前不露拉伸填满帧，applyCrop 定矩阵后恢复
        runCatching {
            exo.setMediaItem(MediaItem.fromUri(newUrl))
            exo.prepare()
            exo.playWhenReady = wantPlay
        }.onFailure { HjLog.add(tag, "切流失败 ${it.javaClass.simpleName} ${it.message}") }
        HjLog.add(tag, "切流 wantPlay=$wantPlay")
    }

    /**
     * 原始比例完整显示不裁切（Kimura 2026-12-24 定）：同向异向一律 fit，
     * 画面完整放进视图、空边黑边/模糊填充，烧录字幕在画面最底也不被裁。
     * 旧写法同向居中裁剪填满：横屏 16:9 视频在 20:9 屏放大 1.25 倍上下
     * 各裁约 10%，字幕只露上半截。
     */
    private fun applyCrop() {
        val w = view.width; val h = view.height
        if (w <= 0 || h <= 0 || videoW <= 0 || videoH <= 0) {
            // 尺寸还没落定（旋转中）等下一帧布局再算，不拿旧尺寸定矩阵
            if (videoW > 0 && videoH > 0) view.post { applyCrop() }
            return
        }
        // ratio>1 视频相对视图更宽：完整显示只缩小不放大溢出
        val ratio = (videoW.toFloat() / videoH) / (w.toFloat() / h)
        val sx = if (ratio > 1f) 1f else ratio
        val sy = if (ratio > 1f) 1f / ratio else 1f
        view.setTransform(Matrix().apply { setScale(sx, sy, w / 2f, h / 2f) })
        if (view.alpha != 1f) view.alpha = 1f
        HjLog.add(tag, "比例 fit 视频${videoW}x$videoH 视图${w}x$h sx=${"%.3f".format(sx)} sy=${"%.3f".format(sy)}")
    }

    private fun applyState() {
        if (released) return
        runCatching {
            // 转当前页放开预载预算（原地提升，不丢已缓冲）；滑走回预载预算停下载。
            loadControl.setPreloadMode(!wantPlay)
            exo.setPlaybackSpeed(speed)
            // 不摘 surface：保留最后一帧供滑动过渡预览，停稳直接播无重挂开销。
            exo.playWhenReady = wantPlay
        }
    }

    fun setPlaying(play: Boolean) {
        if (wantPlay == play) return
        wantPlay = play
        if (play) {
            prepare()
            // 已播完的页滑回来重播：ENDED 态 playWhenReady 不会自己重头放
            if (!released && exo.playbackState == Player.STATE_ENDED) {
                runCatching { exo.seekTo(0) }
            }
        }
        applyState()
    }

    fun progressFraction(): Float {
        if (released) return 0f
        val dur = exo.duration
        if (dur <= 0) return 0f
        return (exo.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
    }

    /** 照猫源 Apple Music：resize/orientationchange 后延时重算（120/350ms），
     *  等新横竖尺寸落定再按实际宽高铺满，横竖都不缩小。 */
    fun refreshCrop() {
        applyCrop()
        view.postDelayed({ applyCrop() }, 120)
        view.postDelayed({ applyCrop() }, 350)
    }

    fun setSpeed(speed: Float) {
        this.speed = speed
        applyState()
    }

    fun release() {
        if (released) return
        released = true
        runCatching { exo.stop() }
        runCatching { exo.release() }
    }
}

// 照原生 ShortDrama findDramaActivity：穿透 ContextWrapper 找 Activity。
// 插件 LocalContext 可能是包装层，直接 as? Activity 拿不到时 requestedOrientation
// 静默不执行，横屏全屏只藏 UI 不转屏，画面缩在竖屏中间（真机实证）。
private tailrec fun Context.findHjActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findHjActivity()
    else -> null
}

// 全屏共用写法（抖音/红果/整剧页同一个）：点全屏不强制旋转，感应方向，
// 竖拿竖屏全屏、横拿重力感应自动横屏铺满（Kimura 定，照原生 FULL_SENSOR）；
// 退出交还系统（UNSPECIFIED，照原生 releaseOrientation）。
private fun setHjFullscreen(activity: Activity?, on: Boolean, tag: String, landscape: Boolean) {
    HuijingStore.dyFullscreen = on
    if (on) {
        activity?.window?.let { w ->
            w.insetsController?.systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            w.insetsController?.hide(WindowInsets.Type.systemBars())
        }
    }
    activity?.requestedOrientation =
        if (on) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    HjLog.add(tag, "全屏=$on 横屏=$landscape activity=${activity != null}")
}

@Composable
private fun DyFeed(videos: List<HuijingApi.DyVideo>, onNeedMore: () -> Unit) {
    val pager = rememberPagerState(pageCount = { videos.size })
    val dyScope = rememberCoroutineScope()
    var commentFor by remember { mutableStateOf<HuijingApi.DyVideo?>(null) }
    val players = remember { mutableMapOf<String, DyPlayer>() }
    val activity = LocalContext.current.findHjActivity()
    fun setFullscreen(on: Boolean, v: HuijingApi.DyVideo?) {
        // 横竖以播放器真实尺寸为准，接口 width/height 可能为 0 或与旋转后不一致
        val landscape = v?.let { players[it.id]?.isLandscape } ?: (v != null && v.width > v.height)
        setHjFullscreen(activity, on, "dy", landscape)
    }
    DisposableEffect(Unit) {
        onDispose {
            if (HuijingStore.dyFullscreen) setFullscreen(false, null)
        }
    }
    BackHandler(enabled = commentFor != null || HuijingStore.dyFullscreen) {
        when {
            commentFor != null -> commentFor = null
            else -> setFullscreen(false, null)
        }
    }
    // 播放控制集中走 snapshotFlow：页面组合不再读 currentPage/isScrollInProgress，
    // 滑动中不触发三页重组（刷着卡主因）。停稳页才播、其余暂停；只预备当前+下一页。
    LaunchedEffect(videos) {
        snapshotFlow { pager.currentPage }.collect { cur ->
            videos.getOrNull(cur)?.let { players[it.id]?.prepare() }
        }
    }
    LaunchedEffect(videos) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            val curId = videos.getOrNull(settled)?.id
            players.forEach { (id, pl) -> pl.setPlaying(id == curId) }
            // 照原生 ShortDrama warm decoder：停稳立即预备下一条（预载预算2秒/4MB封顶不抢当前），滑到即播
            videos.getOrNull(settled + 1)?.let { players[it.id]?.prepare() }
            videos.getOrNull(settled - 1)?.let { players[it.id]?.prepare() }
        }
    }
    // 快到底提前续拉 feed。不再预取下下条首段：那份数据播放器用不上、纯抢当前页
    // 带宽，下一条预载已由 ExoPlayer 预载预算（2 秒/4MB）封顶接管。
    LaunchedEffect(pager.currentPage, videos.size) {
        val cur = pager.currentPage
        if (videos.isNotEmpty() && cur >= videos.size - 4) onNeedMore()
    }
    Box(Modifier.fillMaxSize()) {
    // beyondViewportPageCount=1：上一条/下一条提前组合并预备播放器，滑动即播
    VerticalPager(
        state = pager,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        beyondViewportPageCount = 1,
        pageSpacing = 0.dp,
        key = { videos[it].id },
        // 一页一停：低阈值吸附+弹簧收尾，松手必整页停住不半截（照本包 ShortDramaPlayer 写法）
        flingBehavior = PagerDefaults.flingBehavior(
            state = pager,
            snapPositionalThreshold = 0.2f,
            snapAnimationSpec = androidx.compose.animation.core.spring(dampingRatio = 1.03f, stiffness = 375f),
        ),
    ) { page ->
        val v = videos[page]
        val speed = HuijingStore.playSpeed
        var liked by remember(v.id) { mutableStateOf(false) }
        var firstFrame by remember(v.id) { mutableStateOf(false) }
        var dyProgress by remember(v.id) { mutableStateOf(0f) }
        val context = LocalContext.current
        val player = remember(v.id) { DyPlayer(context, v.playUrl, v.width, v.height).also { players[v.id] = it; it.setSpeed(HuijingStore.playSpeed) } }
        // 播完自动下一条：只当前停稳页触发；到底先续拉 feed
        SideEffect {
            player.onEnded = {
                if (pager.settledPage == page) {
                    if (page + 1 < videos.size) {
                        HjLog.add("dy", "播完自动下一条 ${page + 1}->${page + 2}")
                        dyScope.launch { pager.animateScrollToPage(page + 1) }
                    } else onNeedMore()
                }
            }
        }
        val dyConfig = LocalConfiguration.current
        LaunchedEffect(dyConfig.orientation, dyConfig.screenWidthDp, dyConfig.screenHeightDp) {
            HjLog.add("dy", "方向变化 orientation=${dyConfig.orientation} ${dyConfig.screenWidthDp}x${dyConfig.screenHeightDp}dp")
            player.refreshCrop()
        }
        LaunchedEffect(pager.currentPage == page) {
            while (pager.currentPage == page) {
                dyProgress = player.progressFraction()
                kotlinx.coroutines.delay(500)
            }
        }
        DisposableEffect(v.id) {
            // 注册时兜底：当前/下一页立即预备，停稳页直接播（集中控制可能先于本页组合触发）
            if (page == pager.currentPage) player.prepare()
            if (page == pager.settledPage) player.setPlaying(true)
            onDispose { players.remove(v.id); player.release() }
        }
        val isCurrent = pager.currentPage == page
        Box(Modifier.fillMaxSize().clipToBounds().background(Color.Black)) {
            // 黑边模糊填充与红果一致：封面模糊垫底，横屏视频上下不露纯黑
            if (v.cover.isNotEmpty()) {
                AsyncImage(v.cover, null, Modifier.fillMaxSize().blur(28.dp), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            }
            AndroidView(
                factory = {
                    player.onFirstFrame = { firstFrame = true }
                    player.view
                },
                modifier = Modifier.fillMaxSize(),
            )
            // 首帧前封面遮盖，不黑屏等
            if (!firstFrame && v.cover.isNotEmpty()) {
                AsyncImage(v.cover, v.desc, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            // 全屏沉浸：藏右栏/左下文案，点画面恢复
            if (HuijingStore.dyFullscreen && isCurrent) {
                Box(Modifier.fillMaxSize().clickable { setFullscreen(false, v) })
            }
            // 右栏原版：right:8px 垂直居中
            if (!HuijingStore.dyFullscreen && isCurrent) Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)) {
                // 抖音红果共用红果右栏组件（Kimura 定：共用组件用红果的），数据各自传入
                ActionRail(
                    avatar = v.avatar, liked = liked, speed = speed,
                    onLike = { liked = !liked },
                    commentCount = v.commentCount, likeCount = v.likeCount, favCount = v.collectCount,
                    onSpeed = {
                        val next = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                        HuijingStore.updatePlaySpeed(next)
                        player.setSpeed(next)
                        HjLog.add("dy", "倍速 $next")
                    },
                    onComment = { commentFor = v; HjLog.add("dycomment", "打开评论 aweme=${v.id}") },
                    onFullscreen = { setFullscreen(true, v) },
                )
            }
            // 左下间距以红果页为准：padding start14/end62/bottom18，标题16/600，文案12 白78 两行，与红果标题/简介同位置
            if (!HuijingStore.dyFullscreen && isCurrent) Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 62.dp, bottom = 26.dp)) {
                Text("@${v.author}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(5.dp))
                Text(
                    v.desc, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            // 进度条原版 .dy-progress：底3dp 白28底轨 + #fe2c55，真实进度，
            // 显示照壳子迷你进度条设置（总是显示/仅全屏隐藏/总是隐藏）
            if (isCurrent && hjShowProgress(HuijingStore.dyFullscreen)) Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
                    .background(Color.White.copy(alpha = 0.28f))) {
                Box(Modifier.fillMaxWidth(dyProgress).height(3.dp).background(Color(0xFFFE2C55)))
            }
        }
    }
    commentFor?.let { v -> DyCommentSheet(v) { commentFor = null } }
    }
}

// ---------------- 共用播放页（红果流/整剧页/剧场/相关作品同一个，Kimura 定都共用一个播放） ----------------
// 照原生 ShortDramaPlayer 模型：推荐流一页一部，整剧页一页一集，页形态相同只换数据。
@Composable
private fun DramaPlayPage(
    drama: HuijingApi.Drama,
    pageKey: String,
    epIndex: Int,
    total: Int,
    intro: String,
    stream: String,
    playError: String?,
    epLoading: Boolean,
    isCurrent: Boolean,
    isSettled: () -> Boolean,
    commentCount: Long,
    likeCount: Long,
    favCount: Long,
    onPlayer: (String, DyPlayer?) -> Unit,
    onAvatar: () -> Unit,
    onComment: () -> Unit,
    onFullscreen: (Boolean) -> Unit,
    onAllEpisodes: () -> Unit,
    onErrorTap: () -> Unit,
    // 整剧页形态：去掉简介和「看全集」三字，与推荐流分开（Kimura 定）
    episodeFeed: Boolean = false,
    // 播完自动下一集：推荐流原地切下一集，整剧页翻下一集页
    onEnded: () -> Unit = {},
) {
    var liked by remember(pageKey) { mutableStateOf(false) }
    val speed = HuijingStore.playSpeed
    var progress by remember(pageKey) { mutableStateOf(0f) }
    var firstFrame by remember(pageKey) { mutableStateOf(false) }
    val context = LocalContext.current
    // 播放器实例按页稳定，切集原地 switchTo 换流；旧写法流变新建播放器，
    // 但 AndroidView factory 只跑一次，画面挂旧 TextureView 冻结。
    val player = remember(pageKey) {
        DyPlayer(context, "", tag = "hongguo").also { onPlayer(pageKey, it); it.setSpeed(HuijingStore.playSpeed) }
    }
    DisposableEffect(pageKey) {
        onDispose { onPlayer(pageKey, null); player.release() }
    }
    // 播完回调随当前集/当前页刷新；被整剧页盖住的推荐流 isCurrent=false 不切集
    SideEffect {
        player.onEnded = { if (isCurrent) onEnded() }
    }
    // 横竖适配照 Apple Music：方向/尺寸变了延时重算画面铺满（@media 两套布局的 Compose 版）
    val playConfig = LocalConfiguration.current
    LaunchedEffect(playConfig.orientation, playConfig.screenWidthDp, playConfig.screenHeightDp) {
        HjLog.add("hongguo", "方向变化 orientation=${playConfig.orientation} ${playConfig.screenWidthDp}x${playConfig.screenHeightDp}dp")
        player.refreshCrop()
    }
    LaunchedEffect(stream) {
        if (stream.isNotEmpty()) {
            player.onFirstFrame = { firstFrame = true }
            player.switchTo(stream)
            if (isCurrent) player.prepare()
            if (isCurrent && isSettled()) player.setPlaying(true)
        }
    }
    // 整剧页/相关播放盖上来时推荐流 isCurrent 变 false，必须停掉底层播放器，
    // 否则两个声音一起响（Kimura 真机）；关掉盖层恢复当前页播放
    LaunchedEffect(isCurrent) {
        if (!isCurrent) player.setPlaying(false)
        else if (stream.isNotEmpty() && isSettled()) player.setPlaying(true)
    }
    LaunchedEffect(isCurrent, stream) {
        while (isCurrent && stream.isNotEmpty()) {
            progress = player.progressFraction()
            kotlinx.coroutines.delay(500)
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().background(Color.Black)) {
        // 横屏剧在竖屏完整显示不裁切；上下黑边改海报模糊填充不拉伸。
        if (drama.pic.isNotEmpty()) {
            AsyncImage(drama.pic, null, Modifier.fillMaxSize().blur(28.dp), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
        AndroidView(factory = { player.view }, modifier = Modifier.fillMaxSize())
        if (epLoading && firstFrame) Box(
            Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator(color = Color.White, modifier = Modifier.size(30.dp)) }
        // 首帧前海报遮盖（Crop 不拉伸），不黑屏等
        if (!firstFrame) {
            AsyncImage(drama.pic, drama.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (isCurrent && playError == null) Box(
                Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(color = Color.White, modifier = Modifier.size(30.dp)) }
        }
        if (playError != null) Text(
            "取流失败：$playError\n点这里选集重试，日志在我的→诊断日志",
            color = Color.White, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 36.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f))
                .clickable { onErrorTap() }.padding(14.dp),
        )
        if (HuijingStore.dyFullscreen && isCurrent) {
            Box(Modifier.fillMaxSize().clickable { onFullscreen(false) })
        }
        if (!HuijingStore.dyFullscreen && isCurrent) Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)) {
            ActionRail(
                avatar = drama.pic, liked = liked, speed = speed,
                onLike = { liked = !liked },
                commentCount = commentCount, likeCount = likeCount, favCount = favCount,
                onAvatar = onAvatar,
                onComment = onComment,
                onSpeed = {
                    val next = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                    HuijingStore.updatePlaySpeed(next)
                    player.setSpeed(next)
                    HjLog.add("hongguo", "倍速 $next")
                },
                onFullscreen = { onFullscreen(true) },
            )
        }
        if (!HuijingStore.dyFullscreen && isCurrent) Column(
            Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 62.dp, bottom = 26.dp),
        ) {
            // 底部照原生红果：剧名、第X集·共N集、简介两行、看全集条
            Text(drama.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(5.dp))
            Text(
                if (total > 0) "第${epIndex + 1}集 · 共${total}集" else drama.remark,
                color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 1)
            if (!episodeFeed && intro.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                Text(intro, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(9.dp))
            Text(
                if (episodeFeed) {
                    if (total > 0) "全${total}集 ›" else "选集 ›"
                } else if (total > 0) "看全集 · 全${total}集 ›" else "选集 ›",
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.16f)).clickable { onAllEpisodes() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        // 进度条与抖音对齐：底3dp 白28底轨 + #fe2c55，真实播放进度；
        // 显示照壳子迷你进度条设置同步
        if (isCurrent && hjShowProgress(HuijingStore.dyFullscreen)) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
            .background(Color.White.copy(alpha = 0.28f))) {
            Box(Modifier.fillMaxWidth(progress).height(3.dp).background(Color(0xFFFE2C55)))
        }
    }
}

@Composable
private fun DramaFeed(dramas: List<HuijingApi.Drama>) {
    val pager = rememberPagerState(pageCount = { dramas.size })
    // 与抖音同：集中控制播放/预备，页面不读滑动状态；提前取下一条流，滑到只剩本机 prepare
    val players = remember { mutableMapOf<String, DyPlayer>() }
    val streams = remember { mutableStateMapOf<String, String>() }
    val streamErrors = remember { mutableStateMapOf<String, String>() }
    var epSheetFor by remember { mutableStateOf<HuijingApi.Drama?>(null) }
    var allSeasonsFor by remember { mutableStateOf<HuijingApi.Drama?>(null) }
    var commentFor by remember { mutableStateOf<HuijingApi.Drama?>(null) }
    val commentTotals = remember { mutableStateMapOf<String, Long>() }
    val likeTotals = remember { mutableStateMapOf<String, Long>() }
    val favTotals = remember { mutableStateMapOf<String, Long>() }
    val epTotals = remember { mutableStateMapOf<String, Int>() }
    val intros = remember { mutableStateMapOf<String, String>() }
    var relatedPlay by remember { mutableStateOf<HuijingApi.Drama?>(null) }
    var episodeFeedFor by remember { mutableStateOf<HuijingApi.Drama?>(null) }
    val activity = LocalContext.current.findHjActivity()
    fun setDramaFullscreen(on: Boolean, drama: HuijingApi.Drama? = null) {
        val landscape = drama?.let { players[it.id]?.isLandscape } ?: true
        setHjFullscreen(activity, on, "hongguo", landscape)
    }
    DisposableEffect(Unit) {
        onDispose { if (HuijingStore.dyFullscreen) setDramaFullscreen(false) }
    }
    // 红果层级返回：相关播放页/详情页/评论/选集抽屉/全屏逐级关，不跳壳子
    BackHandler(
        enabled = relatedPlay != null || episodeFeedFor != null || allSeasonsFor != null || commentFor != null ||
            epSheetFor != null || HuijingStore.dyFullscreen,
    ) {
        when {
            relatedPlay != null -> relatedPlay = null
            episodeFeedFor != null -> episodeFeedFor = null
            allSeasonsFor != null -> allSeasonsFor = null
            commentFor != null -> commentFor = null
            epSheetFor != null -> epSheetFor = null
            else -> setDramaFullscreen(false)
        }
    }
    val epIndex = remember { mutableStateMapOf<String, Int>() }
    val epLoading = remember { mutableStateMapOf<String, Boolean>() }
    val feedScope = rememberCoroutineScope()
    // 取流不串行阻塞：实测 detail 约1.7s + play 约0.9s，旧写法当前+下一条串行约5s，
    // 快速滑动时 collect 排队、当前页迟迟没流。改并行 launch + 在途去重，
    // 下一条等停稳 1.2s 后才取（照抖音预载策略，不抢当前页）。
    val fetching = remember { mutableSetOf<String>() }
    fun fetchStream(d: HuijingApi.Drama) {
        if (!streams[d.id].isNullOrEmpty() || streamErrors[d.id] != null || !fetching.add(d.id)) return
        feedScope.launch {
            runCatching { streams[d.id] = HuijingApi.hongguoFirstPlayUrl(d.id) }
                .onFailure {
                    streamErrors[d.id] = it.message ?: "取流失败"
                    HjLog.add("hongguo", "红果取流失败 ${d.name} ${it.message}")
                }
            fetching.remove(d.id)
        }
    }
    // 播完自动下一集（推荐流/剧场单剧共用）：原地切下一集取流，不重复当前集；
    // 最后一集播完停住不循环。epLoading 防播完回调重复触发切两集。
    fun playNextEp(d: HuijingApi.Drama) {
        if (epLoading[d.id] == true) return
        val next = (epIndex[d.id] ?: 0) + 1
        epLoading[d.id] = true
        feedScope.launch {
            runCatching {
                val detail = HuijingApi.hongguoDetail(d.id)
                epTotals[d.id] = detail.episodes.size
                if (next !in detail.episodes.indices) {
                    HjLog.add("hongguo", "已是最后一集 ${d.name} 共${detail.episodes.size}集，播完停住")
                    return@runCatching
                }
                epIndex[d.id] = next
                streams[d.id] = HuijingApi.hongguoEpisodePlayUrl(detail, detail.episodes[next])
                streamErrors.remove(d.id)
                HjLog.add("hongguo", "播完自动下一集 ${d.name} 第${next + 1}集/共${detail.episodes.size}集")
            }.onFailure {
                streamErrors[d.id] = it.message ?: "取流失败"
                HjLog.add("hongguo", "自动下一集取流失败 ${d.name} 第${next + 1}集 ${it.message}")
            }
            epLoading[d.id] = false
        }
    }
    LaunchedEffect(dramas) {
        snapshotFlow { pager.currentPage }.collect { cur ->
            dramas.getOrNull(cur)?.let { fetchStream(it) }
        }
    }
    LaunchedEffect(dramas) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            dramas.getOrNull(settled + 1)?.let { fetchStream(it) }
        }
    }
    LaunchedEffect(dramas) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            val curId = dramas.getOrNull(settled)?.id
            players.forEach { (id, pl) -> pl.setPlaying(id == curId) }
            launch {
                dramas.getOrNull(settled + 1)?.let { players[it.id]?.prepare() }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
    VerticalPager(
        state = pager,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        beyondViewportPageCount = 1,
        pageSpacing = 0.dp,
        key = { dramas[it].id },
        flingBehavior = PagerDefaults.flingBehavior(
            state = pager,
            snapPositionalThreshold = 0.2f,
            snapAnimationSpec = androidx.compose.animation.core.spring(dampingRatio = 1.03f, stiffness = 375f),
        ),
    ) { page ->
        val d = dramas[page]
        val isCurrent = pager.currentPage == page && episodeFeedFor == null && relatedPlay == null
        val curEp = epIndex[d.id] ?: 0
        LaunchedEffect(isCurrent, curEp) {
            if (isCurrent) runCatching {
                val detail = HuijingApi.hongguoDetail(d.id)
                epTotals[d.id] = detail.episodes.size
                if (detail.content.isNotEmpty()) intros[d.id] = detail.content
                val vid = detail.episodes.getOrNull(curEp)?.vid ?: return@runCatching
                likeTotals[d.id] = detail.likeByVid[vid] ?: 0
                favTotals[d.id] = detail.followedCnt
                commentTotals[d.id] = detail.commentByVid[vid]?.takeIf { it > 0 }
                    ?: HuijingApi.hongguoComments(d.id, vid).total
            }.onFailure { HjLog.add("hongguo", "评论数失败 ${d.name} ${it.message}") }
        }
        DramaPlayPage(
            drama = d, pageKey = d.id, epIndex = curEp,
            total = epTotals[d.id] ?: 0, intro = intros[d.id] ?: "",
            stream = streams[d.id] ?: "", playError = streamErrors[d.id],
            epLoading = epLoading[d.id] == true, isCurrent = isCurrent,
            isSettled = { pager.settledPage == page },
            commentCount = commentTotals[d.id] ?: 0,
            likeCount = likeTotals[d.id] ?: 0, favCount = favTotals[d.id] ?: 0,
            onPlayer = { k, pl -> if (pl == null) players.remove(k) else players[k] = pl },
            onAvatar = { HuijingStore.addHistory(d.name); allSeasonsFor = d },
            onComment = { commentFor = d },
            onFullscreen = { on -> setDramaFullscreen(on, d) },
            // 看全集照原生：进整剧页，上下滑切当前季集数（旧写法只开选集抽屉）
            onAllEpisodes = {
                HuijingStore.addHistory(d.name)
                episodeFeedFor = d
                HjLog.add("hongguo", "看全集进整剧页 ${d.name} 第${curEp + 1}集")
            },
            onErrorTap = { HuijingStore.addHistory(d.name); episodeFeedFor = d },
            onEnded = { playNextEp(d) },
        )
    }
    epSheetFor?.let { d ->
        EpisodeSheet(d, epIndex[d.id] ?: 0, onClose = { epSheetFor = null }) { detail, idx ->
            epSheetFor = null
            epIndex[d.id] = idx
            epLoading[d.id] = true
            feedScope.launch {
                runCatching {
                    streams[d.id] = HuijingApi.hongguoEpisodePlayUrl(detail, detail.episodes[idx])
                    streamErrors.remove(d.id)
                }.onFailure {
                    epLoading[d.id] = false
                    streamErrors[d.id] = it.message ?: "取流失败"
                    HjLog.add("hongguo", "选集取流失败 ${d.name} 第${idx + 1}集 ${it.message}")
                }
            }
        }
    }
    commentFor?.let { d ->
        HgCommentSheet(d, epIndex[d.id] ?: 0) { commentFor = null }
    }
    allSeasonsFor?.let { d ->
        RelatedPage(d, onClose = { allSeasonsFor = null }) { picked ->
            allSeasonsFor = null
            HuijingStore.addHistory(picked.name)
            relatedPlay = picked
            HjLog.add("hongguo", "相关作品点播 ${picked.name} id=${picked.id}")
        }
    }
    relatedPlay?.let { picked ->
        TheatrePlayer(picked) { relatedPlay = null }
    }
    episodeFeedFor?.let { d ->
        DramaEpisodeFeed(d, epIndex[d.id] ?: 0) { pickedEp ->
            epIndex[d.id] = pickedEp
            episodeFeedFor = null
            // 回流时当前集同步：清旧流按新集重取
            streams.remove(d.id); streamErrors.remove(d.id); epLoading[d.id] = true
            feedScope.launch {
                runCatching {
                    val detail = HuijingApi.hongguoDetail(d.id)
                    streams[d.id] = HuijingApi.hongguoEpisodePlayUrl(detail, detail.episodes[pickedEp])
                }.onFailure { streamErrors[d.id] = it.message ?: "取流失败" }
                epLoading[d.id] = false
            }
        }
    }
    }
}

// ---------------- 整剧页（照原生：看全集进整剧，上下滑切当前季集数） ----------------
@Composable
private fun DramaEpisodeFeed(drama: HuijingApi.Drama, initialEp: Int, onClose: (Int) -> Unit) {
    var detail by remember(drama.id) { mutableStateOf<HuijingApi.DramaDetail?>(null) }
    var loading by remember(drama.id) { mutableStateOf(true) }
    var error by remember(drama.id) { mutableStateOf<String?>(null) }
    var reload by remember(drama.id) { mutableStateOf(0) }
    LaunchedEffect(drama.id, reload) {
        loading = true; error = null
        runCatching {
            var d = HuijingApi.hongguoDetail(drama.id)
            // 整剧页点赞/收藏没数字：缓存 detail 无真数时强制重拉一次补真数
            if (d.likeByVid.isEmpty() && d.followedCnt == 0L) {
                d = HuijingApi.hongguoDetail(drama.id, force = true)
                HjLog.add("hongguo", "整剧页重拉真数 like=${d.likeByVid.size} followed=${d.followedCnt}")
            }
            detail = d
        }
            .onFailure {
                error = "整剧加载失败：${it.message ?: ""}\n确认猫包已加载、红果可用，日志在我的→诊断日志"
                HjLog.add("hongguo", "整剧页失败 ${drama.name} ${it.message}")
            }
        loading = false
    }
    val det = detail
    if (loading || error != null || det == null || det.episodes.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            LoadingError(loading, error ?: if (!loading) "暂无集数" else null) { reload++ }
        }
        return
    }
    DramaEpisodeFeedContent(drama, det, initialEp, onClose)
}

@Composable
private fun DramaEpisodeFeedContent(
    drama: HuijingApi.Drama,
    det: HuijingApi.DramaDetail,
    initialEp: Int,
    onClose: (Int) -> Unit,
) {
    val pager = rememberPagerState(
        initialPage = initialEp.coerceIn(0, det.episodes.lastIndex),
        pageCount = { det.episodes.size },
    )
    val players = remember { mutableMapOf<String, DyPlayer>() }
    val streams = remember { mutableStateMapOf<Int, String>() }
    val streamErrors = remember { mutableStateMapOf<Int, String>() }
    val commentTotals = remember { mutableStateMapOf<Int, Long>() }
    var epSheet by remember { mutableStateOf(false) }
    var commentEp by remember { mutableStateOf<Int?>(null) }
    var allSeasons by remember { mutableStateOf(false) }
    var relatedPlay by remember { mutableStateOf<HuijingApi.Drama?>(null) }
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current.findHjActivity()
    fun setEpFullscreen(on: Boolean) {
        val cur = players["ep-${pager.currentPage}"]
        setHjFullscreen(activity, on, "hongguo", cur?.isLandscape ?: true)
    }
    DisposableEffect(Unit) {
        onDispose { if (HuijingStore.dyFullscreen) setEpFullscreen(false) }
    }
    // 整剧页层级返回：相关播放/详情/评论/选集/全屏逐级关，最后回推荐流当前集
    BackHandler {
        when {
            relatedPlay != null -> relatedPlay = null
            allSeasons -> allSeasons = false
            commentEp != null -> commentEp = null
            epSheet -> epSheet = false
            HuijingStore.dyFullscreen -> setEpFullscreen(false)
            else -> onClose(pager.currentPage)
        }
    }
    val fetching = remember { mutableSetOf<Int>() }
    fun fetchEp(idx: Int) {
        if (idx !in det.episodes.indices) return
        if (!streams[idx].isNullOrEmpty() || streamErrors[idx] != null || !fetching.add(idx)) return
        scope.launch {
            runCatching { streams[idx] = HuijingApi.hongguoEpisodePlayUrl(det, det.episodes[idx]) }
                .onFailure {
                    streamErrors[idx] = it.message ?: "取流失败"
                    HjLog.add("hongguo", "整剧页取流失败 第${idx + 1}集 ${it.message}")
                }
            fetching.remove(idx)
        }
    }
    LaunchedEffect(det) {
        snapshotFlow { pager.currentPage }.collect { cur -> fetchEp(cur) }
    }
    LaunchedEffect(det) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            // 停稳切集：只播当前集，预备下一集（预载预算封顶不抢当前，照原生 warm decoder）
            players.forEach { (k, pl) -> pl.setPlaying(k == "ep-$settled") }
            fetchEp(settled + 1)
            players["ep-${settled + 1}"]?.prepare()
            players["ep-${settled - 1}"]?.prepare()
            HjLog.add("hongguo", "整剧页切到第${settled + 1}集/共${det.episodes.size}集")
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().clipToBounds(),
            beyondViewportPageCount = 1,
            pageSpacing = 0.dp,
            key = { det.episodes[it].vid },
            flingBehavior = PagerDefaults.flingBehavior(
                state = pager,
                snapPositionalThreshold = 0.2f,
                snapAnimationSpec = androidx.compose.animation.core.spring(dampingRatio = 1.03f, stiffness = 375f),
            ),
        ) { page ->
            val isCurrent = pager.currentPage == page
            val vid = det.episodes[page].vid
            LaunchedEffect(isCurrent, page) {
                if (isCurrent && commentTotals[page] == null) {
                    commentTotals[page] = det.commentByVid[vid]?.takeIf { it > 0 }
                        ?: runCatching { HuijingApi.hongguoComments(drama.id, vid).total }.getOrDefault(0)
                }
            }
            DramaPlayPage(
                drama = drama, pageKey = "ep-$page", epIndex = page,
                total = det.episodes.size, intro = det.content, episodeFeed = true,
                stream = streams[page] ?: "", playError = streamErrors[page],
                epLoading = false, isCurrent = isCurrent,
                isSettled = { pager.settledPage == page },
                commentCount = commentTotals[page] ?: 0,
                likeCount = det.likeByVid[vid] ?: 0, favCount = det.followedCnt,
                onPlayer = { k, pl -> if (pl == null) players.remove(k) else players[k] = pl },
                onAvatar = { allSeasons = true },
                onComment = { commentEp = page },
                onFullscreen = { on -> setEpFullscreen(on) },
                // 整剧页里看全集条开选集网格（原生选集），点集跳到该集
                onAllEpisodes = { epSheet = true },
                onErrorTap = { epSheet = true },
                // 播完自动翻下一集页；最后一集停住不循环
                onEnded = {
                    if (pager.settledPage == page && page + 1 < det.episodes.size) {
                        HjLog.add("hongguo", "整剧页播完自动下一集 ${page + 1}->${page + 2}")
                        scope.launch { pager.animateScrollToPage(page + 1) }
                    }
                },
            )
        }
        if (epSheet) EpisodeSheet(drama, pager.currentPage, onClose = { epSheet = false }) { _, idx ->
            epSheet = false
            scope.launch { pager.scrollToPage(idx) }
        }
        commentEp?.let { ep -> HgCommentSheet(drama, ep) { commentEp = null } }
        if (allSeasons) RelatedPage(drama, onClose = { allSeasons = false }) { picked ->
            allSeasons = false
            HuijingStore.addHistory(picked.name)
            relatedPlay = picked
        }
        relatedPlay?.let { picked -> TheatrePlayer(picked) { relatedPlay = null } }
    }
}

// ---------------- 红果逐集评论抽屉（只看不互动，猫包 comment 扩展） ----------------
@Composable
private fun HgCommentSheet(drama: HuijingApi.Drama, epIndex: Int, onClose: () -> Unit) {
    var page by remember(drama.id, epIndex) { mutableStateOf<HuijingApi.HgCommentPage?>(null) }
    var loading by remember(drama.id, epIndex) { mutableStateOf(true) }
    var error by remember(drama.id, epIndex) { mutableStateOf<String?>(null) }
    var reload by remember(drama.id, epIndex) { mutableStateOf(0) }
    LaunchedEffect(drama.id, epIndex, reload) {
        loading = true; error = null
        runCatching {
            val detail = HuijingApi.hongguoDetail(drama.id)
            val vid = detail.episodes.getOrNull(epIndex)?.vid ?: error("无当前集")
            page = HuijingApi.hongguoComments(drama.id, vid)
        }.onFailure { error = "评论加载失败：${it.message ?: ""}" }
        loading = false
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { onClose() },
        contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.68f)
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(Color(0xFF16161D)).clickable { }.padding(top = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(page?.let { "${formatCount(it.total)} 条评论 · 第${epIndex + 1}集" } ?: "评论",
                    color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("✕", color = Dim, fontSize = 17.sp, modifier = Modifier.clickable { onClose() }.padding(6.dp))
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                error != null -> Text("${error!!}\n\n点这里重试", color = Dim, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp).clickable { reload++ })
                page == null || page!!.list.isEmpty() -> Text("暂无评论", color = Dim, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                else -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(page!!.list, key = { it.id }) { c ->
                        Row {
                            if (c.avatar.isNotEmpty()) AsyncImage(c.avatar, null,
                                Modifier.size(36.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.author, color = Dim, fontSize = 12.sp)
                                Text(c.content, color = Color.White, fontSize = 14.sp)
                                Text("${c.timeText} · 赞 ${formatCount(c.likeCount)}" +
                                    if (c.replyCount > 0) " · 回复 ${formatCount(c.replyCount)}" else "",
                                    color = Dim, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- 头像点击：全部季分组集数（选集抽屉仍当前季） ----------------
@Composable
private fun AllSeasonsSheet(
    drama: HuijingApi.Drama,
    currentIndex: Int,
    onClose: () -> Unit,
    onPick: (HuijingApi.DramaDetail, Int) -> Unit,
) {
    var detail by remember(drama.id) { mutableStateOf<HuijingApi.DramaDetail?>(null) }
    var loading by remember(drama.id) { mutableStateOf(true) }
    var error by remember(drama.id) { mutableStateOf<String?>(null) }
    var reload by remember(drama.id) { mutableStateOf(0) }
    LaunchedEffect(drama.id, reload) {
        loading = true; error = null
        runCatching { detail = HuijingApi.hongguoDetail(drama.id) }
            .onFailure { error = "全部季加载失败：${it.message ?: ""}"; HjLog.add("hongguo", "全部季失败 ${drama.name} ${it.message}") }
        loading = false
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { onClose() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.78f)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(Color(0xFF16161D)).clickable { }.padding(top = 14.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (drama.pic.isNotEmpty()) AsyncImage(
                    drama.pic, null, Modifier.size(44.dp).clip(CircleShape), contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(drama.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail?.let { "全部 ${it.seasons.size} 季 · 共 ${it.seasons.sumOf { s -> s.episodes.size }} 集" } ?: drama.remark,
                        color = Dim, fontSize = 12.sp)
                }
                Text("✕", color = Dim, fontSize = 17.sp, modifier = Modifier.clickable { onClose() }.padding(6.dp))
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                error != null -> Text("${error!!}\n\n点这里重试", color = Dim, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp).clickable { reload++ })
                detail == null || detail!!.seasons.isEmpty() -> Text("暂无全部季集数", color = Dim, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                else -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    detail!!.seasons.forEach { season ->
                        item(key = "h-${season.flag}") {
                            Text("${season.flag} · ${season.episodes.size}集", color = Color.White,
                                fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(season.episodes.chunked(5), key = { "r-${season.flag}-${it.first().vid}" }) { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { ep ->
                                    val idx = season.episodes.indexOf(ep)
                                    val cur = season.flag == detail!!.flag && idx == currentIndex
                                    Box(
                                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                            .background(if (cur) Accent else Card)
                                            .clickable { onPick(detail!!.copy(flag = season.flag, episodes = season.episodes), idx) }
                                            .padding(vertical = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(ep.name.removePrefix("第").removeSuffix("集").ifEmpty { "${idx + 1}" },
                                            color = if (cur) Color.White else Dim, fontSize = 14.sp,
                                            fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- 头像点击：相关作品页（照 Kimura 参照图，取代海报抽屉） ----------------
@Composable
private fun RelatedPage(drama: HuijingApi.Drama, onClose: () -> Unit, onPick: (HuijingApi.Drama) -> Unit) {
    var detail by remember(drama.id) { mutableStateOf<HuijingApi.DramaDetail?>(null) }
    var related by remember(drama.id) { mutableStateOf<List<HuijingApi.Drama>>(emptyList()) }
    var guess by remember(drama.id) { mutableStateOf<List<HuijingApi.Drama>>(emptyList()) }
    LaunchedEffect(drama.id) {
        runCatching { detail = HuijingApi.hongguoDetail(drama.id) }
            .onFailure { HjLog.add("hongguo", "相关页detail失败 ${drama.name} ${it.message}") }
        related = HuijingApi.hongguoRelated(drama)
        guess = HuijingApi.hongguoGuess(drama.id).filter { it.pic.isNotEmpty() }
    }
    val bg = Color(0xFF26224E); val card = Color(0xFF3A3670)
    DisposableEffect(Unit) {
        HuijingStore.detailOpen = true
        onDispose { HuijingStore.detailOpen = false }
    }
    Column(Modifier.fillMaxSize().background(bg)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 18.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Color.White, fontSize = 26.sp,
                modifier = Modifier.clickable { onClose() }.padding(horizontal = 8.dp))
            Text(drama.name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                // 原生详情头：海报+剧名+热度副标题+播放/热度/追剧数据条+剧情简介+演员
                Row {
                    if (drama.pic.isNotEmpty()) AsyncImage(drama.pic, drama.name,
                        Modifier.width(110.dp).aspectRatio(0.72f).clip(RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        val subs = detail?.subTitles ?: emptyList()
                        if (subs.isNotEmpty()) Text(subs.joinToString(" · "),
                            color = Color(0xFFFFB84D), fontSize = 13.sp,
                            modifier = Modifier.padding(top = 6.dp))
                        val stats = detail?.stats ?: emptyList()
                        if (stats.isNotEmpty()) Row(Modifier.padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            stats.forEach { (label, value) -> Column {
                                Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                            } }
                        }
                    }
                }
                val intro = detail?.content ?: ""
                if (intro.isNotEmpty()) Column(Modifier.padding(top = 14.dp)) {
                    Text("剧情简介", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(intro, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
                        maxLines = 4, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp))
                }
                val celebs = detail?.celebrities ?: emptyList()
                if (celebs.isNotEmpty()) Column(Modifier.padding(top = 14.dp)) {
                    Text("演员", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(celebs) { (name, avatar) -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (avatar.isNotEmpty()) AsyncImage(avatar, name,
                                Modifier.size(52.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                            Text(name, color = Color.White, fontSize = 12.sp, maxLines = 1,
                                modifier = Modifier.padding(top = 4.dp))
                        } }
                    }
                }
            }
            item { Text("相关作品", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            item {
                if (related.isEmpty()) Text("相关作品加载中…", color = Dim, fontSize = 13.sp)
                else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(related) { r ->
                        Column(Modifier.width(104.dp).clickable { onPick(r) }) {
                            Box(Modifier.width(104.dp).aspectRatio(0.72f).clip(RoundedCornerShape(10.dp)).background(card)) {
                                AsyncImage(r.pic, r.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                val badge = Regex("第[0-9一二三四五六七八九十]+季").find(r.name)?.value
                                if (badge != null) Text(badge, color = Color.White, fontSize = 11.sp,
                                    modifier = Modifier.align(Alignment.TopEnd)
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(r.name, color = Color.White, fontSize = 13.sp, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            item { Text("猜你喜欢", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            items(guess.chunked(2)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { g ->
                        Column(Modifier.weight(1f).clickable { onPick(g) }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(0.78f).clip(RoundedCornerShape(12.dp)).background(card)) {
                                AsyncImage(g.pic, g.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(g.name, color = Color.White, fontSize = 13.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// ---------------- 剧场：红果分类网格 ----------------
@Composable
private fun TheatrePane() {
    var playing by remember { mutableStateOf<HuijingApi.Drama?>(null) }
    var cats by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var list by remember { mutableStateOf<List<HuijingApi.Drama>>(emptyList()) }
    var cat by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = playing != null) { playing = null }
    LaunchedEffect(reload) {
        loading = true; error = null
        runCatching {
            val (c, l) = HuijingApi.hongguoHome()
            // 剧场分类固定五项接真数据（猫包红果 class: rank/new/human/comic/ai），
            // home 没回 class 时也不空，点分类走 category 真换列表。
            val fixed = listOf(
                "rank" to "排行榜", "new" to "新剧", "human" to "真人剧",
                "comic" to "漫剧", "ai" to "AI剧",
            )
            // 只留固定五项（home 还回 rank_hot 等榜单项，混进来分类行变九项）
            cats = fixed
            list = l
        }.onFailure {
            HjLog.add("hongguo", "剧场失败 ${it.javaClass.simpleName} ${it.message}")
            error = "剧场加载失败：${it.message ?: ""}\n确认猫包已加载、红果可用，日志在我的→诊断日志"
        }
        if (list.isEmpty() && error == null) error = "剧场暂无短剧海报（猫包红果返回空）\n确认猫包已加载，日志在我的→诊断日志"
        loading = false
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        SearchBar("搜短剧") { kw ->
            scope.launch {
                loading = true; error = null
                if (kw.isBlank()) reload++
                else {
                    runCatching { list = HuijingApi.hongguoSearch(kw); cat = "" }
                        .onFailure { error = "搜索失败：${it.message ?: ""}" }
                    if (list.isEmpty() && error == null) error = "没搜到「$kw」"
                    HjLog.add("hongguo", "剧场搜索 $kw 海报${list.size}")
                }
                loading = false
            }
        }
        if (cats.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(cats) { (id, name) ->
                    Text(
                        name, fontSize = 13.sp,
                        color = if (cat == id) Color.White else Dim,
                        fontWeight = if (cat == id) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (cat == id) Accent else Card)
                            .clickable {
                                cat = id
                                scope.launch {
                                    loading = true; error = null
                                    runCatching { list = HuijingApi.hongguoCategory(id, 1) }
                                        .onFailure { error = "分类加载失败：${it.message ?: ""}" }
                                    if (list.isEmpty() && error == null) error = "该分类暂无海报（猫包红果返回空）"
                                    HjLog.add("hongguo", "剧场分类 $name 海报${list.size}")
                                    loading = false
                                }
                            }.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (loading || error != null) LoadingError(loading, error) { reload++ }
        else LazyVerticalGrid(
            // 横竖列数照 Apple Music 频道网格：竖屏3列，横屏按宽铺满多列
            GridCells.Fixed(
                if (LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) 6 else 3
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(list) { d ->
                Column(Modifier.clickable {
                    HuijingStore.addHistory(d.name)
                    playing = d
                }) {
                    Box {
                        AsyncImage(
                            d.pic, d.name,
                            Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(10.dp))
                                .background(Card),
                            contentScale = ContentScale.Crop,
                        )
                        if (d.remark.isNotEmpty()) Text(
                            d.remark, color = Color.White, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                                .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.55f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(d.name, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    playing?.let { d -> TheatrePlayer(d) { playing = null } }
    }
}

// ---------------- 阅漫 ----------------
@Composable
private fun ComicPane() {
    var list by remember { mutableStateOf<List<HuijingApi.Comic>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) {
        loading = true; error = null
        runCatching { list = HuijingApi.comicList() }
            .onFailure { error = "阅漫加载失败：${it.message ?: ""}（确认猫包已加载、光鸭已登录）" }
        if (list.isEmpty() && error == null) error = "漫画数据源返回空（猫包 /gn-gy 接口未通或光鸭未登录）\n日志在我的→诊断日志，复制发回可定位"
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            "阅漫", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 4.dp),
        )
        if (loading || error != null) LoadingError(loading, error) { reload++ }
        else LazyVerticalGrid(
            GridCells.Fixed(3),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(list) { c ->
                Column(Modifier.clickable { HuijingStore.addHistory(c.name) }) {
                    AsyncImage(
                        c.cover, c.name,
                        Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(10.dp)).background(Card),
                        contentScale = ContentScale.Crop,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(c.name, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------- 听书 ----------------
@Composable
private fun AudioPane() {
    var list by remember { mutableStateOf<List<HuijingApi.Book>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Text(
            "听书", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 14.dp, top = 14.dp),
        )
        SearchBar("搜书名 / 作者") { kw ->
            scope.launch {
                loading = true; error = null
                runCatching { list = HuijingApi.audioSearch(kw) }
                    .onFailure { error = "听书搜索失败：${it.message ?: ""}" }
                loading = false
            }
        }
        when {
            loading -> LoadingError(true, null) {}
            error != null -> LoadingError(false, error) { error = null }
            list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("搜一本想听的书", color = Dim, fontSize = 14.sp)
            }
            else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp)) {
                items(list) { b ->
                    Row(
                        Modifier.fillMaxWidth().clickable { HuijingStore.addHistory(b.name) }
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            b.cover, b.name,
                            Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)).background(Card),
                            contentScale = ContentScale.Crop,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (b.author.isNotEmpty()) Text(b.author, color = Dim, fontSize = 12.sp)
                        }
                        Icon(Icons.Rounded.PlayArrow, "播放", tint = Accent, modifier = Modifier.size(26.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                }
            }
        }
    }
}

// ---------------- 音乐 ----------------
@Composable
private fun MusicPane() {
    var list by remember { mutableStateOf<List<HuijingApi.Track>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<HuijingApi.Track?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val player = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { runCatching { player.release() } } }
    LaunchedEffect(Unit) {
        runCatching { list = HuijingApi.musicSearch("热歌") }
            .onFailure { error = "音乐加载失败：${it.message ?: ""}" }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            "音乐", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 14.dp, top = 14.dp),
        )
        SearchBar("搜歌名、歌手") { kw ->
            scope.launch {
                loading = true; error = null
                runCatching { list = HuijingApi.musicSearch(kw) }
                    .onFailure { error = "搜索失败：${it.message ?: ""}" }
                loading = false
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                loading -> LoadingError(true, null) {}
                error != null -> LoadingError(false, error) { error = null }
                else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp)) {
                    itemsIndexed(list) { i, t ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    runCatching {
                                        val url = HuijingApi.musicResolve(t)
                                        check(url.isNotEmpty()) { "解析不到播放地址（确认猫包 v297+ 已加载）" }
                                        player.reset(); player.setDataSource(url); player.prepare(); player.start()
                                        playing = t; isPlaying = true
                                        HuijingStore.addHistory(t.title)
                                    }.onFailure { error = "播放失败：${it.message ?: ""}" }
                                }
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${i + 1}", color = if (i < 3) Accent else Dim, fontSize = 14.sp, modifier = Modifier.width(28.dp))
                            AsyncImage(
                                t.cover, t.title,
                                Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Card),
                                contentScale = ContentScale.Crop,
                            )
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, color = Dim, fontSize = 12.sp, maxLines = 1)
                            }
                            Icon(
                                if (playing?.id == t.id && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "播放", tint = Accent, modifier = Modifier.size(24.dp),
                            )
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                    }
                }
            }
        }
        playing?.let { t ->
            Row(
                Modifier.fillMaxWidth().background(Card).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(t.cover, t.title, Modifier.size(42.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, color = Color.White, fontSize = 14.sp, maxLines = 1)
                    Text(t.artist, color = Dim, fontSize = 12.sp, maxLines = 1)
                }
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "播放暂停",
                    tint = Color.White, modifier = Modifier.size(30.dp).clickable {
                        if (isPlaying) player.pause() else player.start()
                        isPlaying = !isPlaying
                    },
                )
            }
        }
    }
}

// ---------------- 我的 ----------------
@Composable
private fun MinePane(onSwitchMode: () -> Unit = {}) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Column(Modifier.padding(start = 16.dp, top = 22.dp, bottom = 6.dp)) {
                Box(
                    Modifier.size(58.dp).clip(CircleShape).background(Accent),
                    contentAlignment = Alignment.Center,
                ) { Text("汇", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(10.dp))
                Text("汇璟", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("刷剧 · 阅听 · 音乐", color = Dim, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Text("切换模式", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onSwitchMode() })
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf("历史" to HuijingStore.history.size, "收藏" to HuijingStore.favorites.size).forEach { (name, n) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Card)
                            .padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("$n", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(name, color = Dim, fontSize = 12.sp)
                    }
                }
            }
        }
        item { DyLoginSection() }
        item { LogSection() }
        item {
            Text(
                "观看历史", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 6.dp),
            )
        }
        if (HuijingStore.history.isEmpty()) item {
            Text("还没有历史", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp, bottom = 12.dp))
        } else items(HuijingStore.history) { title ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Icon(
                    if (HuijingStore.favorites.contains(title)) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    "收藏", tint = if (HuijingStore.favorites.contains(title)) Color(0xFFFFC53D) else Dim,
                    modifier = Modifier.size(22.dp).clickable { HuijingStore.toggleFavorite(title) },
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        }
        item {
            Text(
                "我的收藏", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 6.dp),
            )
        }
        if (HuijingStore.favorites.isEmpty()) item {
            Text("还没有收藏", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp))
        } else items(HuijingStore.favorites) { title ->
            Text(
                title, color = Color.White, fontSize = 14.sp, maxLines = 1,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        }
    }
}


@Composable
private fun DyLoginSection() {
    var msg by remember { mutableStateOf<String?>(null) }
    var official by remember { mutableStateOf(false) }
    BackHandler(enabled = official) { official = false }
    LaunchedEffect(Unit) { HuijingStore.loadCats() }
    if (official) {
        Box(Modifier.fillMaxWidth().height(640.dp).clip(RoundedCornerShape(12.dp))) {
            DyOfficialLogin(
                onDone = { official = false; msg = "官方登录成功，登录态只存本机" },
                onClose = { official = false },
            )
        }
        Spacer(Modifier.height(10.dp))
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp)).background(Card).padding(16.dp),
    ) {
        Text("抖音登录", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (HuijingStore.dyCookie.isNotEmpty()) "已登录，登录态只存本机" else "官方页登录：短信验证码 / 扫码 / 滑块都在抖音官方页完成，只收 cookie 存本机",
            color = Dim, fontSize = 12.sp,
        )
        Spacer(Modifier.height(12.dp))
        if (HuijingStore.dyCookie.isNotEmpty()) {
            Text(
                "退出登录", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent)
                    .clickable { HuijingStore.updateDyCookie(""); clearDouyinCookies(); msg = "已退出，登录态已清除" }
                    .padding(horizontal = 22.dp, vertical = 9.dp),
            )
        } else {
            Text(
                "官方登录（短信 / 扫码）", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Accent)
                    .clickable { official = true }.padding(vertical = 12.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        msg?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = Dim, fontSize = 13.sp)
        }
    }
}


@Composable
private fun LogSection() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = open) { open = false }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp)).background(Card).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("诊断日志", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("抖音 feed/登录/拦截全程记录，已脱敏不含 cookie", color = Dim, fontSize = 12.sp)
            }
            Text(
                if (open) "收起" else "查看", color = Accent, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { open = !open },
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "复制日志", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent).clickable {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("huijing-log", HjLog.text()))
                    msg = "已复制 ${HjLog.lines.size} 条，粘贴发回即可"
                }.padding(horizontal = 20.dp, vertical = 9.dp),
            )
            Text(
                "导出/分享", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Bg).clickable {
                    runCatching {
                        val f = java.io.File(context.getExternalFilesDir(null), "huijing-log.txt")
                        f.writeText(HjLog.text())
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "汇璟诊断日志")
                            putExtra(Intent.EXTRA_TEXT, HjLog.text())
                        }
                        context.startActivity(Intent.createChooser(send, "导出汇璟日志"))
                        msg = "已导出到 ${f.absolutePath}"
                    }.onFailure { msg = "导出失败：${it.message}" }
                }.padding(horizontal = 20.dp, vertical = 9.dp),
            )
            Text(
                "清空", color = Dim, fontSize = 14.sp,
                modifier = Modifier.clickable { HjLog.lines.clear(); msg = "日志已清空" }
                    .padding(horizontal = 8.dp, vertical = 9.dp),
            )
        }
        msg?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Dim, fontSize = 12.sp) }
        if (open) {
            Spacer(Modifier.height(10.dp))
            if (HjLog.lines.isEmpty()) Text("暂无日志，先去抖音页刷一次", color = Dim, fontSize = 12.sp)
            HjLog.lines.take(80).forEach { line ->
                Text(line, color = Dim, fontSize = 11.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

/** 评论抽屉：真实评论列表，cursor 分页下滑加载更多、去重；拉不到明确报错可重试，不 stub。 */
@Composable
private fun DyCommentSheet(video: HuijingApi.DyVideo, onClose: () -> Unit) {
    var comments by remember(video.id) { mutableStateOf<List<HuijingApi.DyComment>>(emptyList()) }
    var loading by remember(video.id) { mutableStateOf(true) }
    var error by remember(video.id) { mutableStateOf<String?>(null) }
    var cursor by remember(video.id) { mutableStateOf(0L) }
    var hasMore by remember(video.id) { mutableStateOf(false) }
    var source by remember(video.id) { mutableStateOf("") }
    var loadingMore by remember(video.id) { mutableStateOf(false) }
    var loadMoreError by remember(video.id) { mutableStateOf<String?>(null) }
    var webCursor by remember(video.id) { mutableStateOf<Long?>(null) }
    var reload by remember(video.id) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    fun appendPage(page: HuijingApi.DyCommentPage) {
        val seen = comments.map { it.id.ifEmpty { "${it.author}|${it.text}|${it.timeText}" } }.toHashSet()
        val fresh = page.comments.filter {
            seen.add(it.id.ifEmpty { "${it.author}|${it.text}|${it.timeText}" })
        }
        comments = comments + fresh
        cursor = page.cursor
        // 整页全是重复也停，避免游标原地打转反复拉
        hasMore = page.hasMore && fresh.isNotEmpty()
        source = page.source
        HjLog.add("dycomment", "评论入列 来源=${page.source} 本页${page.comments.size} 新增${fresh.size} " +
            "累计${comments.size} next=${page.cursor} hasMore=$hasMore")
    }

    fun loadMore(force: Boolean = false) {
        if (loading || loadingMore || !hasMore || source.isEmpty()) return
        if (loadMoreError != null && !force) return
        loadingMore = true; loadMoreError = null
        if (source == "webview") {
            webCursor = cursor
        } else {
            scope.launch {
                val page = runCatching { HuijingApi.douyinComments(video.id, cursor, source) }
                    .onFailure { HjLog.add("dycomment", "续拉评论失败 cursor=$cursor ${it.message}") }
                    .getOrNull()
                if (page != null) appendPage(page)
                else loadMoreError = "加载失败，点这里重试"
                loadingMore = false
            }
        }
    }

    LaunchedEffect(video.id, reload) {
        loading = true; error = null
        val page = runCatching { HuijingApi.douyinComments(video.id) }
            .onFailure { HjLog.add("dycomment", "拉评论失败 ${it.message}") }
            .getOrNull()
        if (page != null) {
            appendPage(page); loading = false
        } else {
            webCursor = 0L
        }
    }
    // 滑到底部附近自动续拉
    LaunchedEffect(listState, comments.size, hasMore, loadingMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last -> if (last >= comments.size - 3) loadMore() }
    }
    Box(Modifier.fillMaxSize()) {
        webCursor?.let { wc ->
            DyWebCommentLoader(
                awemeId = video.id,
                cursor = wc,
                onComments = { page ->
                    appendPage(page)
                    loading = false; loadingMore = false; webCursor = null
                },
                onError = { msg ->
                    if (comments.isEmpty()) error = msg else loadMoreError = "加载失败，点这里重试"
                    loading = false; loadingMore = false; webCursor = null
                },
            )
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { onClose() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(0.68f)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(Color(0xFF16161D)).clickable { }.padding(top = 14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (video.commentCount > 0) "${formatCount(video.commentCount)} 条评论" else "评论",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text("✕", color = Dim, fontSize = 17.sp, modifier = Modifier.clickable { onClose() }.padding(6.dp))
                }
                Spacer(Modifier.height(8.dp))
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                    error != null -> Text(
                        "${error!!}\n\n点这里重试", color = Dim, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                            .clickable { reload++ },
                    )
                    comments.isEmpty() -> Text(
                        "暂无评论", color = Dim, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                    else -> LazyColumn(
                        Modifier.fillMaxSize(), state = listState,
                        contentPadding = PaddingValues(bottom = 20.dp),
                    ) {
                        items(comments) { c ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF333333)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (c.avatar.isNotEmpty()) AsyncImage(
                                        c.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(c.author, color = Dim, fontSize = 12.sp)
                                    Spacer(Modifier.height(3.dp))
                                    Text(c.text, color = Color.White, fontSize = 14.sp)
                                    if (c.timeText.isNotEmpty()) {
                                        Spacer(Modifier.height(3.dp))
                                        Text(c.timeText, color = Dim, fontSize = 11.sp)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Rounded.FavoriteBorder, "赞", tint = Dim,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Text(formatCount(c.likeCount), color = Dim, fontSize = 11.sp)
                                }
                            }
                        }
                        item {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    loadingMore -> Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            color = Accent, modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Text("加载中…", color = Dim, fontSize = 12.sp)
                                    }
                                    loadMoreError != null -> Text(
                                        loadMoreError!!, color = Accent, fontSize = 13.sp,
                                        modifier = Modifier.clickable { loadMore(force = true) }.padding(8.dp),
                                    )
                                    !hasMore -> Text("没有更多了", color = Dim, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- 红果选集抽屉（照聚多星 cn-eps：深色抽屉+集数网格，插件内播放不跳详情） ----------------
@Composable
private fun EpisodeSheet(
    drama: HuijingApi.Drama,
    currentIndex: Int,
    onClose: () -> Unit,
    onPick: (HuijingApi.DramaDetail, Int) -> Unit,
) {
    var detail by remember(drama.id) { mutableStateOf<HuijingApi.DramaDetail?>(null) }
    var loading by remember(drama.id) { mutableStateOf(true) }
    var error by remember(drama.id) { mutableStateOf<String?>(null) }
    var reload by remember(drama.id) { mutableStateOf(0) }
    LaunchedEffect(drama.id, reload) {
        loading = true; error = null
        runCatching { detail = HuijingApi.hongguoDetail(drama.id) }
            .onFailure {
                error = "选集加载失败：${it.message ?: ""}\n确认猫包已加载、红果可用，日志在我的→诊断日志"
                HjLog.add("hongguo", "选集失败 ${drama.name} ${it.message}")
            }
        loading = false
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { onClose() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.68f)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(Color(0xFF16161D)).clickable { }.padding(top = 14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        drama.name, color = Color.White, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        detail?.let { "共 ${it.episodes.size} 集 · 正在播放第 ${currentIndex + 1} 集" }
                            ?: drama.remark,
                        color = Dim, fontSize = 12.sp,
                    )
                }
                Text("✕", color = Dim, fontSize = 17.sp, modifier = Modifier.clickable { onClose() }.padding(6.dp))
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
                error != null -> Text(
                    "${error!!}\n\n点这里重试", color = Dim, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                        .clickable { reload++ },
                )
                detail == null || detail!!.episodes.isEmpty() -> Text(
                    "暂无集数", color = Dim, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                )
                else -> DramaEpisodeGrid(detail!!.episodes.map { it.name }, currentIndex) { idx -> onPick(detail!!, idx) }
            }
        }
    }
}

// ---------------- 剧场点海报播放：与抖音/红果共用同一播放界面（DramaFeed），不再分开写 ----------------
@Composable
private fun TheatrePlayer(drama: HuijingApi.Drama, onBack: () -> Unit) {
    // 播放页上面返回去掉（Kimura 定）：返回靠侧滑/系统返回逐级退回剧场。
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        DramaFeed(listOf(drama))
    }
}
