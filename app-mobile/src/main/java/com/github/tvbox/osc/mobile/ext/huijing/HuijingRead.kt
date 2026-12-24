package com.github.tvbox.osc.mobile.ext.huijing

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// 聚多星 v0.4.5 阅听/漫画视觉参数（Go so 内 CSS 实测）：
// --bg #0a0a0e、--card #1c1c25、--dim #9a9aa8、--line rgba(255,255,255,.08)、
// --fq-accent #ff5a3c；HuijingScreen 的 Bg/Card/Dim/Accent/Line 是 private 不可见，
// 故自带同值前缀色（Accent 用漫画 fq-accent，不用刷剧 #ff2b54）。
private val HjReadBg = Color(0xFF0A0A0E)
private val HjReadCard = Color(0xFF1C1C25)
private val HjReadLine = Color(0x14FFFFFF)
private val HjReadDim = Color(0xFF9A9AA8)
private val HjReadAccent = Color(0xFFFF5A3C)
private val HjReadDesc = Color(0xFFC9C9D4) // cn-ddesc

private val HjReadLandscape: Boolean
    @Composable get() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

// ---------------- 漫画 ----------------

/**
 * 漫画页：cn-searchbar 搜索 + 6 源 chips + cn-grid 网格（竖 3 列 / 横 6 列），
 * 点卡进详情（cn-d* + chap-* 章节目录），点章进阅读器，BackHandler 逐级退。
 * 数据走同 package 的 HjComicApi（另一路提供）。
 */
@Composable
fun HjComicPane() {
    var source by remember { mutableStateOf(HjComicSource.entries.first()) }
    var query by remember { mutableStateOf("") }
    var submittedKw by remember { mutableStateOf<String?>(null) } // null=首页推荐
    var list by remember { mutableStateOf<List<HjComic>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var openComic by remember { mutableStateOf<HjComic?>(null) }
    var openDetail by remember { mutableStateOf<HjComicDetail?>(null) }
    var readerIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(readerIndex) { HuijingStore.comicReaderOpen = readerIndex != null }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { HuijingStore.comicReaderOpen = false } }

    LaunchedEffect(source, submittedKw, reload) {
        loading = true; error = null
        try {
            val kw = submittedKw
            list = if (kw.isNullOrBlank()) HjComicApi.home(source) else HjComicApi.search(source, kw)
            HjLog.add("comic", "${source.label} ${if (kw.isNullOrBlank()) "首页" else "搜索「$kw」"} 返回 ${list.size} 部")
            if (list.isEmpty()) {
                error = if (kw.isNullOrBlank()) "${source.label}暂无漫画（数据源返回空）"
                else "${source.label}没搜到「$kw」"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HjLog.add("comic", "${source.label} 加载失败 ${e.javaClass.simpleName} ${e.message}")
            error = "${source.label}加载失败：${e.message ?: e.javaClass.simpleName}\n日志在我的→诊断日志"
        }
        loading = false
    }

    Box(Modifier.fillMaxSize().background(HjReadBg)) {
        Column(Modifier.fillMaxSize()) {
            // cn-searchbar：gap 9、圆角 19（高 38）
            HjReadSearchBar(
                hint = "搜漫画名 / 作者",
                query = query,
                onQueryChange = { query = it },
                onSubmit = { submittedKw = query.trim().ifBlank { null } },
                onClear = { query = ""; submittedKw = null },
            )
            // 6 源切换 chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(HjComicSource.entries) { s ->
                    val on = s == source
                    Text(
                        s.label, fontSize = 13.sp,
                        color = if (on) Color.White else HjReadDim,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) HjReadAccent else HjReadCard)
                            .border(1.dp, if (on) HjReadAccent else HjReadLine, RoundedCornerShape(50))
                            .clickable {
                                if (s != source) {
                                    source = s; query = ""; submittedKw = null
                                    openComic = null; openDetail = null; readerIndex = null
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            // cn-sec-head：标题 18/800 + 副 12.5 muted，padding 0 14、margin-bottom 11
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    submittedKw?.let { "「$it」" } ?: "${source.label}推荐",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!loading && error == null) Text(
                    "${list.size} 部", color = HjReadDim, fontSize = 12.5.sp,
                )
            }
            Spacer(Modifier.height(11.dp))
            if (loading || error != null) {
                HjReadLoadingError(loading, error) { reload++ }
            } else {
                // cn-grid：3 列（横屏 6 列）、gap 16/11、padding 14/12/4
                LazyVerticalGrid(
                    GridCells.Fixed(if (HjReadLandscape) 6 else 3),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 3.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(list, key = { it.id }) { c ->
                        HjComicCard(c) {
                            openComic = c; openDetail = null; readerIndex = null
                        }
                    }
                }
            }
        }

        // 详情页覆盖网格；阅读器再覆盖详情。BackHandler 后组合先触发，逐级退。
        openComic?.let { comic ->
            HjComicDetailPane(
                source = source,
                comic = comic,
                backEnabled = readerIndex == null,
                onLoaded = { openDetail = it },
                onOpenChapter = { idx -> readerIndex = idx },
                onClose = { openComic = null; openDetail = null },
            )
            val detail = openDetail
            val idx = readerIndex
            if (detail != null && idx != null && detail.chapters.isNotEmpty()) {
                HjComicReaderPane(
                    source = source,
                    comicId = comic.id,
                    comicName = detail.name.ifBlank { comic.name },
                    chapters = detail.chapters,
                    index = idx.coerceIn(0, detail.chapters.lastIndex),
                    onIndexChange = { readerIndex = it },
                    onClose = { readerIndex = null },
                )
            }
        }
    }
}

