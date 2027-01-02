package com.github.tvbox.osc.mobile.data.resource

import org.junit.Assert.assertEquals
import org.junit.Test

class ResourceLibraryStoreTest {
    @Test fun autoGroupByAddressSuffix() {
        assertEquals(
            "CatVod",
            resourceAutoGroup("https://cnb.cool/cineyore/tvbox/-/git/raw/main/cat/index.js.md5"),
        )
        assertEquals(
            "TVBox",
            resourceAutoGroup("https://cnb.cool/cineyore/tvbox/-/git/raw/main/api.json"),
        )
        assertEquals("CatVod", resourceAutoGroup("https://example.com/index.js.md5?token=1"))
        assertEquals("TVBox", resourceAutoGroup("clan://localhost/config/api.json#x"))
    }
}
