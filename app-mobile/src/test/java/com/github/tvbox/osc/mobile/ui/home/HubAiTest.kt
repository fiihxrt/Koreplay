package com.github.tvbox.osc.mobile.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** AI 配置地址补全与推荐回复解析 */
class HubAiTest {

    @Test
    fun endpointCompletion() {
        assertEquals("https://a.example/v1/chat/completions", hubAiEndpoint("https://a.example"))
        assertEquals("https://a.example/v1/chat/completions", hubAiEndpoint("https://a.example/v1/"))
        assertEquals(
            "https://a.example/v1/chat/completions",
            hubAiEndpoint("https://a.example/v1/chat/completions"),
        )
    }

    @Test
    fun parsePicksFromJsonArrayWithNoise() {
        val picks = parseHubAiPicks(
            "好的：```json\n[{\"title\":\"片一\",\"reason\":\"理由一\"},{\"title\":\"片二\",\"reason\":\"\"}]\n```",
        )
        assertEquals(listOf("片一", "片二"), picks.map { it.title })
        assertEquals("理由一", picks[0].reason)
    }

    @Test
    fun parsePicksFallsBackToPlainText() {
        assertEquals("就看这部", parseHubAiPicks("就看这部\n因为好看").first().title)
        assertEquals(emptyList<HubAiPick>(), parseHubAiPicks("  "))
    }
}
