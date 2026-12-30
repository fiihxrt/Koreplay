package com.github.tvbox.osc.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanSourceGroupingTest {

    @Test fun lineLabelStripsVariantPrefix() {
        assertEquals("正片", panLineLabel("夸克无限·正片"))
        assertEquals("正片2", panLineLabel("夸克无限·正片2"))
        assertEquals("正片3", panLineLabel("夸克无限·正片3"))
        assertEquals("正片", panLineLabel("夸克免登·正片"))
        assertEquals("4K", panLineLabel("百度无限·4K"))
        assertEquals("1080p", panLineLabel("UC免登·1080p"))
        assertEquals("嘉宾席", panLineLabel("光鸭·嘉宾席"))
        assertEquals("云磁", panLineLabel("光鸭·云磁"))
        assertEquals("秒传123", panLineLabel("115·秒传123"))
        assertEquals("S01 1-30", panLineLabel("光鸭·S01 1-30"))
        assertEquals("S01 31至今", panLineLabel("光鸭·S01 31至今"))
        assertEquals("正片", panLineLabel("百度·正片"))
        assertEquals("4K", panLineLabel("UC免登·4K"))
        assertEquals("正片", panLineLabel("天翼·正片"))
        assertEquals("正片", panLineLabel("移动·正片"))
        assertEquals("正片", panLineLabel("阿里·正片"))
        assertEquals("正片", panLineLabel("123·正片"))
        assertEquals("正片", panLineLabel("迅雷·正片"))
        assertEquals("正片", panLineLabel("PikPak·正片"))
        assertEquals("喰・种", panLineLabel("光鸭·喰・种"))
    }

    @Test fun lineLabelDerivesFromOldFlags() {
        assertEquals("正片", panLineLabel("夸克(无限)"))
        assertEquals("正片2", panLineLabel("夸克(无限)-2"))
        assertEquals("正片3", panLineLabel("夸克(无限)-3"))
        assertEquals("正片", panLineLabel("夸克免登"))
        assertEquals("云磁", panLineLabel("光鸭云磁"))
        assertEquals("正片", panLineLabel("天翼云盘"))
    }

    @Test fun lineLabelKeepsNonPanFlags() {
        assertEquals("官方线", panLineLabel("官方线"))
        assertEquals("百度百科", panLineLabel("百度百科"))
        assertEquals("", panLineLabel(""))
    }

    @Test fun singlePanLineStillGroups() {
        val groups = panSourceGroups(listOf(PlaySource("夸克·正片", emptyList())))
        assertEquals(1, groups!!.size)
        assertEquals("夸克", groups[0].name)
        assertEquals(listOf(0), groups[0].sourceIndices)
        assertEquals("正片", panLineLabel("夸克·正片"))
        assertNull(panSourceGroups(listOf(PlaySource("官方线", emptyList()))))
        assertNull(panSourceGroups(emptyList()))
    }

    @Test fun aggregateGroupsBySite() {
        val sources = listOf(
            PlaySource("鸭鸭影视·夸克·正片", emptyList(), siteName = "鸭鸭影视", siteKey = "a", origFlag = "夸克·正片"),
            PlaySource("鸭鸭影视·百度·正片", emptyList(), siteName = "鸭鸭影视", siteKey = "a", origFlag = "百度·正片"),
            PlaySource("木偶·官方线", emptyList(), siteName = "木偶", siteKey = "b", origFlag = "官方线"),
        )
        val groups = panSourceGroups(sources)!!
        assertEquals(listOf("鸭鸭影视", "木偶"), groups.map { it.name })
        assertEquals(listOf(0, 1), groups[0].sourceIndices)
        assertEquals(listOf(2), groups[1].sourceIndices)
        assertEquals(true, groups[0].aggregate)
        // 四排：第二排网盘子分组，第三排纯名，播放用原 flag
        val pan = aggregatePanGroups(sources, groups[0].sourceIndices)
        assertEquals(listOf("夸克", "百度"), pan.map { it.name })
        assertEquals(listOf(listOf(0), listOf(1)), pan.map { it.sourceIndices })
        assertEquals(listOf("其他"), aggregatePanGroups(sources, groups[1].sourceIndices).map { it.name })
        assertEquals("正片", panLineLabel(sources[0]))
        assertEquals("夸克·正片", sources[0].playFlag)
        assertEquals("官方线", panLineLabel(sources[2]))
        // 旧 flag 变体分开：夸克(免登)/百度(无限)/百度 三组，纯名派生正片
        val old = listOf("夸克(免登)", "百度(无限)", "百度").mapIndexed { i, f ->
            PlaySource("花卷·$f", emptyList(), siteName = "花卷", siteKey = "c", origFlag = f)
        }
        assertEquals(listOf("夸克免登", "百度无限", "百度"),
            aggregatePanGroups(old, old.indices.toList()).map { it.name })
        assertEquals(listOf("正片", "正片", "正片"), old.map { panLineLabel(it) })
    }

    @Test fun variantGroupsSeparateRow1() {
        // Kimura 2026-12-30 三排错位: 变体各自成第一排网盘组,
        // 第二排只显纯名, 不重复
        val flags = listOf("夸克免登·1080p", "夸克·1080p", "夸克无限·1080p", "光鸭·1080p", "光鸭无限·1080p")
        val sources = flags.map { PlaySource(it, emptyList()) }
        val groups = panSourceGroups(sources)!!
        assertEquals(listOf("夸克免登", "夸克", "夸克无限", "光鸭", "光鸭无限"), groups.map { it.name })
        assertEquals(flags.indices.toList(), groups.map { it.sourceIndices.single() })
        assertEquals(List(5) { "1080p" }, sources.map { panLineLabel(it) })
        // 旧括号形态同样分开
        assertEquals("夸克无限", panGroupName("夸克(无限)·正片"))
        assertEquals("光鸭无限", panGroupName("光鸭无限·嘉宾席"))
        assertEquals("UC无限", panGroupName("UC(无限)·正片"))
        // 聚合四排: 站源内第二排网盘变体齐全, 第三排纯名
        val agg = flags.mapIndexed { i, f ->
            PlaySource("鸭鸭·$f", emptyList(), siteName = "鸭鸭", siteKey = "a", origFlag = f)
        }
        val pan = aggregatePanGroups(agg, agg.indices.toList())
        assertEquals(listOf("夸克免登", "夸克", "夸克无限", "光鸭", "光鸭无限"), pan.map { it.name })
        assertEquals(List(5) { "1080p" }, agg.map { panLineLabel(it) })
    }
}
