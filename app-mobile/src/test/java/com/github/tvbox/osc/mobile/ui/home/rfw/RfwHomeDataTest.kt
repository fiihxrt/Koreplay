package com.github.tvbox.osc.mobile.ui.home.rfw

import com.github.tvbox.osc.mobile.data.LoadPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** data.home 契约：类型和取值必须与 PeekPro `_buildHomeData` 一致 */
class RfwHomeDataTest {

    @Suppress("UNCHECKED_CAST")
    private fun home(width: Double = 400.0, showFilters: Boolean = false, phase: LoadPhase = LoadPhase.Ready) =
        RfwFixtures.data(RfwFixtures.state(showFilters = showFilters, listPhase = phase), width)["home"] as Map<String, Any?>

    @Test
    fun breakpointsAndRatiosMatchPeekPro() {
        val phone = home(400.0)
        assertEquals(3L, phone["gridColumns"])
        assertEquals(2L, phone["largeGridColumns"])
        assertEquals(2L, phone["bannerColumns"])
        assertEquals(3.6, phone["wideListRatio"])
        assertEquals(4.7, phone["textListRatio"])
        assertEquals(220.0, phone["heroHeight"])
        val tablet = home(1000.0)
        assertEquals(5L, tablet["gridColumns"])
        assertEquals(3L, tablet["bannerColumns"])
        assertEquals(8.0, tablet["wideListRatio"])
        assertEquals(14.0, tablet["textListRatio"])
        assertEquals(6L, home(1300.0)["gridColumns"])
        assertEquals(4L, home(700.0)["gridColumns"])
    }

    @Test
    fun stickyHeaderHeightsFollowFilterPanel() {
        assertEquals(54.0, home()["stickyHeaderHeight"])
        val open = home(showFilters = true)
        // 两组筛选：2 * 39 + 8 = 86；3 列时 header 间距 16
        assertEquals(86.0, open["filterPanelHeight"])
        assertEquals(54.0 + 86.0 + 16.0, open["stickyHeaderHeight"])
        assertEquals(2 * 28.0 + 8.0, open["immersiveFilterPanelHeight"])
        assertEquals(54.0 + 64.0 + 16.0, open["immersiveStickyHeaderHeight"])
    }

    @Test
    fun iconsAreFlutterCodePoints() {
        @Suppress("UNCHECKED_CAST")
        val icons = home()["icons"] as Map<String, Any?>
        assertEquals(0xe567L, icons["search"])
        assertEquals(0xf82bL, icons["expand"])
        assertEquals(0xf01faL, icons["source"])
        assertEquals(0xe4cbL, icons["play"])
        // 图标只加不减，数量别写死
        assertTrue(icons.size >= 14)
    }

    @Test
    fun itemFieldsUseDartTypes() {
        @Suppress("UNCHECKED_CAST")
        val items = home()["items"] as List<Map<String, Any?>>
        val first = items.first()
        assertEquals(0L, first["index"])
        assertEquals("1", first["indexLabel"])
        assertEquals("01", first["rankLabel"])
        @Suppress("UNCHECKED_CAST")
        assertEquals(0.75, (first["style"] as Map<String, Any?>)["ratio"])
        @Suppress("UNCHECKED_CAST")
        val recommend = ((home()["home"] as Map<String, Any?>)["recommend"] as List<*>)
        assertEquals(6, recommend.size)
    }

