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
 * GD音乐：照 MusicK 形态写的 GDriplay 原生音乐插件。
 * 底栏「音乐」整页：主页/资料库/统计/搜索/设置，播放页经典/沉浸/唱片（唱臂+唱盘+中间海报）。
 * 数据走各平台公开接口，播放走官方取链竞速；没装这个插件，界面里没有音乐入口。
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
                value = { "QQ/网易/酷狗/酷我" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "gdmusic.page" }
}
