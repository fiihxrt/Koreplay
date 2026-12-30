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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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
    fun assetUnreadableWithoutCopyRecoversFromPack() {
        // 新实例目录无已有副本、挂载失效：靠恢复读取（重挂/直读 pack）兜住
        val target = File(temp.root, "run-bundle.cjs")
        val bytes = NodeServiceManager.readAssetOrKeepExisting(
            "nodejs/run-bundle.cjs",
            target,
            { unreadable() },
            { "recovered".toByteArray() },
        )
        assertArrayEquals("recovered".toByteArray(), bytes)
    }

    @Test
    fun assetUnreadableAndRecoveryFailsThrowsHumanError() {
        val target = File(temp.root, "run-bundle.cjs")
        try {
            NodeServiceManager.readAssetOrKeepExisting(
                "nodejs/run-bundle.cjs",
                target,
                { unreadable() },
                { null },
            )
            fail("expected NodeServiceException")
        } catch (error: NodeServiceException) {
            assertEquals("Node 运行时插件文件读不到，请重启应用后再切接口", error.message)
        }
    }

    @Test
    fun readAssetFromPacksReadsEntryDirectly() {
        val packDir = File(temp.root, "node-arm64-v8a").apply { mkdirs() }
        val pack = File(packDir, "assets.zip")
        ZipOutputStream(pack.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("assets/nodejs/run-bundle.cjs"))
            zip.write("bundle-bytes".toByteArray())
            zip.closeEntry()
        }
        val bytes = NodeServiceManager.readAssetFromPacks(listOf(pack), "nodejs/run-bundle.cjs")
        assertArrayEquals("bundle-bytes".toByteArray(), bytes)
        assertNull(NodeServiceManager.readAssetFromPacks(listOf(pack), "nodejs/missing.cjs"))
        assertNull(NodeServiceManager.readAssetFromPacks(emptyList(), "nodejs/run-bundle.cjs"))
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
