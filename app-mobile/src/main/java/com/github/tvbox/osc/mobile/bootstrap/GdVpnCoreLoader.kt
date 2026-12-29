package com.github.tvbox.osc.mobile.bootstrap

import android.content.Context
import go.Seq
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.StringIterator

/**
 * GD VPN 核心加载器（bootstrap 包，本体 dex、应用类加载器）。
 *
 * 2026-12-30 真机实锤：GdVpnCore 在 sealed core 里 System.load 下载的
 * libbox.so，库登记在 core 类加载器名下；io.nekohasekai.libbox 类在
 * 本体 dex 由应用类加载器定义，ART 按类定义加载器找 native 符号时
 * 找不到 setMetered 等方法，Go 回调 getInterfaces 里 SIGABRT
 * （undefined symbol Java_io_nekohasekai_libbox_NetworkInterface_setMetered__Z）。
 * jar 与 .so 符号逐个核对 1267 对 1267 全对、dex 里方法齐全，缺的
 * 不是桩方法，是加载关联。所以核心必须由与 libbox 同加载器的
 * bootstrap 类 System.load，加载后立刻探针逐个调 NetworkInterface
 * 全部 setter/getter，关联不对当场抛错进日志，不等 Go 回调崩进程。
 */
object GdVpnCoreLoader {
    @Volatile private var loadedPath: String = ""

    @Synchronized
    fun load(context: Context, path: String) {
        if (loadedPath == path) return
        System.load(path)
        Seq.setContext(context.applicationContext)
        Libbox.touch()
        probe()
        loadedPath = path
    }

    /** 逐个核 NetworkInterface 全部 native setter/getter（含 setMetered）。 */
    private fun probe() {
        val empty = object : StringIterator {
            override fun hasNext(): Boolean = false
            override fun len(): Int = 0
            override fun next(): String = ""
        }
        NetworkInterface().apply {
            index = 0
            mtu = 0
            name = ""
            setAddresses(empty)
            flags = 0
            type = 0
            setDNSServer(empty)
            setGateway(empty)
            metered = false
            check(!metered && index == 0 && mtu == 0 && flags == 0 && type == 0) {
                "libbox NetworkInterface 探针回读不一致"
            }
        }
    }
}
