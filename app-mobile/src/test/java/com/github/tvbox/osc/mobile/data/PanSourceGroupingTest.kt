package com.github.tvbox.osc.mobile.data

import org.junit.Assert.assertEquals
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
}
