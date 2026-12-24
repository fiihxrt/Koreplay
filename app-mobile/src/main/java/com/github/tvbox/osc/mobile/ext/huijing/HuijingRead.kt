package com.github.tvbox.osc.mobile.ext.huijing

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.MyLocation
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
import androidx.compose.ui.graphics.asImageBitmap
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
                        HjComicCard(source, c) {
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
                    comicCover = detail.cover.ifBlank { comic.cover },
                    comicIntro = detail.intro,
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
private fun HjComicCard(source: HjComicSource, comic: HjComic, onClick: () -> Unit) {
    Column(Modifier.clickable { onClick() }) {
        Box {
            HjComicImage(
                source, comic.cover, comic.name,
                Modifier.fillMaxWidth().aspectRatio(3f / 4f)
                    .clip(RoundedCornerShape(11.dp)),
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
                            HjComicImage(
                                source, d.cover.ifBlank { comic.cover }, d.name,
                                Modifier.width(104.dp).aspectRatio(3f / 4f)
                                    .clip(RoundedCornerShape(11.dp)),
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

// 阅读器照参照视频全抄（ce 目录 / e2 四模式 / 3d 自动滚动 / d8 浏览设置，
// 1080x2400 抽帧量测）：悬浮毛玻璃上栏高 49dp 边距 8dp 圆钮 35dp 标题 15sp 跑马灯；
// 下栏高约 130dp 三行（细进度滑杆/上一章·页码·下一章/下载·模式·滚动·设置）。
// 点中间出上栏（漫画模式双栏同出），上栏齿轮（画廊/九宫格/翻页才有）出下栏；
// 模式钮轮换 画廊→九宫格→翻页→漫画 + Toast「已切换到X模式」。
// 目录抽屉/自动滚动/浏览设置三子面板从底部滑出替换下栏，顶部拖拽横条。
// 图片带源 Referer/UA 头加载（防盗链），失败自动换无 Referer 重试，再失败出重试钮。

private enum class HjReaderMode(val label: String) {
    GALLERY("画廊"), GRID("九宫格"), PAGE("翻页"), COMIC("漫画");

    fun next(): HjReaderMode = when (this) {
        GALLERY -> GRID; GRID -> PAGE; PAGE -> COMIC; COMIC -> GALLERY
    }
}

private enum class HjReaderPanel { NONE, DIRECTORY, AUTO_SCROLL, BROWSE, PALETTE }

private fun hjComicReferer(source: HjComicSource): String = when (source) {
    HjComicSource.MXS -> "https://www.jjmh.top/"
    HjComicSource.COPY -> "https://www.copymanga.site/"
    HjComicSource.GUAZI -> "https://www.guazimanhua.com/"
    HjComicSource.BAOZI -> "https://cn.webmota.com/"
    HjComicSource.WNACG -> "https://www.wnacg.com/"
    HjComicSource.SQMH -> "https://sqmh.net/"
}

private const val HJ_COMIC_UA =
    "Mozilla/5.0 (Linux; Android 14; Redmi K70) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

/** 漫画图：HttpURLConnection 带 Referer/UA 下载解码（与章节接口同一网络栈，
 *  不走 Coil/Ktor——真机瓜子图 Coil 一直转圈不出图），磁盘缓存 + 降采样，
 *  失败换无 Referer 重试一次，再失败点按重试。 */
private suspend fun hjLoadComicBitmap(
    context: android.content.Context,
    source: HjComicSource,
    url: String,
    maxDim: Int,
    withReferer: Boolean,
): android.graphics.Bitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val key = java.security.MessageDigest.getInstance("MD5")
        .digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
    val cacheFile = java.io.File(
        java.io.File(context.cacheDir, "huijing-comic-img").apply { mkdirs() }, key
    )
    val bytes: ByteArray = if (withReferer && cacheFile.exists() && cacheFile.length() > 0) {
        cacheFile.readBytes()
    } else {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 15000; conn.readTimeout = 30000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", HJ_COMIC_UA)
        if (withReferer) conn.setRequestProperty("Referer", hjComicReferer(source))
        conn.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        val code = conn.responseCode
        if (code !in 200..299) {
            HjLog.add("comic", "图片 HTTP $code ${url.substringBefore('?')}")
            return@withContext null
        }
        val data = conn.inputStream.use { it.readBytes() }
        // 只缓存能解码的图，防盗链 HTML/截断响应毒化缓存后重试永远读坏缓存
        val probe = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size, probe)
        if (probe.outWidth <= 0 || probe.outHeight <= 0) {
            HjLog.add("comic", "图片非图片响应 len=${data.size} ${url.substringBefore('?')}")
            return@withContext null
        }
        runCatching { cacheFile.writeBytes(data) }
        data
    }
    if (bytes.isEmpty()) return@withContext null
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        runCatching { cacheFile.delete() }
        return@withContext null
    }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

@Composable
private fun HjComicImage(
    source: HjComicSource,
    url: String,
    desc: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth,
    showState: Boolean = false,
    maxDim: Int = 1080,
    fitAspect: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var attempt by remember(url) { mutableStateOf(0) }
    var bitmap by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url, attempt) {
        if (url.isBlank()) { failed = true; return@LaunchedEffect }
        failed = false
        val bmp = runCatching {
            hjLoadComicBitmap(context, source, url, maxDim, withReferer = attempt == 0)
        }.getOrNull()
        if (bmp != null) {
            bitmap = bmp
        } else if (attempt == 0) {
            HjLog.add("comic", "图片失败换无Referer重试 ${url.substringBefore('?')}")
            attempt = 1
        } else {
            failed = true
        }
    }
    val bmp0 = bitmap
    val sized = if (fitAspect && bmp0 != null && bmp0.height > 0) {
        modifier.aspectRatio(bmp0.width.toFloat() / bmp0.height.toFloat())
    } else modifier
    Box(sized.background(HjReadCard), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bmp.asImageBitmap(), desc,
                Modifier.fillMaxSize(), contentScale = contentScale,
            )
        } else if (failed) {
            Text(
                "图片加载失败\n点按重试", color = HjReadDim, fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable { attempt = 0 }.padding(16.dp),
            )
        } else if (showState) {
            CircularProgressIndicator(color = HjReadAccent, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun HjComicReaderPane(
    source: HjComicSource,
    comicId: String,
    comicName: String,
    comicCover: String,
    comicIntro: String,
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
    var mode by remember { mutableStateOf(HjReaderMode.COMIC) }
    var topVisible by remember { mutableStateOf(true) }
    var bottomVisible by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(HjReaderPanel.NONE) }
    var toast by remember { mutableStateOf<String?>(null) }
    var brightness by remember { mutableStateOf(0f) }
    var warm by remember { mutableStateOf(false) }
    var autoRunning by remember { mutableStateOf(false) }
    var autoSpeed by remember { mutableStateOf(50) } // 0-200 默认50（视频实测）
    var pageDirection by remember { mutableStateOf(1) } // 0左右 1上下（视频选中上下）
    var dividerHeight by remember { mutableStateOf("全屏") }
    var downloadState by remember { mutableStateOf<String?>(null) }
    var currentPage by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        pageCount = { maxOf(1, images.size) }
    )
    val landscape = HjReadLandscape
    val favorite = HuijingStore.favorites.contains(comicName)

    BackHandler {
        when {
            panel != HjReaderPanel.NONE -> panel = HjReaderPanel.NONE
            else -> onClose()
        }
    }

    LaunchedEffect(source, comicId, chapter.id, reload) {
        loading = true; error = null; images = emptyList(); downloadState = null
        currentPage = 0
        try {
            images = HjComicApi.chapterImages(source, comicId, chapter.id)
            HjLog.add("comic", "阅读「${chapter.title}」图片 ${images.size} 张 首图=${images.firstOrNull()?.substringBefore('?')}")
            if (images.isEmpty()) error = "本章图片为空（数据源返回空）"
            // 不能在这里 scrollToItem/scrollToPage：loading 时列表/pager 未组合，
            // scroll 挂起等布局永远等不到，loading=false 到不了（真机不出图死锁根因）
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HjLog.add("comic", "章节图片失败 ${e.javaClass.simpleName} ${e.message}")
            error = "本章加载失败：${e.message ?: e.javaClass.simpleName}\n日志在我的→诊断日志"
        }
        loading = false
    }

    // 加载完内容已组合后再归位到第 1 页
    LaunchedEffect(chapter.id, loading) {
        if (!loading && error == null && images.isNotEmpty()) {
            listState.scrollToItem(0)
            pagerState.scrollToPage(0)
        }
    }

    // 页码同步：漫画竖滚看首个可见项，画廊/翻页看 pager
    LaunchedEffect(listState.firstVisibleItemIndex, mode) {
        if (mode == HjReaderMode.COMIC && images.isNotEmpty()) {
            currentPage = listState.firstVisibleItemIndex.coerceIn(0, images.lastIndex)
        }
    }
    LaunchedEffect(pagerState.currentPage, mode) {
        if ((mode == HjReaderMode.GALLERY || mode == HjReaderMode.PAGE) && images.isNotEmpty()) {
            currentPage = pagerState.currentPage.coerceIn(0, images.lastIndex)
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) { kotlinx.coroutines.delay(2000); toast = null }
    }

    // 自动滚动：关面板/隐栏不停止（视频实测），到底停
    LaunchedEffect(autoRunning, autoSpeed, images.size, mode) {
        if (!autoRunning || mode != HjReaderMode.COMIC) return@LaunchedEffect
        while (autoRunning) {
            val moved = listState.scrollByCompat(autoSpeed * 0.06f)
            if (!moved && autoSpeed > 0) { autoRunning = false; break }
            kotlinx.coroutines.delay(16)
        }
    }

    fun jumpToPage(p: Int) {
        if (images.isEmpty()) return
        val target = p.coerceIn(0, images.lastIndex)
        currentPage = target
        scope.launch {
            when (mode) {
                HjReaderMode.COMIC -> listState.scrollToItem(target)
                HjReaderMode.GALLERY, HjReaderMode.PAGE -> pagerState.scrollToPage(target)
                HjReaderMode.GRID -> {}
            }
        }
    }

    fun switchMode() {
        val next = mode.next()
        mode = next
        toast = "已切换到${next.label}模式"
        topVisible = true
        bottomVisible = next != HjReaderMode.GRID
        panel = HjReaderPanel.NONE
        scope.launch {
            when (next) {
                HjReaderMode.COMIC -> listState.scrollToItem(currentPage)
                HjReaderMode.GALLERY, HjReaderMode.PAGE -> pagerState.scrollToPage(currentPage)
                HjReaderMode.GRID -> {}
            }
        }
    }

    fun tapMiddle() {
        if (panel != HjReaderPanel.NONE) { panel = HjReaderPanel.NONE; return }
        if (topVisible || bottomVisible) {
            topVisible = false; bottomVisible = false
        } else {
            topVisible = true
            // 漫画模式上栏无齿轮，点中间双栏同出；其它模式点上栏齿轮出下栏
            bottomVisible = mode == HjReaderMode.COMIC
        }
    }

    fun downloadChapters(targets: List<Int>) {
        if (downloadState?.startsWith("下载中") == true) return
        scope.launch {
            var doneChapters = 0
            for (ci in targets) {
                val ch = chapters[ci]
                downloadState = "下载中 ${ch.title}"
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val urls = if (ci == index && images.isNotEmpty()) images
                        else HjComicApi.chapterImages(source, comicId, ch.id)
                        val dir = java.io.File(
                            context.getExternalFilesDir(null),
                            "huijing-comic/$comicName/${ch.title}",
                        )
                        dir.mkdirs()
                        var n = 0
                        urls.forEachIndexed { i, url ->
                            runCatching {
                                val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                                conn.connectTimeout = 15000; conn.readTimeout = 30000
                                conn.setRequestProperty("User-Agent", HJ_COMIC_UA)
                                conn.setRequestProperty("Referer", hjComicReferer(source))
                                conn.inputStream.use { input ->
                                    java.io.File(dir, "%03d.jpg".format(i + 1)).outputStream().use {
                                        input.copyTo(it)
                                    }
                                }
                                n++
                            }
                            downloadState = "下载中 ${ch.title} $n/${urls.size}"
                        }
                        n
                    }.getOrDefault(0)
                }
                if (ok > 0) doneChapters++
            }
            downloadState = "已下载 $doneChapters/${targets.size} 章到 huijing-comic/$comicName"
            HjLog.add("comic", downloadState ?: "")
        }
    }

    val tapModifier = Modifier.pointerInput(mode) {
        detectTapGestures { offset ->
            val cx = offset.x in size.width * 0.25f..size.width * 0.75f
            val cy = offset.y in size.height * 0.30f..size.height * 0.70f
            if (cx && cy) tapMiddle()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (loading || error != null) {
            HjReadLoadingError(loading, error) { reload++ }
        } else when (mode) {
            HjReaderMode.COMIC -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().then(tapModifier),
            ) {
                items(images.size, key = { it }) { i ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        HjComicImage(
                            source, images[i], "${chapter.title} 第${i + 1}页",
                            Modifier.widthIn(max = if (landscape) 720.dp else 4096.dp)
                                .fillMaxWidth().heightIn(min = 320.dp),
                            contentScale = ContentScale.FillWidth,
                            showState = true,
                            fitAspect = true,
                        )
                    }
                }
            }
            HjReaderMode.GALLERY -> Box(Modifier.fillMaxSize()) {
                androidx.compose.foundation.pager.HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize().padding(bottom = 92.dp).then(tapModifier),
                ) { i ->
                    HjComicImage(
                        source, images[i], "第${i + 1}页",
                        Modifier.fillMaxSize(), ContentScale.Fit, showState = true,
                    )
                }
                // 底部缩略图条：当前页描边，其余压暗，点按换页
                val thumbState = rememberLazyListState()
                LaunchedEffect(currentPage) { thumbState.animateScrollToItem(currentPage) }
                LazyRow(
                    state = thumbState,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(images.size, key = { it }) { i ->
                        HjComicImage(
                            source, images[i], null,
                            Modifier.size(width = 54.dp, height = 72.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    if (i == currentPage) 2.dp else 0.dp,
                                    if (i == currentPage) Color(0xFFBFD9FF) else Color.Transparent,
                                    RoundedCornerShape(6.dp),
                                )
                                .clickable { jumpToPage(i) },
                            contentScale = ContentScale.Crop, maxDim = 216,
                        )
                    }
                }
            }
            HjReaderMode.GRID -> LazyVerticalGrid(
                GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize().padding(top = 66.dp).then(tapModifier),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(images.size, key = { it }) { i ->
                    Box {
                        HjComicImage(
                            source, images[i], "第${i + 1}页",
                            Modifier.fillMaxWidth().aspectRatio(1.08f)
                                .border(
                                    if (i == currentPage) 2.dp else 0.dp,
                                    if (i == currentPage) Color(0xFFBFD9FF) else Color.Transparent,
                                )
                                .clickable {
                                    currentPage = i
                                    mode = HjReaderMode.COMIC
                                    topVisible = true; bottomVisible = true
                                    scope.launch { listState.scrollToItem(i) }
                                },
                            contentScale = ContentScale.Crop,
                        )
                        if (i != currentPage) {
                            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
                        }
                    }
                }
            }
            HjReaderMode.PAGE -> {
                if (pageDirection == 0) {
                    androidx.compose.foundation.pager.HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize().then(tapModifier),
                    ) { i ->
                        HjComicImage(
                            source, images[i], "第${i + 1}页",
                            Modifier.fillMaxSize(), ContentScale.Fit, showState = true,
                        )
                    }
                } else {
                    androidx.compose.foundation.pager.VerticalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize().then(tapModifier),
                    ) { i ->
                        HjComicImage(
                            source, images[i], "第${i + 1}页",
                            Modifier.fillMaxSize(), ContentScale.Fit, showState = true,
                        )
                    }
                }
            }
        }
        if (brightness > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = brightness)))
        if (warm) Box(Modifier.fillMaxSize().background(Color(0xFFFF9A3C).copy(alpha = 0.12f)))

        // 上栏：目录 + 标题跑马灯 + 调色 +（非漫画模式）齿轮 + 星标
        AnimatedVisibility(
            visible = topVisible || loading || error != null,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
                    .height(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF2A2A33).copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HjReaderCircleBtn(Icons.AutoMirrored.Rounded.FormatListBulleted, "目录") {
                    panel = if (panel == HjReaderPanel.DIRECTORY) HjReaderPanel.NONE
                    else HjReaderPanel.DIRECTORY
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "$comicName · ${chapter.title}", color = Color.White, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                        .basicMarquee(
                            iterations = Int.MAX_VALUE, velocity = 30.dp,
                        ),
                )
                Spacer(Modifier.width(6.dp))
                HjReaderCircleBtn(Icons.Rounded.Palette, "调色") {
                    panel = if (panel == HjReaderPanel.PALETTE) HjReaderPanel.NONE
                    else HjReaderPanel.PALETTE
                }
                if (mode != HjReaderMode.COMIC) {
                    Spacer(Modifier.width(6.dp))
                    HjReaderCircleBtn(Icons.Rounded.Settings, "设置") {
                        bottomVisible = !bottomVisible
                        if (!bottomVisible) panel = HjReaderPanel.NONE
                    }
                }
                Spacer(Modifier.width(6.dp))
                HjReaderCircleBtn(
                    if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, "收藏",
                    tint = if (favorite) Color(0xFFFFB02E) else Color.White,
                ) { HuijingStore.toggleFavorite(comicName) }
            }
        }

        // 下栏主面板 / 子面板（互斥，子面板替换下栏位置）
        val showBottom = (bottomVisible || loading || error != null) &&
            panel != HjReaderPanel.DIRECTORY && panel != HjReaderPanel.AUTO_SCROLL &&
            panel != HjReaderPanel.BROWSE
        AnimatedVisibility(
            visible = showBottom,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF2A2A33).copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                HjReaderThinSlider(
                    value = currentPage.toFloat(),
                    max = maxOf(0, images.size - 1).toFloat(),
                ) { jumpToPage(it.toInt()) }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val hasPrev = index > 0
                    val hasNext = index < chapters.lastIndex
                    Text(
                        "上一章", fontSize = 14.sp,
                        color = if (hasPrev) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.width(76.dp).height(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .clickable(enabled = hasPrev) { onIndexChange(index - 1) }
                            .padding(vertical = 8.dp),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        if (images.isEmpty()) "0/0" else "${currentPage + 1}/${images.size}",
                        color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
                    )
                    Text(
                        "下一章", fontSize = 14.sp,
                        color = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.width(76.dp).height(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .clickable(enabled = hasNext) { onIndexChange(index + 1) }
                            .padding(vertical = 8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
                downloadState?.let {
                    Text(
                        it, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    HjReaderTool(Icons.Rounded.Download, "下载") { downloadChapters(listOf(index)) }
                    HjReaderTool(Icons.Rounded.BarChart, mode.label) { switchMode() }
                    HjReaderTool(
                        Icons.Rounded.Speed, "滚动",
                        tint = if (autoRunning) HjReadAccent else Color.White,
                    ) { panel = HjReaderPanel.AUTO_SCROLL }
                    HjReaderTool(Icons.Rounded.Settings, "设置") { panel = HjReaderPanel.BROWSE }
                }
            }
        }

        // 模式切换 Toast
        toast?.let {
            Text(
                it, color = Color(0xFF1A1A22), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 150.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Color.White)
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            )
        }

        when (panel) {
            HjReaderPanel.DIRECTORY -> HjReaderDirectory(
                source = source, comicName = comicName, comicCover = comicCover,
                comicIntro = comicIntro, chapters = chapters, index = index,
                modifier = Modifier.align(Alignment.BottomCenter),
                onPick = { i ->
                    panel = HjReaderPanel.NONE
                    if (i != index) onIndexChange(i)
                },
                onDownload = { targets -> downloadChapters(targets) },
            )
            HjReaderPanel.AUTO_SCROLL -> HjReaderSheet(
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Text(
                    "自动滚动", color = Color.White, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("速度", color = HjReadDim, fontSize = 13.sp)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        HjReaderThinSlider(autoSpeed.toFloat(), 200f) {
                            autoSpeed = it.toInt().coerceIn(0, 200)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("$autoSpeed", color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (autoRunning) "暂停" else "开始", fontSize = 14.sp, color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.4f))
                            .clickable {
                                if (!autoRunning && mode != HjReaderMode.COMIC) {
                                    mode = HjReaderMode.COMIC
                                    scope.launch { listState.scrollToItem(currentPage) }
                                }
                                autoRunning = !autoRunning
                            }.padding(vertical = 11.dp),
                    )
                    Text(
                        "关闭", fontSize = 14.sp, color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.4f))
                            .clickable { panel = HjReaderPanel.NONE }
                            .padding(vertical = 11.dp),
                    )
                }
            }
            HjReaderPanel.BROWSE -> HjReaderSheet(
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Text(
                    "浏览设置", color = Color.White, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                Text("翻页方向", color = HjReadDim, fontSize = 12.5.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(0 to "← 左右 →", 1 to "↑ 上下 ↓").forEach { (v, label) ->
                        val on = pageDirection == v
                        Text(
                            label, fontSize = 14.sp, textAlign = TextAlign.Center,
                            color = if (on) Color(0xFF9FC2FF) else Color.White,
                            modifier = Modifier.weight(1f).height(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) Color(0xFF2C3E5E) else Color.Black.copy(alpha = 0.4f))
                                .border(
                                    1.dp,
                                    if (on) Color(0xFF5B8DEF) else Color.Transparent,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable { pageDirection = v }
                                .padding(vertical = 11.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("分界图高度", color = HjReadDim, fontSize = 12.5.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "分界图高度：$dividerHeight", fontSize = 14.sp, color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.4f))
                        .clickable {
                            dividerHeight = when (dividerHeight) {
                                "全屏" -> "半屏"; "半屏" -> "关闭"; else -> "全屏"
                            }
                        }.padding(vertical = 11.dp),
                )
            }
            HjReaderPanel.PALETTE -> Column(
                Modifier.align(Alignment.TopEnd).padding(top = 66.dp, end = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF2A2A33).copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("调色", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("压暗", color = HjReadDim, fontSize = 13.sp)
                HjReaderThinSlider(brightness * 100f, 70f) { brightness = it / 100f }
                Spacer(Modifier.height(8.dp))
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
            HjReaderPanel.NONE -> {}
        }
    }
}

/** 底部子面板外壳：毛玻璃 + 顶部拖拽横条（视频三子面板同形态）。 */
@Composable
private fun HjReaderSheet(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF2A2A33).copy(alpha = 0.88f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp)
                .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.35f))
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/** 细滑杆：轨道 3dp + 白滑块 12dp（参照视频；Material Slider 默认太粗）。 */
@Composable
private fun HjReaderThinSlider(value: Float, max: Float, onChange: (Float) -> Unit) {
    val fraction = if (max <= 0f) 0f else (value / max).coerceIn(0f, 1f)
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxWidth().height(28.dp)
            .pointerInput(max) {
                detectTapGestures { offset ->
                    if (max > 0f) onChange((offset.x / size.width).coerceIn(0f, 1f) * max)
                }
            }
            .pointerInput(max) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (max > 0f) onChange((change.position.x / size.width).coerceIn(0f, 1f) * max)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.25f))
        )
        Box(
            Modifier.fillMaxWidth(fraction).height(3.dp).clip(RoundedCornerShape(50))
                .background(Color.White)
        )
        val thumbX = (maxWidth - 14.dp) * fraction
        Box(
            Modifier.padding(start = thumbX).size(14.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(Color.White)
        )
    }
}

