package com.github.tvbox.osc.mobile.node

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException

class NodeServiceManagerAssetTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun unreadable(): ByteArray = throw FileNotFoundException("nodejs/service_manager.cjs")

    @Test
    fun assetReadableReturnsBytes() {
        val target = File(temp.root, "service_manager.cjs")
        val bytes = NodeServiceManager.readAssetOrKeepExisting("nodejs/service_manager.cjs", target) {
            "fresh".toByteArray()
        }
        assertArrayEquals("fresh".toByteArray(), bytes)
    }

    @Test
    fun assetUnreadableKeepsExistingCopy() {
        val target = File(temp.root, "service_manager.cjs").apply { writeText("existing") }
        val bytes = NodeServiceManager.readAssetOrKeepExisting("nodejs/service_manager.cjs", target) {
            unreadable()
        }
        assertNull(bytes)
        assertEquals("existing", target.readText())
    }

    @Test
    fun assetUnreadableWithoutCopyThrowsHumanError() {
        val target = File(temp.root, "service_manager.cjs")
        try {
            NodeServiceManager.readAssetOrKeepExisting("nodejs/service_manager.cjs", target) {
                unreadable()
            }
            fail("expected NodeServiceException")
        } catch (error: NodeServiceException) {
            assertEquals("Node 运行时插件文件读不到，请重启应用后再切接口", error.message)
        }
    }

    @Test
    fun assetUnreadableWithEmptyCopyThrowsHumanError() {
        val target = File(temp.root, "service_manager.cjs").apply { writeBytes(ByteArray(0)) }
        try {
            NodeServiceManager.readAssetOrKeepExisting("nodejs/service_manager.cjs", target) {
                unreadable()
            }
            fail("expected NodeServiceException")
        } catch (error: NodeServiceException) {
            assertEquals("Node 运行时插件文件读不到，请重启应用后再切接口", error.message)
        }
    }
}
