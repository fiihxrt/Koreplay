package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * 分类页飞牌展开的整段进度（0 → 1，1 表示静止）。
 * 宿主只在二级分类页里提供它，首页网格拿不到、不会播；
 * 打开分类页时宿主把它从 0 播到 1 一遍，滚动加载更多、筛选切换都不重播。
 */
val LocalRfwCardDeal = compositionLocalOf<State<Float>?> { null }

/**
 * 第 [index] 张网格卡的飞牌变换：从顶部牌摞（居中、小角度旋转、缩放
 * [RfwCardDealSpec.STACK_SCALE]）错峰飞到自身网格位置回正，标题条最后淡入。
 *
 * 只用 graphicsLayer / 绘制阶段变换，不改布局、不锁滚动和点击：
 * 动画期间卡片在视觉位置上照常可点，列表照常可滚。
 * 进度只在 layer / draw 阶段读，不触发重组；海报没加载完时占位卡同动画，不等图。
 * 超出首屏张数的卡返回原样，直接出现在网格位置。
 */
internal fun Modifier.rfwCardDeal(
    progress: State<Float>,
    index: Int,
    columns: Int,
    viewportWidthDp: Float,
    horizontalPaddingDp: Float,
    crossSpacingDp: Float,
    mainSpacingDp: Float,
    aspect: Float,
): Modifier {
    if (index !in 0 until RfwCardDealSpec.MAX_CARDS) return this
    val (offsetXDp, offsetYDp) = RfwCardDealSpec.stackOffsetDp(
        index, columns, viewportWidthDp, horizontalPaddingDp, crossSpacingDp, mainSpacingDp, aspect,
    )
    val rotation = RfwCardDealSpec.rotationDeg(index)
    val titleStrip = RfwCardDealSpec.hasTitleStrip(aspect)
    return this
        // 同一行里先飞的压在后飞的上面；跨行仍按列表绘制顺序，牌摞边缘靠错位露出
        .zIndex((RfwCardDealSpec.MAX_CARDS - index).toFloat())
        .graphicsLayer {
            val p = progress.value
            if (p < 1f) {
                val remain = 1f - RfwCardDealSpec.ease(RfwCardDealSpec.cardT(p, index))
                translationX = offsetXDp.dp.toPx() * remain
                translationY = offsetYDp.dp.toPx() * remain
                rotationZ = rotation * remain
                val scale = 1f - (1f - RfwCardDealSpec.STACK_SCALE) * remain
                scaleX = scale
                scaleY = scale
            }
        }
        .then(
            if (!titleStrip) Modifier else Modifier.drawWithContent {
                val p = progress.value
                val alpha = if (p >= 1f) 1f else RfwCardDealSpec.titleAlpha(RfwCardDealSpec.cardT(p, index))
                if (alpha >= 1f) {
                    drawContent()
                } else {
                    // 海报部分照常画，底部标题条按 alpha 单独画一遍（落位尾段才淡入）
                    val split = size.height * (1f - RfwCardDealSpec.TITLE_STRIP_FRACTION)
                    clipRect(bottom = split) { this@drawWithContent.drawContent() }
                    if (alpha > 0f) {
                        drawIntoCanvas { canvas ->
                            canvas.saveLayer(Rect(0f, split, size.width, size.height), Paint().apply { this.alpha = alpha })
                            clipRect(top = split) { this@drawWithContent.drawContent() }
                            canvas.restore()
                        }
                    }
                }
            },
        )
}
