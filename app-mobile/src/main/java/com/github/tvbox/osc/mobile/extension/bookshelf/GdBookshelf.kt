package com.github.tvbox.osc.mobile.extension.bookshelf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.mobile.ui.image.picSampleRequest
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * GD 书架：照上游 Koreplay ReadingBookshelf3D（AGPL-3.0）原样搬的实体实木书架，
 * GD小说/GD漫画/GD听书三插件共用。书只放加入书架的，历史不在这里。
 * 全屏棕墙、书立胡桃木层板只露书脊（竖排书名四种装帧），点书脊旋出正面真封面，
 * 顶部返回+书架/画廊页签+计数+搜索+管理，底部铭牌大书名+进度+左右箭头+继续按钮。
 */
data class GdShelfItem(
    val key: String,
    val title: String,
    val cover: String = "",
    val author: String = "",
    val meta: String = "",
)

enum class GdShelfDomain(val label: String, val countTitle: String, val openLabel: String) {
    Novel("小说", "藏书", "开始阅读"),
    Comic("漫画", "追漫书架", "继续追漫"),
    Audio("听书", "听书书架", "开始收听"),
    // 音架：照听书唱片架一模一样，里面是点喜欢收藏的歌曲/歌单/专辑
    Music("音乐", "音架", "开始播放"),
}

/** 音架标题原样（歌名/歌单名不做书名净化）。 */
internal fun cleanMusicTitle(raw: String): String = raw.trim()

/** 音架侧脊歌手/创建者：有就显（含合唱多歌手），没歌手/占位/与名相同不显。 */
internal fun cleanMusicAuthor(author: String, title: String = ""): String {
    val clean = author.trim().trim('【', '】', '[', ']', '·', '|', '丨', ' ')
    val placeholders = setOf("", "未知", "未知歌手", "佚名", "无", "暂无", "-", "—", "…", "...")
    if (clean in placeholders) return ""
    if (title.isNotBlank() && clean == title.trim()) return ""
    return clean
}

/** 书名显示净化：只去广告/营销后缀/站源名类杂质，作者章节简介原样不动。 */
internal fun cleanShelfTitle(raw: String): String {
    var clean = raw.trim()
    // 《雪中悍刀行》电视剧在线全文免费阅读完整版 -> 雪中悍刀行
    Regex("^《([^》]{1,40})》").find(clean)?.let { clean = it.groupValues[1].trim() }
    clean = clean.replace(Regex("^【[^】]*(免费|全本|完结|连载|更新|最新章节)[^】]*】"), "").trim()
    clean = clean.replace(Regex("^\\[[^\\]]*(免费|全本|完结|连载|更新)[^\\]]*\\]"), "").trim()
    val marketing = listOf("多人有声剧", "有声剧", "都市修真", "玄幻小说", "最新章节", "全文阅读", "免费阅读", "在线阅读")
    for (sep in listOf("丨", "|", "｜")) {
        val idx = clean.indexOf(sep)
        if (idx > 0) {
            val tail = clean.substring(idx + 1)
            if (marketing.any { tail.contains(it) }) clean = clean.substring(0, idx).trim()
        }
    }
    // 无分隔符营销尾巴：电视剧/在线/全文/免费/阅读/完整版/全集/完结版等连缀后缀
    clean = clean.replace(
        Regex("(电视剧|电视|在线|全文|免费|阅读|完整版|全集|完结版|最新章节|小说|漫画版|有声剧|广播剧|TXT|txt|下载|无弹窗|笔趣阁)+$"), ""
    ).trim()
    val sourceNames = listOf("神漫画", "鸭鸭漫画", "笔趣阁", "明智屋", "顶点小说", "努努书坊", "笔下文学", "喜马拉雅")
    for (name in sourceNames) {
        clean = clean.removeSuffix("·$name").removeSuffix("-$name").removeSuffix(" $name").trim()
    }
    return clean.ifBlank { raw.trim() }
}

/** 书脊作者净化：没作者信息就不显示，不拿省略号/占位/站源名凑。 */
internal fun cleanShelfAuthor(author: String, title: String = ""): String {
    var clean = author.trim().removePrefix("作者：").removePrefix("作者:").trim()
    clean = clean.trim('【', '】', '[', ']', '·', '|', '丨', ' ')
    val placeholders = setOf("", "未知", "未知作者", "佚名", "无", "暂无", "无作者", "-", "—", "…", "...", "作者")
    val sourceNames = setOf(
        "神漫画", "鸭鸭漫画", "瓜子", "拷贝", "漫小肆", "包子", "绅士",
        "笔下文学", "笔趣阁", "明智屋", "顶点小说", "努努书坊",
        "喜马拉雅", "酷我", "懒人", "红叶书斋",
    )
    if (clean in placeholders || clean in sourceNames) return ""
    if (title.isNotBlank() && clean == title.trim()) return ""
    // 听书侧脊不要长作者串：制作方/出品方/多方拼接不是干净作者，没干净作者就不显。
    val makerWords = listOf("文化", "传媒", "工作室", "出品", "制作", "网络", "科技", "有限", "公司", "平台", "音频", "演播", "主播", "声娱", "听书", "FM", "CV")
    if (clean.contains('&') || clean.contains('＆') || clean.contains('/') || clean.contains('、')) return ""
    if (makerWords.any { clean.contains(it) }) return ""
    if (clean.length > 10) return ""
    return clean
}

/** 底部只留状态（如「未开始」）：作者段去掉，没状态整行不显示。 */
internal fun shelfStatusOnly(meta: String, author: String, title: String = ""): String {
    val cleanAuthor = cleanShelfAuthor(author, title)
    val parts = meta.split('·', '|', '丨').map { it.trim() }.filter { it.isNotEmpty() }
    val statusWords = listOf("未开始", "已开始", "读到", "已读", "听到", "已听", "进度", "继续", "第", "章", "集", "%")
    return parts.map { it.removePrefix("作者：").removePrefix("作者:").trim().removePrefix("读到 ").removePrefix("读到") }
        .filter { it.isNotEmpty() && it != cleanAuthor && statusWords.any { word -> it.contains(word) } }
        .joinToString(" · ")
}

