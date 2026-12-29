package com.github.tvbox.osc.mobile.ext.gdvpn

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.github.tvbox.osc.mobile.gdvpn.GdVpnApi
import org.json.JSONObject
import java.util.zip.GZIPInputStream

/**
 * GD VPN 插件页：定版 HTML 原件 WebView（UI 一模一样、横屏双栏），
 * 数据全走本体 GdVpnApi 真桥。铺满无白条（根容器同色 #0d1117，
 * WebView MATCH_PARENT），打开藏壳子底栏（PluginEntry
 * hideShellNavigation），插件底栏铺满到底部，退出恢复壳子底栏。
 * 返回逐级照 GD音乐：子页回插件主页，只有主页才交回壳子。
 */
@Composable
fun VpnScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val activity = context as? Activity
    var webView by remember { mutableStateOf<WebView?>(null) }
    var layerOpen by remember { mutableStateOf(false) }
    var pendingCameraGrant by remember { mutableStateOf<PermissionRequest?>(null) }
    var webViewKey by remember { mutableIntStateOf(0) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val request = pendingCameraGrant
        pendingCameraGrant = null
        if (request != null) {
            if (granted) request.grant(request.resources) else request.deny()
        }
    }

    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        while (true) {
            view.evaluateJavascript(
                "(window.__gdvpnLayerOpen ? window.__gdvpnLayerOpen() : '0')",
            ) { raw -> layerOpen = raw?.contains("1") == true }
            kotlinx.coroutines.delay(250)
        }
    }
    BackHandler(enabled = layerOpen || onBack != null) {
        val view = webView
        if (view == null) {
            onBack?.invoke()
            return@BackHandler
        }
        view.evaluateJavascript(
            "(window.__gdvpnBack ? window.__gdvpnBack() : 'none')",
        ) { raw ->
            if (raw?.contains("handled") != true) onBack?.invoke()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            webView?.onPause()
            webView?.destroy()
            webView = null
        }
    }

    val bridge = remember {
        VpnBridge(context.applicationContext, activity) { webView }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0D1117))) {
      key(webViewKey) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                createVpnWebView(ctx, bridge, onRenderGone = {
                    // renderer 崩了默认白屏：销毁重建，保底深色不白
                    webView = null
                    webViewKey++
                }) { request ->
                    if (ContextCompat.checkSelfPermission(
                            ctx, Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        request.grant(request.resources)
                    } else {
                        pendingCameraGrant = request
                        cameraLauncher.launch(Manifest.permission.CAMERA)
                    }
                }.also { view ->
                    webView = view
                    view.loadDataWithBaseURL(
                        "http://127.0.0.1/gdvpn/",
                        decodeHtml(),
                        "text/html",
                        "utf-8",
                        null,
                    )
                }
            },
        )
      }
    }
}

private fun decodeHtml(): String {
    val gz = Base64.decode(VpnAssets.INDEX_GZ_B64.joinToString(""), Base64.DEFAULT)
    return GZIPInputStream(gz.inputStream()).readBytes().toString(Charsets.UTF_8)
}

@SuppressLint("SetJavaScriptEnabled")
private fun createVpnWebView(
    context: Context,
    bridge: VpnBridge,
    onRenderGone: () -> Unit,
    onCameraRequest: (PermissionRequest) -> Unit,
): WebView = WebView(context).apply {
    setBackgroundColor(android.graphics.Color.rgb(13, 17, 23))
    layoutParams = android.view.ViewGroup.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
    )
    isNestedScrollingEnabled = true
    isFocusable = true
    isFocusableInTouchMode = true
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        useWideViewPort = false
        loadWithOverviewMode = false
        setSupportZoom(false)
        builtInZoomControls = false
        displayZoomControls = false
        textZoom = 100
        cacheMode = WebSettings.LOAD_NO_CACHE
        mediaPlaybackRequiresUserGesture = false
    }
    webViewClient = object : WebViewClient() {
        override fun onRenderProcessGone(
            view: WebView,
            detail: RenderProcessGoneDetail,
        ): Boolean {
            runCatching { view.destroy() }
            onRenderGone()
            return true
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                onCameraRequest(request)
            } else {
                request.deny()
            }
        }
    }
    addJavascriptInterface(bridge, "GdVpnNative")
}