    @Test
    fun overviewFallsBackToSourceDesWithoutTmdb() {
        // 红果短剧 TMDB 未收录：overview/subtitle 兜底源简介 des，去 HTML 标签
        val state = RfwFixtures.state().let { s ->
            s.copy(recommend = s.recommend.mapIndexed { i, v ->
                if (i == 0) v.copy(des = "<p>惊醒后，窦昭发现自己竟重生回到了童年。</p>") else v
            })
        }
        @Suppress("UNCHECKED_CAST")
        val data = RfwFixtures.data(state, 400.0)["home"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val recommend = (data["home"] as Map<String, Any?>)["recommend"] as List<Map<String, Any?>>
        assertEquals("惊醒后，窦昭发现自己竟重生回到了童年。", recommend[0]["overview"])
        assertEquals("惊醒后，窦昭发现自己竟重生回到了童年。", recommend[0]["subtitle"])
        assertEquals("", recommend[1]["overview"])
    }

    @Test
    fun posterCaptionDesAndRemarksAreHiddenInHero() {
        // 无 TMDB 兜底：des/备注是「xx漫剧海报」海报说明时轮播文案区不显示，真简介照常
        val state = RfwFixtures.state().let { s ->
            s.copy(recommend = s.recommend.mapIndexed { i, v ->
                when (i) {
                    0 -> v.copy(name = "布衣枭雄", des = "布衣枭雄漫剧海报", note = "布衣枭雄海报")
                    1 -> v.copy(des = "他站在海报前，想起十年前那个雨夜的故事。", note = "更新至3集")
                    else -> v
                }
            })
        }
        @Suppress("UNCHECKED_CAST")
        val data = RfwFixtures.data(state, 400.0)["home"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val recommend = (data["home"] as Map<String, Any?>)["recommend"] as List<Map<String, Any?>>
        assertEquals("", recommend[0]["overview"])
        assertEquals("", recommend[0]["subtitle"])
        assertEquals("", recommend[0]["des"])
        assertEquals("", recommend[0]["remarks"])
        assertEquals("他站在海报前，想起十年前那个雨夜的故事。", recommend[1]["overview"])
        assertEquals("更新至3集", recommend[1]["remarks"])
    }

    @Test
    fun ratingFallsBackToSourceScoreAndRemarks() {
        // 无 TMDB 素材：评分兜底 vod_score / 备注「评分:x」，备注不再重复显示
        val state = RfwFixtures.state().let { s ->
            s.copy(recommend = s.recommend.mapIndexed { i, v ->
                when (i) {
                    0 -> v.copy(note = "评分:7.3")
                    1 -> v.copy(score = "8.1", note = "更新至3集")
                    else -> v
                }
            })
        }
        @Suppress("UNCHECKED_CAST")
        val data = RfwFixtures.data(state, 400.0)["home"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val recommend = (data["home"] as Map<String, Any?>)["recommend"] as List<Map<String, Any?>>
        assertEquals("7.3", recommend[0]["rating"])
        assertEquals("", recommend[0]["remarks"])
        assertEquals("8.1", recommend[1]["rating"])
        assertEquals("更新至3集", recommend[1]["remarks"])
    }

    @Test
    fun heroCarouselListsAreCappedAtFive() {
        // 上面海报轮播只显示 5 个：推荐路 heroRecommend、兜底路 section.heroItems 均截前 5；
        // 精选推荐行 recommend 与分区行 items 不受影响（fixture 推荐 6 部、分区预览 6 部）
        val data = home()
        @Suppress("UNCHECKED_CAST")
        val inner = data["home"] as Map<String, Any?>
        assertEquals(6, (inner["recommend"] as List<*>).size)
        assertEquals(5, (inner["heroRecommend"] as List<*>).size)
        @Suppress("UNCHECKED_CAST")
        val sections = data["sections"] as List<Map<String, Any?>>
        assertTrue(sections.isNotEmpty())
        assertEquals(6, (sections[0]["items"] as List<*>).size)
        assertEquals(5, (sections[0]["heroItems"] as List<*>).size)
    }

    @Test
    fun loadingStateHasNoListData() {
        val loading = home(phase = LoadPhase.Loading)
        assertEquals(true, loading["loading"])
        assertEquals(0L, loading["page"])
        assertEquals(false, loading["hasMore"])
        assertTrue((loading["items"] as List<*>).isEmpty())
        val ready = home()
        assertEquals("1", ready["pageLabel"])
        assertEquals(true, ready["hasMore"])
    }

    private fun historyItem(
        title: String,
        episode: String = "第1集",
        positionMs: Long = 218_000L,
        durationMs: Long = 2_778_000L,
    ) = com.github.tvbox.osc.mobile.data.HistoryItem(
        historyApi = "api",
        vodInfo = com.github.tvbox.osc.bean.VodInfo().apply {
            id = title
            name = title
            pic = "https://example.com/$title.jpg"
            watchedEpisodeName = episode
            playPosition = positionMs
            totalDuration = durationMs
            sourceKey = "site"
        },
        updateTime = 0L,
        sourceName = "测试源",
    )

    @Test
    fun continueWatchingTakesFirstFiveRealHistoryWithProgress() {
        // 7 条真历史只给前 5 条；第 1 条照参照图「第1集 · 03:38 / 46:18」
        val history = (0 until 7).map { historyItem("剧$it") }
        val data = RfwHomeData.build(
            RfwFixtures.state(), "test", 400.0, 890.0, RfwImmersive(), RfwSchemeColors.Baseline,
            history = history,
        )
        assertEquals(true, data["hasContinueWatching"])
        assertEquals(5L, data["continueWatchingCount"])
        @Suppress("UNCHECKED_CAST")
        val items = data["continueWatching"] as List<Map<String, Any?>>
        assertEquals(5, items.size)
        assertEquals(0L, items[0]["index"])
        assertEquals(4L, items[4]["index"])
        assertEquals("剧0", items[0]["name"])
        assertEquals("https://example.com/剧0.jpg", items[0]["pic"])
        assertEquals("第1集", items[0]["episodeName"])
        assertEquals(218_000L, items[0]["playPosition"])
        assertEquals(2_778_000L, items[0]["totalDuration"])
        assertEquals(true, items[0]["hasProgress"])
        assertEquals(218_000.0 / 2_778_000.0, items[0]["progressRatio"] as Double, 0.000001)
        assertEquals("03:38", items[0]["watchedLabel"])
        assertEquals("46:18", items[0]["totalLabel"])
        assertEquals("第1集 · 03:38 / 46:18", items[0]["progressLabel"])
        assertTrue("openHistoryItem" in RfwSchema.EVENTS)
    }

    @Test
    fun continueWatchingEmptyAndNoProgressStayHonest() {
        // 无历史：空列表 + hasContinueWatching=false，主题保留入口行、不出假条目
        val empty = home()
        assertEquals(false, empty["hasContinueWatching"])
        assertEquals(0L, empty["continueWatchingCount"])
        assertTrue((empty["continueWatching"] as List<*>).isEmpty())
        // 没进度（如 iso 文件名行）：只显集名/文件名，不出时长、进度比例 0
        val items = RfwHomeData.continueWatchingItems(
            listOf(historyItem("恐怖游轮", episode = "恐怖游轮.iso [22.65GB]", positionMs = 0L, durationMs = 0L)),
        )
        assertEquals(1, items.size)
        assertEquals(false, items[0]["hasProgress"])
        assertEquals(0.0, items[0]["progressRatio"])
        assertEquals("", items[0]["watchedLabel"])
        assertEquals("恐怖游轮.iso [22.65GB]", items[0]["progressLabel"])
        // 超过总时长比例封顶 1，不画出轨道外
        val over = RfwHomeData.continueWatchingItems(
            listOf(historyItem("剧", positionMs = 3_000_000L, durationMs = 2_778_000L)),
        )
        assertEquals(1.0, over[0]["progressRatio"])
    }

    @Test
    fun sourceTopBackdrop() {
        assertEquals(0xFF080712L, RfwHomeData.sourceTopBackdropColor("widget root = Container(color: 0xFF080712, child: X());"))
        assertEquals(
            0xFF6EC6FFL,
            RfwHomeData.sourceTopBackdropColor("widget root = Container(decoration: { gradient: { colors: [ 0xFF6EC6FF, 0xFFFFFFFF ] } }, child: X());"),
        )
    }
}