private data class BookTextures(val coverBmp: Bitmap, val spineBmp: Bitmap)
private data class BookHitRect(val index: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

private class BookScratch {
    val polyMatrix = Matrix()
    val srcPts = FloatArray(8)
    val dstPts = FloatArray(8)
    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val path = Path()
}

@Composable
fun GdBookshelfScreen(
    domain: GdShelfDomain,
    items: List<GdShelfItem>,
    onBack: () -> Unit,
    onOpen: (GdShelfItem) -> Unit,
    onRemove: (GdShelfItem) -> Unit,
) {
    var gallery by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    val music = domain == GdShelfDomain.Music
    val cleaned = remember(items, music) {
        items.map { it.copy(title = if (music) cleanMusicTitle(it.title) else cleanShelfTitle(it.title)) }
    }
    val shown = remember(cleaned, query, music) {
        if (query.isBlank()) cleaned
        else cleaned.filter {
            it.title.contains(query, true) ||
                (if (music) cleanMusicAuthor(it.author, it.title)
                 else cleanShelfAuthor(it.author, it.title)).contains(query, true)
        }
    }
    BackHandler { onBack() }
    if (domain == GdShelfDomain.Audio || music) {
        // 听书照上游 ReadingShelfScreen 分派：专辑唱片架（GdAlbumShelf），
        // 画廊同套深色展厅；音架同套唱片架；小说/漫画保持木书架不动。
        if (gallery) {
            GdAlbumGallery(shown, items.size, query, { query = it }, editing,
                { editing = !editing }, { gallery = false }, onBack, onOpen, onRemove,
                music = music)
        } else {
            GdAlbumShelf(shown, items.size, query, { query = it }, editing,
                { editing = !editing }, { gallery = true }, onBack, onOpen, onRemove,
                music = music)
        }
    } else if (gallery) {
        GdShelfGallery(domain, shown, items.size, query, { query = it }, editing,
            { editing = !editing }, { gallery = false }, onBack, onOpen, onRemove)
    } else {
        GdWoodenShelf(domain, shown, items.size, query, { query = it }, editing,
            { editing = !editing }, { gallery = true }, onBack, onOpen, onRemove)
    }
}

@Composable
private fun GdWoodenShelf(
    domain: GdShelfDomain,
    items: List<GdShelfItem>,
    allCount: Int,
    query: String,
    onQueryChange: (String) -> Unit,
    editing: Boolean,
    onToggleEdit: () -> Unit,
    onSwitchToGallery: () -> Unit,
    onBack: () -> Unit,
    onOpen: (GdShelfItem) -> Unit,
    onRemove: (GdShelfItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var scrollIndex by remember {
        mutableFloatStateOf(when { items.size >= 5 -> 2f; items.size >= 3 -> 1f; else -> 0f })
    }
    val scrollAnim = remember { Animatable(scrollIndex) }
    var expandedIndex by rememberSaveable { mutableIntStateOf(-1) }
    var expandProgress by remember { mutableFloatStateOf(0f) }
    var prevExpandedIndex by remember { mutableIntStateOf(-1) }
    var prevExpandProgress by remember { mutableFloatStateOf(0f) }
    val transitionAnim = remember { Animatable(0f) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    var expandJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(items.size) {
        if (items.isEmpty()) {
            scrollIndex = 0f; expandedIndex = -1; expandProgress = 0f
            prevExpandedIndex = -1; prevExpandProgress = 0f
        } else {
            val maxIdx = items.lastIndex.toFloat()
            if (scrollIndex > maxIdx) { scrollIndex = maxIdx; scrollAnim.snapTo(maxIdx) }
            if (expandedIndex >= items.size) { expandedIndex = -1; expandProgress = 0f }
            if (prevExpandedIndex >= items.size) { prevExpandedIndex = -1; prevExpandProgress = 0f }
        }
    }

    val textureMap = remember { mutableStateMapOf<String, BookTextures>() }
    val centerIdx = scrollIndex.roundToInt().coerceIn(0, (items.size - 1).coerceAtLeast(0))
    LaunchedEffect(items, centerIdx) {
        if (items.isEmpty()) return@LaunchedEffect
        val from = (centerIdx - 8).coerceAtLeast(0)
        val to = (centerIdx + 8).coerceAtMost(items.lastIndex)
        for (i in from..to) {
            val item = items[i]
            if (textureMap.containsKey(item.key)) continue
            launch { textureMap[item.key] = buildBookTextures(context, item) }
        }
    }

    fun collapseBook() {
        if (expandedIndex < 0 && prevExpandedIndex < 0) return
        val closingIdx = expandedIndex
        val startP = expandProgress
        expandedIndex = -1; expandProgress = 0f
        prevExpandedIndex = closingIdx; prevExpandProgress = startP
        expandJob?.cancel()
        expandJob = scope.launch {
            transitionAnim.snapTo(startP)
            transitionAnim.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)) {
                prevExpandProgress = value
            }
            prevExpandedIndex = -1; prevExpandProgress = 0f
        }
    }

    fun selectAndExpand(targetIdx: Int) {
        if (targetIdx !in items.indices) return
        if (targetIdx == expandedIndex && expandProgress > 0.85f) {
            if (!editing) onOpen(items[targetIdx])
            return
        }
        val oldIdx = expandedIndex
        val oldStart = if (oldIdx in items.indices && oldIdx != targetIdx) expandProgress else 0f
        val newStart = if (oldIdx == targetIdx) expandProgress else 0f
        prevExpandedIndex = if (oldStart > 0.01f) oldIdx else -1
        prevExpandProgress = oldStart
        expandedIndex = targetIdx
        expandProgress = newStart
        val startScroll = scrollIndex
        val targetScroll = targetIdx.toFloat()
        scrollJob?.cancel(); expandJob?.cancel()
        expandJob = scope.launch {
            transitionAnim.snapTo(0f)
            transitionAnim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) {
                val t = value
                scrollIndex = startScroll + (targetScroll - startScroll) * t
                expandProgress = newStart + (1f - newStart) * t
                if (prevExpandedIndex >= 0) prevExpandProgress = oldStart * (1f - t)
            }
            prevExpandedIndex = -1; prevExpandProgress = 0f
        }
    }

    fun stepBook(delta: Int) {
        if (items.isEmpty()) return
        val base = if (expandedIndex in items.indices) expandedIndex else centerIdx
        val next = (base + delta).coerceIn(0, items.lastIndex)
        if (expandedIndex in items.indices) selectAndExpand(next)
        else {
            scrollJob?.cancel()
            scrollJob = scope.launch {
                scrollAnim.updateBounds(null, null)
                scrollAnim.snapTo(scrollIndex)
                scrollAnim.animateTo(next.toFloat(), spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) {
                    scrollIndex = value
                }
            }
        }
    }

    val sealAccent = when (domain) {
        GdShelfDomain.Novel -> Color(0xFFC24B32)
        GdShelfDomain.Comic -> Color(0xFFC94F68)
        GdShelfDomain.Audio -> Color(0xFFC27934)
        GdShelfDomain.Music -> Color(0xFFC27934)
    }
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF563F30), Color(0xFF4A3527), Color(0xFF3E2B1F))))
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x28F6E0BE), Color(0x0CD4B086), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.34f),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
            },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ShelfTopBar(domain, allCount, editing, searchOpen, allCount >= 4, gallery = false,
                onBack = onBack, onSwitch = onSwitchToGallery,
                onToggleSearch = { searchOpen = !searchOpen; if (!searchOpen) onQueryChange("") },
                onToggleEdit = onToggleEdit)
            AnimatedVisibility(visible = searchOpen || query.isNotEmpty()) {
                ShelfSearchBar(query, sealAccent, onQueryChange)
            }
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(Modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.Bookmarks, null, tint = Color(0xFFD9C3A8).copy(alpha = 0.65f), modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = if (allCount == 0) "书架尚空\n在${domain.label}详情或阅读页收藏的作品将陈列于此"
                            else "未找到与「$query」匹配的藏书",
                            color = Color(0xFFDDC9B0), fontSize = 13.5.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
                        )
                    }
                }
                return@Column
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val wide = maxWidth >= 540.dp && maxWidth > maxHeight
                val footerHeight = if (wide) 96.dp else 148.dp
                val scratch = remember { BookScratch() }
                val latestHitRects = remember { ArrayList<BookHitRect>(20) }
                val heightFactors = remember(items) { FloatArray(items.size) { heightFactor(items[it].key) } }
                val thicknessFactors = remember(items) { FloatArray(items.size) { thicknessFactor(items[it].key) } }
                Box(Modifier.fillMaxSize()) {
                    Canvas(
                        modifier = Modifier.fillMaxSize().padding(bottom = footerHeight)
                            .pointerInput(items.size, editing, wide) {
                                val touchSlop = viewConfiguration.touchSlop
                                val decay = exponentialDecay<Float>(frictionMultiplier = 1.85f)
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    scrollJob?.cancel()
                                    val startPos = down.position
                                    var lastX = startPos.x
                                    var dragging = false
                                    val vt = VelocityTracker()
                                    vt.addPosition(down.uptimeMillis, startPos)
                                    val wPx = size.width.toFloat().coerceAtLeast(1f)
                                    val hPx = size.height.toFloat().coerceAtLeast(1f)
                                    val maxBookH = shelfBookHeightPx(wPx, hPx, wide)
                                    val avgStep = maxBookH * 0.22f
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        vt.addPosition(change.uptimeMillis, change.position)
                                        if (!change.pressed) {
                                            if (!dragging) {
                                                val hit = hitTestBook(startPos, latestHitRects)
                                                when {
                                                    hit < 0 -> collapseBook()
                                                    hit == expandedIndex && expandProgress > 0.78f -> if (!editing) onOpen(items[hit])
                                                    else -> selectAndExpand(hit)
                                                }
                                            } else if (items.size > 1) {
                                                val maxIdx = items.lastIndex.toFloat()
                                                val vIndex = -vt.calculateVelocity().x / avgStep.coerceAtLeast(1f)
                                                scrollJob = scope.launch {
                                                    scrollAnim.updateBounds(null, null)
                                                    scrollAnim.snapTo(scrollIndex)
                                                    if (scrollIndex < 0f || scrollIndex > maxIdx) {
                                                        scrollAnim.animateTo(scrollIndex.coerceIn(0f, maxIdx),
                                                            spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)) { scrollIndex = value }
                                                    } else {
                                                        scrollAnim.updateBounds(0f, maxIdx)
                                                        scrollAnim.animateDecay(vIndex, decay) { scrollIndex = value }
                                                    }
                                                }
                                            }
                                            break
                                        }
                                        val cur = change.position
                                        val dx = cur.x - startPos.x
                                        val dy = cur.y - startPos.y
                                        if (!dragging && hypot(dx, dy) > touchSlop) {
                                            if (abs(dx) >= abs(dy) * 0.7f) {
                                                dragging = true
                                                if (expandedIndex >= 0) collapseBook()
                                            }
                                        }
                                        if (dragging) {
                                            change.consume()
                                            val stepDx = cur.x - lastX
                                            lastX = cur.x
                                            val maxIdx = items.lastIndex.toFloat().coerceAtLeast(0f)
                                            scrollIndex = (scrollIndex - stepDx / avgStep.coerceAtLeast(1f)).coerceIn(-0.45f, maxIdx + 0.45f)
                                        }
                                    }
                                }
                            },
                    ) {
                        val wf = size.width
                        val hf = size.height
                        val cx = wf * 0.5f
                        val maxBookH = shelfBookHeightPx(wf, hf, wide)
                        val baseSpineW = maxBookH * (if (wide) 0.205f else 0.198f)
                        val openCoverW = maxBookH * 0.695f
                        val gap = maxBookH * 0.016f
                        val openExtraPad = maxBookH * 0.11f
                        val shelfTopY = (hf * (if (wide) 0.84f else 0.82f)).coerceIn(maxBookH + 16f, hf - 24f)
                        val n = items.size
                        val slotWidths = FloatArray(n)
                        val centerPos = FloatArray(n)
                        val openFactors = FloatArray(n)
                        for (i in 0 until n) {
                            val of = when (i) {
                                expandedIndex -> expandProgress
                                prevExpandedIndex -> prevExpandProgress
                                else -> 0f
                            }.coerceIn(0f, 1f)
                            openFactors[i] = of
                            val sw = baseSpineW * thicknessFactors[i]
                            slotWidths[i] = sw + (openCoverW + openExtraPad - sw) * of
                        }
                        var cursor = 0f
                        for (i in 0 until n) {
                            centerPos[i] = cursor + slotWidths[i] * 0.5f
                            cursor += slotWidths[i] + gap
                        }
                        val s = scrollIndex
                        val camX = when {
                            n == 1 -> centerPos[0]
                            s <= 0f -> centerPos[0] + s * (slotWidths[0] + gap)
                            s >= n - 1 -> centerPos[n - 1] + (s - (n - 1)) * (slotWidths[n - 1] + gap)
                            else -> {
                                val lo = floor(s).toInt().coerceIn(0, n - 2)
                                centerPos[lo] + (centerPos[lo + 1] - centerPos[lo]) * (s - lo)
                            }
                        }
                        latestHitRects.clear()
                        drawIntoCanvas { canvas ->
                            val native = canvas.nativeCanvas
                            drawWoodenPlank(native, scratch, wf, shelfTopY, density)
                            val drawOrder = ArrayList<Int>(n)
                            for (i in 0 until n) {
                                if (i != expandedIndex && i != prevExpandedIndex) {
                                    val bx = cx + (centerPos[i] - camX)
                                    if (bx + slotWidths[i] >= -40f && bx - slotWidths[i] <= wf + 40f) drawOrder.add(i)
                                }
                            }
                            if (prevExpandedIndex in 0 until n && prevExpandedIndex != expandedIndex) drawOrder.add(prevExpandedIndex)
                            if (expandedIndex in 0 until n) drawOrder.add(expandedIndex)
                            for (i in drawOrder) {
                                val item = items[i]
                                val tex = textureMap[item.key] ?: defaultTextures(item)
                                val bounds = drawBookVolume(
                                    native, scratch, tex.coverBmp, tex.spineBmp,
                                    centerX = cx + (centerPos[i] - camX),
                                    shelfY = shelfTopY,
                                    bookHeight = maxBookH * heightFactors[i],
                                    spineWidth = baseSpineW * thicknessFactors[i],
                                    openCoverWidth = openCoverW,
                                    openFactor = openFactors[i],
                                    density = density,
                                )
                                latestHitRects.add(BookHitRect(i, bounds.left, bounds.top, bounds.right, bounds.bottom))
                            }
                        }
                    }
                    val displayIdx = if (expandedIndex in items.indices) expandedIndex else centerIdx
                    val displayItem = items.getOrNull(displayIdx)
                    if (displayItem != null) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(footerHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            ShelfFooter(
                                domain, displayItem, displayIdx, items.size,
                                isExpanded = expandedIndex == displayIdx && expandProgress > 0.35f,
                                wide = wide, editing = editing,
                                onPrev = { stepBook(-1) }, onNext = { stepBook(1) },
                                onOpen = { onOpen(displayItem) },
                                onRemove = { onRemove(displayItem); collapseBook() },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GdShelfGallery(
    domain: GdShelfDomain, items: List<GdShelfItem>, allCount: Int,
    query: String, onQueryChange: (String) -> Unit,
    editing: Boolean, onToggleEdit: () -> Unit,
    onSwitchToShelf: () -> Unit, onBack: () -> Unit,
    onOpen: (GdShelfItem) -> Unit, onRemove: (GdShelfItem) -> Unit,
) {
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(Color(0xFF563F30), Color(0xFF4A3527), Color(0xFF3E2B1F))))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ShelfTopBar(domain, allCount, editing, searchOpen, allCount >= 4, gallery = true,
                onBack = onBack, onSwitch = onSwitchToShelf,
                onToggleSearch = { searchOpen = !searchOpen; if (!searchOpen) onQueryChange("") },
                onToggleEdit = onToggleEdit)
            AnimatedVisibility(visible = searchOpen || query.isNotEmpty()) {
                ShelfSearchBar(query, Color(0xFFE5C496), onQueryChange)
            }
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (allCount == 0) "书架尚空" else "未找到与「$query」匹配的藏书",
                        color = Color(0xFFDDC9B0), fontSize = 13.5.sp)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(items, key = { it.key }) { item ->
                        Column(Modifier.clickable { if (!editing) onOpen(item) }) {
                            Box {
                                AsyncImage(
                                    model = item.cover.ifBlank { null },
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(146.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF2E1E14)),
                                )
                                if (editing) {
                                    Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp)
                                        .clip(CircleShape).background(Color(0xCC7A1F1F))
                                        .clickable { onRemove(item) },
                                        contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.DeleteOutline, "移出书架",
                                            tint = Color.White, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, color = Color(0xFFF3E6D3), fontSize = 12.5.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val galleryAuthor = cleanShelfAuthor(item.author, item.title)
                            if (galleryAuthor.isNotEmpty()) Text(galleryAuthor, color = Color(0xFFB39B82),
                                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfTopBar(
    domain: GdShelfDomain, count: Int, editing: Boolean, searchOpen: Boolean,
    hasEnoughForSearch: Boolean, gallery: Boolean,
    onBack: () -> Unit, onSwitch: () -> Unit,
    onToggleSearch: () -> Unit, onToggleEdit: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回",
                tint = Color(0xFFF3E6D3), modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(4.dp))
        ShelfTab("书架", selected = !gallery) { if (gallery) onSwitch() }
        ShelfTab("画廊", selected = gallery) { if (!gallery) onSwitch() }
        Spacer(Modifier.weight(1f))
        if (count > 0) Text("${domain.countTitle} · $count", color = Color(0xFFA68F76),
            fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 6.dp))
        if (hasEnoughForSearch) {
            IconButton(onClick = onToggleSearch, modifier = Modifier.size(34.dp)) {
                Icon(if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search, "查找藏书",
                    tint = Color(0xFFE8D5BC), modifier = Modifier.size(18.dp))
            }
        }
        if (count > 0) {
            Box(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onToggleEdit)
                .padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(if (editing) "完成" else "管理",
                    color = if (editing) Color(0xFFF3C68F) else Color(0xFFE5D2BA),
                    fontSize = 13.sp,
                    fontWeight = if (editing) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ShelfTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = if (selected) Color(0xFFFFF5E6) else Color(0xFFB39B82),
            fontSize = if (selected) 14.5.sp else 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, softWrap = false)
        Spacer(Modifier.height(3.dp))
        Box(Modifier.width(16.dp).height(1.5.dp)
            .background(if (selected) Color(0xFFE5C496) else Color.Transparent))
    }
}

@Composable
private fun ShelfSearchBar(query: String, accent: Color, onQueryChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(36.dp)
        .clip(RoundedCornerShape(8.dp)).background(Color(0x301A100A))
        .border(0.6.dp, Color(0x2EF5E4CC), RoundedCornerShape(8.dp))
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = Color(0xFFBCA58B), modifier = Modifier.size(15.dp))
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("检索书名或作者…", fontSize = 12.5.sp, color = Color(0xFFA79077))
            BasicTextField(value = query, onValueChange = onQueryChange, singleLine = true,
                cursorBrush = SolidColor(accent),
                textStyle = TextStyle(color = Color(0xFFFFF5E6), fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth())
        }
        if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "清空", tint = Color(0xFFD5BE9E),
            modifier = Modifier.size(15.dp).clip(CircleShape).clickable { onQueryChange("") })
    }
}