// cn-card：cn-poster 3/4 圆角 11 + cn-card-title 13.5/600 + cn-card-sub 11.5 muted
@Composable
private fun HjComicCard(comic: HjComic, onClick: () -> Unit) {
    Column(Modifier.clickable { onClick() }) {
        Box {
            AsyncImage(
                comic.cover, comic.name,
                Modifier.fillMaxWidth().aspectRatio(3f / 4f)
                    .clip(RoundedCornerShape(11.dp)).background(HjReadCard),
                contentScale = ContentScale.Crop,
            )
            if (comic.latest.isNotBlank()) Text(
                comic.latest, color = Color.White, fontSize = 11.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                    .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            comic.name, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            comic.author.ifBlank { comic.latest }.ifBlank { " " },
            color = HjReadDim, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// 详情：cn-dbody 16 + cn-dhead gap14（封面 104 宽 3/4）+ cn-dtitle 20/800 +
// cn-dmeta 13/1.65 muted + cn-ddesc 14/1.75 + chap-head/chap-search 章节目录
@Composable
private fun HjComicDetailPane(
    source: HjComicSource,
    comic: HjComic,
    backEnabled: Boolean,
    onLoaded: (HjComicDetail) -> Unit,
    onOpenChapter: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var detail by remember(comic.id) { mutableStateOf<HjComicDetail?>(null) }
    var loading by remember(comic.id) { mutableStateOf(true) }
    var error by remember(comic.id) { mutableStateOf<String?>(null) }
    var reload by remember(comic.id) { mutableStateOf(0) }
    var chapQuery by remember(comic.id) { mutableStateOf("") }
    var reversed by remember(comic.id) { mutableStateOf(false) }
    var introExpanded by remember(comic.id) { mutableStateOf(false) }

    BackHandler(enabled = backEnabled) { onClose() }

    LaunchedEffect(source, comic.id, reload) {
        loading = true; error = null
        try {
            val d = HjComicApi.detail(source, comic.id)
            detail = d; onLoaded(d)
            HjLog.add("comic", "详情「${d.name}」章节 ${d.chapters.size}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HjLog.add("comic", "详情失败 ${e.javaClass.simpleName} ${e.message}")
            error = "详情加载失败：${e.message ?: e.javaClass.simpleName}\n日志在我的→诊断日志"
        }
        loading = false
    }

    Box(Modifier.fillMaxSize().background(HjReadBg), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxSize().widthIn(max = 840.dp)) {
            // 顶栏：返回 + 剧名
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onClose() }
                        .padding(10.dp).size(22.dp),
                )
                Text(
                    detail?.name?.ifBlank { comic.name } ?: comic.name,
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (loading || error != null) {
                HjReadLoadingError(loading, error) { reload++ }
                return@Column
            }
            val d = detail ?: return@Column
            // 过滤/倒序后仍带原始下标，点章进阅读器的上一章/下一章按原顺序走
            val shown = remember(d.chapters, chapQuery, reversed) {
                val indexed = d.chapters.withIndex().filter {
                    chapQuery.isBlank() || it.value.title.contains(chapQuery.trim(), ignoreCase = true)
                }
                if (reversed) indexed.reversed() else indexed
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 26.dp),
            ) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        // cn-dhead
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            AsyncImage(
                                d.cover.ifBlank { comic.cover }, d.name,
                                Modifier.width(104.dp).aspectRatio(3f / 4f)
                                    .clip(RoundedCornerShape(11.dp)).background(HjReadCard),
                                contentScale = ContentScale.Crop,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    d.name.ifBlank { comic.name }, color = Color.White,
                                    fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 26.sp,
                                )
                                Spacer(Modifier.height(5.dp))
                                val meta = listOf(
                                    comic.author.takeIf { it.isNotBlank() }?.let { "作者：$it" },
                                    comic.latest.takeIf { it.isNotBlank() }?.let { "更新：$it" },
                                    "来源：${source.label}",
                                    "共 ${d.chapters.size} 章",
                                ).filterNotNull().joinToString("\n")
                                Text(meta, color = HjReadDim, fontSize = 13.sp, lineHeight = 21.5.sp)
                            }
                        }
                        // cn-ddesc + cn-ddesc-toggle
                        if (d.intro.isNotBlank()) {
                            Spacer(Modifier.height(15.dp))
                            Text(
                                d.intro, color = HjReadDesc, fontSize = 14.sp, lineHeight = 24.5.sp,
                                maxLines = if (introExpanded) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (d.intro.length > 120) Text(
                                if (introExpanded) "收起" else "展开",
                                color = HjReadAccent, fontSize = 13.5.sp,
                                modifier = Modifier.clickable { introExpanded = !introExpanded }
                                    .padding(vertical = 5.dp),
                            )
                        }
                        // chap-head：章节目录 + 章数，右侧正/倒序
                        Spacer(Modifier.height(20.dp))
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "章节目录", color = Color.White, fontSize = 16.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("${d.chapters.size} 章", color = HjReadDim, fontSize = 12.5.sp)
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (reversed) "倒序" else "正序",
                                color = HjReadAccent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .clickable { reversed = !reversed }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        // chap-search：圆角 22、card 底、line 边、内边距 0 8 0 14
                        HjChapSearchField(chapQuery) { chapQuery = it }
                        Spacer(Modifier.height(6.dp))
                    }
                }
                if (shown.isEmpty()) {
                    item {
                        // chap-empty：muted 居中、padding 34/16、14/1.7
                        Text(
                            if (d.chapters.isEmpty()) "暂无章节" else "没搜到「${chapQuery.trim()}」",
                            color = HjReadDim, fontSize = 14.sp, lineHeight = 23.8.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 34.dp),
                        )
                    }
                } else {
                    items(shown, key = { it.value.id }) { (origIndex, chapter) ->
                        Column {
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpenChapter(origIndex) }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${origIndex + 1}", color = HjReadDim, fontSize = 12.5.sp,
                                    modifier = Modifier.width(40.dp),
                                )
                                Text(
                                    chapter.title, color = Color.White, fontSize = 14.5.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Box(
                                Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp)
                                    .background(HjReadLine),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HjChapSearchField(query: String, onQueryChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(40.dp)
            .clip(RoundedCornerShape(22.dp)).background(HjReadCard)
            .border(1.dp, HjReadLine, RoundedCornerShape(22.dp))
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = HjReadDim, modifier = Modifier.size(16.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("搜章节", color = HjReadDim, fontSize = 13.5.sp)
            BasicTextField(
                query, onQueryChange, singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                cursorBrush = SolidColor(HjReadAccent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) Icon(
            Icons.Rounded.Close, "清除", tint = HjReadDim,
            modifier = Modifier.clip(RoundedCornerShape(50))
                .clickable { onQueryChange("") }.padding(4.dp).size(16.dp),
        )
    }
}

// 阅读器照聚多星截图抄（Kimura 截图 workspace/user/files/1001494746_3_9a6b.jpg）：
// 顶栏毛玻璃胶囊（目录圆钮+漫画名·章节+调色+收藏），底栏毛玻璃面板
// （进度滑杆、上一章/页码/下一章、下载/漫画/滚动/设置四钮）。
// 毛玻璃照聚多星 CSS backdrop-filter blur(14px) saturate(1.4)+边框 rgba(255,255,255,.16)，
// Compose 无 backdrop blur，用半透明灰+白边近似同形态。点中间出上下栏，竖滚全图。
@Composable
private fun HjComicReaderPane(
    source: HjComicSource,
    comicId: String,
    comicName: String,
    chapters: List<HjChapter>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val chapter = chapters[index]
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var images by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var barsVisible by remember { mutableStateOf(true) }
    var showDirectory by remember { mutableStateOf(false) }
    var showPalette by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var brightness by remember { mutableStateOf(0f) } // 0原图，>0压暗
    var warm by remember { mutableStateOf(false) }
    var autoScroll by remember { mutableStateOf(false) }
    var scrollSpeed by remember { mutableStateOf(1) } // 1慢2中3快
    var downloadState by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val page by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }
    val landscape = HjReadLandscape
    val favorite = HuijingStore.favorites.contains(comicName)

    BackHandler {
        when {
            showDirectory -> showDirectory = false
            showPalette -> showPalette = false
            showSettings -> showSettings = false
            else -> onClose()
        }
    }

    LaunchedEffect(source, comicId, chapter.id, reload) {
        loading = true; error = null; images = emptyList(); downloadState = null
        try {
            images = HjComicApi.chapterImages(source, comicId, chapter.id)
            HjLog.add("comic", "阅读「${chapter.title}」图片 ${images.size} 张")
            if (images.isEmpty()) error = "本章图片为空（数据源返回空）"
            listState.scrollToItem(0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HjLog.add("comic", "章节图片失败 ${e.javaClass.simpleName} ${e.message}")
            error = "本章加载失败：${e.message ?: e.javaClass.simpleName}\n日志在我的→诊断日志"
        }
        loading = false
    }

    // 滚动：自动竖滚，速度三档，到底停
    LaunchedEffect(autoScroll, scrollSpeed, images.size) {
        if (!autoScroll) return@LaunchedEffect
        while (autoScroll) {
            val step = when (scrollSpeed) { 1 -> 2f; 2 -> 5f; else -> 10f }
            val moved = listState.scrollByCompat(step)
            if (!moved) { autoScroll = false; break }
            kotlinx.coroutines.delay(16)
        }
    }

    fun downloadChapter() {
        if (images.isEmpty() || downloadState?.startsWith("下载中") == true) return
        downloadState = "下载中 0/${images.size}"
        scope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(
                        context.getExternalFilesDir(null), "huijing-comic/$comicName/${chapter.title}"
                    )
                    dir.mkdirs()
                    var ok = 0
                    images.forEachIndexed { i, url ->
                        runCatching {
                            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                            conn.connectTimeout = 15000; conn.readTimeout = 30000
                            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                            conn.inputStream.use { input ->
                                java.io.File(dir, "%03d.jpg".format(i + 1)).outputStream().use {
                                    input.copyTo(it)
                                }
                            }
                            ok++
                        }
                        downloadState = "下载中 $ok/${images.size}"
                    }
                    ok to dir.absolutePath
                }
            }
            downloadState = result.fold(
                onSuccess = { (ok, path) -> "已下载 $ok/${images.size} 页到 $path" },
                onFailure = { "下载失败：${it.message ?: ""}" },
            )
            HjLog.add("comic", downloadState ?: "")
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (loading || error != null) {
            HjReadLoadingError(loading, error) { reload++ }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val cx = offset.x in size.width * 0.25f..size.width * 0.75f
                        val cy = offset.y in size.height * 0.30f..size.height * 0.70f
                        if (cx && cy) barsVisible = !barsVisible
                    }
                },
            ) {
                items(images.size, key = { it }) { i ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AsyncImage(
                            images[i], "${chapter.title} 第${i + 1}页",
                            Modifier.widthIn(max = if (landscape) 720.dp else 4096.dp)
                                .fillMaxWidth().heightIn(min = 240.dp)
                                .background(HjReadCard),
                            contentScale = ContentScale.FillWidth,
                        )
                    }
                }
            }
            // 调色：压暗/暖色罩层
            if (brightness > 0f) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = brightness)))
            }
            if (warm) {
                Box(Modifier.fillMaxSize().background(Color(0xFFFF9A3C).copy(alpha = 0.12f)))
            }
        }

        val showBars = barsVisible || loading || error != null
        // 顶栏毛玻璃胶囊：目录 + 漫画名·章节 + 调色 + 收藏
        AnimatedVisibility(
            visible = showBars,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFF3A3A42).copy(alpha = 0.55f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp))
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HjReaderCircleBtn(Icons.AutoMirrored.Rounded.FormatListBulleted, "目录") {
                    showDirectory = true
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "$comicName · ${chapter.title}", color = Color.White, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                HjReaderCircleBtn(Icons.Rounded.Palette, "调色") { showPalette = !showPalette }
                Spacer(Modifier.width(8.dp))
                HjReaderCircleBtn(
                    if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, "收藏",
                    tint = if (favorite) Color(0xFFFFB02E) else Color.White,
                ) { HuijingStore.toggleFavorite(comicName) }
            }
        }

        // 底栏毛玻璃面板：进度 + 上一章/页码/下一章 + 下载/漫画/滚动/设置
        AnimatedVisibility(
            visible = showBars,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF3A3A42).copy(alpha = 0.55f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                androidx.compose.material3.Slider(
                    value = if (images.isEmpty()) 0f else (page - 1).toFloat(),
                    onValueChange = { v ->
                        if (images.isNotEmpty()) scope.launch {
                            listState.scrollToItem(v.toInt().coerceIn(0, images.lastIndex))
                        }
                    },
                    valueRange = 0f..maxOf(1, images.size - 1).toFloat(),
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White.copy(alpha = 0.85f),
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                    ),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val hasPrev = index > 0
                    val hasNext = index < chapters.lastIndex
                    Text(
                        "上一章", fontSize = 15.sp,
                        color = if (hasPrev) Color.White else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .clickable(enabled = hasPrev) { onIndexChange(index - 1) }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                    )
                    Text(
                        if (images.isEmpty()) "0/0" else "$page/${images.size}",
                        color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp,
                    )
                    Text(
                        "下一章", fontSize = 15.sp,
                        color = if (hasNext) Color.White else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .clickable(enabled = hasNext) { onIndexChange(index + 1) }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                    )
                }
                downloadState?.let {
                    Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    HjReaderTool(Icons.Rounded.Download, "下载") { downloadChapter() }
                    HjReaderTool(Icons.Rounded.BarChart, "漫画") { onClose() }
                    HjReaderTool(
                        Icons.Rounded.Speed, if (autoScroll) "停止" else "滚动",
                        tint = if (autoScroll) HjReadAccent else Color.White,
                    ) { autoScroll = !autoScroll }
                    HjReaderTool(Icons.Rounded.Settings, "设置") { showSettings = !showSettings }
                }
            }
        }

        // 目录抽屉
        if (showDirectory) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                .clickable { showDirectory = false }) {
                Column(
                    Modifier.align(Alignment.CenterStart).fillMaxWidth(0.78f).fillMaxSize()
                        .background(HjReadBg).clickable(enabled = false) {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text("$comicName · 目录", color = Color.White, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(chapters.size, key = { it }) { i ->
                            Text(
                                chapters[i].title, fontSize = 15.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (i == index) HjReadAccent else Color.White,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    showDirectory = false
                                    if (i != index) onIndexChange(i)
                                }.padding(vertical = 12.dp),
                            )
                            Box(Modifier.fillMaxWidth().height(0.7.dp).background(HjReadLine))
                        }
                    }
                }
            }
        }

        // 调色面板
        if (showPalette) {
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = 76.dp, end = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF2A2A33).copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("调色", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("压暗", color = HjReadDim, fontSize = 13.sp)
                androidx.compose.material3.Slider(
                    value = brightness, onValueChange = { brightness = it },
                    valueRange = 0f..0.7f, modifier = Modifier.width(200.dp),
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = Color.White, activeTrackColor = HjReadAccent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                    ),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("暖色护眼", color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.weight(1f))
                    Text(
                        if (warm) "开" else "关", fontSize = 14.sp,
                        color = if (warm) Color.White else HjReadDim,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (warm) HjReadAccent else HjReadCard)
                            .clickable { warm = !warm }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 设置面板
        if (showSettings) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(bottom = 190.dp, end = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF2A2A33).copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("设置", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("滚动速度", color = HjReadDim, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "慢", 2 to "中", 3 to "快").forEach { (v, label) ->
                        Text(
                            label, fontSize = 14.sp,
                            color = if (scrollSpeed == v) Color.White else HjReadDim,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(if (scrollSpeed == v) HjReadAccent else HjReadCard)
                                .clickable { scrollSpeed = v }
                                .padding(horizontal = 18.dp, vertical = 7.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("第 ${index + 1} / ${chapters.size} 章 · 共 ${images.size} 页",
                    color = HjReadDim, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun HjReaderCircleBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color.Black.copy(alpha = 0.35f)).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun HjReaderTool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable { onClick() }.padding(horizontal = 14.dp, vertical = 2.dp),
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint.copy(alpha = 0.9f), fontSize = 12.sp)
    }
}

private suspend fun androidx.compose.foundation.lazy.LazyListState.scrollByCompat(px: Float): Boolean =
    scrollBy(px) != 0f


// ---------------- 阅读 ----------------

/**
 * 阅读页：照聚多星阅听形态（cn-searchbar + cn-sec 书架/推荐）。
 * 阅读数据源（番茄小说接口）未接通：只出明确空态，不摆假书、不假装搜到。
 */
@Composable
fun HjReadPane() {
    var query by remember { mutableStateOf("") }
    var searchedKw by remember { mutableStateOf<String?>(null) }
    val landscape = HjReadLandscape

    Column(Modifier.fillMaxSize().background(HjReadBg)) {
        HjReadSearchBar(
            hint = "搜书名 / 作者",
            query = query,
            onQueryChange = { query = it },
            onSubmit = { searchedKw = query.trim().ifBlank { null } },
            onClear = { query = ""; searchedKw = null },
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp),
        ) {
            searchedKw?.let { kw ->
                HjReadEmptyCard(
                    title = "「$kw」",
                    body = "阅读数据源未接通（番茄小说接口待适配），暂时搜不到书，不显示假结果。\n先看漫画 / 听书。",
                )
                Spacer(Modifier.height(20.dp))
            }
            if (landscape) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(Modifier.weight(1f)) { HjReadShelfSection() }
                    Column(Modifier.weight(1f)) { HjReadRecommendSection() }
                }
            } else {
                Column(Modifier.padding(horizontal = 14.dp)) {
                    HjReadShelfSection()
                    Spacer(Modifier.height(20.dp)) // cn-sec margin-top 20
                    HjReadRecommendSection()
                }
            }
        }
    }
}

