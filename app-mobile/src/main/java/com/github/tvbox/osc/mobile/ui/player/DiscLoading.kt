package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * GDriplay 光碟旋转加载：银色碟面 + 彩虹反光 + 同心纹路，匀速旋转。
 * 替代播放界面的转圈指示（起播封面层与二次缓冲）。
 */
@Composable
internal fun DiscLoading(modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val transition = rememberInfiniteTransition(label = "disc")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "discAngle",
    )
    Canvas(modifier = modifier.size(size)) {
        val d = this.size.minDimension
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = d / 2f
        // 碟面底：银灰径向渐变
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFF2F4F7), Color(0xFFC9D1DB), Color(0xFF9AA7B5)),
                center = center,
                radius = r,
            ),
            radius = r,
            center = center,
        )
        rotate(angle, center) {
            // 彩虹反光扇区
            val rainbow = listOf(
                Color(0x00FFFFFF), Color(0x665BDBD7), Color(0x00FFFFFF),
                Color(0x66F7A8C4), Color(0x00FFFFFF), Color(0x66F9D976),
                Color(0x00FFFFFF), Color(0x668FA8F7), Color(0x00FFFFFF),
            )
            drawCircle(
                brush = Brush.sweepGradient(colors = rainbow, center = center),
                radius = r * 0.97f,
                center = center,
            )
            // 高光弧，随碟旋转最显眼
            drawArc(
                color = Color.White.copy(alpha = 0.85f),
                startAngle = -70f,
                sweepAngle = 55f,
                useCenter = false,
                topLeft = Offset(center.x - r * 0.82f, center.y - r * 0.82f),
                size = Size(r * 1.64f, r * 1.64f),
                style = Stroke(width = r * 0.10f, cap = StrokeCap.Round),
            )
            drawArc(
                color = Color.White.copy(alpha = 0.45f),
                startAngle = 110f,
                sweepAngle = 40f,
                useCenter = false,
                topLeft = Offset(center.x - r * 0.82f, center.y - r * 0.82f),
                size = Size(r * 1.64f, r * 1.64f),
                style = Stroke(width = r * 0.10f, cap = StrokeCap.Round),
            )
        }
        // 同心纹路
        listOf(0.94f, 0.86f, 0.78f, 0.70f, 0.62f, 0.54f).forEach { f ->
            drawCircle(
                color = Color.White.copy(alpha = 0.35f),
                radius = r * f,
                center = center,
                style = Stroke(width = (r * 0.012f).coerceAtLeast(0.6f)),
            )
        }
        // 外圈描边
        drawCircle(
            color = Color(0xFF6E7B8A),
            radius = r * 0.99f,
            center = center,
            style = Stroke(width = (r * 0.02f).coerceAtLeast(0.8f)),
        )
        // 中心透明圈 + 碟孔
        drawCircle(color = Color(0xFFE8EDF2), radius = r * 0.30f, center = center)
        drawCircle(
            color = Color(0xFFB7C2CE),
            radius = r * 0.30f,
            center = center,
            style = Stroke(width = (r * 0.015f).coerceAtLeast(0.6f)),
        )
        drawCircle(color = Color(0xFF2A3138), radius = r * 0.13f, center = center)
        drawCircle(color = Color.White.copy(alpha = 0.9f), radius = r * 0.045f, center = center)
    }
}
