package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.SourceBean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageSourceTest {
    @Test fun onlyType7IsWebPage() {
        assertTrue(SourceBean().apply { type = 7 }.isWebPage)
        assertFalse(SourceBean().apply { type = 3 }.isWebPage)
        assertFalse(SourceBean().apply { type = 4 }.isWebPage)
        assertFalse(SourceBean().apply { type = 0 }.isWebPage)
        assertFalse(SourceBean().apply { type = 1 }.isWebPage)
    }

    @Test fun homeUrlWinsOverApi() {
        // 猫包 /config 的真实形态：type=7 + homeUrl 独立端口 + api 本地相对路径
        val bean = SourceBean().apply {
            key = "nodejs_webpage_0123456789abcdef01234567"
            type = 7
            api = "/spider/webpage/7/0123456789abcdef01234567"
            homeUrl = "http://127.0.0.1:1344/Music/"
        }
        assertEquals("http://127.0.0.1:1344/Music/", bean.getWebPageUrl("http://127.0.0.1:36987"))
    }

    @Test fun missingHomeUrlFallsBackToApiWebRoute() {
        val bean = SourceBean().apply {
            type = 7
            api = "/spider/webpage/7/0123456789abcdef01234567"
        }
        assertEquals(
            "http://127.0.0.1:36987/spider/webpage/7/0123456789abcdef01234567/web",
            bean.getWebPageUrl("http://127.0.0.1:36987/"),
        )
        assertEquals("", bean.getWebPageUrl(""))
    }

    @Test fun relativeHomeUrlAndHttpApiResolve() {
        val relative = SourceBean().apply { type = 7; homeUrl = "/Music/" }
        assertEquals("http://127.0.0.1:36987/Music/", relative.getWebPageUrl("http://127.0.0.1:36987"))

        val external = SourceBean().apply { type = 7; api = "https://example.com/app/" }
        assertEquals("https://example.com/app/", external.getWebPageUrl(""))
    }
}
