package com.github.tvbox.osc.mobile.ext.gdnovel

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/**
 * GD小说：定版 HTML 转插件源，不重写 UI。
 * 底栏「小说」整页 WebView 打开打包的 HTML（浅色原生主页三横抽屉切 5 源、
 * 推荐/排行/书架/设置五页签、详情头图顶满藏底栏、阅读器护眼正文+
 * 自动阅读+真缓存无限续章），数据层 5 个真实小说源源码打包在 HTML 里，
 * 取页走插件本地服务 /api/fetch 转发（跨域/GBK/Referer）。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "gdnovel.home",
                label = "小说",
                icon = Icons.Outlined.Book,
                activeIcon = Icons.Outlined.Book,
                order = 56,
            ) { bottom -> NovelScreen(bottomPadding = bottom) }.apply { hideShellNavigation = true },
        )
        registry.page(ExtensionPage(id = PAGE, wallpaper = false) { back ->
            NovelScreen(onBack = back)
        })
        registry.settingsEntry(
            SettingsEntry(
                id = "gdnovel.settings",
                group = "个性化",
                title = "GD小说",
                icon = Icons.Outlined.Book,
                iconColor = Color(0xFF3B6FE0),
                value = { "笔下文学/笔趣阁/明智屋/顶点小说/努努书坊" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "gdnovel.page" }
}