@Composable
private fun ShelfFooter(
    domain: GdShelfDomain, item: GdShelfItem, index: Int, total: Int,
    isExpanded: Boolean, wide: Boolean, editing: Boolean,
    onPrev: () -> Unit, onNext: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit,
) {
    val statusOnly = shelfStatusOnly(item.meta, item.author, item.title)
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            HairlineArrow(Icons.AutoMirrored.Rounded.ArrowBack, "上一卷", index > 0, onPrev)
            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .clickable(enabled = isExpanded && !editing, onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(item.title.ifBlank { "无题" }, color = Color(0xFFF9EFE0),
                    fontSize = if (wide) 18.sp else 20.sp,
                    lineHeight = if (wide) 23.sp else 26.sp,
                    fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                if (statusOnly.isNotEmpty()) Text(statusOnly, Modifier.padding(top = 4.dp),
                    color = Color(0xFFCBB599), fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
            HairlineArrow(Icons.AutoMirrored.Rounded.ArrowForward, "下一卷", index < total - 1, onNext)
        }
        Spacer(Modifier.height(if (wide) 6.dp else 12.dp))
        Row(Modifier.height(if (wide) 30.dp else 34.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AnimatedVisibility(visible = isExpanded && !editing, enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.clip(RoundedCornerShape(4.dp))
                    .border(0.7.dp, Color(0x66EAD4B4), RoundedCornerShape(4.dp))
                    .background(Color(0x18F6E3C6)).clickable(onClick = onOpen)
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when {
                            statusOnly.contains("%") || (statusOnly.isNotEmpty() && statusOnly != "未开始") ->
                                when (domain) {
                                    GdShelfDomain.Novel -> "继续阅读"
                                    GdShelfDomain.Comic -> "继续追漫"
                                    GdShelfDomain.Audio -> "继续收听"
                                    GdShelfDomain.Music -> "开始播放"
                                }
                            else -> domain.openLabel
                        },
                        color = Color(0xFFF8EDE0), fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium, letterSpacing = 1.2.sp, maxLines = 1, softWrap = false)
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null,
                        tint = Color(0xFFE5C8A0), modifier = Modifier.size(13.dp))
                }
            }
            AnimatedVisibility(visible = editing, enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.clip(RoundedCornerShape(4.dp))
                    .border(0.7.dp, Color(0x88E57373), RoundedCornerShape(4.dp))
                    .background(Color(0x28D32F2F)).clickable(onClick = onRemove)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = Color(0xFFFFCDD2), modifier = Modifier.size(14.dp))
                    Text("移出书架", color = Color(0xFFFFEBEE), fontSize = 12.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                }
            }
            if (!isExpanded && !editing) Text("${index + 1} / $total",
                color = Color(0xFF9F876D), fontSize = 11.5.sp, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun HairlineArrow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String, enabled: Boolean, onClick: () -> Unit,
) {
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(4.dp))
        .border(0.7.dp, Color(if (enabled) 0x38F3DCBF else 0x14F3DCBF), RoundedCornerShape(4.dp))
        .clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Color(0xFFF3E2CA).copy(alpha = if (enabled) 0.86f else 0.24f),
            modifier = Modifier.size(16.dp))
    }
}

