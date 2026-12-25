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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.input.pointer.PointerEventPass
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
fun SubtitleStyleCalibrator(session: PlayerSession, onDone: () -> Unit) {
    val density = LocalDensity.current
    var showNumeric by remember { mutableStateOf(false) }
    val centered = session.subtitleOffsetXDp == 0
    // 全屏拦截：根层消费所有未被子控件消费的指针事件（Final pass），
    // 滑杆/按钮先收到，空白处拖动也不穿透到底层播放器触发 seek。
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    event.changes.forEach { it.consume() }
                }
            }
        },
    ) {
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("字幕调校", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "高度 ${session.subtitleBottomDp}dp · " +
                            if (centered) "中轴线居中 ✓" else "水平 ${if (session.subtitleOffsetXDp > 0) "+" else ""}${session.subtitleOffsetXDp}",
                        color = Color(0xFF9AA0A6), fontSize = 11.sp,
                    )
                    Text("单指拖拽位置(中轴吸附) · 双指捏合字号", color = Color(0xFF9AA0A6), fontSize = 11.sp)
                }
                TextButton(onClick = { session.resetSubtitleStyle() }) {
                    Text("重置", color = Color.White)
                }
                Button(
                    onClick = onDone,
                    colors = ButtonDefaults.buttonColors(containerColor = CalOrange),
                ) { Text("完成", color = Color.Black, fontWeight = FontWeight.Bold) }
            }
            CalSlider("字号", session.subtitleSize.toFloat(), 12f..72f) {
                session.setSubtitleTextSize(it.roundToInt(), persist = false)
            }
            CalSlider("粗细", session.subtitleWeight.toFloat(), 0f..100f) {
                session.applySubtitleWeight(it.roundToInt(), persist = false)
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
                    CalNumber("字号", session.subtitleSize, Modifier.weight(1f)) {
                        session.setSubtitleTextSize(it)
                    }
                    CalNumber("距底", session.subtitleBottomDp, Modifier.weight(1f)) {
                        session.applySubtitleBottomDp(it)
                    }
                    CalNumber("偏移", session.subtitleOffsetXDp, Modifier.weight(1f)) {
                        session.applySubtitleOffsetX(it)
                    }
                    CalNumber("粗细", session.subtitleWeight, Modifier.weight(1f)) {
                        session.applySubtitleWeight(it)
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
                    val selected = session.subtitleColor == preset
                    TextButton(
                        onClick = { session.applySubtitlePreset(preset) },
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
                .padding(bottom = (16 + session.subtitleBottomDp).coerceAtMost(56).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (centered) {
                    "中轴线已对齐 ✓ · 高度 ${session.subtitleBottomDp}dp · 字号 ${session.subtitleSize} · 粗细 ${session.subtitleWeight}"
                } else {
                    "高度 ${session.subtitleBottomDp}dp · 水平 ${session.subtitleOffsetXDp} · 字号 ${session.subtitleSize} · 粗细 ${session.subtitleWeight}"
                },
                color = CalGreen, fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .border(1.dp, CalGreen, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(6.dp))
            val previewColor = when (session.subtitleColor) {
                1 -> Color(0xFFFFE873)
                2 -> Color(0xFF7FDBFF)
                else -> Color.White
            }
            Column(
                Modifier
                    .offset { IntOffset((session.subtitleOffsetXDp * density.density).roundToInt(), 0) }
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, CalGreen, RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (zoom != 1f) {
                                session.setSubtitleTextSize(
                                    (session.subtitleSize * zoom).roundToInt(), persist = false,
                                )
                            }
                            if (pan.x != 0f || pan.y != 0f) {
                                val dxDp = (pan.x / density.density).roundToInt()
                                val dyDp = (pan.y / density.density).roundToInt()
                                var nextX = session.subtitleOffsetXDp + dxDp
                                if (abs(nextX) <= 12) nextX = 0 // 中轴吸附
                                session.applySubtitleOffsetX(nextX, persist = false)
                                session.applySubtitleBottomDp(
                                    session.subtitleBottomDp - dyDp, persist = false,
                                )
                            }
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "那晚的星光穿过银幕，落在了故事开始的地方",
                    color = previewColor, textAlign = TextAlign.Center,
                    fontSize = (session.subtitleSize * 0.62f).sp,
                    fontWeight = if (session.subtitleWeight >= 50) FontWeight.Bold else FontWeight.Normal,
                )
                Text(
                    "The starlight fell where the story began.",
                    color = previewColor, textAlign = TextAlign.Center,
                    fontSize = (session.subtitleSize * 0.5f).sp,
                )
            }
        }
    }
}

@Composable
private fun CalSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(34.dp)) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.width(40.dp))
        val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        Canvas(
            Modifier.weight(1f).height(28.dp)
                .pointerInput(range) {
                    fun emit(x: Float) {
                        val f = (x / size.width).coerceIn(0f, 1f)
                        onChange(range.start + f * (range.endInclusive - range.start))
                    }
                    detectDragGestures(
                        onDragStart = { emit(it.x) },
                        onDrag = { change, _ -> change.consume(); emit(change.position.x) },
                    )
                }
        ) {
            val cy = size.height / 2f
            drawLine(Color(0xFF444444), Offset(0f, cy), Offset(size.width, cy), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawLine(CalOrange, Offset(0f, cy), Offset(size.width * fraction, cy), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color.White, radius = 8.dp.toPx(), center = Offset(size.width * fraction, cy))
        }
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
