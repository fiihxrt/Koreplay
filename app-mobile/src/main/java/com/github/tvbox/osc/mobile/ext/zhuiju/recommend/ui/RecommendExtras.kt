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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
                    (0..4).forEach { i -> // 布局序 0..4 紧挨叠压 (步距56=74-18, 总宽298/卡内348=86% 同定版); zIndex 中间最高, 勿用绘制序打乱布局 (1.0.25 中间空档切边根因)
                        val rot = listOf(-17f, -8.5f, 0f, 8.5f, 17f)[i]
                        val dy = listOf(12, 3, 0, 3, 12)[i]
                        Box(
                            Modifier.offset(x = (36 - 18 * i).dp, y = dy.dp).zIndex(listOf(1f, 2f, 3f, 2f, 1f)[i])
                                .graphicsLayer { rotationZ = rot; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1.3f) }
                                .width(74.dp).height(104.dp).shadow(10.dp, RoundedCornerShape(9.dp)).clip(RoundedCornerShape(9.dp))
                                .background(Brush.linearGradient(listOf(
                                    Color.hsl(260f + i * 22f, 0.65f, 0.55f),
                                    Color.hsl((300f + i * 22f) % 360f, 0.70f, 0.32f))))
                                .border(2.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                        )
                    }
                } else (0..4).forEach { i -> val item = fan[i] // else 不可省: 池空时 fan 为空列表, 无条件 fan[i] 首屏下标越界闪退 (1.0.24)
                    val rot = listOf(-17f, -8.5f, 0f, 8.5f, 17f)[i]
                    val dy = listOf(12, 3, 0, 3, 12)[i]
                    Box(
                        Modifier.offset(x = (36 - 18 * i).dp, y = dy.dp).zIndex(listOf(1f, 2f, 3f, 2f, 1f)[i])
                            .graphicsLayer { rotationZ = rot; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1.3f) }
                            .width(74.dp).height(104.dp).shadow(10.dp, RoundedCornerShape(9.dp)).clip(RoundedCornerShape(9.dp))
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
                BlindDie(size = 46.dp, face = dice.first, rollTick = rollTick, spinX = 3, spinY = 2, tiltX = -11f, tiltY = -15f)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.padding(bottom = 2.dp)) { BlindDie(size = 32.dp, face = dice.second, rollTick = rollTick, spinX = 2, spinY = 3, tiltX = -14f, tiltY = 18f) }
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
                // 演示重置: 照定版 .blind-reset 白.65 10.5 下划线 padding-top4, 测骰子转动用
                Text(
                    "演示重置",
                    color = Color.White.copy(alpha = 0.65f), fontSize = 10.5.sp,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.padding(top = 4.dp)
                        .clickable { left = BlindQuota.reset().left },
                )
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp)
            .shadow(14.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp)).background(gradient)
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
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

