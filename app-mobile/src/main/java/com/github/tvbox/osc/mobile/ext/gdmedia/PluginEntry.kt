package com.github.tvbox.osc.mobile.ext.gdmedia

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/**
 * gdmedia 插件：阅读 / 漫画 / 听书 / 音乐 / 红果短剧，五合一。
 * 阅读、漫画、听书、音乐是我们自己的页面（与影视＋三插件同源），
 * 经插件本地服务供 WebView，跨域走 /__proxy、账号走 /__acct/session。
 * 红果短剧不用别家的：走猫包自己的红果源（hongguo_kore），
 * 入口跳宿主短剧/搜索，播放仍是宿主播放器。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab("gdmedia.tab", "悦享", Icons.Rounded.AutoStories,
                Icons.Rounded.AutoStories, 55) { inset ->
                GdMediaScreen(inset)
            }
        )
        registry.settingsEntry(
            SettingsEntry("gdmedia.settings", "其他", "悦享（阅读·漫画·听书·音乐·红果）",
                Icons.Rounded.AutoStories, Color(0xFF2F45FF), 55,
                value = { "gdmedia 1.0.0" }) { nav ->
                nav.openPage("gdmedia.page")
            }
        )
        registry.page(
            com.github.tvbox.osc.mobile.extension.ExtensionPage("gdmedia.page", wallpaper = false) {
                GdMediaScreen(0.dp)
            }
        )
    }
}

private data class Section(val id: String, val label: String, val icon: ImageVector, val path: String?)

private val sections = listOf(
    Section("hongguo", "红果", Icons.Rounded.Movie, null),
    Section("novel", "阅读", Icons.Rounded.MenuBook, "/novel/"),
    Section("comic", "漫画", Icons.Rounded.AutoStories, "/comic/"),
    Section("audio", "听书", Icons.Rounded.Headphones, "/audio/"),
    Section("music", "音乐", Icons.Rounded.MusicNote, "/music/"),
)

@Composable
private fun GdMediaScreen(bottomPadding: Dp) {
    val context = LocalContext.current
    val port = remember { GdMediaServer.start(context) }
    var current by remember { mutableStateOf(sections[1]) }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .padding(bottom = bottomPadding)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sections.forEach { s ->
                val on = s.id == current.id
                Row(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { current = s }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(s.icon, contentDescription = s.label,
                        tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.height(17.dp))
                    Spacer(Modifier.height(0.dp))
                    Text(" " + s.label, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            val path = current.path
            if (path == null) {
                HongguoSection()
            } else {
                // 每页签一个 WebView，切走不销毁，播放/阅读进度不断
                sections.filter { it.path != null }.forEach { s ->
                    if (s.id == current.id) {
                        WebSection("http://127.0.0.1:$port${s.path}")
                    }
                }
            }
        }
    }
}

@Composable
private fun HongguoSection() {
    val nav = LocalExtensionNavigator.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)
    ) {
        Text("红果短剧", color = MaterialTheme.colorScheme.onBackground, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(
            "用我们自己的红果源（猫包 Da 红果 / hongguo_kore），不用别家的接口。\n\n" +
                "先在接口配置里导入猫源 zip 并选中，短剧就会出现在宿主的短剧页；" +
                "也可以直接搜索剧名，选红果线路播放，画质行和弹幕都是我们包里那套。",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp, lineHeight = 23.sp
        )
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = { nav.openSearch("") },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text("去搜索红果短剧", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "提示：底部导航的「短剧」页签就是红果短剧的刷剧入口（需猫源已导入）。",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebSection(url: String) {
    val webView = remember(url) { mutableStateOf<WebView?>(null) }
    val fileCallback = remember {
        mutableStateOf<android.webkit.ValueCallback<Array<android.net.Uri>>?>(null)
    }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        fileCallback.value?.onReceiveValue(
            if (uri == null) null else arrayOf(uri)
        )
        fileCallback.value = null
    }
    DisposableEffect(url) {
        onDispose { webView.value?.destroy() }
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
                webViewClient = WebViewClient()
                webChromeClient = object : WebChromeClient() {
                    override fun onShowFileChooser(
                        view: WebView?,
                        callback: android.webkit.ValueCallback<Array<android.net.Uri>>?,
                        params: FileChooserParams?
                    ): Boolean {
                        fileCallback.value?.onReceiveValue(null)
                        fileCallback.value = callback
                        picker.launch(arrayOf("text/plain", "*/*"))
                        return true
                    }
                }
                loadUrl(url)
                webView.value = this
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}