private fun shelfBookHeightPx(wf: Float, hf: Float, wide: Boolean): Float =
    if (wide) minOf(hf * 0.72f, wf * 0.30f).coerceIn(150f, 520f)
    else minOf(hf * 0.62f, wf * 0.68f).coerceIn(220f, 680f)

private fun drawWoodenPlank(canvas: AndroidCanvas, scratch: BookScratch, width: Float, shelfTopY: Float, density: Float) {
    val backDepth = 10f * density
    val fasciaH = 11f * density
    val dropShadowH = 18f * density
    scratch.fillPaint.shader = LinearGradient(0f, shelfTopY - backDepth, 0f, shelfTopY + 2f * density,
        intArrayOf(0xFF332116.toInt(), 0xFF5D412E.toInt(), 0xFF72513A.toInt()),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, shelfTopY - backDepth, width, shelfTopY + 2f * density, scratch.fillPaint)
    val lipY = shelfTopY + 2f * density
    scratch.fillPaint.shader = LinearGradient(0f, lipY, 0f, lipY + fasciaH,
        intArrayOf(0xFF664833.toInt(), 0xFF473122.toInt(), 0xFF2E1E14.toInt()),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, lipY, width, lipY + fasciaH, scratch.fillPaint)
    scratch.strokePaint.shader = LinearGradient(0f, lipY, width, lipY,
        intArrayOf(0x14FFE9C8, 0x55FFE4BC, 0x14FFE9C8), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    scratch.strokePaint.strokeWidth = 1.2f * density
    canvas.drawLine(0f, lipY, width, lipY, scratch.strokePaint)
    scratch.strokePaint.shader = null
    scratch.fillPaint.shader = LinearGradient(0f, lipY + fasciaH, 0f, lipY + fasciaH + dropShadowH,
        intArrayOf(0x66120A05, 0x18120A05, 0x00000000), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, lipY + fasciaH, width, lipY + fasciaH + dropShadowH, scratch.fillPaint)
    scratch.fillPaint.shader = null
}

private fun drawBookVolume(
    canvas: AndroidCanvas, scratch: BookScratch, coverBmp: Bitmap, spineBmp: Bitmap,
    centerX: Float, shelfY: Float, bookHeight: Float, spineWidth: Float,
    openCoverWidth: Float, openFactor: Float, density: Float,
): RectF {
    val scale = 1f + 0.045f * openFactor
    val h = bookHeight * scale
    val bottomY = shelfY + 2f * density * openFactor
    val topY = bottomY - h
    val angleRad = openFactor * (Math.PI * 0.475)
    val cosA = cos(angleRad).toFloat().coerceAtLeast(0f)
    val sinA = sin(angleRad).toFloat().coerceAtLeast(0f)
    val visSpineW = spineWidth * scale * (0.14f + 0.86f * cosA)
    val visCoverW = openCoverWidth * scale * sinA
    val pageStackW = 3.5f * density * openFactor
    val totalW = visSpineW + visCoverW + pageStackW
    val leftX = centerX - totalW * 0.5f
    val baseShadowH = (4.5f + 4f * openFactor) * density
    scratch.fillPaint.shader = LinearGradient(0f, bottomY - 1f, 0f, bottomY + baseShadowH,
        intArrayOf(if (openFactor > 0.2f) 0x85120904.toInt() else 0x62120904, 0x00000000),
        floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
    canvas.drawRect(leftX - 3f * density, bottomY - 1f, leftX + totalW + 5f * density, bottomY + baseShadowH, scratch.fillPaint)
    if (openFactor > 0.05f) {
        val sideShadowW = 18f * density * openFactor
        val alphaPeak = (0x68 * openFactor).roundToInt().coerceIn(0, 255) shl 24
        scratch.fillPaint.shader = LinearGradient(leftX + totalW, 0f, leftX + totalW + sideShadowW, 0f,
            intArrayOf(alphaPeak, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(leftX + totalW, topY + 6f * density, leftX + totalW + sideShadowW, bottomY + 3f * density, scratch.fillPaint)
        val leftShadowW = 12f * density * openFactor
        scratch.fillPaint.shader = LinearGradient(leftX, 0f, leftX - leftShadowW, 0f,
            intArrayOf((0x44 * openFactor).roundToInt() shl 24, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(leftX - leftShadowW, topY + 6f * density, leftX, bottomY + 3f * density, scratch.fillPaint)
    } else {
        val seamW = 5f * density
        scratch.fillPaint.shader = LinearGradient(leftX + totalW, 0f, leftX + totalW + seamW, 0f,
            intArrayOf(0x46000000, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(leftX + totalW, topY + 2f, leftX + totalW + seamW, bottomY, scratch.fillPaint)
    }
    scratch.fillPaint.shader = null
    if (openFactor < 0.7f) {
        val topBevelH = 2.6f * density * (1f - openFactor)
        scratch.fillPaint.color = 0x99E7DAC4.toInt()
        canvas.drawRect(leftX + 1.5f * density, topY - topBevelH, leftX + visSpineW - 1.5f * density, topY, scratch.fillPaint)
    }
    if (visSpineW > 1f && !spineBmp.isRecycled) {
        val spineRight = leftX + visSpineW
        val taper = 2.5f * density * openFactor
        val src = scratch.srcPts; val dst = scratch.dstPts
        src[0] = 0f; src[1] = 0f; src[2] = spineBmp.width.toFloat(); src[3] = 0f
        src[4] = spineBmp.width.toFloat(); src[5] = spineBmp.height.toFloat()
        src[6] = 0f; src[7] = spineBmp.height.toFloat()
        dst[0] = leftX; dst[1] = topY + taper; dst[2] = spineRight; dst[3] = topY
        dst[4] = spineRight; dst[5] = bottomY; dst[6] = leftX; dst[7] = bottomY - taper
        if (scratch.polyMatrix.setPolyToPoly(src, 0, dst, 0, 4)) {
            canvas.drawBitmap(spineBmp, scratch.polyMatrix, scratch.bmpPaint)
        }
        if (openFactor > 0.05f) {
            scratch.fillPaint.color = (0x55 * openFactor).roundToInt().coerceIn(0, 255) shl 24
            canvas.drawRect(leftX, topY, spineRight, bottomY, scratch.fillPaint)
        }
    }
    if (visCoverW > 1.5f && !coverBmp.isRecycled) {
        val coverLeft = leftX + visSpineW
        val coverRight = coverLeft + visCoverW
        val farTaper = (1f - openFactor) * 9f * density + openFactor * 2.5f * density
        val src = scratch.srcPts; val dst = scratch.dstPts
        src[0] = 0f; src[1] = 0f; src[2] = coverBmp.width.toFloat(); src[3] = 0f
        src[4] = coverBmp.width.toFloat(); src[5] = coverBmp.height.toFloat()
        src[6] = 0f; src[7] = coverBmp.height.toFloat()
        dst[0] = coverLeft; dst[1] = topY; dst[2] = coverRight; dst[3] = topY + farTaper
        dst[4] = coverRight; dst[5] = bottomY - farTaper; dst[6] = coverLeft; dst[7] = bottomY
        if (scratch.polyMatrix.setPolyToPoly(src, 0, dst, 0, 4)) {
            canvas.drawBitmap(coverBmp, scratch.polyMatrix, scratch.bmpPaint)
        }
        val grooveW = (visCoverW * 0.08f).coerceIn(4f, 16f * density)
        scratch.fillPaint.shader = LinearGradient(coverLeft, 0f, coverLeft + grooveW, 0f,
            intArrayOf(0x52000000, 0x1EFFFFFF, 0x26000000, 0x00000000),
            floatArrayOf(0f, 0.30f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(coverLeft, topY, coverLeft + grooveW, bottomY, scratch.fillPaint)
        scratch.fillPaint.shader = null
        if (pageStackW > 0.8f) {
            val stackPath = scratch.path.apply {
                rewind()
                moveTo(coverRight, topY + farTaper)
                lineTo(coverRight + pageStackW, topY + farTaper + 1f * density)
                lineTo(coverRight + pageStackW, bottomY - farTaper - 1f * density)
                lineTo(coverRight, bottomY - farTaper)
                close()
            }
            scratch.fillPaint.shader = LinearGradient(coverRight, 0f, coverRight + pageStackW, 0f,
                intArrayOf(0xFFC2B29A.toInt(), 0xFFF3EAD9.toInt(), 0xFFD9CBB4.toInt()),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            canvas.drawPath(stackPath, scratch.fillPaint)
            scratch.fillPaint.shader = null
        }
        val rimPath = scratch.path.apply {
            rewind(); moveTo(dst[0], dst[1]); lineTo(dst[2], dst[3])
            lineTo(dst[4], dst[5]); lineTo(dst[6], dst[7]); close()
        }
        scratch.strokePaint.color = 0x2EFFF5E2
        scratch.strokePaint.strokeWidth = 0.9f * density
        canvas.drawPath(rimPath, scratch.strokePaint)
    }
    return RectF(leftX, topY, leftX + totalW, bottomY)
}

private fun hitTestBook(point: Offset, rects: List<BookHitRect>): Int {
    for (i in rects.lastIndex downTo 0) {
        val r = rects[i]
        if (point.x in r.left..r.right && point.y in r.top..r.bottom) return r.index
    }
    return -1
}

private suspend fun buildBookTextures(context: Context, item: GdShelfItem): BookTextures =
    withContext(Dispatchers.IO) {
        val title = cleanShelfTitle(item.title).ifBlank { "无题" }
        var loaded: Bitmap? = null
        if (item.cover.isNotBlank()) {
            val req = picSampleRequest(context, item.cover, 512)
            if (req != null) {
                val res = runCatching { SingletonImageLoader.get(context).execute(req) as? SuccessResult }.getOrNull()
                val bmp = runCatching { res?.image?.toBitmap() }.getOrNull()
                if (bmp != null && bmp.width > 0 && bmp.height > 0) loaded = cropBookRatio(bmp, 360, 504)
            }
        }
        val base = bindingColor(loaded, item.key)
        BookTextures(loaded ?: fallbackCover(title, cleanShelfAuthor(item.author, title), base),
            spineBitmap(title, cleanShelfAuthor(item.author, title), base, item.key))
    }

private fun cropBookRatio(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
    val target = dstW.toFloat() / dstH
    val ratio = src.width.toFloat() / src.height
    val rect = if (ratio > target) {
        val cropW = (src.height * target).roundToInt().coerceAtLeast(1)
        val x = (src.width - cropW) / 2
        Rect(x, 0, x + cropW, src.height)
    } else {
        val cropH = (src.width / target).roundToInt().coerceAtLeast(1)
        val y = (src.height - cropH) / 2
        Rect(0, y, src.width, y + cropH)
    }
    val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
    AndroidCanvas(out).drawBitmap(src, rect, Rect(0, 0, dstW, dstH),
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    return out
}

private fun bindingColor(cover: Bitmap?, key: String): Int {
    val fallback = bindingSwatches[abs(key.hashCode()) % bindingSwatches.size]
    if (cover == null) return fallback
    val palette = runCatching { Palette.from(cover).maximumColorCount(12).generate() }.getOrNull()
        ?: return fallback
    val raw = palette.mutedSwatch?.rgb ?: palette.darkMutedSwatch?.rgb
        ?: palette.lightMutedSwatch?.rgb ?: palette.dominantSwatch?.rgb ?: return fallback
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(raw, hsl)
    hsl[1] = hsl[1].coerceIn(0.10f, 0.36f)
    hsl[2] = hsl[2].coerceIn(0.22f, 0.68f)
    return ColorUtils.HSLToColor(hsl)
}

private fun spineBitmap(title: String, author: String, bindingArgb: Int, key: String): Bitmap {
    val w = 104; val h = 580
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val styleIdx = abs(key.hashCode() / 13) % 4
    val bodyColor = if (styleIdx == 2) 0xFFEAE0CE.toInt() else bindingArgb
    canvas.drawColor(bodyColor)
    val grain = Paint().apply { strokeWidth = 1f }
    var seed = key.hashCode() * 31 + 17
    for (x in 0 until w step 2) {
        seed = seed * 1103515245 + 12345
        val bright = ((seed ushr 16) and 1) == 0
        val alpha = 5 + ((seed ushr 17) and 7)
        grain.color = if (bright) (alpha shl 24) or 0x00FFFFFF else (alpha shl 24)
        canvas.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), grain)
    }
    val light = isLightArgb(bodyColor)
    val ink = if (light) 0xE6221A14.toInt() else 0xECF3E8D4.toInt()
    val rule = if (light) 0x452A2018 else 0x4CECDAB8
    val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    val serif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    when (styleIdx) {
        0 -> {
            val slipW = w * 0.64f
            val chars = spineTitleChars(title)
            val slipH = (chars.size * 34f + 40f).coerceIn(136f, h * 0.56f)
            paperSlip(canvas, (w - slipW) * 0.5f, 44f, slipW, slipH, chars, serifBold)
            verticalAuthor(canvas, author, w * 0.5f, h - 102f, ink and 0xAAFFFFFF.toInt(), serif)
            bindingRule(canvas, w, 20f, rule); bindingRule(canvas, w, h - 22f, rule)
        }
        1 -> {
            bindingRule(canvas, w, 28f, rule); bindingRule(canvas, w, 36f, rule)
            bindingRule(canvas, w, h - 34f, rule)
            val chars = spineTitleChars(title)
            val step = minOf(34f, 300f / chars.size.coerceAtLeast(1))
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = serifBold; textSize = step * 0.8f; color = ink; textAlign = Paint.Align.CENTER
            }
            var y = 84f
            for (c in chars) { canvas.drawText(c, w * 0.5f, y, p); y += step }
            verticalAuthor(canvas, author, w * 0.5f, h - 104f, withAlpha(ink, 0.66f), serif)
        }
        2 -> {
            val bandTop = h * 0.67f; val bandH = h * 0.25f
            canvas.drawRect(0f, bandTop, w.toFloat(), bandTop + bandH,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bindingArgb })
            canvas.drawLine(0f, bandTop, w.toFloat(), bandTop,
                Paint().apply { color = 0x33000000; strokeWidth = 1.5f })
            val chars = spineTitleChars(title)
            val step = minOf(35f, 290f / chars.size.coerceAtLeast(1))
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = serifBold; textSize = step * 0.78f; color = 0xEA221912.toInt(); textAlign = Paint.Align.CENTER
            }
            var y = 76f
            for (c in chars) { canvas.drawText(c, w * 0.5f, y, p); y += step }
            val bandInk = if (isLightArgb(bindingArgb)) 0xD8201812.toInt() else 0xE6F4EAD8.toInt()
            verticalAuthor(canvas, author, w * 0.5f, bandTop + 36f, bandInk, serif)
        }
        else -> {
            val stitch = Paint().apply { color = rule; strokeWidth = 2f }
            canvas.drawLine(0f, 34f, w.toFloat(), 34f, stitch)
            canvas.drawLine(0f, h - 38f, w.toFloat(), h - 38f, stitch)
            val slipW = w * 0.58f
            val chars = spineTitleChars(title)
            val slipH = (chars.size * 33f + 36f).coerceIn(130f, h * 0.54f)
            paperSlip(canvas, (w - slipW) * 0.5f, 64f, slipW, slipH, chars, serifBold)
            verticalAuthor(canvas, author, w * 0.5f, h - 108f, withAlpha(ink, 0.72f), serif)
        }
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(0x74000000, 0x16000000, 0x28FFF7EA, 0x00000000, 0x2E000000, 0x7A000000),
            floatArrayOf(0f, 0.14f, 0.28f, 0.54f, 0.85f, 1f), Shader.TileMode.CLAMP)
    })
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x20FFF6E5, 0x00000000, 0x26000000),
            floatArrayOf(0f, 0.14f, 1f), Shader.TileMode.CLAMP)
    })
    return bmp
}

private fun paperSlip(canvas: AndroidCanvas, left: Float, top: Float, width: Float, height: Float,
                      chars: List<String>, typeface: Typeface) {
    canvas.drawRect(left + 2f, top + 3f, left + width + 2f, top + height + 3f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2C000000 })
    canvas.drawRect(RectF(left, top, left + width, top + height),
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF5F4ECE0.toInt() })
    canvas.drawRect(RectF(left, top, left + width, top + height),
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f; color = 0x999C876C.toInt() })
    canvas.drawRect(left + 4f, top + 4f, left + width - 4f, top + height - 4f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.9f; color = 0x777E6A52 })
    val step = minOf(33f, (height - 28f) / chars.size.coerceAtLeast(1))
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface; textSize = step * 0.76f; color = 0xEB231A13.toInt(); textAlign = Paint.Align.CENTER
    }
    var y = top + (height - chars.size * step) * 0.5f + step * 0.73f
    for (c in chars) { canvas.drawText(c, left + width * 0.5f, y, p); y += step }
}

