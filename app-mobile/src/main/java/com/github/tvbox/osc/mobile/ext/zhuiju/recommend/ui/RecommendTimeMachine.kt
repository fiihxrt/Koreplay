package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendCatalog
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 追剧推荐 · 时光机光盘 + 观影人格（2027-01-01 定版效果页一模一样）：
 * 位置国漫热番下面；年份 2027→2000 倒叙光盘卡错落摆架坐木条，点年份开该年全部电影；
 * 人格深紫卡男女切换记住选择，等级只显当前一个，按真实观看记录累计自动升级，没记录不编。
 */

// ─── 时光机 ───

private val YearPalette = listOf(
    Color(0xFFFF8FAB), Color(0xFF7FD4FF), Color(0xFFFFD83D),
    Color(0xFF8FE3B0), Color(0xFFC3A6FF), Color(0xFFFFB26B),
)

// 原音乐时光机不规则摆架：相邻卡高低错落+轻微倾斜，四张一循环
private val Stagger = listOf(
    -2.0f to -2.4f, 1.6f to -1.9f, -1.1f to -1.3f, 2.2f to -2.6f,
)

@Composable
internal fun TimeMachineSection(
    horizontalPad: Dp,
    repPosters: Map<Int, String>,
    onOpenYear: (Int) -> Unit,
) {
    val c = Prism.colors
    val layout = windowLayout()
    val years = RecommendCatalog.timeMachineYears
    val rowState = rememberLazyListState()
    val cardW = minOf(138f, layout.widthDp * 0.32f).dp
    val selected by remember {
        derivedStateOf {
            val info = rowState.layoutInfo.visibleItemsInfo
            if (info.isEmpty()) 0
            else info.minByOrNull { abs(it.offset + it.size / 2 - 90) }?.index ?: 0
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPad)) {
            Text("时光机", color = c.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(2.dp))
            Text("倒带回那一年，看时光的电影", color = c.textMuted, fontSize = 14.sp)
        }
        Spacer(Modifier.height(2.dp))
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(years, key = { _, y -> y }) { idx, year ->
                YearDiscCard(
                    year = year,
                    index = idx,
                    width = cardW,
                    poster = repPosters[year].orEmpty(),
                    selected = idx == selected,
                    onClick = { onOpenYear(year) },
                )
            }
        }
        // 木条紧贴卡底，卡坐在木条上（rail 底 padding 12，木条上移 12 贴卡底）
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPad)
                .offset(y = (-12).dp)
                .height(9.dp)
                .shadow(6.dp, RoundedCornerShape(5.dp))
                .clip(RoundedCornerShape(5.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFA9743F), Color(0xFF7C4F26)))),
        )
    }
}