@Composable
private fun HjReadShelfSection() {
    HjReadSectionTitle("书架", "0 本")
    Spacer(Modifier.height(11.dp))
    HjReadEmptyCard(
        title = "书架为空",
        body = "阅读数据源未接通（番茄小说接口待适配），接通后收藏的书会出现在这里。",
        horizontalPadding = 0.dp,
    )
}

@Composable
private fun HjReadRecommendSection() {
    HjReadSectionTitle("推荐", null)
    Spacer(Modifier.height(11.dp))
    HjReadEmptyCard(
        title = "暂无推荐",
        body = "阅读数据源未接通（番茄小说接口待适配），不摆假书充数。",
        horizontalPadding = 0.dp,
    )
}

// cn-sec-head + cn-sec-title 18/800 + cn-sec-sub 12.5 muted
@Composable
private fun HjReadSectionTitle(title: String, sub: String?) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
        if (sub != null) Text(sub, color = HjReadDim, fontSize = 12.5.sp)
    }
}

@Composable
private fun HjReadEmptyCard(
    title: String,
    body: String,
    horizontalPadding: androidx.compose.ui.unit.Dp = 14.dp,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = horizontalPadding)
            .clip(RoundedCornerShape(11.dp)).background(HjReadCard)
            .border(1.dp, HjReadLine, RoundedCornerShape(11.dp))
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = Color.White, fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            body, color = HjReadDim, fontSize = 14.sp, lineHeight = 23.8.sp,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------- 共用 ----------------

