package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel

/**
 * 播放动画加载层：详情点播放后头图海报放大铺满，缓慢放大，底部小转圈「正在加载资源」。
 * 加载时长跟真实取流/起播走；动画/加载期间点击被本层吞掉，不出控制层。
 * 画面出来后本层淡出，点击才交给原生 PlayerHost 控制层。
 */
@Composable
fun PlayLoadingOverlay(
    visible: Boolean,
    poster: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(320)),
        exit = fadeOut(tween(420)),
        modifier = modifier.zIndex(4f),
    ) {
        val landscape = LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val scale = remember { Animatable(1.04f) }
        LaunchedEffect(visible) {
            if (visible) {
                scale.snapTo(1.04f)
                scale.animateTo(1.16f, tween(6_000, easing = LinearEasing))
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                // 加载期点击不出控制：吞掉点击，不透传给 PlayerHost
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
            contentAlignment = Alignment.Center,
        ) {
            Box(
                if (landscape) Modifier.fillMaxSize()
                else Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            ) {
                if (poster.isNotBlank()) {
                    AsyncImage(
                        model = rememberPicModel(poster),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale.value
                            scaleY = scale.value
                        },
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                        ),
                    ),
                )
                Column(
                    Modifier.align(Alignment.BottomStart)
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                ) {
                    if (title.isNotBlank()) {
                        Text(
                            title,
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Text("正在加载资源", color = Color.White, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}
