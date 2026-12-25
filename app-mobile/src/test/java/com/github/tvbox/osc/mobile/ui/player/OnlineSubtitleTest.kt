package com.github.tvbox.osc.mobile.ui.player

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSubtitleTest {

    @Test
    fun querySplitsNameAndEpisode() {
        assertEquals("明日乐园" to 3, onlineSubQuery("明日乐园 · 第3集"))
        assertEquals("Some Movie" to null, onlineSubQuery("Some Movie"))
    }

    @Test
    fun parseSubHdSearchAnchors() {
        val html = """
            <a href="/a/abc123"><img src="x.jpg">金特务：本色回归 S01E10 简体</a>
            <a href="/a/abc123">金特务</a>
            <a href="/a/def456">另一部 双语 ASS</a>
            <a href="/search/x">搜索</a>
        """.trimIndent()
        val hits = parseSubHdSearch(html)
        assertEquals(2, hits.size)
        assertEquals("abc123", hits[0].id)
        assertTrue(hits[0].title.contains("S01E10"))
        assertEquals("SubHD", hits[0].source)
    }

    @Test
    fun pickSubtitlePrefersEpisodeAndChinese() {
        val files = listOf(
            "Show.S01E02.eng.srt" to byteArrayOf(1),
            "Show.S01E03.chs.srt" to byteArrayOf(2),
            "readme.txt" to byteArrayOf(3),
        )
        assertEquals("Show.S01E03.chs.srt", pickSubtitleFile(files, 3)?.first)
    }

    @Test
    fun unzipKeepsOnlySubtitles() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("a/b.chs.ass")); zip.write("[Events]".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("cover.jpg")); zip.write(byteArrayOf(1, 2)); zip.closeEntry()
        }
        val files = unzipSubtitles(out.toByteArray())
        assertEquals(1, files.size)
        assertEquals("b.chs.ass", files[0].first)
    }

    @Test
    fun gbkBytesBecomeUtf8() {
        val gbk = "你好世界".toByteArray(Charset.forName("GBK"))
        assertEquals("你好世界", String(subtitleBytesToUtf8(gbk), Charsets.UTF_8))
        val utf8 = "hello".toByteArray(Charsets.UTF_8)
        assertTrue(subtitleBytesToUtf8(utf8).contentEquals(utf8))
    }

    @Test
    fun parseXunlei() {
        val body = """{"code":0,"data":[{"url":"https://x/a.srt","ext":"srt","name":"a.srt","simple_name":"简体[SRT]海上钢琴师","languages":["简体"]}]}"""
        val hits = parseXunleiSubtitles(body)
        assertEquals(1, hits.size)
        assertEquals("迅雷字幕", hits[0].source)
        assertEquals("https://x/a.srt", hits[0].id)
    }
}
