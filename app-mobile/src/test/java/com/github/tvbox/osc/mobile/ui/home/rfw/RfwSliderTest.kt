package com.github.tvbox.osc.mobile.ui.home.rfw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RfwSliderTest {

    @Test
    fun snapsToHeroAndLibSteps() {
        // 大海报 35%–70% 每档 2.5%（steps=14），媒体库卡片 64–140dp 每档 4dp（steps=19）
        assertEquals(35.0, rfwSliderSnap(20.0, 35.0, 70.0, 14), 0.0)
        assertEquals(70.0, rfwSliderSnap(99.0, 35.0, 70.0, 14), 0.0)
        assertEquals(55.0, rfwSliderSnap(55.9, 35.0, 70.0, 14), 0.0)
        assertEquals(57.5, rfwSliderSnap(56.3, 35.0, 70.0, 14), 0.0)
        assertEquals(100.0, rfwSliderSnap(101.9, 64.0, 140.0, 19), 0.0)
        assertEquals(104.0, rfwSliderSnap(102.1, 64.0, 140.0, 19), 0.0)
        // 每个档位都精确落在主题 switch 的键上
        for (i in 0..14) assertEquals(35.0 + i * 2.5, rfwSliderSnap(35.0 + i * 2.5, 35.0, 70.0, 14), 0.0)
        for (i in 0..19) assertEquals(64.0 + i * 4.0, rfwSliderSnap(64.0 + i * 4.0, 64.0, 140.0, 19), 0.0)
        // steps=0 连续，只夹范围
        assertEquals(0.37, rfwSliderSnap(0.37, 0.0, 1.0, 0), 0.0)
    }

    @Test
    fun fingerPositionMapsToValue() {
        // 宽 300px、圆点半径 11px：两端夹到 min/max，中间按比例吸附
        assertEquals(35.0, rfwSliderValueAt(0f, 300f, 11f, 35.0, 70.0, 14), 0.0)
        assertEquals(70.0, rfwSliderValueAt(300f, 300f, 11f, 35.0, 70.0, 14), 0.0)
        assertEquals(52.5, rfwSliderValueAt(150f, 300f, 11f, 35.0, 70.0, 14), 0.0)
        assertEquals(0.5, rfwSliderFraction(52.5, 35.0, 70.0), 0.0)
    }

    @Test
    fun dragValueWritesBackToThemeState() {
        val library = RfwParser(
            """
            widget root { heroPct: 55.0, open: false } = Slider(
              value: state.heroPct, min: 35.0, max: 70.0, steps: 14,
              onChanged: [ set state.heroPct = state.heroPct, set state.open = false ],
            );
            """.trimIndent(),
        ).parseLibrary()
        val runtime = RfwRuntime(listOf(library), RfwCatalog.ALL)
        val store = RfwStateStore()
        val slider = runtime.render(data = emptyMap<String, Any?>(), states = store)!!
        assertEquals("Slider", slider.type)
        assertEquals(55.0, slider.double("value")!!, 0.0)

        // 模拟拖到 62.5%：新值填进数字型 set state，布尔型不动
        val event = rfwSliderEvent(slider.event("onChanged")!!, 62.5)
        store.handle(event) { }
        val after = runtime.render(data = emptyMap<String, Any?>(), states = store)!!
        assertEquals(62.5, after.double("value")!!, 0.0)
    }

    @Test
    fun plainEventCarriesValueArgument() {
        val event = rfwSliderEvent(RfwEvent("openSearch", emptyMap()), 42.5)
        assertEquals(42.5, event.arguments["value"] as Double, 0.0)
        assertTrue("Slider" in RfwCatalog.ALL)
        assertEquals("E", RfwSchema.WIDGETS["Slider"]?.get("onChanged"))
    }
}
