package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendCatalog
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import java.util.Locale

/**
 * 推荐页三块（2026-12-30 定版效果页一模一样）：盲盒电影 / 心情选影 / 新剧速递。
 * 竖屏照定版；横屏适配：盲盒扇形与信息左右排、心情标签单排慢滚、剧场卡加宽。
 * 盲盒整块 WebView 原样搬定版 (RecommendBlindWeb), 心情原生标签自动慢滚 75/85 秒触摸暂停。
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
    // 整块 WebView 原样搬定版 CSS 3D 骰子/红卡尺寸 (RecommendBlindWeb),
    // 横屏 landscape 分支在 HTML 内 (扇形与信息左右排), 竖屏照定版不变
    val landscape = windowLayout().landscape
    BlindBoxWeb(pool = pool, landscape = landscape, onOpen = onOpen)
}

// ─── 心情选影（原生，2026-12-31 改：WebView 豆瓣海报无 Referer 裂图）───
// 数值照定版 推荐页效果-心情自动滚.html: 标签高42/圆角13/字14粗/左右内距24/间距9,
// 两排反向慢滚 75s/85s 一圈, 触摸暂停松手 0.35s 继续, 默认不展开点才出再点收起,
// 海报 Coil rememberPicModelFade 按域名补豆瓣 Referer 马上出图; 横屏单排慢滚。

private val moodGradients: Map<String, Pair<Color, Color>> = mapOf(
    "emo" to (Color(0xFF7C6CF0) to Color(0xFF9B7FF2)),
    "深夜" to (Color(0xFF23262F) to Color(0xFF3D4152)),
    "运动" to (Color(0xFF2FBF71) to Color(0xFF57D98D)),
    "专注" to (Color(0xFF37B6E8) to Color(0xFF6FD3F2)),
    "治愈" to (Color(0xFFF2A65A) to Color(0xFFF7C873)),
    "热血" to (Color(0xFFF0442E) to Color(0xFFFF7A45)),
    "清晨" to (Color(0xFFF5C518) to Color(0xFFFFD94D)),
    "雨天" to (Color(0xFF4AA8E0) to Color(0xFF7CC7EE)),
    "派对" to (Color(0xFFEC2E8C) to Color(0xFFFF5FA8)),
    "下饭" to (Color(0xFF8A5CF6) to Color(0xFFB07FF2)),
)
private val moodRow1 = listOf("emo", "深夜", "运动", "专注", "治愈")
private val moodRow2 = listOf("热血", "清晨", "雨天", "派对", "下饭")

@Composable
private fun MoodTag(name: String, selected: Boolean, onClick: () -> Unit) {
    val (c1, c2) = moodGradients[name] ?: (Color.Gray to Color.DarkGray)
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier = Modifier
            .padding(end = 9.dp)
            .height(42.dp)
            .graphicsLayer { if (selected) { scaleX = 1.04f; scaleY = 1.04f } }
            .clip(shape)
            .background(Brush.linearGradient(listOf(c1, c2)))
            .then(if (selected) Modifier.border(2.5.dp, Prism.colors.textPrimary, shape) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun MoodMarqueeRow(
    names: List<String>,
    reverse: Boolean,
    durationMs: Long,
    selected: String?,
    isPaused: () -> Boolean,
    onPick: (String) -> Unit,
) {
    var halfWidthPx by remember { mutableFloatStateOf(0f) }
    var progress by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val startPx = with(density) { 18.dp.toPx() }
    LaunchedEffect(halfWidthPx, reverse, durationMs) {
        if (halfWidthPx <= 0f) return@LaunchedEffect
        var last = -1L
        while (true) {
            withFrameMillis { frame ->
                if (last >= 0 && !isPaused()) {
                    progress = (progress + (frame - last).toFloat() / durationMs.toFloat()) % 1f
                }
                last = frame
            }
        }
    }
    val x = if (reverse) startPx - halfWidthPx + progress * halfWidthPx
            else startPx - progress * halfWidthPx
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(0.dp))) {
        Row(
            Modifier
                .wrapContentWidth(unbounded = true)
                .graphicsLayer { translationX = x },
        ) {
            // 两半完全相同, 平移一整半后无缝接回; 标签固定宽不收缩 (wrapContentWidth 不受屏宽约束)
            repeat(2) { half ->
                Row(
                    Modifier.then(
                        if (half == 0) Modifier.onSizeChanged { halfWidthPx = it.width.toFloat() }
                        else Modifier,
                    ),
                ) {
                    repeat(3) {
                        names.forEach { name ->
                            MoodTag(name, selected == name) { onPick(name) }
                        }
                    }
                }
            }
        }
        // 两边 18px 渐隐 (定版 mask), 纯视觉不挡点击
        Box(
            Modifier.align(Alignment.CenterStart).width(18.dp).height(42.dp)
                .background(Brush.horizontalGradient(listOf(Prism.colors.canvas, Color.Transparent))),
        )
        Box(
            Modifier.align(Alignment.CenterEnd).width(18.dp).height(42.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, Prism.colors.canvas))),
        )
    }
}

@Composable
internal fun MoodSection(
    moodItems: Map<String, List<RecommendItem>>,
    horizontalPad: Dp,
    onSelectMood: (String) -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    val landscape = windowLayout().landscape
    val c = Prism.colors
    var selected by remember { mutableStateOf<String?>(null) }
    var touchDown by remember { mutableStateOf(false) }
    var resumeAt by remember { mutableLongStateOf(0L) }
    val pick: (String) -> Unit = { name ->
        if (selected == name) {
            selected = null
        } else {
            selected = name
            onSelectMood(name)
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        ExtraHeader("心情选影", "以心情为引，寻一部共鸣", horizontalPad)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 4.dp)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.any { it.pressed }
                            if (pressed) {
                                touchDown = true
                            } else if (touchDown) {
                                touchDown = false
                                resumeAt = System.currentTimeMillis() + 350L
                            }
                        }
                    }
                },
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            val paused = { touchDown || System.currentTimeMillis() < resumeAt }
            if (landscape) {
                MoodMarqueeRow(moodRow1 + moodRow2, false, 75000L, selected, paused, pick)
            } else {
                MoodMarqueeRow(moodRow1, false, 75000L, selected, paused, pick)
                MoodMarqueeRow(moodRow2, true, 85000L, selected, paused, pick)
            }
        }
        val current = selected
        if (current != null) {
            val items = moodItems[current]
            Row(Modifier.padding(start = horizontalPad, end = horizontalPad, top = 10.dp)) {
                Text(current, color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (items == null) " 正在为你挑…" else " 的时候，为你挑了 ${items.size} 部",
                    color = c.textMuted, fontSize = 13.sp,
                )
            }
            if (!items.isNullOrEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.id }) { item ->
                        Column(Modifier.width(104.dp).clickable { onOpen(item) }) {
                            ExtraPoster(item, 104.dp, 146.dp, 14.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                item.title, color = c.textPrimary, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(Modifier.padding(top = 2.dp)) {
                                Text(
                                    item.year.orEmpty(), color = c.textMuted, fontSize = 12.sp,
                                    maxLines = 1,
                                )
                                val score = scoreText(item)
                                if (score.isNotBlank()) {
                                    Text(
                                        " · $score", color = Color(0xFFF5A623), fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold, maxLines = 1,
                                    )
                                }
                            }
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
        // 定版 .row padding-top 14 + .theatre-row padding-top 2 覆盖 => 2
        Spacer(Modifier.height(2.dp))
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
                    Text(deck.title, modifier = Modifier.padding(horizontal = 2.dp), color = c.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                    val leader = items.firstOrNull()
                    if (leader != null) {
                        Spacer(Modifier.height(3.dp))
                        Row(Modifier.padding(horizontal = 2.dp)) {
                            Text(
                                leader.title, color = c.textMuted, fontSize = 12.5.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            val score = scoreText(leader)
                            if (score.isNotBlank()) {
                                Text(
                                    " · $score", color = Color(0xFFF5A623), fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
