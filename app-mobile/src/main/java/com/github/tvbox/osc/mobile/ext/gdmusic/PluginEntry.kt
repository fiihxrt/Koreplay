package com.github.tvbox.osc.mobile.ext.gdmusic

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/**
 * GD音乐：猫源 web Apple Music 的 HTML 源转插件源，不重写。
 * 底栏「音乐」整页 WebView 打开打包的 web 版原件，UI/数据/播放与 web 版一致；
 * 没装这个插件，界面里没有音乐入口。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "gdmusic.home",
                label = "音乐",
                icon = Icons.Outlined.LibraryMusic,
                activeIcon = Icons.Rounded.LibraryMusic,
                order = 50,
            ) { bottom -> MusicScreen(bottomPadding = bottom) }.apply { hideShellNavigation = true },
        )
        registry.page(ExtensionPage(id = PAGE, wallpaper = false) { back ->
            MusicScreen(onBack = back)
        })
        registry.settingsEntry(
            SettingsEntry(
                id = "gdmusic.settings",
                group = "个性化",
                title = "GD音乐",
                icon = Icons.Rounded.LibraryMusic,
                iconColor = Color(0xFFE5484D),
                value = { "web 版 Apple Music" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "gdmusic.page" }
}