// cn-searchbar：gap 9、padding 2/0/10（横向 12 由本组件补，与 cn-grid 对齐）；
// 输入框圆角 19 高 38、card 底 line 边，右侧 accent 搜索钮。
@Composable
private fun HjReadSearchBar(
    hint: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            Modifier.weight(1f).height(38.dp)
                .clip(RoundedCornerShape(19.dp)).background(HjReadCard)
                .border(1.dp, HjReadLine, RoundedCornerShape(19.dp))
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = HjReadDim, modifier = Modifier.size(16.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(hint, color = HjReadDim, fontSize = 14.sp)
                BasicTextField(
                    query, onQueryChange, singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(HjReadAccent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSubmit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) Icon(
                Icons.Rounded.Close, "清除", tint = HjReadDim,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .clickable { onClear() }.padding(4.dp).size(16.dp),
            )
        }
        Text(
            "搜索", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(19.dp)).background(HjReadAccent)
                .clickable { keyboard?.hide(); onSubmit() }
                .padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun HjReadLoadingError(loading: Boolean, error: String?, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(color = HjReadAccent)
            error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    error, color = HjReadDim, fontSize = 14.sp, lineHeight = 23.8.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "重试", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(HjReadAccent)
                        .clickable { onRetry() }.padding(horizontal = 28.dp, vertical = 9.dp),
                )
            }
        }
    }
}