private fun verticalAuthor(canvas: AndroidCanvas, author: String, cx: Float, startY: Float, color: Int, typeface: Typeface) {
    val clean = cleanShelfAuthor(author).replace(Regex("\\s+"), "")
    if (clean.isEmpty()) return
    val chars = verticalChars(clean)
    val step = minOf(20f, 86f / chars.size.coerceAtLeast(1))
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface; textSize = minOf(15.5f, step * 0.78f); this.color = color; textAlign = Paint.Align.CENTER
    }
    var y = startY
    for (c in chars) { canvas.drawText(c, cx, y, p); y += step }
}

private fun bindingRule(canvas: AndroidCanvas, w: Int, y: Float, color: Int) {
    canvas.drawLine(0f, y, w.toFloat(), y, Paint().apply { this.color = color; strokeWidth = 1.6f })
}

private fun fallbackCover(title: String, author: String, baseArgb: Int): Bitmap {
    val w = 360; val h = 504
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(baseArgb)
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0x16FFFFFF, 0x3A000000, Shader.TileMode.CLAMP)
    })
    val chars = verticalChars(title)
    val slipH = (chars.size * 34f + 42f).coerceIn(160f, h * 0.66f)
    paperSlip(canvas, 44f, 46f, 76f, slipH, chars, Typeface.create(Typeface.SERIF, Typeface.BOLD))
    val cleanAuthor = cleanShelfAuthor(author, title)
    if (cleanAuthor.isNotEmpty()) {
        val ink = if (isLightArgb(baseArgb)) 0xC0201812.toInt() else 0xD8F2E6D2.toInt()
        val authorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL); textSize = 22f; color = ink
        }
        val measured = authorPaint.measureText(cleanAuthor)
        if (measured > w - 88f) authorPaint.textSize = 22f * (w - 88f) / measured
        canvas.drawText(cleanAuthor, 44f, h - 42f, authorPaint)
    }
    return bmp
}

