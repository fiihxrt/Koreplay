package com.github.tvbox.osc.mobile.ext.gdshua

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/**
 * GD刷刷：定版 HTML 转插件源，不重写 UI。
 * 底栏「刷刷」整页 WebView 打开打包的 HTML（竖屏全屏上下滑、底栏推荐/
 * 剧场/源切换/历史/我的照原生、红果刷短剧看全集刷集、抖音刷短视频），
 * 数据层真实源在 HTML 里，红果/归类短剧走本体 PluginSpiderBridge
 * 统一通道（当前接口 Py/猫源/在线都支持），抖音走汇璟游客 feed，
 * 取页走插件本地服务转发。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "gdshua.home",
                label = "刷刷",
                icon = Icons.Outlined.PlayCircle,
                activeIcon = Icons.Outlined.PlayCircle,
                order = 58,
            ) { bottom -> ShuaScreen(bottomPadding = bottom) }.apply { hideShellNavigation = true },
        )
        registry.page(ExtensionPage(id = PAGE, wallpaper = false) { back ->
            ShuaScreen(onBack = back)
        })
        registry.settingsEntry(
            SettingsEntry(
                id = "gdshua.settings",
                group = "个性化",
                title = "GD刷刷",
                icon = Icons.Outlined.PlayCircle,
                iconColor = Color(0xFFFF3B4E),
                value = { "红果短剧/抖音精选" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "gdshua.page" }
}
