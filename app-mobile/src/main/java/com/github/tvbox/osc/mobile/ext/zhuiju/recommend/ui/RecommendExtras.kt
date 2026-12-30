package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.data.BlindQuota
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendCatalog
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import java.util.Locale
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * 推荐页三块（2026-12-30 定版效果页一模一样）：盲盒电影 / 心情选影 / 新剧速递。
 * 竖屏照定版；横屏适配：盲盒扇形与信息左右排、心情标签单排展开、剧场卡加宽。
 */

@Composable
private fun ExtraHeader(title: String, subtitle: String?, horizontalPad: Dp) {
    val c = Prism.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPad)) {
        Text(title, color = c.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp)
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(subtitle, color = c.textMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ExtraPoster(item: RecommendItem, width: Dp, height: Dp, radius: Dp = 14.dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.width(width).height(height)
            .clip(RoundedCornerShape(radius))
            .background(Prism.colors.surfaceAlt),
    ) {
        AsyncImage(
            model = rememberPicModelFade(item.fullPosterPath.ifEmpty { item.fullBackdropPath }),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        item.year?.takeIf { it.isNotBlank() }?.let { year ->
            Text(
                year, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 6.dp)
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

private fun scoreText(item: RecommendItem): String {
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }
    return if (score != null) String.format(Locale.US, "★ %.1f", score) else ""
}

// ─── 盲盒电影 ───

@Composable
internal fun BlindBoxSection(
    pool: List<Pair<String, RecommendItem>>,
    horizontalPad: Dp,
    onOpen: (RecommendItem) -> Unit,
) {
    val landscape = windowLayout().landscape
    var left by remember { mutableIntStateOf(BlindQuota.load().left) }
    var rolling by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, RecommendItem>?>(null) }
    var dice by remember { mutableStateOf(5 to 2) }
    var fanSeed by remember { mutableIntStateOf(0) }
    // 回到推荐页时刷新次数（观影奖励/跨零点）
    LaunchedEffect(pool.size) { left = BlindQuota.load().left }

    val fanItems = remember(pool, fanSeed) {
        if (pool.isEmpty()) emptyList()
        else pool.shuffled(kotlin.random.Random(fanSeed)).take(5).map { it.second }
    }
    val shuffle by rememberInfiniteTransition(label = "blindShuffle").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(160, easing = LinearEasing), RepeatMode.Reverse),
        label = "blindShuffleV",
    )

    LaunchedEffect(rolling) {
        if (!rolling) return@LaunchedEffect
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 1500) {
            dice = kotlin.random.Random.nextInt(1, 7) to kotlin.random.Random.nextInt(1, 7)
            delay(90)
        }
        dice = kotlin.random.Random.nextInt(1, 7) to kotlin.random.Random.nextInt(1, 7)
        result = pool.randomOrNull()
        opened = true
        rolling = false
    }

    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (landscape) horizontalPad else 14.dp)
            .shadow(14.dp, shape, ambientColor = Color(0x52D6283C), spotColor = Color(0x52D6283C))
            .clip(shape)
            .background(
                Brush.linearGradient(
                    0f to Color(0xFF7B1E8F), 0.42f to Color(0xFFC21847),
                    0.72f to Color(0xFFF0342C), 1f to Color(0xFFFF7A1A),
                ),
            )
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        val fan: @Composable () -> Unit = {
            Box(
                Modifier.height(118.dp).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                fanItems.forEachIndexed { i, item ->
                    val angle = listOf(-17f, -8.5f, 0f, 8.5f, 17f).getOrElse(i) { 0f }
                    val dy = listOf(12, 3, 0, 3, 12).getOrElse(i) { 0 }
                    ExtraPoster(
                        item = item, width = 74.dp, height = 104.dp, radius = 9.dp,
                        modifier = Modifier.offset(x = ((i - 2) * 56).dp, y = dy.dp)
                            .graphicsLayer {
                                rotationZ = angle
                                translationY = if (rolling) -shuffle * 14f * density else 0f
                            }
                            .border(2.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                    )
                }
            }
        }
        val bottom: @Composable () -> Unit = {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Dice3D(size = 46.dp, value = dice.first, rolling = rolling, landed = opened && !rolling, seed = 1)
                    Dice3D(size = 32.dp, value = dice.second, rolling = rolling, landed = opened && !rolling, seed = 2)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "盲盒电影", color = Color.White, fontSize = 25.sp,
                        fontWeight = FontWeight.Black, letterSpacing = 2.sp,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text("未知的下一部，是命运的安排", color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    val enabled = !rolling && left > 0 && pool.isNotEmpty()
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = if (enabled) 1f else 0.55f))
                            .clickable(enabled = enabled) {
                                BlindQuota.consume()?.let { state ->
                                    left = state.left
                                    fanSeed++
                                    rolling = true
                                } ?: run { left = 0 }
                            }
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    ) {
                        Text(
                            when {
                                pool.isEmpty() -> "加载中…"
                                left <= 0 -> "今日次数已用完，明天再来"
                                opened -> "↻  再开一次"
                                else -> "▶  开启未知"
                            },
                            color = Color(0xFFD81F3C), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (left > BlindQuota.MAX_PER_DAY) "今日剩余 $left 次（含观影奖励）"
                        else "今日剩余 $left/${BlindQuota.MAX_PER_DAY} 次",
                        color = Color.White.copy(alpha = 0.92f), fontSize = 11.5.sp,
                    )
                }
            }
        }
        if (landscape) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { fan() }
                Box(Modifier.weight(1f)) { bottom() }
            }
        } else {
            fan()
            bottom()
        }

        result?.let { (label, item) ->
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                ExtraPoster(item, 58.dp, 82.dp, 9.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            label, color = Color(0xFF7A2B00), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.background(Color(0xEBFFD76A), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOf(scoreText(item), item.year.orEmpty(), item.genreTitle.orEmpty())
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        color = Color.White.copy(alpha = 0.94f), fontSize = 12.5.sp,
                    )
                    Text(
                        "🎲 ${dice.first} + ${dice.second} = ${dice.first + dice.second} 点，命运挑的，就它了",
                        color = Color.White.copy(alpha = 0.94f), fontSize = 12.5.sp,
                    )
                }
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp)).background(Color.White)
                        .clickable { onOpen(item) }
                        .padding(horizontal = 15.dp, vertical = 9.dp),
                ) {
                    Text("就看它", color = Color(0xFFD81F3C), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

/** 真 3D 立方体骰子：待机倾斜显三面，转动多轴翻滚，停下正面正对 */
@Composable
private fun Dice3D(size: Dp, value: Int, rolling: Boolean, landed: Boolean, seed: Int) {
    val phase by rememberInfiniteTransition(label = "dice$seed").animateFloat(
        initialValue = 0f, targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(tween(620, easing = LinearEasing)),
        label = "dicePhase$seed",
    )
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        // 落地影
        drawRoundRect(
            Color(0x73320012),
            topLeft = Offset(s * 0.06f, s * 0.96f),
            size = Size(s * 0.88f, s * 0.12f),
            cornerRadius = CornerRadius(s * 0.06f),
        )
        if (landed && !rolling) {
            // 正面正对
            drawRoundRect(
                Brush.linearGradient(listOf(Color.White, Color(0xFFF1EEF2))),
                size = Size(s, s), cornerRadius = CornerRadius(s * 0.17f),
            )
            drawPips(value, Offset(0f, 0f), Offset(s, 0f), Offset(0f, s))
            return@Canvas
        }
        // 倾斜三面投影：正面四边形 + 顶面 + 右面（滚动时相位驱动倾角变化）
        val tilt = if (rolling) 0.16f + 0.10f * sin(phase + seed) else 0.20f
        val lift = if (rolling) kotlin.math.abs(sin(phase * 1.7f + seed)) * s * 0.16f else 0f
        val ox = s * tilt
        val oy = -s * tilt * 0.72f - lift
        val front = listOf(
            Offset(0f, s * 0.14f - lift), Offset(s * (1 - tilt), s * 0.14f - lift),
            Offset(s * (1 - tilt), s - lift), Offset(0f, s - lift),
        )
        val top = listOf(front[0], front[1], front[1] + Offset(ox, oy + s * 0.14f), front[0] + Offset(ox, oy + s * 0.14f))
        val right = listOf(front[1], top[2], top[2] + Offset(0f, s * (0.86f - tilt * 0.72f)), front[2])
        fun face(points: List<Offset>, colors: List<Color>) {
            val path = Path().apply {
                moveTo(points[0].x, points[0].y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(path, Brush.linearGradient(colors))
        }
        face(top, listOf(Color.White, Color(0xFFE9E4EE)))
        face(right, listOf(Color(0xFFECE8F0), Color(0xFFD4CEDD)))
        face(front, listOf(Color.White, Color(0xFFF1EEF2)))
        // 正面点数 + 顶面/右面邻面点数（对面和 7）
        drawPips(value, front[0], front[1] - front[0], front[3] - front[0])
        drawPips(7 - value, top[0], top[1] - top[0], top[3] - top[0], alpha = 0.85f)
        drawPips((value % 6) + 1, right[0], right[1] - right[0], right[3] - right[0], alpha = 0.8f)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPips(
    value: Int,
    origin: Offset,
    xAxis: Offset,
    yAxis: Offset,
    alpha: Float = 1f,
) {
    val spots = when (value) {
        1 -> listOf(0.5f to 0.5f)
        2 -> listOf(0.28f to 0.28f, 0.72f to 0.72f)
        3 -> listOf(0.25f to 0.25f, 0.5f to 0.5f, 0.75f to 0.75f)
        4 -> listOf(0.28f to 0.28f, 0.72f to 0.28f, 0.28f to 0.72f, 0.72f to 0.72f)
        5 -> listOf(0.25f to 0.25f, 0.75f to 0.25f, 0.5f to 0.5f, 0.25f to 0.75f, 0.75f to 0.75f)
        else -> listOf(0.28f to 0.22f, 0.72f to 0.22f, 0.28f to 0.5f, 0.72f to 0.5f, 0.28f to 0.78f, 0.72f to 0.78f)
    }
    val r = xAxis.getDistance() * if (value == 1) 0.15f else 0.095f
    spots.forEach { (u, v) ->
        val center = origin + xAxis * u + yAxis * v
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFFF6B7D), Color(0xFFC8102E), Color(0xFF8F0A20)),
                center = center, radius = r,
            ),
            radius = r, center = center, alpha = alpha,
        )
    }
}

// ─── 心情选影 ───

@Composable
internal fun MoodSection(
    moodItems: Map<String, List<RecommendItem>>,
    horizontalPad: Dp,
    onSelectMood: (String) -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    val c = Prism.colors
    val landscape = windowLayout().landscape
    var selected by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        ExtraHeader("心情选影", "以心情为引，寻一部共鸣", horizontalPad)
        val tags: @Composable (List<RecommendCatalog.MoodDef>) -> Unit = { list ->
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                list.forEach { mood ->
                    val on = selected == mood.name
                    Box(
                        Modifier.clip(RoundedCornerShape(13.dp))
                            .background(Color(mood.color))
                            .then(
                                if (on) Modifier.border(2.5.dp, c.textPrimary, RoundedCornerShape(13.dp))
                                else Modifier,
                            )
                            .clickable {
                                selected = if (on) null else mood.name
                                if (!on) onSelectMood(mood.name)
                            }
                            .padding(horizontal = 24.dp, vertical = 11.dp),
                    ) {
                        Text(mood.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Column(
            Modifier.horizontalScroll(rememberScrollState())
                .padding(horizontal = horizontalPad, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (landscape) {
                tags(RecommendCatalog.moods)
            } else {
                tags(RecommendCatalog.moods.take(5))
                tags(RecommendCatalog.moods.drop(5))
            }
        }
        selected?.let { name ->
            val items = moodItems[name]
            Text(
                if (items == null) "正在为你挑…" else "$name 的时候，为你挑了 ${items.size} 部",
                color = c.textMuted, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = horizontalPad),
            )
            if (!items.isNullOrEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.id }) { item ->
                        Column(Modifier.width(104.dp).clickable { onOpen(item) }) {
                            ExtraPoster(item, 104.dp, 146.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                item.title, color = c.textPrimary, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOf(item.year.orEmpty(), scoreText(item)).filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                color = c.textMuted, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─── 新剧速递 ───

@Composable
internal fun NewDramaSection(
    decks: List<ShelfDef>,
    sectionItems: Map<String, List<RecommendItem>>,
    horizontalPad: Dp,
    onOpenDeck: (ShelfDef) -> Unit,
) {
    if (decks.isEmpty()) return
    val c = Prism.colors
    val landscape = windowLayout().landscape
    val cardWidth = if (landscape) 380.dp else 308.dp
    val stageHeight = if (landscape) 220.dp else 198.dp
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        ExtraHeader("新剧速递", "追更新的脚步，不错过每一集", horizontalPad)
        Spacer(Modifier.height(14.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(decks, key = { it.key }) { deck ->
                val items = sectionItems[deck.key].orEmpty()
                val hue = (deck.key.hashCode() and 0xFF) / 255f
                Column(Modifier.width(cardWidth).clickable { onOpenDeck(deck) }) {
                    Box(
                        Modifier.fillMaxWidth().height(stageHeight)
                            .shadow(14.dp, RoundedCornerShape(20.dp), spotColor = Color(0x40251E32))
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        Color.hsl(hue * 360f, 0.62f, 0.46f),
                                        Color.hsl(((hue + 0.14f) % 1f) * 360f, 0.72f, 0.24f),
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        items.take(3).forEachIndexed { i, item ->
                            val angle = listOf(-13f, 0f, 13f).getOrElse(i) { 0f }
                            val dy = listOf(11, 0, 11).getOrElse(i) { 0 }
                            ExtraPoster(
                                item = item, width = 94.dp, height = 132.dp, radius = 10.dp,
                                modifier = Modifier.offset(x = ((i - 1) * 68).dp, y = dy.dp)
                                    .graphicsLayer { rotationZ = angle }
                                    .border(2.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                            )
                        }
                    }
                    Spacer(Modifier.height(11.dp))
                    Text(deck.title, color = c.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                    val leader = items.firstOrNull()
                    if (leader != null) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            listOf(leader.title, scoreText(leader)).filter { it.isNotBlank() }
                                .joinToString(" · "),
                            color = c.textMuted, fontSize = 12.5.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
