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
 * 盲盒整块 WebView 原样搬定版 (RecommendBlindWeb), 心情标签自动慢滚 75/85 秒触摸暂停。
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

// ─── 心情选影 ───

/** 定版心情标签渐变 (效果页 moods 原值) */
private val moodGradients = mapOf(
    "emo" to (0xFF7C6CF0 to 0xFF9B7FF2),
    "深夜" to (0xFF23262F to 0xFF3D4152),
    "运动" to (0xFF2FBF71 to 0xFF57D98D),
    "专注" to (0xFF37B6E8 to 0xFF6FD3F2),
    "治愈" to (0xFFF2A65A to 0xFFF7C873),
    "热血" to (0xFFF0442E to 0xFFFF7A45),
    "清晨" to (0xFFF5C518 to 0xFFFFD94D),
    "雨天" to (0xFF4AA8E0 to 0xFF7CC7EE),
    "派对" to (0xFFEC2E8C to 0xFFFF5FA8),
    "下饭" to (0xFF8A5CF6 to 0xFFB07FF2),
)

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
    // 触摸暂停: 按下即停, 松手 0.35 秒后继续 (定版效果页形态)
    var touchPaused by remember { mutableStateOf(false) }
    var resumeAt by remember { mutableLongStateOf(0L) }
    val paused = touchPaused || resumeAt > 0L
    LaunchedEffect(resumeAt) {
        if (resumeAt > 0L) {
            kotlinx.coroutines.delay(350)
            resumeAt = 0L
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        ExtraHeader("心情选影", "以心情为引，寻一部共鸣", horizontalPad)
        Box(
            Modifier.fillMaxWidth()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.any { it.pressed }
                            if (pressed != touchPaused) {
                                touchPaused = pressed
                                if (!pressed) resumeAt = System.currentTimeMillis() + 350
                            }
                        }
                    }
                }
                .padding(top = 14.dp, bottom = 4.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (landscape) {
                    // 横屏适配: 单排自动慢滚
                    MoodMarqueeRow(
                        moods = RecommendCatalog.moods,
                        durationMs = 75_000,
                        reverse = false,
                        paused = paused,
                        selected = selected,
                        onPick = { name ->
                            selected = if (selected == name) null else name
                            if (selected != null) onSelectMood(name)
                        },
                    )
                } else {
                    // 定版: 上排 75 秒向左、下排 85 秒向右慢滚, 无缝循环
                    MoodMarqueeRow(
                        moods = RecommendCatalog.moods.take(5),
                        durationMs = 75_000,
                        reverse = false,
                        paused = paused,
                        selected = selected,
                        onPick = { name ->
                            selected = if (selected == name) null else name
                            if (selected != null) onSelectMood(name)
                        },
                    )
                    MoodMarqueeRow(
                        moods = RecommendCatalog.moods.drop(5),
                        durationMs = 85_000,
                        reverse = true,
                        paused = paused,
                        selected = selected,
                        onPick = { name ->
                            selected = if (selected == name) null else name
                            if (selected != null) onSelectMood(name)
                        },
                    )
                }
            }
            // 两边渐隐 (定版 mask 18px)
            Box(
                Modifier.align(Alignment.CenterStart).width(18.dp).height(93.dp)
                    .background(Brush.horizontalGradient(listOf(c.canvas, Color.Transparent))),
            )
            Box(
                Modifier.align(Alignment.CenterEnd).width(18.dp).height(93.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, c.canvas))),
            )
        }
        // 默认不展开, 点标签才出, 再点收起
        selected?.let { name ->
            val items = moodItems[name]
            Text(
                if (items == null) "正在为你挑…" else "$name 的时候，为你挑了 ${items.size} 部",
                color = c.textMuted, fontSize = 13.sp,
                modifier = Modifier.padding(start = horizontalPad, end = horizontalPad, top = 6.dp),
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

/** 心情标签自动慢滚一排: 内容复制两份无缝循环, 起点 18px (定版 keyframes) */
@Composable
private fun MoodMarqueeRow(
    moods: List<RecommendCatalog.MoodDef>,
    durationMs: Long,
    reverse: Boolean,
    paused: Boolean,
    selected: String?,
    onPick: (String) -> Unit,
) {
    val c = Prism.colors
    var copyWidthPx by remember { mutableFloatStateOf(0f) }
    var offsetPx by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(paused, copyWidthPx, durationMs) {
        if (paused || copyWidthPx <= 0f) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val dt = (now - last).coerceIn(0L, 64L)
            last = now
            offsetPx = (offsetPx + copyWidthPx * dt / durationMs) % copyWidthPx
        }
    }
    val density = LocalDensity.current
    val startPx = with(density) { 18.dp.toPx() }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(0.dp))) {
        Row(
            modifier = Modifier
                // 定版 .mood-line{width:max-content} 等价: 轨道按内容宽不受屏幕约束,
                // 否则 Row 被 maxWidth 压住, 右边标签被挤成窄条 (2026-12-30 真机)
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer {
                    translationX = if (reverse) startPx - copyWidthPx + offsetPx
                    else startPx - offsetPx
                }
                .onSizeChanged { copyWidthPx = (it.width + with(density) { 9.dp.toPx() }) / 2f },
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            repeat(2) {
                moods.forEach { mood ->
                    val on = selected == mood.name
                    val grad = moodGradients[mood.name]
                    Box(
                        // 定版 .tag{flex:0 0 auto} 等价: 标签不收缩
                        Modifier.wrapContentWidth().height(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(
                                if (grad != null) Brush.linearGradient(
                                    listOf(Color(grad.first), Color(grad.second)),
                                ) else Brush.linearGradient(listOf(Color(mood.color), Color(mood.color))),
                            )
                            .then(
                                if (on) Modifier.border(2.5.dp, c.textPrimary, RoundedCornerShape(13.dp))
                                else Modifier,
                            )
                            .clickable { onPick(mood.name) }
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(mood.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
