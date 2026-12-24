package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import kotlin.math.floor

internal class RfwCarouselScene(val pager: PagerState, val count: Int) {
    var preview by mutableStateOf<RfwTrailerPreview?>(null)
}

internal val LocalRfwCarouselScene = compositionLocalOf<RfwCarouselScene?> { null }

/** 背景与轮播共享 PagerState，拖动时只更新绘制层，不重算主题的数据树。 */
@Composable
internal fun PeekCarouselScene(e: RfwElement, modifier: Modifier) {
    val backgrounds = e.children("backgrounds")
    val count = backgrounds.size
    if (count == 0) {
        RfwNode(e.child(), modifier)
        return
    }
    val initial = if (count > 1) 1_000_000 - (1_000_000 % count) else 0
    val pager = rememberPagerState(initialPage = initial) { if (count > 1) Int.MAX_VALUE else 1 }
    val scene = remember(pager, count) { RfwCarouselScene(pager, count) }
    val height = (e.double("backgroundHeight") ?: 0.0).toFloat().coerceAtLeast(0f)
    val fixed = e.bool("fixed") == true
    CompositionLocalProvider(LocalRfwCarouselScene provides scene) {
        if (fixed) {
            // fixed：海报背景铺满整屏固定不动，子级是滚动列表（透明留白 + 剧名/评分/简介 + 分区），
            // 上滑时文案和分区盖过海报，海报随滚动距离压暗（参照主题形态）。
            var scrolled by remember { mutableStateOf(0f) }
            val connection = remember {
                object : NestedScrollConnection {
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (consumed.y != 0f) scrolled = (scrolled - consumed.y).coerceAtLeast(0f)
                        return Offset.Zero
                    }
                    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = Velocity.Zero
                }
            }
            Box(modifier.fillMaxSize()) {
                SceneBackgrounds(scene, backgrounds)
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer { alpha = (scrolled / 900f).coerceIn(0f, 0.62f) }
                        .background(Color.Black),
                )
                Box(Modifier.fillMaxSize().nestedScroll(connection)) { RfwNode(e.child()) }
            }
        } else {
            FStack(
                alignment = RAlign.TopLeft, fit = "loose", clip = true,
                positions = listOf(PosInfo(0f, 0f, 0f, null, null, height), null),
                modifier = modifier,
                children = listOf(
                    { SceneBackgrounds(scene, backgrounds) },
                    { RfwNode(e.child()) },
                ),
            )
        }
    }
}

@Composable
private fun SceneBackgrounds(scene: RfwCarouselScene, backgrounds: List<RfwElement>) {
    val pager = scene.pager
    // 三张图保持组合：相邻高清图提前加载，翻页时沿用已经解码的画面。
    val center = pager.settledPage
    val pages = if (scene.count == 1) listOf(center) else (center - 1..center + 1).filter { it >= 0 }
    val idle by remember(pager) {
        derivedStateOf { pager.settledPage.takeIf { !pager.isScrollInProgress && abs(pager.currentPageOffsetFraction) < 0.001f } }
    }
    Box(Modifier.fillMaxSize()) {
        pages.forEach { page ->
            key(page) {
                val index = ((page % scene.count) + scene.count) % scene.count
                CompositionLocalProvider(
                    LocalRfwPageActive provides (page == idle),
                    LocalRfwTrailerPreview provides scene.preview.takeIf { page == idle },
                ) {
                    RfwNode(backgrounds[index], Modifier.fillMaxSize().graphicsLayer {
                        val offset = pager.currentPageOffsetFraction
                        val lower = pager.currentPage + floor(offset).toInt()
                        val progress = offset - floor(offset)
                        // 下层保持实图，上一层按同一次拖动进度淡入，避免双重透明变暗。
                        alpha = when (page) {
                            lower -> 1f
                            lower + 1 -> progress
                            else -> 0f
                        }
                    })
                }
            }
        }
    }
}
