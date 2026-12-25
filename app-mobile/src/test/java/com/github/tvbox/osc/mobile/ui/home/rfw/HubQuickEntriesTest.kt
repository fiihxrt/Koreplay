package com.github.tvbox.osc.mobile.ui.home.rfw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 个人中枢快捷入口自定义：默认顺序、增删、↑↓ 调序、拖动落点、可添加分组 */
class HubQuickEntriesTest {

    private val catalog = HubQuickEntries.catalog()

    @Test
    fun defaultOrderKeepsCurrentTwelveTiles() {
        assertEquals(
            listOf(
                "favorite", "history", "search", "push",
                "api", "style", "refresh", "aiToday",
                "source", "category", "color", "height",
            ),
            HubQuickEntries.DEFAULT_IDS,
        )
        val added = HubQuickEntries.addedItems(HubQuickEntries.DEFAULT_IDS, catalog)
        assertEquals(12, added.size)
        assertEquals("收藏", added.first()["label"])
        assertEquals(true, added.first()["isFirst"])
        assertEquals(true, added.last()["isLast"])
    }

    @Test
    fun availableGroupsPagesFirstAndExcludeAdded() {
        val pages = HubQuickEntries.availableItems(HubQuickEntries.DEFAULT_IDS, catalog, HubQuickEntries.GROUP_PAGE)
        assertEquals(listOf("首页", "频道", "短剧", "设置"), pages.map { it["label"] })
        val actions = HubQuickEntries.availableItems(HubQuickEntries.DEFAULT_IDS, catalog, HubQuickEntries.GROUP_ACTION)
        assertEquals(listOf("AI 配置"), actions.map { it["label"] })
    }

    @Test
    fun addRemoveMoveReorder() {
        var ids = HubQuickEntries.DEFAULT_IDS
        ids = HubQuickEntries.add(ids, "settings", catalog)
        assertEquals("settings", ids.last())
        // 重复添加 / 不存在的 id 不动
        assertEquals(ids, HubQuickEntries.add(ids, "settings", catalog))
        assertEquals(ids, HubQuickEntries.add(ids, "nope", catalog))
        // ↑↓ 微调与到头不动
        ids = HubQuickEntries.move(ids, "settings", -1)
        assertEquals("settings", ids[ids.lastIndex - 1])
        assertEquals(ids, HubQuickEntries.move(ids, "favorite", -1))
        ids = HubQuickEntries.move(ids, "favorite", 1)
        assertEquals("history", ids[0])
        assertEquals("favorite", ids[1])
        // 拖动：把第 0 格拖到第 3 格，其余补位不留空
        ids = HubQuickEntries.reorder(ids, 0, 3)
        assertEquals(listOf("favorite", "search", "push", "history"), ids.take(4))
        assertEquals(ids, HubQuickEntries.reorder(ids, 0, 99))
        // 移除后可添加区重新出现
        ids = HubQuickEntries.remove(ids, "favorite")
        assertTrue("favorite" !in ids)
        val actions = HubQuickEntries.availableItems(ids, catalog, HubQuickEntries.GROUP_ACTION)
        assertTrue(actions.any { it["id"] == "favorite" })
    }

    @Test
    fun sanitizeDropsUnknownAndDuplicatesButKeepsEmpty() {
        assertEquals(
            listOf("search", "favorite"),
            HubQuickEntries.sanitize(listOf("search", "gone", "favorite", "search"), catalog),
        )
        assertEquals(emptyList<String>(), HubQuickEntries.sanitize(emptyList(), catalog))
    }

    @Test
    fun reorderTargetUsesTileCenter() {
        // 4 列、格 100x80：第 0 格中心拖到第 2 列第 1 行 -> 下标 6
        assertEquals(6, rfwReorderTarget(0, 210f, 90f, 100f, 80f, 4, 12))
        // 小幅拖动不换格
        assertEquals(5, rfwReorderTarget(5, 20f, -10f, 100f, 80f, 4, 12))
        // 拖出界夹到最后一格
        assertEquals(11, rfwReorderTarget(0, 9999f, 9999f, 100f, 80f, 4, 12))
        assertEquals(0, rfwReorderTarget(0, -9999f, -9999f, 100f, 80f, 4, 12))
        // 尺寸未知不动
        assertEquals(3, rfwReorderTarget(3, 500f, 500f, 0f, 0f, 4, 12))
    }
}
