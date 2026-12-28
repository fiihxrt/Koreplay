package com.github.tvbox.osc.mobile.ext.gdvpn

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/**
 * GD VPN：Kimura 2026-12-28 定版效果页转插件，UI 一模一样、横屏适配。
 * 内核在本体（sing-box libbox + VpnService），插件只做 UI。
 * 打开插件藏壳子底部导航（hideShellNavigation，Kimura 19:34 定：
 * 「打开壳子的下面记得藏」），插件自己的底栏铺满到底部，退出恢复。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "gdvpn.home",
                label = "VPN",
                icon = Icons.Outlined.Shield,
                activeIcon = Icons.Outlined.Shield,
                order = 59,
            ) { bottom -> VpnScreen(bottomPadding = bottom) }
                .apply { hideShellNavigation = true },
        )
        registry.page(ExtensionPage(id = PAGE, wallpaper = false) { back ->
            VpnScreen(onBack = back)
        })
        registry.settingsEntry(
            SettingsEntry(
                id = "gdvpn.settings",
                group = "服务与存储",
                title = "GD VPN",
                icon = Icons.Outlined.Shield,
                iconColor = Color(0xFF2DD4BF),
                value = { "sing-box 内核 · 内部/规则/全局" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "gdvpn.page" }
}