private val fallbackCache = HashMap<String, BookTextures>()
private fun defaultTextures(item: GdShelfItem): BookTextures = synchronized(fallbackCache) {
    fallbackCache.getOrPut(item.key) {
        if (fallbackCache.size > 32) fallbackCache.clear()
        val color = bindingSwatches[abs(item.key.hashCode()) % bindingSwatches.size]
        val title = cleanShelfTitle(item.title).ifBlank { "无题" }
        BookTextures(fallbackCover(title, cleanShelfAuthor(item.author, title), color), spineBitmap(title, cleanShelfAuthor(item.author, title), color, item.key))
    }
}

private fun heightFactor(key: String): Float = when (abs(key.hashCode()) % 6) {
    0 -> 1.00f; 1 -> 0.92f; 2 -> 0.96f; 3 -> 0.88f; 4 -> 0.98f; else -> 0.94f
}

private fun thicknessFactor(key: String): Float = when (abs(key.hashCode() / 7) % 5) {
    0 -> 0.92f; 1 -> 1.06f; 2 -> 1.00f; 3 -> 1.14f; else -> 0.96f
}

private fun verticalChars(text: String): List<String> {
    val clean = text.trim().replace(Regex("\\s+"), "")
    if (clean.isEmpty()) return listOf("无", "题")
    return clean.map { it.toString() }
}