/** 椭圆路径 (drawOval 不在本体1.0.77契约内, 用 lineTo 采样) */
private fun ovalPath(cx: Float, cy: Float, rx: Float, ry: Float): Path = Path().apply {
    for (i in 0..24) {
        val a = i / 24f * 2f * Math.PI.toFloat()
        val x = cx + rx * cos(a); val y = cy + ry * sin(a)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** 定版 HTML 立方体照抄: 面映射 front1/back6/right3/left4/top5/bottom2,
 *  FACE_ROT 1:[0,0] 6:[0,180] 3:[0,-90] 4:[0,90] 5:[-90,0] 2:[90,0],
 *  待机大骰 tilt(-11,-15) 小骰(-14,18), perspective:520px, 面圆角17%,
 *  面渐变/边框/内阴影照 .cube .face, 点19%(1点30%)径向渐变 #ff6b7d/#c8102e/#8f0a20,
 *  底影 left/right6% bottom-9 h9 rgba(50,0,18,.45) blur4,
 *  翻滚 transition 1.55s cubic-bezier(.12,.82,.18,1) + 跳跃关键帧照 rollDie animate。 */
@Composable
private fun BlindDie(size: Dp, face: Int, rollTick: Int, spinX: Int, spinY: Int, tiltX: Float, tiltY: Float) {
    val faceRot = mapOf(1 to (0f to 0f), 6 to (0f to 180f), 3 to (0f to -90f),
        4 to (0f to 90f), 5 to (-90f to 0f), 2 to (90f to 0f))
    var rx by remember { mutableFloatStateOf(faceRot.getValue(face).first + tiltX) }
    var ry by remember { mutableFloatStateOf(faceRot.getValue(face).second + tiltY) }
    var bounce by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(rollTick) {
        if (rollTick == 0) return@LaunchedEffect
        val (tx, ty) = faceRot.getValue(face)
        val startX = rx; val startY = ry
        val endX = tx + 360f * kotlin.math.ceil((startX + 360f * spinX - tx) / 360f)
        val endY = ty + 360f * kotlin.math.ceil((startY + 360f * spinY - ty) / 360f)
        // cubic-bezier(.12,.82,.18,1) 数值求解 y(x)
        fun bezier(t: Float): Float {
            var lo = 0f; var hi = 1f; var u = t
            repeat(24) {
                u = (lo + hi) / 2f
                val mt = 1f - u
                val x = 3f * mt * mt * u * 0.12f + 3f * mt * u * u * 0.18f + u * u * u
                if (x < t) lo = u else hi = u
            }
            val mt = 1f - u
            return 3f * mt * mt * u * 0.82f + 3f * mt * u * u * 1f + u * u * u
        }
        // 跳跃关键帧: 0→-26(.28)→0(.52)→-13(.72)→0(.88)→-4(.95)→0
        val keys = listOf(0f to 0f, 0.28f to -26f, 0.52f to 0f, 0.72f to -13f, 0.88f to 0f, 0.95f to -4f, 1f to 0f)
        fun bounceAt(t: Float): Float {
            for (i in 1 until keys.size) {
                if (t <= keys[i].first) {
                    val (t0, v0) = keys[i - 1]; val (t1, v1) = keys[i]
                    val f = if (t1 > t0) (t - t0) / (t1 - t0) else 0f
                    return v0 + (v1 - v0) * (f * f * (3f - 2f * f))
                }
            }
            return 0f
        }
        var start = -1L
        while (true) {
            var done = false
            withFrameMillis { frame ->
                if (start < 0) start = frame
                val t = ((frame - start).toFloat() / 1550f).coerceIn(0f, 1f)
                val e = bezier(t)
                rx = startX + (endX - startX) * e
                ry = startY + (endY - startY) * e
                bounce = bounceAt(t)
                done = t >= 1f
            }
            if (done) break
        }
        rx = endX; ry = endY; bounce = 0f
    }
    // 布局尺寸=定版 die 46/32, 画布放大 1.3 倍居中溢出绘制 (顶面/侧面不裁, 不撑布局)
    Box(Modifier.width(size).height(size).offset(y = bounce.dp)) {
        Canvas(Modifier.width(size * 1.3f).height(size * 1.3f)
            .offset(x = size * -0.15f, y = size * -0.15f)) {
            val half = this.size.minDimension / 1.3f / 2f
            val cx = this.size.width / 2f; val cy = this.size.height / 2f
            val ax = Math.toRadians(rx.toDouble()); val ay = Math.toRadians(ry.toDouble())
            // CSS rotateX(rx) rotateY(ry): 先 rotateY 后 rotateX; perspective:520 (dp 同比例)
            fun project(x: Float, y: Float, z: Float): Offset {
                val x1 = x * cos(ay).toFloat() + z * sin(ay).toFloat()
                val z1 = -x * sin(ay).toFloat() + z * cos(ay).toFloat()
                val y2 = y * cos(ax).toFloat() - z1 * sin(ax).toFloat()
                val z2 = y * sin(ax).toFloat() + z1 * cos(ax).toFloat()
                val persp = 520f * (half / 23f)
                val scale = persp / (persp - z2)
                return Offset(cx + x1 * scale, cy + y2 * scale)
            }
            fun normalZ(nx: Float, ny: Float, nz: Float): Float {
                val z1 = -nx * sin(ay).toFloat() + nz * cos(ay).toFloat()
                return ny * sin(ax).toFloat() + z1 * cos(ax).toFloat()
            }
            data class FaceDef(val v: Int, val n: Triple<Float, Float, Float>,
                val corners: List<Triple<Float, Float, Float>>, val c1: Color, val c2: Color)
            val h = half
            // 面色照定版渐变 145deg 两端色
            val faces = listOf(
                FaceDef(1, Triple(0f, 0f, 1f), listOf(Triple(-h, -h, h), Triple(h, -h, h), Triple(h, h, h), Triple(-h, h, h)), Color(0xFFFFFFFF), Color(0xFFF1EEF2)),
                FaceDef(6, Triple(0f, 0f, -1f), listOf(Triple(h, -h, -h), Triple(-h, -h, -h), Triple(-h, h, -h), Triple(h, h, -h)), Color(0xFFE6E2EA), Color(0xFFCFC9D6)),
                FaceDef(3, Triple(1f, 0f, 0f), listOf(Triple(h, -h, h), Triple(h, -h, -h), Triple(h, h, -h), Triple(h, h, h)), Color(0xFFECE8F0), Color(0xFFD4CEDD)),
                FaceDef(4, Triple(-1f, 0f, 0f), listOf(Triple(-h, -h, -h), Triple(-h, -h, h), Triple(-h, h, h), Triple(-h, h, -h)), Color(0xFFDDD7E4), Color(0xFFC2BACA)),
                FaceDef(5, Triple(0f, -1f, 0f), listOf(Triple(-h, -h, -h), Triple(h, -h, -h), Triple(h, -h, h), Triple(-h, -h, h)), Color(0xFFFFFFFF), Color(0xFFE9E4EE)),
                FaceDef(2, Triple(0f, 1f, 0f), listOf(Triple(-h, h, h), Triple(h, h, h), Triple(h, h, -h), Triple(-h, h, -h)), Color(0xFFD8D2DF), Color(0xFFBDB4C8)),
            )
            // 点位照定版 PIP 百分比换算 -1..1
            val pips = mapOf(
                1 to listOf(0f to 0f),
                2 to listOf(-0.44f to -0.44f, 0.44f to 0.44f),
                3 to listOf(-0.48f to -0.48f, 0f to 0f, 0.48f to 0.48f),
                4 to listOf(-0.44f to -0.44f, 0.44f to -0.44f, -0.44f to 0.44f, 0.44f to 0.44f),
                5 to listOf(-0.48f to -0.48f, 0.48f to -0.48f, 0f to 0f, -0.48f to 0.48f, 0.48f to 0.48f),
                6 to listOf(-0.44f to -0.52f, 0.44f to -0.52f, -0.44f to 0f, 0.44f to 0f, -0.44f to 0.52f, 0.44f to 0.52f),
            )
            // 底影照定版 .die::after: left/right 6%(宽88%), bottom-9 h9(中心在底下4.5),
            // rgba(50,0,18,.45) blur4; 9层椭圆逐层扩散近似 blur, 中心累积约.45
            val shadowCy = cy + half + half * 0.196f
            for (i in 8 downTo 0) {
                drawPath(ovalPath(cx, shadowCy, half * 0.88f + i * half * 0.045f, half * 0.196f + i * half * 0.028f),
                    Color(0xFF320012).copy(alpha = 0.065f))
            }
            faces.filter { normalZ(it.n.first, it.n.second, it.n.third) > 0.01f }
                .sortedBy { normalZ(it.n.first, it.n.second, it.n.third) }
                .forEach { f ->
                    val pts = f.corners.map { project(it.first, it.second, it.third) }
                    val r = half * 0.34f // border-radius:17% (面宽 2*half)
                    fun toward(a: Offset, b: Offset, d: Float): Offset {
                        val dx = b.x - a.x; val dy = b.y - a.y
                        val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                        return Offset(a.x + dx / len * d, a.y + dy / len * d)
                    }
                    fun edgeLen(a: Offset, b: Offset): Float {
                        val dx = b.x - a.x; val dy = b.y - a.y
                        return kotlin.math.sqrt(dx * dx + dy * dy)
                    }
                    val path = Path().apply {
                        for (i in pts.indices) {
                            val prev = pts[(i + pts.size - 1) % pts.size]
                            val cur = pts[i]; val next = pts[(i + 1) % pts.size]
                            // CSS border-radius:17% 是椭圆角, 每边圆角不超过该边长45%
                            // (顶面短边不被圆角吃掉, 否则面形发硬/点成线)
                            val a = toward(cur, prev, minOf(r, edgeLen(cur, prev) * 0.45f))
                            val b = toward(cur, next, minOf(r, edgeLen(cur, next) * 0.45f))
                            if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y)
                            for (step in 1..6) {
                                val t = step / 6f; val mt = 1f - t
                                lineTo(mt * mt * a.x + 2f * mt * t * cur.x + t * t * b.x,
                                    mt * mt * a.y + 2f * mt * t * cur.y + t * t * b.y)
                            }
                        }
                        close()
                    }
                    drawPath(path, Brush.linearGradient(listOf(f.c1, f.c2), start = pts[0], end = pts[2]))
                    // 定版 .face 内阴影三层: inset 0 0 0 2px 白.65 / inset -6px -8px 14px
                    // rgba(90,60,90,.18) / inset 5px 6px 12px 白.9。用对角渐变罩面近似:
                    // 左上白高光→中部透明→右下暗角, 侧面不再整块灰 (小骰 32px 时
                    // inset 5/6/12 覆盖大半面, 这层是侧面显浅的关键, 不能省)
                    drawPath(path, Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.62f), Color.White.copy(alpha = 0.10f),
                            Color.Transparent, Color(0xFF5A3C5A).copy(alpha = 0.18f)),
                        start = pts[0], end = pts[2]))
                    drawPath(path, Color.White.copy(alpha = 0.65f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = half * 0.05f))
                    drawPath(path, Color(0xFF785A6E).copy(alpha = 0.28f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f))
                    // 点画在面平面内: 面内圆逐点投影, 顶/侧面不溢出面外
                    val uDir = Triple((f.corners[1].first - f.corners[0].first) / (2f * h),
                        (f.corners[1].second - f.corners[0].second) / (2f * h),
                        (f.corners[1].third - f.corners[0].third) / (2f * h))
                    val vDir = Triple((f.corners[3].first - f.corners[0].first) / (2f * h),
                        (f.corners[3].second - f.corners[0].second) / (2f * h),
                        (f.corners[3].third - f.corners[0].third) / (2f * h))
                    fun pipPath(cu: Float, cv: Float, radius: Float): Path {
                        val path = Path()
                        for (step in 0..20) {
                            val a = step / 20f * 2f * Math.PI.toFloat()
                            val du = cu + radius * cos(a); val dv = cv + radius * sin(a)
                            val pt = project(
                                f.corners[0].first + uDir.first * (du + h) + vDir.first * (dv + h),
                                f.corners[0].second + uDir.second * (du + h) + vDir.second * (dv + h),
                                f.corners[0].third + uDir.third * (du + h) + vDir.third * (dv + h))
                            if (step == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                        }
                        path.close(); return path
                    }
                    pips.getValue(f.v).forEach { (u, v) ->
                        val frac = if (f.v == 1) 0.30f else 0.19f
                        // 薄面 (法线 z<0.35, 待机顶条) 点整体缩到 55%: 6 点三行在
                        // 压扁面里不连成红线, 保持分离的压扁椭圆点
                        val faceNz = normalZ(f.n.first, f.n.second, f.n.third)
                        val radius = frac * h * if (faceNz < 0.35f) 0.55f else 1f
                        val cu = u * h; val cv = v * h
                        // 定版点: radial-gradient(circle at 35% 30%, #ff6b7d, #c8102e 62%,
                        // #8f0a20) + inset 0 2px 3px 黑.35 + 0 1px 1px 白.7。
                        // 单层径向渐变填充面内圆投影 (顶面自然压扁成椭圆点, 不成线);
                        // 不再三层实心圆叠高光 (那是红珠子感根源)
                        fun facePt(du: Float, dv: Float): Offset = project(
                            f.corners[0].first + uDir.first * (du + h) + vDir.first * (dv + h),
                            f.corners[0].second + uDir.second * (du + h) + vDir.second * (dv + h),
                            f.corners[0].third + uDir.third * (du + h) + vDir.third * (dv + h))
                        val center = facePt(cu, cv)
                        val edge = facePt(cu + radius, cv)
                        val gradR = edgeLen(center, edge).coerceAtLeast(1f)
                        // 渐变中心在点面内 35%/30% 处 (左上偏 -15%/-20% 半径)
                        val gradC = facePt(cu - radius * 0.30f, cv - radius * 0.40f)
                        drawPath(pipPath(cu, cv, radius), Brush.radialGradient(
                            colorStops = arrayOf(0f to Color(0xFFFF6B7D),
                                0.62f to Color(0xFFC8102E), 1f to Color(0xFF8F0A20)),
                            center = gradC, radius = gradR * 1.35f))
                    }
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
