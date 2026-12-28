package com.github.tvbox.osc.mobile.ext.gdting

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/**
 * GD听书：定版 HTML 转插件源，不重写 UI。
 * 底栏「听书」整页 WebView 打开打包的 HTML（浅色原生主页三横抽屉切
 * 酷我/懒人+归类听书源、推荐/排行/3D实木书架/设置五页签、详情紫头图
 * 顶满藏底栏、竖屏播放页+横屏分栏播放页/选集抽屉/更多设置、倍速定时
 * 目录自动下一集迷你条），酷我/懒人数据层在 HTML 里取页走 /api/fetch，
 * 归类源走 /api/cat/ 转发猫包 spider（JsTingApi）。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "gdting.home",
                label = "听书",
                icon = Icons.Outlined.Headphones,
                activeIcon = Icons.Outlined.Headphones,
                order = 57,
            ) { bottom -> TingScreen(bottomPadding = bottom) }.apply { hideShellNavigation = true },
        )
        registry.page(ExtensionPage(id = PAGE, wallpaper = false) { back ->
            TingScreen(onBack = back)
        })
        registry.settingsEntry(
            SettingsEntry(
                id = "gdting.settings",
                group = "个性化",
                title = "GD听书",
                icon = Icons.Outlined.Headphones,
                iconColor = Color(0xFF3B6FE0),
                value = { "酷我/懒人/归类听书源" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "gdting.page" }
}
