package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

private val CalOrange = Color(0xFFF5A623)
private val CalPanel = Color(0xE61A1A1A)
private val CalGreen = Color(0xFF2ECC71)

/**
 * 字幕样式调校全屏层（照参照视频）：单指拖拽预览字幕位置（中轴吸附）、双指捏合字号，
 * 字号/粗细滑杆、直接输入数值（字号·距底·偏移·粗细）、三预设、重置/完成、双语预览行。
 * 所有改动实时写回 PlayerSession 并持久化，真实字幕同款生效。
 */
@Composable
fun SubtitleStyleCalibrator(onDone: () -> Unit) {
    // 照原生写法藏壳子导航栏：MobileRoot 在 Tabs 页提供 LocalSetAppNavigationHidden，
    // 子页面 LaunchedEffect 把 hideAppNavigation 置真，showNav 随之关（原生 RecommendScreen 同款）。
    // 调校层自己发，播放页/设置页两个入口都覆盖；详情页是独立 Page 本来就没有导航栏。
    val setAppNavigationHidden = com.github.tvbox.osc.mobile.ui.adaptive.LocalSetAppNavigationHidden.current
    androidx.compose.runtime.LaunchedEffect(setAppNavigationHidden) { setAppNavigationHidden(true) }
    DisposableEffect(setAppNavigationHidden) {
        onDispose { setAppNavigationHidden(false) }
    }
    BackHandler { onDone() }
    val store = SubtitleStyleStore
    val density = LocalDensity.current
    var showNumeric by remember { mutableStateOf(false) }
    var sliderDragging by remember { mutableStateOf(false) }
    val centered = store.offsetXDp == 0
    // 不在根层消费指针：Final pass 全消费会抢断 Slider 的拖动（只能点击跳值、
    // 拖不动）。调校期间播放器 GestureLayer 已停用、控件已隐藏，空白拖动
    // 不会穿透触发 seek，不需要根层拦截。
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 中轴虚线（用细条近似）
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxSize().padding(horizontal = 0.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.width(1.dp).fillMaxSize().background(Color(0x662ECC71)))
        }
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                .width(if (maxWidth > maxHeight) (maxWidth * 0.46f).coerceAtMost(460.dp) else (maxWidth * 0.92f).coerceAtMost(380.dp))
                .heightIn(max = maxHeight * 0.62f)
                .clip(RoundedCornerShape(20.dp)).background(CalPanel)
                // 拖滑杆时禁面板滚动，滚动不抢拖动
                .verticalScroll(rememberScrollState(), enabled = !sliderDragging)
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("字幕调校", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "高度 ${store.bottomDp}dp · " +
                            if (centered) "中轴线居中 ✓" else "水平 ${if (store.offsetXDp > 0) "+" else ""}${store.offsetXDp}",
                        color = Color(0xFF9AA0A6), fontSize = 11.sp,
                    )
                    Text("单指拖拽位置(中轴吸附) · 双指捏合字号", color = Color(0xFF9AA0A6), fontSize = 11.sp)
                }
                TextButton(onClick = { store.reset() }) {
                    Text("重置", color = Color.White)
                }
                Button(
                    onClick = onDone,
                    colors = ButtonDefaults.buttonColors(containerColor = CalOrange),
                ) { Text("完成", color = Color.Black, fontWeight = FontWeight.Bold) }
            }
            CalSlider("字号", store.size.toFloat(), 12f..72f,
                onDragging = { sliderDragging = it }) {
                store.size = it.roundToInt()
            }
            CalSlider("粗细", store.weight.toFloat(), 0f..100f,
                onDragging = { sliderDragging = it }) {
                store.weight = it.roundToInt()
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF242424)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("直接输入数值", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { showNumeric = !showNumeric }) {
                    Text("字号 · 距底 · 偏移 · 粗细  ▸", color = Color(0xFF9AA0A6))
                }
            }
            if (showNumeric) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CalNumber("字号", store.size, Modifier.weight(1f)) {
                        store.size = it
                    }
                    CalNumber("距底", store.bottomDp, Modifier.weight(1f)) {
                        store.bottomDp = it
                    }
                    CalNumber("偏移", store.offsetXDp, Modifier.weight(1f)) {
                        store.offsetXDp = it
                    }
                    CalNumber("粗细", store.weight, Modifier.weight(1f)) {
                        store.weight = it
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    0 to ("纯白黑边 · 透明底" to Color.White),
                    1 to ("暖黄黑边 · 透明底" to Color(0xFFFFE873)),
                    2 to ("天青黑边 · 透明底" to Color(0xFF7FDBFF)),
                ).forEach { (preset, labelColor) ->
                    val (label, color) = labelColor
                    val selected = store.color == preset
                    TextButton(
                        onClick = { store.color = preset; store.stroke = true },
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(Color(0xFF242424))
                            .border(
                                if (selected) 2.dp else 0.dp,
                                if (selected) CalOrange else Color.Transparent,
                                RoundedCornerShape(50),
                            ),
                    ) { Text(label, color = color, fontSize = 12.sp) }
                }
            }
        }
        // 状态胶囊 + 双语预览（可拖/可捏）
        Column(
            Modifier.align(Alignment.BottomCenter)
                .padding(bottom = (16 + store.bottomDp).coerceAtMost(56).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (centered) {
                    "中轴线已对齐 ✓ · 高度 ${store.bottomDp}dp · 字号 ${store.size} · 粗细 ${store.weight}"
                } else {
                    "高度 ${store.bottomDp}dp · 水平 ${store.offsetXDp} · 字号 ${store.size} · 粗细 ${store.weight}"
                },
                color = CalGreen, fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .border(1.dp, CalGreen, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(6.dp))
            val previewColor = when (store.color) {
                1 -> Color(0xFFFFE873)
                2 -> Color(0xFF7FDBFF)
                else -> Color.White
            }
            Column(
                Modifier
                    .offset { IntOffset((store.offsetXDp * density.density).roundToInt(), 0) }
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, CalGreen, RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (zoom != 1f) {
store.size = (store.size * zoom).roundToInt()
                            }
                            if (pan.x != 0f || pan.y != 0f) {
                                val dxDp = (pan.x / density.density).roundToInt()
                                val dyDp = (pan.y / density.density).roundToInt()
                                var nextX = store.offsetXDp + dxDp
                                if (abs(nextX) <= 12) nextX = 0 // 中轴吸附
                                store.offsetXDp = nextX
store.bottomDp = store.bottomDp - dyDp
                            }
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 粗细用同色描边连续加粗：中文字体没有可变字重轴，
                // FontWeight.Bold/Normal 在真机上看不出差别，描边宽度随滑杆实时变。
                WeightedPreviewText(
                    "那晚的星光穿过银幕，落在了故事开始的地方",
                    previewColor, (store.size * 0.62f), store.weight,
                )
                WeightedPreviewText(
                    "The starlight fell where the story began.",
                    previewColor, (store.size * 0.5f), store.weight,
                )
            }
        }
    }
}

