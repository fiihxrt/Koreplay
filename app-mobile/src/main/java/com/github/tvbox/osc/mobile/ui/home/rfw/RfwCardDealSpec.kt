package com.github.tvbox.osc.mobile.ui.home.rfw

import kotlin.math.floor
import kotlin.math.sin

/**
 * 分类页飞牌展开的纯参数与几何（无 Compose 依赖，方便单测）。
 *
 * 进分类页时首屏前 [MAX_CARDS] 张海报卡先叠成一摞（集中在网格顶部居中、
 * 每张带一个确定的小角度旋转和几 dp 的错位、缩放略小），再逐张错峰
 * 飞到各自的网格位置回正；卡片下方的标题条在落位尾段才淡入。
 * 其余卡片不参与，直接出现在网格位置。
 */
internal object RfwCardDealSpec {
    /** 只动画首屏可见卡，之后的直接出 */
    const val MAX_CARDS = 18

    /** 相邻两张的错峰间隔 */
    const val STAGGER_MS = 24

    /** 单张从牌摞飞到落位的时长 */
    const val CARD_MS = 440

    /** 整段动画时长：最后一张落位为止（24*17+440 = 848ms） */
    const val TOTAL_MS = STAGGER_MS * (MAX_CARDS - 1) + CARD_MS

    /** 牌摞状态的缩放 */
    const val STACK_SCALE = 0.92f

    /** 牌摞中心在视口宽度上的位置（顶部居中，和参照视频一致） */
    const val STACK_CENTER_X_FRACTION = 0.50f

    /** 标题条占卡高的比例（海报在上、标题在下时）；不在这个宽高比范围的卡不做标题条淡入 */
    const val TITLE_STRIP_FRACTION = 0.16f
    const val TITLE_ASPECT_MIN = 0.5f
    const val TITLE_ASPECT_MAX = 0.85f

    /** 打开分类页后等首批数据的最长窗口：超时才到的数据（筛选切换等）不再播 */
    const val ARM_WINDOW_MS = 3000L

    /** 第 [index] 张卡在整段进度 [progress]（0..1）下的自身进度 0..1 */
    fun cardT(progress: Float, index: Int): Float {
        if (index !in 0 until MAX_CARDS) return 1f
        val elapsed = progress.coerceIn(0f, 1f) * TOTAL_MS
        return ((elapsed - index * STAGGER_MS) / CARD_MS).coerceIn(0f, 1f)
    }

    /** easeOutCubic：起飞快、落位缓 */
    fun ease(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    /** 确定的伪随机数 0..1（同一张卡每次进页角度一致，不跳） */
    private fun hash(index: Int, salt: Int): Float {
        val v = sin(index * 127.1 + salt * 311.7) * 43758.5453
        return (v - floor(v)).toFloat()
    }

    /** 牌摞里第 [index] 张的旋转角（度），-9..9，落位时回正到 0 */
    fun rotationDeg(index: Int): Float = (hash(index, 1) * 2f - 1f) * 9f

    /** 牌摞里每张的错位（dp），让摞的边缘能看出是一叠牌 */
    fun stackJitterDp(index: Int): Pair<Float, Float> =
        (hash(index, 2) * 2f - 1f) * 7f to (hash(index, 3) * 2f - 1f) * 5f

    /** 标题条不透明度：卡飞到尾段（自身进度 0.65 起）才淡入，落位时全显 */
    fun titleAlpha(cardT: Float): Float = ((cardT - 0.65f) / 0.35f).coerceIn(0f, 1f)

    fun hasTitleStrip(aspect: Float): Boolean = aspect in TITLE_ASPECT_MIN..TITLE_ASPECT_MAX

    /**
     * 第 [index] 张卡从牌摞中心到自身网格位置的平移量（dp，牌摞减落位）。
     * 坐标以网格内容区左上角为原点；牌摞中心在网格上部偏右，
     * 纵向在网格顶部上方，牌摞从上面飞进来。
     */
    fun stackOffsetDp(
        index: Int,
        columns: Int,
        viewportWidthDp: Float,
        horizontalPaddingDp: Float,
        crossSpacingDp: Float,
        mainSpacingDp: Float,
        aspect: Float,
    ): Pair<Float, Float> {
        val cols = columns.coerceAtLeast(1)
        val safeAspect = aspect.takeIf { it > 0f } ?: 0.66f
        val cardW = ((viewportWidthDp - horizontalPaddingDp * 2f - crossSpacingDp * (cols - 1)) / cols)
            .coerceAtLeast(1f)
        val cardH = cardW / safeAspect
        val col = index % cols
        val row = index / cols
        val targetCx = horizontalPaddingDp + col * (cardW + crossSpacingDp) + cardW / 2f
        val targetCy = row * (cardH + mainSpacingDp) + cardH / 2f
        val (jx, jy) = stackJitterDp(index)
        val stackCx = viewportWidthDp * STACK_CENTER_X_FRACTION + jx
        val stackCy = cardH * 0.30f + jy
        return (stackCx - targetCx) to (stackCy - targetCy)
    }
}
