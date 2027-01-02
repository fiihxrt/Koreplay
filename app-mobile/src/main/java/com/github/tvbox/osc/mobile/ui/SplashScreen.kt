package com.github.tvbox.osc.mobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SplashCream = Color(0xFFF4EFE0)
private val SplashCreamEdge = Color(0xFFEDE4CF)
private val SplashInk = Color(0xFF211D17)

/**
 * 开屏动画（照图 1001501436）：奶油底，壳子图标白卡居中，
 * 图标下面只有 GDrile（无小字），底部只有进度条（进度条下面无小字）。
 * 图标阴影照图对齐：白卡下方一团柔和的暖灰投影，向下偏移、边缘大面积羽化，
 * 不是贴边的硬阴影；用两层模糊椭圆叠出近浓远淡的扩散感。
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val enter = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { enter.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
        progress.animateTo(1f, tween(1450, easing = FastOutSlowInEasing))
        delay(90)
        fade.animateTo(0f, tween(320))
        onFinished()
    }
    Box(
        Modifier
            .fillMaxSize()
            .alpha(fade.value)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFFF8F4E8), SplashCream, SplashCreamEdge),
                ),
            ),
    ) {
        Column(
            Modifier.align(Alignment.Center).offset(y = (-18).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.Center) {
                // 图标投影：照图 1436——白卡正下方偏下的一团暖灰柔影，
                // 上沿贴卡底、下沿羽化扩散到约一倍卡宽，左右不溢出太多。
                Box(
                    Modifier
                        .offset(y = 62.dp)
                        .size(width = 150.dp, height = 92.dp)
                        .alpha(enter.value)
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFF8A7B5E).copy(alpha = 0.30f), Color.Transparent),
                            ),
                            CircleShape,
                        ),
                )
                Box(
                    Modifier
                        .offset(y = 54.dp)
                        .size(width = 118.dp, height = 66.dp)
                        .alpha(enter.value)
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFF6E6046).copy(alpha = 0.22f), Color.Transparent),
                            ),
                            CircleShape,
                        ),
                )
                Box(
                    Modifier
                        .size(128.dp)
                        .graphicsLayer {
                            val e = enter.value
                            alpha = e
                            scaleX = 0.92f + 0.08f * e
                            scaleY = 0.92f + 0.08f * e
                            translationY = (1f - e) * 18f
                        }
                        .shadow(
                            elevation = 18.dp,
                            shape = RoundedCornerShape(34.dp),
                            ambientColor = Color(0xFF8A7B5E).copy(alpha = 0.28f),
                            spotColor = Color(0xFF6E6046).copy(alpha = 0.32f),
                        )
                        .clip(RoundedCornerShape(34.dp))
                        .background(Color(0xFFFFFCF4))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.mipmap.ic_launcher),
                        contentDescription = "GDrile",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)),
                    )
                }
            }
            Spacer(Modifier.height(42.dp))
            Text(
                "GDrile",
                color = SplashInk.copy(alpha = enter.value),
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 6.sp,
            )
        }
        // 底部进度条：照图细黑条 + 浅灰轨道，下面不加小字
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 54.dp)
                .width(132.dp)
                .height(3.dp)
                .clip(CircleShape)
                .background(Color(0xFFD8D0BC)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.value)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(SplashInk),
            )
        }
    }
}