@Composable
private fun CalSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onDragging: (Boolean) -> Unit = {},
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(34.dp)) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.width(40.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { onDragging(true); onChange(it) },
            onValueChangeFinished = { onDragging(false) },
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = CalOrange,
                inactiveTrackColor = Color(0xFF444444),
            ),
        )
        Text("${value.roundToInt()}", color = CalOrange, fontSize = 14.sp, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun CalNumber(label: String, value: Int, modifier: Modifier, onCommit: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = input.filter { it.isDigit() || it == '-' }
            text.toIntOrNull()?.let(onCommit)
        },
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

/** 预览字粗细：单层 FILL_AND_STROKE 同色描边加粗（照弹幕编辑器写法）。
 * 以前填充层+描边层两个 Text 叠加，真机两层错位出重影；单层同位置绘制不重影。 */
@Composable
private fun WeightedPreviewText(text: String, color: Color, fontSizeSp: Float, weight: Int) {
    val density = LocalDensity.current
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val textSizePx = with(density) { fontSizeSp.sp.toPx() }
    val strokePx = textSizePx * (weight.coerceIn(0, 100) / 100f) * 0.07f
    val widthPx = remember(text, textSizePx, weight) {
        paint.typeface = if (weight >= 50) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        paint.textSize = textSizePx
        paint.measureText(text)
    }
    Canvas(
        Modifier
            .width(with(density) { (widthPx + strokePx * 2).toDp() })
            .height(with(density) { (textSizePx * 1.35f).toDp() })
    ) {
        paint.typeface = if (weight >= 50) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        paint.textSize = textSizePx
        paint.color = color.toArgb()
        paint.style = android.graphics.Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = strokePx
        paint.strokeJoin = android.graphics.Paint.Join.ROUND
        val x = (size.width - paint.measureText(text)) / 2f
        val y = size.height / 2f - (paint.ascent() + paint.descent()) / 2f
        drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
    }
}
