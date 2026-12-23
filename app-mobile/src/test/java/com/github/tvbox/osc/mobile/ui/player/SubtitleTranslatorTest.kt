package com.github.tvbox.osc.mobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleTranslatorTest {

    @Test fun cleanStripsAssTagsHtmlAndLineBreaks() {
        assertEquals("Hello there", cleanSubtitleText("""{\an8}Hello <i>there</i>"""))
        assertEquals("- Where?\n- Home.", cleanSubtitleText("""- Where?\N- Home."""))
        assertEquals("", cleanSubtitleText("""{\pos(10,10)}"""))
    }

    @Test fun shouldTranslateOnlyForeignText() {
        assertTrue(shouldTranslateSubtitle("Hello, how are you?"))
        assertTrue(shouldTranslateSubtitle("こんにちは、元気ですか？"))
        assertTrue(shouldTranslateSubtitle("안녕하세요"))
        // 已是中文 / 中英双语 / 没有字母：不翻
        assertFalse(shouldTranslateSubtitle("你好，今天天气不错。"))
        assertFalse(shouldTranslateSubtitle("你好，今天怎么样？\nHello, how are you today?"))
        assertFalse(shouldTranslateSubtitle("♪ 123 ♪"))
        assertFalse(shouldTranslateSubtitle(""))
    }

    @Test fun parseGtxJoinsSegments() {
        val body = """[[["- 你要去哪里？\n","- Where are you going?\n",null,null,3],["- 到车站。","- To the station.",null,null,3]],null,"en"]"""
        assertEquals("- 你要去哪里？\n- 到车站。", parseGtxResponse(body, "- Where are you going?\n- To the station."))
    }

    @Test fun parseGtxSkipsChineseAndIdentical() {
        val chinese = """[[["你好，今天天气不错。","你好，今天天气不错。",null,null,5]],null,"zh-CN"]"""
        assertNull(parseGtxResponse(chinese, "你好，今天天气不错。"))
        val identical = """[[["OK","OK",null,null,1]],null,"en"]"""
        assertNull(parseGtxResponse(identical, "OK"))
    }
}