@Composable
private fun YearDiscCard(
    year: Int,
    index: Int,
    width: Dp,
    poster: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val (rotation, lift) = Stagger[index % Stagger.size]
    val era = when {
        year >= 2020 -> "年度热片"
        year >= 2010 -> "年代热片"
        else -> "影史经典"
    }
    Box(
        Modifier
            .width(width)
            .aspectRatio(20f / 21f)
            .graphicsLayer {
                rotationZ = rotation
                translationY = lift * density
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                alpha = if (selected) 1f else 0.92f
            }
            .shadow(16.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF2C2A55), Color(0xFF1D1B3D), Color(0xFF26224E)),
                    start = Offset(0f, 0f),
                    end = Offset(width.value * 2f, width.value * 3f),
                ),
            )
            .clickable { onClick() },
    ) {
        if (poster.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModelFade(poster),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.34f },
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x40181438), Color(0x8C181438), Color(0xE0141130),
                        ),
                    ),
                ),
            )
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 9.dp, vertical = 6.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(YearPalette[(index + 2) % YearPalette.size])
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    year.toString(),
                    color = Color(0xFF14101F),
                    fontSize = 20.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp,
                )
            }
            Box(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 3.dp), contentAlignment = Alignment.Center) {
                Disc(poster = poster, spinning = selected, size = minOf(50f, width.value * 0.36f).dp)
            }
            Text(
                era,
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Text(
                "SIDE A · 电影",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 8.sp,
                lineHeight = 10.sp,
                letterSpacing = 1.sp,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Disc(poster: String, spinning: Boolean, size: Dp) {
    val transition = rememberInfiniteTransition(label = "discSpin")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
        label = "discAngle",
    )
    Box(
        Modifier
            .size(size)
            .graphicsLayer { if (spinning) rotationZ = angle }
            .shadow(18.dp, CircleShape)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF5A4A9E), Color(0xFF2C2A55)))),
        contentAlignment = Alignment.Center,
    ) {
        if (poster.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModelFade(poster),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 彩虹反光 + 同心刻纹 + 斜向高光
        Box(
            Modifier.fillMaxSize().background(
                Brush.sweepGradient(
                    listOf(
                        Color(0x8CFF5A78), Color(0x80FFBE3C), Color(0x73AAFF78),
                        Color(0x8C50BEFF), Color(0x80AA6EFF), Color(0x80FF5AB4), Color(0x8CFF5A78),
                    ),
                ),
            ),
        )
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            var ring = r * 0.35f
            while (ring < r) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.13f),
                    radius = ring,
                    style = Stroke(width = 1f),
                )
                ring += 4f
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(
                    listOf(
                        Color.Transparent, Color(0xBFDEFFFF), Color(0x1FFFFFFF), Color.Transparent,
                    ),
                    start = Offset(0f, size.value * 2f),
                    end = Offset(size.value * 2f, 0f),
                ),
            ),
        )
        Box(
            Modifier
                .fillMaxSize(0.66f)
                .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape),
        )
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(Color.White, Color(0xFFCFD4E2), Color(0xFF9AA2B8)),
                        center = Offset(18f, 16f),
                        radius = 42f,
                    ),
                )
                .border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF221F47))
                    .border(2.dp, Color.White.copy(alpha = 0.55f), CircleShape),
            )
        }
    }
}

// ─── 观影人格 ───

data class PersonaStats(
    val watched: Int = 0,
    val favoriteType: String = "",
    val collections: Int = 0,
    val loaded: Boolean = false,
)

private data class PersonaLevel(val name: String, val line: String, val start: Int)

private val PersonaLevels = listOf(
    PersonaLevel("浅尝者", "看片初探，世界正徐徐展开", 0),
    PersonaLevel("漫游者", "光影漫游，银幕正徐徐展开", 100),
    PersonaLevel("寻片人", "冷门好片都逃不过你", 300),
    PersonaLevel("影痴", "一天不看浑身难受", 600),
    PersonaLevel("放映员", "你的片单就是小型影展", 1000),
    PersonaLevel("影史守夜人", "百年影史你都守着", 2000),
)

private fun personaLevelOf(watched: Int): Int =
    PersonaLevels.indexOfLast { watched >= it.start }.coerceAtLeast(0)