/** HTML ↔ 本体 GdVpnApi 桥。回调经 evaluateJavascript 回页面。 */
class VpnBridge(
    private val context: Context,
    private val activity: Activity?,
    private val webViewProvider: () -> WebView?,
) {
    private fun callJs(script: String) {
        val view = webViewProvider() ?: return
        view.post { view.evaluateJavascript(script, null) }
    }

    private fun jsString(value: String?): String =
        if (value == null) "null" else JSONObject.quote(value)

    @JavascriptInterface
    fun state(): String = GdVpnApi.stateJson()

    @JavascriptInterface
    fun formatTime(millis: Long): String = GdVpnApi.formatTime(millis)

    @JavascriptInterface
    fun ensureCore() {
        GdVpnApi.ensureCore { error ->
            if (error != null) {
                callJs("window.__gdvpnRefresh && __gdvpnRefresh()")
            } else {
                callJs("window.__gdvpnRefresh && __gdvpnRefresh()")
            }
        }
    }

    @JavascriptInterface
    fun connect() {
        GdVpnApi.connect(activity) { error ->
            callJs("window.__gdvpnConnectDone && __gdvpnConnectDone(${jsString(error)})")
        }
    }

    @JavascriptInterface
    fun disconnect() {
        GdVpnApi.disconnect {
            callJs("window.__gdvpnRefresh && __gdvpnRefresh()")
        }
    }

    @JavascriptInterface
    fun setMode(mode: String) {
        GdVpnApi.setMode(mode, activity) { error ->
            if (error != null) {
                callJs("window.__gdvpnConnectDone && __gdvpnConnectDone(${jsString(error)})")
            } else {
                callJs("window.__gdvpnRefresh && __gdvpnRefresh()")
            }
        }
    }

    @JavascriptInterface
    fun selectNode(tag: String) {
        GdVpnApi.selectNode(tag) {
            callJs("window.__gdvpnRefresh && __gdvpnRefresh()")
        }
    }

    @JavascriptInterface
    fun speedTest() {
        GdVpnApi.speedTest { best ->
            callJs("window.__gdvpnSpeedDone && __gdvpnSpeedDone(${jsString(best)})")
        }
    }

    @JavascriptInterface
    fun importSub(url: String) {
        GdVpnApi.importSub(url) { error ->
            callJs("window.__gdvpnImportDone && __gdvpnImportDone(${jsString(error)})")
        }
    }

    @JavascriptInterface
    fun updateSub(id: String) {
        GdVpnApi.updateSub(id) { error ->
            callJs("window.__gdvpnSubDone && __gdvpnSubDone(${jsString(error)})")
        }
    }

    @JavascriptInterface
    fun useSub(id: String) {
        GdVpnApi.useSub(id) { error ->
            callJs("window.__gdvpnSubDone && __gdvpnSubDone(${jsString(error)})")
        }
    }

    @JavascriptInterface
    fun deleteSub(id: String) = GdVpnApi.deleteSub(id)

    @JavascriptInterface
    fun renameSub(id: String, name: String) = GdVpnApi.renameSub(id, name)

    @JavascriptInterface
    fun setSetting(key: String, value: Boolean) = GdVpnApi.setSetting(key, value)

    @JavascriptInterface
    fun loadApps() {
        Thread {
            val json = GdVpnApi.installedApps(context)
            callJs("window.__gdvpnApps && __gdvpnApps(${JSONObject.quote(json)})")
        }.start()
    }

    @JavascriptInterface
    fun setExcludeApp(pkg: String, appName: String, on: Boolean) =
        GdVpnApi.setExcludeApp(pkg, appName, on)

    @JavascriptInterface
    fun networkCheck() {
        GdVpnApi.networkCheck { json ->
            callJs("window.__gdvpnCheckDone && __gdvpnCheckDone(${JSONObject.quote(json)})")
        }
    }

    @JavascriptInterface
    fun clipboardText(): String {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        return clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() ?: ""
    }

    @JavascriptInterface
    fun crashLog(): String = GdVpnApi.crashLogText()

    @JavascriptInterface
    fun markCrashSeen() = GdVpnApi.markCrashSeen()

    @JavascriptInterface
    fun clearCrashLog() = GdVpnApi.clearCrashLog()

    @JavascriptInterface
    fun shareText(text: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, text)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(
                android.content.Intent.createChooser(intent, "分享崩溃日志")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    @JavascriptInterface
    fun copyText(text: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("GD VPN 日志", text))
    }
}
