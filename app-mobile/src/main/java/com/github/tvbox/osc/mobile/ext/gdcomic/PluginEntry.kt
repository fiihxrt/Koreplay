package com.github.tvbox.osc.mobile.ext.gdcomic

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/**
 * GD漫画：web 漫画 HTML 转插件源，不重写 UI。
 * 底栏「漫画」整页 WebView 打开打包的 HTML 原件（主页/排行/分类/追更/我的
 * 五页签、详情藏底栏、阅读器缓存+无限续章与 HTML 版一致），
 * 数据层接真实漫画源（神漫画/鸭鸭漫画/瓜子/拷贝/漫小肆/包子/绅士）。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "gdcomic.home",
                label = "漫画",
                icon = Icons.Outlined.Book,
                activeIcon = Icons.Outlined.Book,
                order = 55,
            ) { bottom -> ComicScreen(bottomPadding = bottom) }.apply { hideShellNavigation = true },
        )
        registry.page(ExtensionPage(id = PAGE, wallpaper = false) { back ->
            ComicScreen(onBack = back)
        })
        registry.settingsEntry(
            SettingsEntry(
                id = "gdcomic.settings",
                group = "个性化",
                title = "GD漫画",
                icon = Icons.Outlined.Book,
                iconColor = Color(0xFF7C5CFF),
                value = { "神漫画/鸭鸭/瓜子/拷贝/漫小肆/包子/绅士" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "gdcomic.page" }
}