/** 目录抽屉：目录/详情双页签 + 搜索 + 定位/排序/下载多选 + 章节卡片列表。 */
@Composable
private fun HjReaderDirectory(
    source: HjComicSource,
    comicName: String,
    comicCover: String,
    comicIntro: String,
    chapters: List<HjChapter>,
    index: Int,
    modifier: Modifier = Modifier,
    onPick: (Int) -> Unit,
    onDownload: (List<Int>) -> Unit,
) {
    var tab by remember { mutableStateOf(0) } // 0目录 1详情
    var query by remember { mutableStateOf("") }
    var reversed by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val dirState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val shown = remember(chapters, query, reversed) {
        val indexed = chapters.withIndex().filter {
            query.isBlank() || it.value.title.contains(query.trim(), ignoreCase = true)
        }
        if (reversed) indexed.reversed() else indexed
    }
    HjReaderSheet(modifier) {
        if (selecting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "选择章节（已选${selected.size}章）", color = Color.White, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                Text(
                    "取消", fontSize = 13.5.sp, color = Color.White,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.4f))
                        .clickable { selecting = false; selected = emptySet() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "下载", fontSize = 13.5.sp, color = Color(0xFF1A1A22),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFBFD9FF))
                        .clickable(enabled = selected.isNotEmpty()) {
                            onDownload(selected.sorted())
                            selecting = false; selected = emptySet()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        } else {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.35f)).padding(4.dp),
            ) {
                listOf("目录", "详情").forEachIndexed { i, label ->
                    Text(
                        label, fontSize = 14.sp, textAlign = TextAlign.Center,
                        color = if (tab == i) Color(0xFF1A1A22) else HjReadDim,
                        fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                            .background(if (tab == i) Color(0xFFE8E8EE) else Color.Transparent)
                            .clickable { tab = i }.padding(vertical = 8.dp),
                    )
                }
            }
            if (tab == 0) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).height(38.dp)
                            .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.35f))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = HjReadDim,
                            modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text("搜索章节...", color = HjReadDim, fontSize = 13.5.sp)
                            }
                            BasicTextField(
                                query, { query = it }, singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                                cursorBrush = SolidColor(HjReadAccent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    HjReaderCircleBtn(Icons.Rounded.MyLocation, "定位当前章") {
                        val pos = shown.indexOfFirst { it.index == index }
                        if (pos >= 0) scope.launch { dirState.animateScrollToItem(pos) }
                    }
                    Spacer(Modifier.width(8.dp))
                    HjReaderCircleBtn(Icons.Rounded.SwapVert, "排序") { reversed = !reversed }
                    Spacer(Modifier.width(8.dp))
                    HjReaderCircleBtn(Icons.Rounded.Download, "下载多选") { selecting = true }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (tab == 1 && !selecting) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                HjComicImage(
                    source, comicCover, comicName,
                    Modifier.width(92.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(11.dp)),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f)) {
                    Text(comicName, color = Color.White, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("共 ${chapters.size} 章 · 来源 ${source.label}",
                        color = HjReadDim, fontSize = 12.5.sp)
                }
            }
            if (comicIntro.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    comicIntro, color = HjReadDesc, fontSize = 13.5.sp, lineHeight = 22.sp,
                    modifier = Modifier.heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        } else {
            LazyColumn(
                state = dirState,
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(shown.size, key = { shown[it].index }) { pos ->
                    val (origIndex, ch) = shown[pos]
                    val isCurrent = origIndex == index
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                1.dp,
                                if (isCurrent) Color.White else Color.White.copy(alpha = 0.14f),
                                RoundedCornerShape(10.dp),
                            )
                            .background(
                                if (isCurrent) Color.White.copy(alpha = 0.10f)
                                else Color.Transparent
                            )
                            .clickable {
                                if (selecting) {
                                    selected = if (origIndex in selected) selected - origIndex
                                    else selected + origIndex
                                } else onPick(origIndex)
                            }
                            .padding(horizontal = 14.dp, vertical = if (selecting) 16.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (selecting) {
                            Box(
                                Modifier.size(18.dp).clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (origIndex in selected) Color(0xFFBFD9FF)
                                        else Color.Transparent
                                    )
                                    .border(
                                        1.5.dp, Color.White.copy(alpha = 0.6f),
                                        RoundedCornerShape(4.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (origIndex in selected) {
                                    Text("✓", color = Color(0xFF1A1A22), fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(
                            ch.title, fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isCurrent) Color.White else HjReadDim,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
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
        Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color.Black.copy(alpha = 0.35f)).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(21.dp))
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
        Spacer(Modifier.height(3.dp))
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