@Composable
internal fun PersonaSection(horizontalPad: Dp, statsOverride: PersonaStats? = null) {
    val landscape = windowLayout().landscape
    var stats by remember { mutableStateOf(statsOverride ?: PersonaStats()) }
    var male by remember {
        mutableStateOf(runCatching { Hawk.get("zhuiju_persona_gender", "male") }.getOrDefault("male") != "female")
    }
    LaunchedEffect(statsOverride) {
        if (statsOverride != null) {
            stats = statsOverride
            return@LaunchedEffect
        }
        stats = withContext(Dispatchers.IO) { loadPersonaStats() }
    }
    val levelIdx = personaLevelOf(stats.watched)
    val level = PersonaLevels[levelIdx]
    val next = PersonaLevels.getOrNull(levelIdx + 1)
    val progress = if (next == null) 1f
    else ((stats.watched - level.start).toFloat() / (next.start - level.start)).coerceIn(0f, 1f)
    val art = remember(male) {
        runCatching {
            val bytes = Base64.decode(if (male) PersonaArt.MALE else PersonaArt.FEMALE, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad)
            .padding(top = 30.dp)
            .height(if (landscape) 238.dp else 224.dp)
            .shadow(20.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF4A2A72), Color(0xFF2C1A4E), Color(0xFF1D1238)),
                    center = Offset(900f, 180f),
                    radius = 900f,
                ),
            ),
    ) {
        if (art != null) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Image(
                    bitmap = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = androidx.compose.ui.BiasAlignment(0.44f, -0.44f),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(maxWidth * 0.52f)
                        .fillMaxHeight()
                        // 左缘渐隐进卡底（照效果页 mask linear 90deg transparent→black 26%）
                        .graphicsLayer { alpha = 0.99f }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color.Black),
                                    startX = 0f,
                                    endX = size.width * 0.30f,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth(0.68f)
                .fillMaxHeight()
                .padding(start = 22.dp, top = 20.dp, end = 8.dp, bottom = 16.dp),
        ) {
            Text("我的观影人格", color = Color.White.copy(alpha = 0.92f), fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.8.sp)
            Text(
                level.name,
                color = Color(0xFFFFD21F),
                fontSize = if (landscape) 50.sp else 38.sp,
                fontWeight = FontWeight.Black,
                lineHeight = if (landscape) 54.sp else 44.sp,
                modifier = Modifier.padding(top = 5.dp, bottom = 7.dp),
            )
            Text(level.line, color = Color.White.copy(alpha = 0.95f), fontSize = 14.5.sp, lineHeight = 20.sp, maxLines = 1)
            Text(
                personaStatText(stats),
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp),
            )
            Box(
                Modifier
                    .padding(top = 12.dp)
                    .width(if (landscape) 212.dp else 186.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.White.copy(alpha = 0.22f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFFFFB400), Color(0xFFFFD21F)))),
                )
            }
            Row(Modifier.padding(top = 8.dp)) {
                if (next == null) {
                    Text("已达最高等级", color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 18.sp)
                } else {
                    Text("距 ", color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 18.sp)
                    Text(next.name, color = Color(0xFFFFD21F), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        " 还差 ${next.start - stats.watched} 部",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }
        // 男女切换：♂蓝 ♀红，记住选择
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 14.dp, end = 14.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(Color(0x8C120A26))
                .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(99.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            GenderButton("♂", male, Color(0xFF6DB9FF), Color(0xFF2B7DE2)) {
                male = true
                runCatching { Hawk.put("zhuiju_persona_gender", "male") }
            }
            GenderButton("♀", !male, Color(0xFFFF8FA3), Color(0xFFE23B54)) {
                male = false
                runCatching { Hawk.put("zhuiju_persona_gender", "female") }
            }
        }
    }
}

