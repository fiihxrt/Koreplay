package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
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
import com.github.tvbox.osc.mobile.ext.zhuiju.data.BlindQuota
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import java.util.Locale

/**
 * 推荐页三块（2026-12-30 定版效果页一模一样）：盲盒电影 / 心情选影 / 新剧速递。
 * 竖屏照定版；横屏适配：盲盒扇形与信息左右排、心情标签单排慢滚、剧场卡加宽。
 * 盲盒原生三面投影骰子, 心情原生标签自动慢滚 75/85 秒触摸暂停。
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

// 盲盒原生 (2026-12-31 Kimura 令改原生): 数值照定版效果页抄
// 红卡 margin14/圆角22/padding30,18,16/渐变120deg #7b1e8f #c21847 42% #f0342c 72% #ff7a1a
// 扇形高118 海报74x104 圆角9 重叠-9 旋转-17/-8.5/0/8.5/17 下移12/3/0/3/12
// 骰子46/32 三面投影立方体 待机倾斜显三面 翻滚1550ms 停下正面正对
// 海报 Coil rememberPicModelFade 带豆瓣 Referer 不裂; 横屏扇形信息左右排不抖
@Composable
internal fun BlindBoxSection(
    pool: List<Pair<String, RecommendItem>>,
    horizontalPad: Dp,
    onOpen: (RecommendItem) -> Unit,
) {
    val landscape = windowLayout().landscape
    val scope = rememberCoroutineScope()
    var left by remember { mutableStateOf(BlindQuota.load().left) }
    var busy by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Pair<String, RecommendItem>?>(null) }
    var dice by remember { mutableStateOf(5 to 2) }
    var rollTick by remember { mutableStateOf(0) }
    var fanSeed by remember { mutableStateOf(0) }
    val fan = remember(pool, fanSeed) {
        if (pool.isEmpty()) emptyList()
        else List(5) { pool[(fanSeed * 7 + it * 13 + 3) % pool.size].second }
    }
    val gradient = Brush.linearGradient(
        listOf(Color(0xFF7B1E8F), Color(0xFFC21847), Color(0xFFF0342C), Color(0xFFFF7A1A)),
    )
    @Composable
    fun Fan() {
        Box(Modifier.fillMaxWidth().height(118.dp), contentAlignment = Alignment.TopCenter) {
            Row(horizontalArrangement = Arrangement.Center,
                modifier = Modifier.wrapContentWidth(unbounded = true)) {
                if (fan.isEmpty()) {
                    // 池子加载中占位: 5 张渐变卡 (无字), 扇形不整排空白
                    repeat(5) { i ->
                        val rot = listOf(-17f, -8.5f, 0f, 8.5f, 17f)[i]
                        val dy = listOf(12, 3, 0, 3, 12)[i]
                        Box(
                            Modifier.offset(x = (-9 * (i - 2)).dp, y = dy.dp)
                                .graphicsLayer { rotationZ = rot; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1.3f) }
                                .width(74.dp).height(104.dp).clip(RoundedCornerShape(9.dp))
                                .background(Brush.linearGradient(listOf(
                                    Color.hsl(260f + i * 22f, 0.65f, 0.55f),
                                    Color.hsl(300f + i * 22f, 0.70f, 0.32f))))
                                .border(2.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                        )
                    }
                }
                fan.forEachIndexed { i, item ->
                    val rot = listOf(-17f, -8.5f, 0f, 8.5f, 17f)[i]
                    val dy = listOf(12, 3, 0, 3, 12)[i]
                    Box(
                        Modifier.offset(x = (-9 * (i - 2)).dp, y = dy.dp)
                            .graphicsLayer { rotationZ = rot; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1.3f) }
                            .width(74.dp).height(104.dp).clip(RoundedCornerShape(9.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF8A5CF6), Color(0xFF3B2A7A))))
                            .border(2.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                    ) {
                        AsyncImage(
                            model = rememberPicModelFade(item.fullPosterPath.ifEmpty { item.fullBackdropPath }),
                            contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
    @Composable
    fun Bottom() {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)) {
                BlindDie(size = 46.dp, face = dice.first, rollTick = rollTick, spinX = 3, spinY = 2, tiltX = -18f, tiltY = -24f)
                Spacer(Modifier.width(14.dp))
                BlindDie(size = 32.dp, face = dice.second, rollTick = rollTick, spinX = 2, spinY = 3, tiltX = -20f, tiltY = 27f)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("盲盒电影", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("未知的下一部，是命运的安排", color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 3.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = if (pool.isEmpty() || left <= 0 || busy) 0.55f else 1f))
                        .clickable(enabled = pool.isNotEmpty() && left > 0 && !busy) {
                            val consumed = BlindQuota.consume() ?: return@clickable
                            left = consumed.left; busy = true; pick = null
                            dice = kotlin.random.Random.nextInt(1, 7) to kotlin.random.Random.nextInt(1, 7); rollTick++
                            scope.launch {
                                repeat(12) { fanSeed++; delay(118) }
                                pick = pool.random(); opened = true; busy = false
                            }
                        }
                        .padding(horizontal = 20.dp, vertical = 9.dp),
                ) {
                    Text(
                        when {
                            pool.isEmpty() -> "加载中…"
                            busy -> "命运转动中…"
                            left <= 0 -> "今日次数已用完，明天再来"
                            opened -> "↻  再开一次"
                            else -> "▶  开启未知"
                        },
                        color = Color(0xFFD81F3C), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    if (left > BlindQuota.MAX_PER_DAY) "今日剩余 $left 次（含观影奖励）"
                    else "今日剩余 $left/${BlindQuota.MAX_PER_DAY} 次",
                    color = Color.White.copy(alpha = 0.92f), fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp)
            .shadow(14.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp)).background(gradient)
            .padding(start = 18.dp, end = 18.dp, top = 30.dp, bottom = 16.dp),
    ) {
        if (landscape) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Fan() }
                Box(Modifier.weight(1f)) { Bottom() }
            }
        } else {
            Fan()
            Spacer(Modifier.height(6.dp))
            Bottom()
        }
        pick?.let { (label, item) ->
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(58.dp).height(82.dp).clip(RoundedCornerShape(9.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF8A5CF6), Color(0xFF3B2A7A))))) {
                    AsyncImage(
                        model = rememberPicModelFade(item.fullPosterPath.ifEmpty { item.fullBackdropPath }),
                        contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f).padding(start = 13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(label, color = Color(0xFF7A2B00), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(start = 7.dp).clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFFFD76A).copy(alpha = 0.92f)).padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                    val meta = listOf(scoreText(item), item.year.orEmpty(), item.genreTitle.orEmpty())
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    Text("$meta\n🎲 ${dice.first} + ${dice.second} = ${dice.first + dice.second} 点，命运挑的，就它了",
                        color = Color.White.copy(alpha = 0.94f), fontSize = 12.5.sp, lineHeight = 19.sp,
                        modifier = Modifier.padding(top = 4.dp))
                }
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp)).background(Color.White)
                        .clickable { onOpen(item) }.padding(horizontal = 15.dp, vertical = 9.dp),
                ) {
                    Text("就看它", color = Color(0xFFD81F3C), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

/** 真立方体三面投影: 8 顶点旋转+透视投影, 可见面按法线朝向绘制, 点数随面投影 */
@Composable
private fun BlindDie(size: Dp, face: Int, rollTick: Int, spinX: Int, spinY: Int, tiltX: Float, tiltY: Float) {
    // 面映射: 正5 背2 右3 左4 顶1 底6 (对面和7); 待机5/2正面倾斜显三面
    val faceRot = mapOf(5 to (0f to 0f), 2 to (0f to 180f), 3 to (0f to -90f),
        4 to (0f to 90f), 1 to (-90f to 0f), 6 to (90f to 0f))
    var rx by remember { mutableFloatStateOf(faceRot.getValue(face).first + tiltX) }
    var ry by remember { mutableFloatStateOf(faceRot.getValue(face).second + tiltY) }
    var bounce by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(rollTick) {
        if (rollTick == 0) return@LaunchedEffect
        val (tx, ty) = faceRot.getValue(face)
        val startX = rx; val startY = ry
        val endX = tx + 360f * kotlin.math.ceil((startX + 360f * spinX - tx) / 360f)
        val endY = ty + 360f * kotlin.math.ceil((startY + 360f * spinY - ty) / 360f)
        var start = -1L
        while (true) {
            var done = false
            withFrameMillis { frame ->
                if (start < 0) start = frame
                val t = ((frame - start).toFloat() / 1550f).coerceIn(0f, 1f)
                val e = 1f - (1f - t) * (1f - t) * (1f - t)
                rx = startX + (endX - startX) * e
                ry = startY + (endY - startY) * e
                bounce = -26f * sin(t * Math.PI.toFloat()) * (1f - t * 0.6f)
                done = t >= 1f
            }
            if (done) break
        }
        rx = endX; ry = endY; bounce = 0f
    }
    Canvas(Modifier.width(size * 1.45f).height(size * 1.45f).offset(y = bounce.dp)) {
        val half = this.size.minDimension * 0.34f
        val cx = this.size.width / 2f; val cy = this.size.height / 2f
        val ax = Math.toRadians(rx.toDouble()); val ay = Math.toRadians(ry.toDouble())
        fun project(x: Float, y: Float, z: Float): Offset {
            val y1 = y * cos(ax).toFloat() - z * sin(ax).toFloat()
            val z1 = y * sin(ax).toFloat() + z * cos(ax).toFloat()
            val x2 = x * cos(ay).toFloat() + z1 * sin(ay).toFloat()
            val z2 = -x * sin(ay).toFloat() + z1 * cos(ay).toFloat()
            val scale = 1f / (1f - (z2 / half) * 0.045f) // CSS perspective520/半边23 同比例
            return Offset(cx + x2 * scale, cy + y1 * scale)
        }
        fun normalZ(nx: Float, ny: Float, nz: Float): Float {
            val z1 = ny * sin(ax).toFloat() + nz * cos(ax).toFloat()
            return -nx * sin(ay).toFloat() + z1 * cos(ay).toFloat()
        }
        // 面: 值, 法线, 四角(面内坐标), 底色
        data class FaceDef(val v: Int, val n: Triple<Float, Float, Float>,
            val corners: List<Triple<Float, Float, Float>>, val color: Color)
        val h = half
        val faces = listOf(
            FaceDef(5, Triple(0f, 0f, 1f), listOf(Triple(-h, -h, h), Triple(h, -h, h), Triple(h, h, h), Triple(-h, h, h)), Color(0xFFFFFFFF)),
            FaceDef(2, Triple(0f, 0f, -1f), listOf(Triple(h, -h, -h), Triple(-h, -h, -h), Triple(-h, h, -h), Triple(h, h, -h)), Color(0xFFD8D2DF)),
            FaceDef(3, Triple(1f, 0f, 0f), listOf(Triple(h, -h, h), Triple(h, -h, -h), Triple(h, h, -h), Triple(h, h, h)), Color(0xFFE8E3EE)),
            FaceDef(4, Triple(-1f, 0f, 0f), listOf(Triple(-h, -h, -h), Triple(-h, -h, h), Triple(-h, h, h), Triple(-h, h, -h)), Color(0xFFDCD5E6)),
            FaceDef(1, Triple(0f, -1f, 0f), listOf(Triple(-h, -h, -h), Triple(h, -h, -h), Triple(h, -h, h), Triple(-h, -h, h)), Color(0xFFF6F3F8)),
            FaceDef(6, Triple(0f, 1f, 0f), listOf(Triple(-h, h, h), Triple(h, h, h), Triple(h, h, -h), Triple(-h, h, -h)), Color(0xFFCFC8DA)),
        )
        val pips = mapOf(
            1 to listOf(0f to 0f),
            2 to listOf(-0.44f to -0.44f, 0.44f to 0.44f),
            3 to listOf(-0.48f to -0.48f, 0f to 0f, 0.48f to 0.48f),
            4 to listOf(-0.44f to -0.44f, 0.44f to -0.44f, -0.44f to 0.44f, 0.44f to 0.44f),
            5 to listOf(-0.48f to -0.48f, 0.48f to -0.48f, 0f to 0f, -0.48f to 0.48f, 0.48f to 0.48f),
            6 to listOf(-0.44f to -0.52f, 0.44f to -0.52f, -0.44f to 0f, 0.44f to 0f, -0.44f to 0.52f, 0.44f to 0.52f),
        )
        drawOval(color = Color(0xFF320012).copy(alpha = 0.42f),
            topLeft = Offset(cx - half * 1.05f, cy + half * 1.18f),
            size = androidx.compose.ui.geometry.Size(half * 2.1f, half * 0.34f),
            alpha = 1f, style = androidx.compose.ui.graphics.drawscope.Fill,
            colorFilter = null, blendMode = androidx.compose.ui.graphics.BlendMode.SrcOver)
        faces.filter { normalZ(it.n.first, it.n.second, it.n.third) > 0.01f }
            .sortedBy { normalZ(it.n.first, it.n.second, it.n.third) }
            .forEach { f ->
                val pts = f.corners.map { project(it.first, it.second, it.third) }
                val r = half * 0.30f
                fun toward(a: Offset, b: Offset, d: Float): Offset {
                    val dx = b.x - a.x; val dy = b.y - a.y
                    val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                    return Offset(a.x + dx / len * d, a.y + dy / len * d)
                }
                val path = Path().apply {
                    for (i in pts.indices) {
                        val prev = pts[(i + pts.size - 1) % pts.size]
                        val cur = pts[i]; val next = pts[(i + 1) % pts.size]
                        val a = toward(cur, prev, r); val b = toward(cur, next, r)
                        if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y)
                        // 圆角用二次曲线采样 lineTo (quadraticBezierTo 不在本体1.0.77契约内)
                        for (step in 1..4) {
                            val t = step / 4f; val mt = 1f - t
                            lineTo(mt * mt * a.x + 2f * mt * t * cur.x + t * t * b.x,
                                mt * mt * a.y + 2f * mt * t * cur.y + t * t * b.y)
                        }
                    }
                    close()
                }
                // 正面停下也不平面: 斜向明暗渐变 + 顶部高光边 + 底部暗边 = 圆角立方体体积感
                drawPath(path, Brush.linearGradient(
                    listOf(Color.White, f.color, Color(0xFFC9BCD6)),
                    start = pts[0], end = pts[2]))
                drawPath(path, Color(0xFF78606E).copy(alpha = 0.45f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f))
                drawLine(Color.White.copy(alpha = 0.95f),
                    start = toward(pts[0], pts[1], r * 0.9f),
                    end = toward(pts[1], pts[0], r * 0.9f), strokeWidth = half * 0.07f)
                drawLine(Color(0xFF8A7396).copy(alpha = 0.55f),
                    start = toward(pts[3], pts[2], r * 0.9f),
                    end = toward(pts[2], pts[3], r * 0.9f), strokeWidth = half * 0.07f)
                // 面内坐标系: 角0->角1 为 u, 角0->角3 为 v
                pips.getValue(f.v).forEach { (u, v) ->
                    val fu = (u + 1f) / 2f; val fv = (v + 1f) / 2f
                    val top = Offset(pts[0].x + (pts[1].x - pts[0].x) * fu, pts[0].y + (pts[1].y - pts[0].y) * fu)
                    val bot = Offset(pts[3].x + (pts[2].x - pts[3].x) * fu, pts[3].y + (pts[2].y - pts[3].y) * fu)
                    val center = Offset(top.x + (bot.x - top.x) * fv, top.y + (bot.y - top.y) * fv)
                    // 点随面透视压扁 (定版 CSS 面内圆点): 半径按 u/v 轴投影长, 顶/侧面不溢出不被裁
                    val frac = if (f.v == 1) 0.30f else 0.19f
                    val axisU = kotlin.math.sqrt(
                        (pts[1].x - pts[0].x) * (pts[1].x - pts[0].x) +
                        (pts[1].y - pts[0].y) * (pts[1].y - pts[0].y)) / 2f
                    val axisV = kotlin.math.sqrt(
                        (pts[3].x - pts[0].x) * (pts[3].x - pts[0].x) +
                        (pts[3].y - pts[0].y) * (pts[3].y - pts[0].y)) / 2f
                    val ru = axisU * frac; val rv = axisV * frac
                    drawOval(color = Color(0xFF8F0A20),
                        topLeft = Offset(center.x - ru, center.y - rv),
                        size = androidx.compose.ui.geometry.Size(ru * 2f, rv * 2f),
                        alpha = 1f, style = androidx.compose.ui.graphics.drawscope.Fill,
                        colorFilter = null, blendMode = androidx.compose.ui.graphics.BlendMode.SrcOver)
                    drawOval(color = Color(0xFFFF6B7D),
                        topLeft = Offset(center.x - ru * 0.28f - ru * 0.62f, center.y - rv * 0.30f - rv * 0.62f),
                        size = androidx.compose.ui.geometry.Size(ru * 1.24f, rv * 1.24f),
                        alpha = 1f, style = androidx.compose.ui.graphics.drawscope.Fill,
                        colorFilter = null, blendMode = androidx.compose.ui.graphics.BlendMode.SrcOver)
                }
            }
    }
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