/** 书脊长名按之前形态截断省略号，字号保持好看不缩太小。 */
private fun spineTitleChars(title: String): List<String> {
    val chars = verticalChars(title)
    return if (chars.size > 9) chars.take(8) + "…" else chars
}

private fun isLightArgb(argb: Int): Boolean {
    val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
    return (r * 0.299f + g * 0.587f + b * 0.114f) > 152f
}

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
    return (a shl 24) or (argb and 0x00FFFFFF)
}

private val bindingSwatches = intArrayOf(
    0xFF3E4B56.toInt(), 0xFF6B4239.toInt(), 0xFF4F5D4E.toInt(), 0xFF7D6B52.toInt(),
    0xFF2D3136.toInt(), 0xFF91836E.toInt(), 0xFF54495C.toInt(), 0xFF3F5957.toInt(),
)

/**
 * HTML 插件书架桥：页面点「书架」把加入列表 JSON 交原生全屏书架，
 * 打开/移出回调页面函数（__gdShelfOpen/__gdShelfRemove 传 key）。
 */
class GdShelfBridge(
    private val onShow: (List<GdShelfItem>) -> Unit,
) {
    @android.webkit.JavascriptInterface
    fun open(json: String) {
        val items = runCatching {
            val arr = org.json.JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.optJSONObject(i) ?: org.json.JSONObject()
                GdShelfItem(
                    key = o.optString("key"),
                    title = o.optString("title"),
                    cover = o.optString("cover"),
                    author = o.optString("author"),
                    meta = o.optString("meta"),
                )
            }.filter { it.key.isNotBlank() && it.title.isNotBlank() }
        }.getOrDefault(emptyList())
        android.os.Handler(android.os.Looper.getMainLooper()).post { onShow(items) }
    }
}