@Composable
private fun GenderButton(symbol: String, on: Boolean, idleColor: Color, onColor: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 32.dp, height = 28.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(if (on) onColor else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = if (on) Color.White else idleColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

private fun personaStatText(stats: PersonaStats): String {
    if (!stats.loaded) return "累计 — 部"
    if (stats.watched <= 0) return "累计 0 部 · 还没有观看记录"
    val parts = mutableListOf("累计 ${stats.watched} 部")
    if (stats.favoriteType.isNotBlank()) parts += "最爱 ${stats.favoriteType}"
    parts += "收藏 ${stats.collections}"
    return parts.joinToString(" · ")
}

/** 累计观看部数按真实观看记录算（历史去重片名），最爱类型取记录类型众数，收藏取追更数 */
private fun loadPersonaStats(): PersonaStats = runCatching {
    val records = RoomDataManger.getAllVodRecord(Int.MAX_VALUE).orEmpty()
    val distinct = records
        .filter { !it.name.isNullOrBlank() }
        .distinctBy { it.name.trim().lowercase() }
    val favorite = distinct
        .mapNotNull { it.type?.trim()?.takeIf { t -> t.isNotEmpty() } }
        .groupingBy { it }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key
        .orEmpty()
    PersonaStats(
        watched = distinct.size,
        favoriteType = favorite,
        collections = runCatching { ZhuijuFollowStore.follows.value.size }.getOrDefault(0),
        loaded = true,
    )
}.getOrDefault(PersonaStats(loaded = true))

// ─── 年份全部电影列表 ───

@Composable
internal fun YearMoviesScreen(
    year: Int,
    bottomInset: PaddingValues,
    onBack: () -> Unit,
    onOpen: (RecommendItem) -> Unit,
    previewItems: List<RecommendItem>? = null,
) {
    val c = Prism.colors
    val landscape = windowLayout().landscape
    val horizontalPad = if (landscape) 28.dp else 18.dp
    var items by remember(year) { mutableStateOf(previewItems.orEmpty()) }
    var page by remember(year) { mutableStateOf(0) }
    var hasMore by remember(year) { mutableStateOf(previewItems == null) }
    var loading by remember(year) { mutableStateOf(previewItems == null) }
    var failed by remember(year) { mutableStateOf(false) }

    suspend fun loadPage(p: Int) {
        loading = true
        val result = RecommendCatalog.load(RecommendCatalog.yearShelf(year), page = p, pageSize = 30)
        if (result == null) {
            if (p == 0) failed = true
            hasMore = false
        } else {
            val seen = items.map { it.id }.toHashSet()
            items = items + result.items.filter { seen.add(it.id) }
            hasMore = result.hasMore && result.items.isNotEmpty()
            page = p
        }
        loading = false
    }
    LaunchedEffect(year) {
        if (previewItems == null) loadPage(0)
    }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(Modifier.fillMaxSize().background(c.canvas)) {
        Row(
            Modifier.fillMaxWidth().padding(start = horizontalPad, end = horizontalPad, top = statusTop + 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .shadow(6.dp, CircleShape)
                    .clip(CircleShape)
                    .background(c.surface)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = c.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Text("${year}年", color = c.textPrimary, fontSize = 38.sp, fontWeight = FontWeight.Black)
        }
        Text(
            when {
                loading && items.isEmpty() -> "全部电影 · 加载中…"
                failed -> "加载失败，轻触重试"
                items.isEmpty() -> "该年暂无影片"
                else -> "全部电影 · 已加载 ${items.size} 部"
            },
            color = c.textMuted,
            fontSize = 13.sp,
            modifier = Modifier
                .padding(start = horizontalPad + 56.dp, top = 2.dp, bottom = 16.dp)
                .clickable(enabled = failed) { failed = false },
        )
        if (failed) {
            LaunchedEffect(failed) { if (!failed && items.isEmpty() && previewItems == null) loadPage(0) }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (landscape) 6 else 3),
            contentPadding = PaddingValues(
                start = horizontalPad, end = horizontalPad,
                bottom = bottomNavClearance(40.dp + bottomInset.calculateBottomPadding()),
            ),
            horizontalArrangement = Arrangement.spacedBy(if (landscape) 16.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(items, key = { idx, it -> "${year}_${idx}_${it.id}" }) { _, item ->
                Column(Modifier.clickable { onOpen(item) }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .shadow(10.dp, RoundedCornerShape(14.dp))
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.surface),
                    ) {
                        AsyncImage(
                            model = rememberPicModelFade(item.fullPosterPath.ifEmpty { item.fullBackdropPath }),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        item.title,
                        color = c.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 7.dp),
                    )
                    Text(
                        buildString {
                            append(item.year ?: year.toString())
                            (item.doubanRating ?: item.rating)?.takeIf { it > 0 }?.let {
                                append("  ★ %.1f".format(it))
                            }
                        },
                        color = c.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (hasMore && items.isNotEmpty()) {
                item(key = "year_more") {
                    LaunchedEffect(page) { if (!loading) loadPage(page + 1) }
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        Text(if (loading) "加载中…" else "继续下滑加载", color = c.textMuted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
