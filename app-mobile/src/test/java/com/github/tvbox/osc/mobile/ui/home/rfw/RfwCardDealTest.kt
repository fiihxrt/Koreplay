package com.github.tvbox.osc.mobile.ui.home.rfw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 分类页飞牌展开：时长/错峰/张数/牌摞几何的纯逻辑 */
class RfwCardDealTest {

    @Test
    fun totalDurationWithinSpec() {
        // 整段 0.8~1.2 秒；最后一张在整段结束时刚好落位
        assertTrue(RfwCardDealSpec.TOTAL_MS in 800..1200)
        assertEquals(1f, RfwCardDealSpec.cardT(1f, RfwCardDealSpec.MAX_CARDS - 1), 0.001f)
        assertEquals(0f, RfwCardDealSpec.cardT(0f, 0), 0.001f)
    }

    @Test
    fun staggerOrderAndOnlyFirstScreenCards() {
        // 同一时刻靠前的卡进度不落后于靠后的卡；超出首屏张数的不参与（恒为落位）
        val mid = 0.5f
        for (i in 0 until RfwCardDealSpec.MAX_CARDS - 1) {
            assertTrue(RfwCardDealSpec.cardT(mid, i) >= RfwCardDealSpec.cardT(mid, i + 1))
        }
        assertEquals(1f, RfwCardDealSpec.cardT(0f, RfwCardDealSpec.MAX_CARDS), 0.001f)
        assertEquals(1f, RfwCardDealSpec.cardT(0f, 100), 0.001f)
        // 第一张先落位、最后一张后落位
        val firstDone = (RfwCardDealSpec.CARD_MS.toFloat() / RfwCardDealSpec.TOTAL_MS)
        assertEquals(1f, RfwCardDealSpec.cardT(firstDone, 0), 0.001f)
        assertTrue(RfwCardDealSpec.cardT(firstDone, RfwCardDealSpec.MAX_CARDS - 1) < 1f)
    }

    @Test
    fun rotationSmallDeterministicAndTitleLast() {
        for (i in 0 until RfwCardDealSpec.MAX_CARDS) {
            val r = RfwCardDealSpec.rotationDeg(i)
            assertTrue(abs(r) <= 13f)
            assertEquals(r, RfwCardDealSpec.rotationDeg(i), 0f)
        }
        // 标题条在飞行前段不显、落位时全显
        assertEquals(0f, RfwCardDealSpec.titleAlpha(0.5f), 0.001f)
        assertEquals(0f, RfwCardDealSpec.titleAlpha(0.72f), 0.001f)
        assertEquals(1f, RfwCardDealSpec.titleAlpha(1f), 0.001f)
        assertTrue(RfwCardDealSpec.hasTitleStrip(0.66f))
        assertFalse(RfwCardDealSpec.hasTitleStrip(3.6f))
    }

    @Test
    fun stackIsUpperRightAndOffsetsLandOnGrid() {
        // 五彩石分类页三列参数：宽 360、边距 24、列距 16、行距 30、宽高比 0.66
        val offsets = (0 until RfwCardDealSpec.MAX_CARDS).map {
            RfwCardDealSpec.stackOffsetDp(it, 3, 360f, 24f, 16f, 30f, 0.66f)
        }
        // 左上第一张要向右上飞回牌摞（偏移为正 x、负 y 不成立时至少 x 向右）
        assertTrue(offsets[0].first > 0f)
        // 越靠下的行，牌摞相对落位的纵向偏移越向上（更负）
        assertTrue(offsets[15].second < offsets[0].second)
        // 牌摞集中：所有卡的牌摞中心都落在视口上部偏右的一小块区域
        val cardW = (360f - 48f - 32f) / 3f
        val cardH = cardW / 0.66f
        for (i in 0 until RfwCardDealSpec.MAX_CARDS) {
            val col = i % 3
            val row = i / 3
            val cx = 24f + col * (cardW + 16f) + cardW / 2f + offsets[i].first
            val cy = row * (cardH + 30f) + cardH / 2f + offsets[i].second
            assertTrue(cx in 360f * 0.55f..360f * 0.82f)
            assertTrue(cy in 0f..cardH * 1.1f)
        }
    }
}
