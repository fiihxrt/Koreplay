package com.github.tvbox.osc.mobile.ui.tmdb

import com.github.tvbox.osc.mobile.data.VodItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TmdbAutoBindTest {
    @Test fun exactNameBindsDespiteSpacingAndSeasonSiblings() {
        val results = listOf(item("1", "月色真美"), item("2", "月色真美 第二季"))
        assertEquals("1", selectAutoBindCandidate(results, "月色真美", 2017)?.id)
        assertEquals("9", selectAutoBindCandidate(listOf(item("9", "121212")), "12 12 12", 2026)?.id)
    }

    @Test fun duplicateExactNamesNeedUniqueYear() {
        val results = listOf(item("1", "同名剧", 2020), item("2", "同名剧", 2024))
        assertEquals("2", selectAutoBindCandidate(results, "同名剧", 2024)?.id)
        assertNull(selectAutoBindCandidate(results, "同名剧", null))
        assertNull(selectAutoBindCandidate(results, "同名剧", 1999))
    }

    @Test fun seasonOneEntryBindsButLaterSeasonsDoNot() {
        val results = listOf(item("1", "某剧 第一季"), item("2", "某剧 第二季"))
        assertEquals("1", selectAutoBindCandidate(results, "某剧", 2024)?.id)
        assertNull(selectAutoBindCandidate(listOf(item("2", "某剧 第二季"), item("3", "某剧 第三季")), "某剧", 2024))
    }

    @Test fun singleContainingResultBindsUnrelatedDoesNot() {
        assertEquals("1", selectAutoBindCandidate(listOf(item("1", "12 12 12 第一季")), "12 12 12", 2026)?.id)
        assertNull(selectAutoBindCandidate(listOf(item("1", "完全无关的剧")), "12 12 12", 2026))
        assertNull(selectAutoBindCandidate(emptyList(), "12 12 12", 2026))
    }

    private fun item(id: String, name: String, year: Int = 0) = VodItem(
        id = id, name = name, pic = "", note = "", year = year,
        type = "", area = "", sourceKey = "bound", tag = "",
    )
}
