package com.github.tvbox.osc.mobile.ui.aisleep

import org.junit.Assert.assertEquals
import org.junit.Test

class AiSleepIntentTest {
    @Test
    fun specifiedSourceIsExtracted() {
        val intent = parseSleepIntent("推荐一部动漫 站源我的鸭鸭")
        assertEquals(SleepKind.Anime, intent.kind)
        assertEquals("我的鸭鸭", intent.sourceName)
        assertEquals(false, intent.domestic)
    }

    @Test
    fun noSourceMeansCrossSource() {
        val intent = parseSleepIntent("推荐一部电影陪睡")
        assertEquals(SleepKind.Movie, intent.kind)
        assertEquals("", intent.sourceName)
        assertEquals("欧美", intent.regionLabel)
    }

    @Test
    fun domesticOnlyWhenExplicit() {
        assertEquals("国产", parseSleepIntent("推荐一部国产电视剧").regionLabel)
        assertEquals("美剧", parseSleepIntent("推荐一部电视剧").regionLabel)
        assertEquals("日漫", parseSleepIntent("推荐一部动漫").regionLabel)
    }

    @Test
    fun audiobookIntent() {
        assertEquals(SleepKind.Audiobook, parseSleepIntent("讲个睡前故事").kind)
    }
}
