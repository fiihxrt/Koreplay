package com.github.tvbox.osc.mobile.ext.huijing

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/** 汇璟：UI 照聚多星原版原生复刻，数据自写适配（红果用猫包、音乐走猫包解析）。 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "huijing.home",
                label = "汇璟",
                icon = Icons.Outlined.PlayCircleOutline,
                activeIcon = Icons.Rounded.PlayCircle,
                order = 45,
            ) { bottom -> HuijingScreen(bottomPadding = bottom) }.apply { hideShellNavigation = true },
        )
        registry.page(ExtensionPage(id = PAGE, wallpaper = false) { back ->
            HuijingScreen(onBack = back)
        })
        registry.settingsEntry(
            SettingsEntry(
                id = "huijing.settings",
                group = "个性化",
                title = "汇璟",
                icon = Icons.Rounded.PlayCircle,
                iconColor = Color(0xFFFF2B54),
                value = { "抖推/剧场/阅漫/听书/音乐" },
                onClick = { it.openPage(PAGE) },
            ),
        )
    }

    private companion object { const val PAGE = "huijing.page" }
}
