package com.github.tvbox.osc.mobile.ext.gdmusic

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.orhanobut.hawk.Hawk
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.Executors
import android.os.Handler
import android.os.Looper
import com.github.tvbox.osc.mobile.extension.bookshelf.GdBookshelfScreen
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfBridge
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfDomain
import com.github.tvbox.osc.mobile.extension.bookshelf.GdShelfItem
import com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.delay

/**
 * GD音乐插件代码全部重写（1.0.10）。
 *
 * 形态不变、且是 Kimura 定死的：猫源 web Apple Music 的 HTML 源转插件源，
 * index.html/app.js/style.css 用 v304 定版包原件逐字节打包（AmWebAssets），
 * UI/六平台/榜单/资料库/统计/搜索/设置/播放页/队列海报墙全是 web 版那一套，
 * 全对齐 web，不再原生重写一套近似 UI（1.0.8 原生版播放页点不开就是教训）。
 *
 * 本次重写的是插件壳层代码，修播放页打不开：
 * 1. WebView 设置对齐壳子原生 WebHome（NodeWebviewScreen）：不用宽视口缩放
 *    （useWideViewPort/loadWithOverviewMode=false，旧写法 true/true 会把
 *    device-width 页面再缩放一遍，迷你播放器点击区错位点不中）、关缩放
 *    （页面 user-scalable=no，双击缩放会吞 click）、textZoom=100。
 * 2. 播放页打开兜底：页面加载后注入捕获阶段点击监听，点迷你播放器
 *    （除播放/下一首钮）后若 web 自己的 openNowPlaying 没把 #np 打开，
 *    直接给 #np 加 open 并 pushState #player，关闭/返回仍走 web 原逻辑
 *    （下滑关闭、popstate 关闭都只认 .open）。
 * 3. 返回逐级退：有 WebView 历史（播放页/详情/子页）先 goBack，
 *    没有历史才交壳子退出（照 GD音乐返回规矩）。
 * 4. 本地服务重写：线程池并发、流式转发（网盘歌单 stream 不再整文件
 *    读进内存）、未知路由原样转当前猫源接口（web 用到的接口全通），
 *    猫包没开时网易/汽水转发本地直连兜底、网盘歌单明确报不可用不假装。
 * 5. 插件升版清 WebView 缓存，避免旧版 app.js/index 缓存残留。
 */
@Composable
fun MusicScreen(bottomPadding: Dp = 0.dp, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val port = remember { AmWebServer.ensure(context.applicationContext) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    // 页面内层级（播放页/详情/sheet/子页）是否打开：pushState 不保证触发
    // doUpdateVisitedHistory，保留的 WebView 切回时旧回调又指向已销毁的
    // 组合，canGoBack 会一直是 false，返回被壳子接走直退首页（1.0.17 bug）。
    // 改为轮询页面真实层级状态决定 BackHandler 是否启用。
    var layerOpen by remember { mutableStateOf(false) }
    var shelfItems by remember { mutableStateOf<List<GdShelfItem>?>(null) }
    // 原生登录页：账号与会员卡片点「网页登录」经 GdMusicAcct 桥打开，
    // 不跳外部网页；登录成功自动抓 cookie 回写 gd_acct_v1 并检测。
    var loginPlat by remember { mutableStateOf<GdAcctPlat?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cb = fileCallback
        fileCallback = null
        val uri = result.data?.data
        cb?.onReceiveValue(
            if (result.resultCode == Activity.RESULT_OK && uri != null) arrayOf(uri) else null,
        )
    }
    // 保留的 WebView 回调重绑到当前组合，避免切回后历史/文件选择回调失效。
    SideEffect {
        GdMusicKeepAlive.onHistoryChanged = { canGoBack = it }
        // 站源直达返回：JS 详情关闭时经桥直接交回壳子站源列表，不经主页。
        // 桥在 binder 线程回调，切主线程再调 onBack；正常入口 onBack 为 null 不动。
        GdMusicKeepAlive.onExitToStation = {
            Handler(Looper.getMainLooper()).post { onBack?.invoke() }
        }
        // 保活 WebView 的 GdShelf 桥闭包经 holder 转发到当前组合（照听书）
        GdMusicKeepAlive.onShelfShow = { shelfItems = it }
        GdMusicKeepAlive.onAcctLogin = { platId ->
            Handler(Looper.getMainLooper()).post {
                loginPlat = GD_ACCT_PLATS.firstOrNull { it.id == platId }
            }
        }
    }
    // [音] 站源 pending：保留 WebView 切回时再触发（读后清，不重复消费）。
    // 直达遮盖：pending 在时先盖详情加载层，不露 GD音乐主页；
    // 详情打开或超时 15 秒揭开，绝不锁死（失败态在详情页内给）。
    var pendingCover by remember {
        mutableStateOf(
            runCatching {
                val raw = Hawk.get("gdmusic_pending", "")
                if (raw.isEmpty()) null
                else JSONObject(raw).optString("name").ifEmpty { "加载中" }
            }.getOrNull(),
        )
    }
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        if (pendingCover == null) {
            val raw = runCatching { Hawk.get("gdmusic_pending", "") }.getOrDefault("")
            if (raw.isNotEmpty()) {
                pendingCover = runCatching {
                    JSONObject(raw).optString("name").ifEmpty { "加载中" }
                }.getOrDefault("加载中")
            }
        }
        view.evaluateJavascript("window.__gdJsCheckPending&&__gdJsCheckPending()", null)
        if (pendingCover != null) {
            var waited = 0
            while (waited < 15_000 && pendingCover != null) {
                delay(150); waited += 150
                var opened = false
                view.evaluateJavascript(
                    "(function(){var d=document.getElementById('gdJsDetail');" +
                        "return d&&d.style.display==='flex'?'1':'0'})()",
                ) { raw -> opened = raw?.contains("1") == true }
                delay(50)
                if (opened) pendingCover = null
            }
            pendingCover = null
        }
    }
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        while (true) {
            canGoBack = view.canGoBack()
            view.evaluateJavascript(BACK_STATE_JS) { raw ->
                layerOpen = raw?.contains("1") == true
            }
            delay(250)
        }
    }
    // 返回逐级退（插件返回规矩）：先关抽屉/弹窗/播放页/详情/sheet，
    // 子页回插件主页，只有插件主页才交壳子。
    // 页面 popstate 已实现逐级关闭，history.back() 触发它；
    // 层级开着但历史里没有对应条目时 BACK_JS 直接关最上层。
    BackHandler(enabled = loginPlat != null || layerOpen || canGoBack || onBack != null) {
        // 返回逐级关：原生登录页 → 账号卡片页 → 设置页 → 插件主页。
        if (loginPlat != null) {
            loginPlat = null
            return@BackHandler
        }
        val view = webView
        if (view == null) {
            onBack?.invoke()
            return@BackHandler
        }
        view.evaluateJavascript(BACK_JS) { raw ->
            if (raw?.contains("handled") == true) {
                canGoBack = view.canGoBack()
            } else if (view.canGoBack()) {
                view.goBack()
                canGoBack = view.canGoBack()
            } else {
                onBack?.invoke()
            }
        }
    }
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(bottom = bottomPadding),
            factory = { ctx ->
                GdMusicKeepAlive.retained?.let { old ->
                    (old.parent as? android.view.ViewGroup)?.removeView(old)
                    old.layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    old.addJavascriptInterface(
                        GdShelfBridge { GdMusicKeepAlive.onShelfShow?.invoke(it) }, "GdShelf",
                    )
                    old.addJavascriptInterface(GdMusicNavBridge(), "GdMusicNav")
                    old.addJavascriptInterface(GdMusicAcctBridge(), "GdMusicAcct")
                    webView = old
                    canGoBack = old.canGoBack()
                    // 切回插件：WebView 保留但页面迷你条可能被藏/尺寸残留，恢复显示
                    old.onResume()
                    old.requestLayout()
                    GdMusicKeepAlive.restoreMini(old)
                    return@AndroidView old
                }
                createAmWebView(
                    context = ctx,
                    onHistoryChanged = { canGoBack = it },
                    onFileChooser = { cb ->
                        fileCallback?.onReceiveValue(null)
                        fileCallback = cb
                        runCatching {
                            filePicker.launch(
                                Intent(Intent.ACTION_GET_CONTENT).apply {
                                    type = "*/*"
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                },
                            )
                        }.onFailure {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = null
                        }
                    },
                ).also { view ->
                    webView = view
                    view.addJavascriptInterface(
                        GdShelfBridge { GdMusicKeepAlive.onShelfShow?.invoke(it) }, "GdShelf",
                    )
                    view.addJavascriptInterface(GdMusicNavBridge(), "GdMusicNav")
                    view.addJavascriptInterface(GdMusicAcctBridge(), "GdMusicAcct")
                    GdMusicKeepAlive.attach(ctx.applicationContext, view)
                    view.loadUrl("http://127.0.0.1:$port/Music/")
                }
            },
        )
        pendingCover?.let { title ->
            Box(
                Modifier.fillMaxSize().background(Color(0xFF16130F)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, color = Color.White)
                    Spacer(Modifier.height(16.dp))
                    CircularProgressIndicator(color = Color(0xFFFA2D48))
                    Spacer(Modifier.height(12.dp))
                    Text("加载中…", color = Color(0xFFB8B8BE))
                }
            }
        }
        // 音架：照听书唱片架一模一样，歌曲/歌单/专辑收藏
        shelfItems?.let { items ->
            GdBookshelfScreen(
                domain = GdShelfDomain.Music,
                items = items,
                onBack = {
                    shelfItems = null
                    webView?.evaluateJavascript("window.__gdShelfBack&&__gdShelfBack()", null)
                },
                onOpen = { item ->
                    shelfItems = null
                    webView?.evaluateJavascript(
                        "window.__gdShelfOpen&&__gdShelfOpen(" + JSONObject.quote(item.key) + ")",
                        null,
                    )
                },
                onRemove = { item ->
                    shelfItems = items.filter { it.key != item.key }
                    webView?.evaluateJavascript(
                        "window.__gdShelfRemove&&__gdShelfRemove(" + JSONObject.quote(item.key) + ")",
                        null,
                    )
                },
            )
        }
        // 原生登录页铺满（含导航栏区），背景与设置页同色；
        // 抓到 cookie 后回写页面 gd_acct_v1 并自动点该卡「检测」。
        loginPlat?.let { plat ->
            GdAcctLoginScreen(
                plat = plat,
                onClose = { loginPlat = null },
                onCaptured = { cookie ->
                    loginPlat = null
                    webView?.evaluateJavascript(
                        "window.__gdAcctFromNative&&__gdAcctFromNative(" +
                            JSONObject.quote(plat.id) + "," + JSONObject.quote(cookie) + ")",
                        null,
                    )
                },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createAmWebView(
    context: Context,
    onHistoryChanged: (Boolean) -> Unit,
    onFileChooser: (ValueCallback<Array<Uri>>) -> Unit,
): WebView = WebView(context).apply {
    // 照壳子原生 WebHome（NodeWebviewScreen.configure）：AndroidView 默认
    // WRAP_CONTENT 会让 WebView 把 CSS 布局视口高度固定为 0，页面整屏白屏
    // （1.0.9/1.0.10 真机白屏根因）。必须 MATCH_PARENT。
    setBackgroundColor(android.graphics.Color.BLACK)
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
        databaseEnabled = true
        mediaPlaybackRequiresUserGesture = false
        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        // 对齐壳子原生 WebHome：默认视口，不做宽视口缩放。
        // 页面 meta 是 width=device-width, initial-scale=1，
        // 宽视口+overview 会再缩一遍，底栏/迷你播放器点击区错位。
        useWideViewPort = false
        loadWithOverviewMode = false
        // 页面 user-scalable=no：关缩放防双击缩放吞掉迷你播放器 click。
        setSupportZoom(false)
        builtInZoomControls = false
        displayZoomControls = false
        textZoom = 100
        cacheMode = WebSettings.LOAD_NO_CACHE
        allowContentAccess = true
        setDefaultTextEncodingName("utf-8")
    }
    // 插件升版清缓存：旧版 index/app.js 缓存残留会让新版看起来没更新。
    val prefs = context.getSharedPreferences("gdmusic_web_settings", Context.MODE_PRIVATE)
    if (prefs.getString("cache_version", "") != PLUGIN_CACHE_VERSION) {
        clearCache(true)
        prefs.edit().putString("cache_version", PLUGIN_CACHE_VERSION).apply()
    }
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    cm.setAcceptThirdPartyCookies(this, true)
    webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            GdMusicKeepAlive.onHistoryChanged?.invoke(view.canGoBack())
            view.evaluateJavascript(PLAYER_OPEN_FALLBACK_JS, null)
            view.evaluateJavascript(DOCK_TOGGLE_JS, null)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            GdMusicKeepAlive.onHistoryChanged?.invoke(view.canGoBack())
        }

        override fun onReceivedError(
            view: WebView,
            request: android.webkit.WebResourceRequest,
            error: android.webkit.WebResourceError,
        ) {
            // 主框架失败别白屏：把错误摆出来能定位（照原生 WebHome 错误层）。
            if (!request.isForMainFrame) return
            val msg = "GD音乐加载失败 ${error.errorCode} ${error.description} ${request.url}"
            android.util.Log.e("GDMusic", msg)
            view.loadDataWithBaseURL(
                null,
                "<meta charset=utf-8><body style='font-family:sans-serif;padding:24px'>" +
                    "<h3>GD音乐加载失败</h3><p>$msg</p></body>",
                "text/html", "utf-8", null,
            )
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onShowFileChooser(
            view: WebView?,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            onFileChooser(callback)
            return true
        }
    }
}

private const val PLUGIN_CACHE_VERSION = "1.0.37"

/**
 * 页面层级状态：播放页/详情/sheet/音质定时弹窗/平台菜单开着，
 * 或不在主页子页（搜索/资料库/设置），返回都要先在插件内逐级退。
 */
private const val BACK_STATE_JS = """
(function () {
  function open(id) { var e = document.getElementById(id); return !!(e && e.classList.contains('open')); }
  if (open('np') || open('detailPage') || open('sheetMask') || open('qPopMask') || open('platWrap')) return '1';
  if (open('gdAcctPage') || open('gdAcctEditor')) return '1';
  if (window.__gdJsLayer && window.__gdJsLayer() === '1') return '1';
  var tab = document.querySelector('.tab.on');
  if (tab && tab.dataset && tab.dataset.p && tab.dataset.p !== 'home') return '1';
  var h = location.hash || '';
  if (h === '#player' || h === '#lyrics' || h === '#detail' || h === '#sheet' ||
      h === '#search' || h === '#lib' || h === '#set') return '1';
  return '0';
})();
"""

/**
 * 返回逐级退：弹窗/菜单先关；其余层级走 history.back() 触发页面
 * popstate 逐级关闭（歌词→播放页→详情→sheet→子页回主页）。
 * 历史只有一条但层级还开着时直接关最上层，不交壳子。
 */
private const val BACK_JS = """
(function () {
  function el(id) { return document.getElementById(id); }
  function open(id) { var e = el(id); return !!(e && e.classList.contains('open')); }
  if (open('platWrap')) { el('platWrap').classList.remove('open'); return 'handled'; }
  if (open('qPopMask')) { el('qPopMask').click(); return 'handled'; }
  if (open('gdAcctEditor')) { el('gdAcctEditor').classList.remove('open'); return 'handled'; }
  if (open('gdAcctPage')) {
    if (window.__gdAcctClose) window.__gdAcctClose();
    else el('gdAcctPage').classList.remove('open');
    return 'handled';
  }
  if (window.__gdJsBack && window.__gdJsBack() === 'handled') return 'handled';
  var layer = open('np') || open('detailPage') || open('sheetMask');
  var tab = document.querySelector('.tab.on');
  var sub = !!(tab && tab.dataset && tab.dataset.p && tab.dataset.p !== 'home');
  if (!layer && !sub) return 'none';
  if (history.length > 1) { history.back(); return 'handled'; }
  if (open('np')) {
    var np = el('np');
    np.classList.remove('open', 'closing', 'lyrics-full');
    np.style.transform = ''; np.style.opacity = ''; np.style.transition = '';
    var mini = el('mini'); if (mini) mini.classList.add('show');
    return 'handled';
  }
  if (open('detailPage')) { var b = el('detailBackBtn'); if (b) { b.click(); return 'handled'; } }
  if (open('sheetMask')) { var c = el('sheetCancel'); if (c) { c.click(); return 'handled'; } }
  if (sub) {
    var home = document.querySelector('.tab[data-p="home"]');
    if (home) { home.click(); return 'handled'; }
  }
  return 'none';
})();
"""

/**
 * 播放页打开兜底。web 原逻辑是点 #mini -> openNowPlaying() 给 #np 加 .open；
 * 若点击被缩放/手势层吞掉导致没打开，这里在捕获阶段记下点击，
 * 90ms 后 #np 还没 open 就直接打开（.open 是播放页显隐的唯一开关，
 * 下滑关闭/popstate 返回/关闭钮都只认它，不破坏 web 原状态机）。
 */
private const val PLAYER_OPEN_FALLBACK_JS = """
(function () {
  if (window.__gdMusicPlayerFallback) return;
  window.__gdMusicPlayerFallback = true;
  document.addEventListener('click', function (e) {
    var mini = document.getElementById('mini');
    var np = document.getElementById('np');
    if (!mini || !np || !mini.classList.contains('show')) return;
    if (!mini.contains(e.target)) return;
    if (e.target.closest && (e.target.closest('#miniPlay') || e.target.closest('#miniNext'))) return;
    setTimeout(function () {
      if (np.classList.contains('open')) return;
      np.classList.remove('closing', 'lyrics-full');
      np.style.transform = '';
      np.style.opacity = '';
      np.style.transition = '';
      np.classList.add('open');
      try { history.pushState({ aqNp: 1, overlay: 'player' }, '', '#player'); } catch (err) {}
    }, 90);
  }, true);
})();
"""

/**
 * 中间连点两下隐藏/显示底栏（主页/资料库/统计/搜索那排，含收合态
 * 左右侧钮；迷你播放器保留）。照漫画阅读器点中间出/藏栏的形态，
 * 只在插件壳层注入，不改 web 原件。
 * 中间区域（横 25%–75%、竖 20%–80%）的单击先扣住 380ms：
 * 期间第二下到了就切换底栏且不触发卡片点击；没第二下就补发 click，
 * 卡片照常打开（只慢这一拍）。底栏/迷你条/播放页/详情/弹窗/按钮/
 * 输入框内的点不拦截，滚动（位移>12px）不算点。
 */
private const val DOCK_TOGGLE_JS = """
(function () {
  if (window.__gdMusicDockToggle) return;
  window.__gdMusicDockToggle = true;
  var style = document.createElement('style');
  // 白色圆角底是 #dock::after 伪元素画的（.tabbar 本身透明），
  // 只藏 .tabbar 会留白条，必须连 ::after 一起藏；淡出后加
  // gd-dock-gone 把 tabbar/侧钮/伪元素 display:none 整排去掉，
  // 不占位、迷你条自动贴底、内容铺满到底。
  style.textContent =
    // 底栏默认露 5 个（主页/资料库/统计/搜索/设置全露）：web 原件
    // app.js 注入的 .tabbar .tab{flex:0 0 25%} 只露 4 个、设置要
    // 左滑才出；壳层覆盖成 20% 露 5 个，滑动保留，以后加第 6 个
    // 左滑看。!important + #tabbar 高特异性压过原件注入样式。
    '#tabbar .tab{flex:0 0 20% !important;}' +
    'html.gd-dock-hidden .tabbar,html.gd-dock-hidden .dock-side,' +
    'html.gd-dock-hidden #dock::after{' +
    'opacity:0 !important;transform:translateY(24px) scale(.96) !important;' +
    'pointer-events:none !important;visibility:hidden !important;' +
    'transition:opacity .32s ease,transform .32s ease,visibility 0s linear .32s !important;}' +
    'html.gd-dock-gone .tabbar,html.gd-dock-gone .dock-side{display:none !important;}' +
    'html.gd-dock-gone #dock::after{display:none !important;content:none !important;}';
  document.head.appendChild(style);
  var startX = 0, startY = 0, startT = 0;
  var pending = null; // {target,x,y,timer}
  function excluded(t) {
    return !t || !t.closest ||
      t.closest('#dock,#mini,#np,#detailPage,#sheetMask,#qPopMask,#platWrap,' +
        'button,input,textarea,select,a');
  }
  function center(x, y) {
    var w = window.innerWidth, h = window.innerHeight;
    return x > w * 0.25 && x < w * 0.75 && y > h * 0.2 && y < h * 0.8;
  }
  document.addEventListener('touchstart', function (e) {
    if (e.touches.length !== 1) { startT = 0; return; }
    startX = e.touches[0].clientX; startY = e.touches[0].clientY;
    startT = Date.now();
  }, { passive: true, capture: true });
  document.addEventListener('touchend', function (e) {
    if (!startT || e.changedTouches.length !== 1) return;
    var t = e.changedTouches[0], now = Date.now();
    var x = t.clientX, y = t.clientY;
    var isTap = now - startT < 400 &&
      Math.abs(x - startX) < 12 && Math.abs(y - startY) < 12;
    startT = 0;
    if (!isTap || !center(x, y) || excluded(e.target)) return;
    e.preventDefault();
    if (pending) {
      clearTimeout(pending.timer);
      pending = null;
      var root = document.documentElement;
      if (root.classList.contains('gd-dock-hidden')) {
        root.classList.remove('gd-dock-gone');
        root.classList.remove('gd-dock-hidden');
      } else {
        root.classList.add('gd-dock-hidden');
        setTimeout(function () {
          if (root.classList.contains('gd-dock-hidden')) {
            root.classList.add('gd-dock-gone');
          }
        }, 340);
      }
      return;
    }
    var target = e.target;
    pending = {
      timer: setTimeout(function () {
        pending = null;
        target.dispatchEvent(new MouseEvent('click', {
          bubbles: true, cancelable: true, clientX: x, clientY: y,
        }));
      }, 380),
    };
  }, { passive: false, capture: true });
})();
"""

private object AmWebServer {
    @Volatile private var port = 0
    @Volatile private var appContext: Context? = null
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "gdmusic-web-worker").apply { isDaemon = true }
    }

    private val indexBytes: ByteArray by lazy { decode(AmWebAssets.INDEX_GZ_B64) }
    private val appJsBytes: ByteArray by lazy { decode(AmWebAssets.APP_JS_GZ_B64) }
    private val styleCssBytes: ByteArray by lazy { decode(AmWebAssets.STYLE_CSS_GZ_B64) }

    private fun decode(chunks: Array<String>): ByteArray {
        val gz = Base64.decode(chunks.joinToString(""), Base64.DEFAULT)
        return GZIPInputStream(gz.inputStream()).readBytes()
    }

    @Synchronized
    fun ensure(context: Context): Int {
        appContext = context
        if (port != 0) return port
        var lastError: Exception? = null
        for (candidate in 1345..1354) {
            try {
                val server = ServerSocket(candidate, 50, InetAddress.getByName("127.0.0.1"))
                port = candidate
                Thread({
                    while (true) {
                        val socket = runCatching { server.accept() }.getOrNull() ?: break
                        pool.execute { runCatching { handle(socket) } }
                    }
                }, "gdmusic-web").apply { isDaemon = true }.start()
                return port
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("GD音乐本地服务起不来", lastError)
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 60_000
            val input = BufferedInputStream(s.getInputStream())
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.firstOrNull()?.split(" ") ?: return
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1]
            val headers = mutableMapOf<String, String>()
            for (line in lines.drop(1)) {
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] =
                    line.substring(i + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = if (length > 0) readExact(input, length) else ByteArray(0)
            route(BufferedOutputStream(s.getOutputStream()), method, rawPath, headers, body)
        }
    }

    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var matched = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (buf.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            matched = if (b.toByte() == end[matched]) matched + 1 else if (b == 13) 1 else 0
            if (matched == 4) return buf.toString(Charsets.UTF_8.name())
        }
        return null
    }

    private fun readExact(input: InputStream, length: Int): ByteArray {
        val out = ByteArrayOutputStream(length)
        val chunk = ByteArray(8192)
        var remain = length
        while (remain > 0) {
            val n = input.read(chunk, 0, minOf(chunk.size, remain))
            if (n < 0) break
            out.write(chunk, 0, n)
            remain -= n
        }
        return out.toByteArray()
    }

    private fun route(
        out: OutputStream,
        method: String,
        rawPath: String,
        headers: Map<String, String>,
        body: ByteArray,
    ) {
        val path = rawPath.substringBefore('?')
        when {
            path == "/" ->
                respond(out, 302, "text/plain", ByteArray(0), mapOf("Location" to "/Music/"))
            path == "/Music/" || path == "/Music/index.html" ->
                respond(out, 200, "text/html; charset=utf-8", indexWithSettings())
            path.endsWith("/assets/app.js") ->
                respond(out, 200, "application/javascript; charset=utf-8", appJsWithLyricCache())
            path.endsWith("/assets/style.css") ->
                respond(out, 200, "text/css; charset=utf-8", styleCssBytes)
            path == "/Music/settings" -> settings(out, method, body)
            path == "/Music/pending" -> jsPending(out)
            path == "/Music/jsdetail" -> jsDetail(out, rawPath)
            path == "/Music/jsplay" -> jsPlay(out, rawPath)
            path == "/spider/panpl/3/stream" && jsStreamFileId(rawPath) != null ->
                jsStream(out, rawPath, headers)
            path == "/website/guangyapan/acct360" -> acctForward360(out, body)
            path.startsWith("/website/guangyapan/") -> forwardOrDirect(out, rawPath)
            // 网盘歌单/歌词缓存/封面预取都在猫包本地服务上，原样转发。
            path.startsWith("/spider/panpl/") -> forwardCat(out, method, rawPath, headers, body)
            // 其余 web 用到的路由原样转当前猫源接口，全对齐 web；
            // 当前接口不是猫源才 404，不假装有数据。
            else -> if (!forwardCat(out, method, rawPath, headers, body, quiet = true)) {
                respond(out, 404, "text/plain", "not found".toByteArray())
            }
        }
    }

    // 猫包下发 index 时把已同步设置注入 cfg，插件本地服务照此注入，
    // 否则页面 refresh 发现服务端值与 cfg 不一致会反复 reload。
    private fun indexWithSettings(): ByteArray {
        val values = settingsValues()
        var html = String(indexBytes, Charsets.UTF_8).replace(
            "\"initialized\":false,\"values\":{}",
            "\"initialized\":${values.length() > 0},\"values\":$values",
        )
        // [音] 直达：pending 在时 index 首帧就盖详情加载层（头图+标题+
        // 加载中），app.js 加载期间不露 GD音乐主页；同时并行预取详情，
        // JS 来要时走缓存。遮盖由 Station openDetail 揭开；pending
        // 为空/已消费不注入，主页与详情渲染本身不动。
        val pendingRaw = runCatching { Hawk.get("gdmusic_pending", "") }.getOrDefault("")
        if (pendingRaw.isNotEmpty()) {
            runCatching {
                val p = JSONObject(pendingRaw)
                val key = p.optString("sourceKey")
                val vodId = p.optString("vodId")
                if (key.isNotEmpty() && vodId.isNotEmpty()) {
                    JsMusicApi.prefetchDetail(key, vodId)
                    fun escHtml(v: String) = v.replace("&", "&amp;")
                        .replace("<", "&lt;").replace(">", "&gt;")
                        .replace("\"", "&quot;")
                    val name = escHtml(p.optString("name"))
                    val pic = escHtml(p.optString("pic"))
                    val cover = "<div id=\"gdJsPendingCover\" style=\"position:fixed;inset:0;" +
                        "z-index:999;background:#16130f;color:#fff;overflow:hidden\">" +
                        (if (pic.isNotEmpty()) {
                            "<img src=\"$pic\" referrerpolicy=\"no-referrer\" " +
                                "style=\"position:absolute;inset:0;width:100%;height:100%;" +
                                "object-fit:cover;opacity:.55;filter:blur(2px) brightness(.7)\" " +
                                "onerror=\"this.style.display='none'\" />"
                        } else "") +
                        "<div style=\"position:absolute;left:0;right:0;bottom:18%;" +
                        "text-align:center;padding:0 24px\">" +
                        "<div style=\"font-size:22px;font-weight:700\">$name</div>" +
                        "<div style=\"margin-top:14px;font-size:14px;color:rgba(255,255,255,.75)\">" +
                        "加载中…</div></div></div>"
                    val bodyEnd = html.indexOf('>', html.indexOf("<body"))
                    if (bodyEnd > 0) {
                        html = html.substring(0, bodyEnd + 1) + cover + html.substring(bodyEnd + 1)
                    }
                }
            }
        }
        return html.toByteArray(Charsets.UTF_8)
    }

    private fun prefs() =
        appContext!!.getSharedPreferences("gdmusic_web_settings", Context.MODE_PRIVATE)

    private fun settingsValues(): JSONObject {
        val values = JSONObject()
        for ((k, v) in prefs().all) if (k.startsWith("aq_") && v is String) values.put(k, v)
        return values
    }

    private fun settings(out: OutputStream, method: String, body: ByteArray) {
        if (method == "POST") {
            runCatching {
                val changes = JSONObject(String(body, Charsets.UTF_8)).optJSONObject("changes")
                if (changes != null) {
                    val editor = prefs().edit()
                    for (key in changes.keys()) {
                        if (!key.startsWith("aq_")) continue
                        if (changes.isNull(key)) editor.remove(key)
                        else editor.putString(key, changes.optString(key))
                    }
                    editor.apply()
                }
            }
        }
        val json = JSONObject().put("ok", true).put("values", settingsValues())
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    /**
     * app.js 原件不动，尾部追加歌词缓存包装 + [音] 站源注入层。
     * 音乐不进归类页签；[音] 点条目 pending 直达歌曲列表，
     * 站源播放页/音架/收藏只在站源模式出现，GD音乐本身不动。
     */
    private fun appJsWithLyricCache(): ByteArray {
        val extra = """
            ;(function () {
              // 歌词缓存+预取：接口实测2-3秒，重复点歌走localStorage秒出；
              // 本首歌词回来后预取队列下一首。只包装歌词函数，不改UI。
              try {
                var cache = {};
                try { cache = JSON.parse(localStorage.getItem("gd_lyric_cache") || "{}"); } catch (e) {}
                function save() { try { localStorage.setItem("gd_lyric_cache", JSON.stringify(cache)); } catch (e) {} }
                ["API_lyric","API_lyricNetease","API_lyricKuwo","API_lyricKugou","API_lyricMigu","API_lyricQishui"].forEach(function (name) {
                  var orig = window[name];
                  if (typeof orig !== "function" || orig._gdCached) return;
                  var wrapped = function (arg) {
                    var key = name + ":" + (arg && (arg.songmid || arg.id) || arg || "");
                    if (cache[key] && cache[key].lyric) return Promise.resolve(cache[key]);
                    return Promise.resolve(orig(arg)).then(function (r) {
                      if (r && r.lyric) { cache[key] = r; save(); }
                      return r;
                    });
                  };
                  wrapped._gdCached = true;
                  window[name] = wrapped;
                });
              } catch (e) {}
            })();

            ;(function () {
              // 账号与会员折叠（1.0.37）：设置里只留一行入口（带已登录摘要），
              // 点开才出六平台卡片子页；卡片/检测/粘贴全是 web 原件 acct360
              // 那一套，只把 #gdAcctList 搬进子页，不改 app.js 原件。
              // 「网页登录」在插件内拦截走原生 WebView 登录页自动抓 cookie，
              // 没桥（猫源 web 版）时不拦截，原 window.open 行为不变。
              if (window.__gdAcctFold) return; window.__gdAcctFold = true;
              var PLATS = [
                { id: "qq", name: "QQ音乐" }, { id: "kugou", name: "酷狗" },
                { id: "kuwo", name: "酷我" }, { id: "netease", name: "网易云" },
                { id: "migu", name: "咪咕" }, { id: "qishui", name: "汽水" }
              ];
              function summary() {
                try {
                  var a = JSON.parse(localStorage.getItem("gd_acct_v1") || "{}") || {};
                  var logged = 0, vip = 0;
                  PLATS.forEach(function (p) {
                    var x = a[p.id];
                    if (x && x.cookie) { logged++; if (x.vip) vip++; }
                  });
                  if (!logged) return "未登录 · 点开登录，会员走官方取流";
                  return "已登录 " + logged + "/6" + (vip ? " · 会员 " + vip : "");
                } catch (e) { return ""; }
              }
              function refreshSummary() {
                var el = document.getElementById("gdAcctSummary");
                if (el) el.textContent = summary();
                document.querySelectorAll("#gdAcctList .src-meta").forEach(function (m) {
                  if (m.textContent.indexOf("复制 Cookie 粘贴") >= 0 ||
                      m.textContent.indexOf("复制 MUSIC_U") >= 0) {
                    m.textContent = "点「网页登录」在插件内登录，或粘贴 Cookie";
                  }
                });
              }
              function openPage() {
                var page = document.getElementById("gdAcctPage");
                if (page) page.classList.add("open");
                refreshSummary();
              }
              function closePage() {
                var page = document.getElementById("gdAcctPage");
                if (page) page.classList.remove("open");
                refreshSummary();
              }
              window.__gdAcctOpen = openPage;
              window.__gdAcctClose = closePage;
              function build() {
                var block = document.getElementById("gdAcctBlock");
                if (!block) return false;
                if (block.__gdFold) return true;
                var list = document.getElementById("gdAcctList");
                if (!list) return false;
                block.__gdFold = true;
                var style = document.createElement("style");
                style.textContent =
                  ".gd-acct-entry{cursor:pointer;-webkit-tap-highlight-color:transparent}" +
                  ".gd-acct-entry .set-row{border-bottom:none}" +
                  ".gd-acct-chev{color:var(--label-3);font-size:20px;line-height:1;flex-shrink:0}" +
                  ".gd-acct-page{position:fixed;inset:0;z-index:45;background:var(--bg);color:var(--label);" +
                  "overflow-y:auto;-webkit-overflow-scrolling:touch;opacity:0;pointer-events:none;" +
                  "transform:translate3d(12%,0,0) scale(.985);" +
                  "transition:opacity .38s cubic-bezier(.32,.72,0,1),transform .42s cubic-bezier(.32,.72,0,1);" +
                  "font-family:var(--font)}" +
                  ".gd-acct-page.open{opacity:1;pointer-events:auto;transform:translate3d(0,0,0) scale(1)}" +
                  ".gd-acct-head{position:sticky;top:0;z-index:2;display:flex;align-items:center;gap:6px;" +
                  "padding:calc(var(--safe-t) + 10px) 20px 10px;" +
                  "background:linear-gradient(var(--bg) 60%,transparent)}" +
                  ".gd-acct-back{border:none;background:none;color:var(--label);font-size:28px;line-height:1;" +
                  "padding:0 6px 0 0;cursor:pointer;font-family:inherit;-webkit-tap-highlight-color:transparent}" +
                  ".gd-acct-title{font-size:28px;font-weight:700;letter-spacing:-.03em;flex:1}" +
                  ".gd-acct-hint{padding:2px 20px 14px;font-size:13px;color:var(--label-2);line-height:1.5}" +
                  ".gd-acct-cards{margin:0 20px calc(var(--nav) + var(--mini) + var(--safe-b) + 24px)}";
                document.head.appendChild(style);
                var page = document.createElement("div");
                page.id = "gdAcctPage";
                page.className = "gd-acct-page";
                page.innerHTML =
                  '<div class="gd-acct-head"><button type="button" class="gd-acct-back" aria-label="返回">‹</button>' +
                  '<div class="gd-acct-title">账号与会员</div></div>' +
                  '<div class="gd-acct-hint">未登录走音源取流；登录后检测会员，会员走官方取流，非会员走音源。' +
                  '点「网页登录」在插件内打开官方页，登录成功自动收下；也可粘贴 Cookie。Cookie 只存本机不上传</div>' +
                  '<div class="set-block gd-acct-cards"></div>';
                page.querySelector(".gd-acct-cards").appendChild(list);
                document.body.appendChild(page);
                page.querySelector(".gd-acct-back").onclick = closePage;
                block.innerHTML =
                  '<div class="set-row gd-acct-entry" role="button">' +
                  '<div><div class="set-label">账号与会员</div>' +
                  '<div class="set-hint" id="gdAcctSummary"></div></div>' +
                  '<div class="gd-acct-chev">›</div></div>';
                block.querySelector(".gd-acct-entry").onclick = openPage;
                refreshSummary();
                return true;
              }
              // 网页登录拦截：有原生桥才拦，捕获阶段先于卡片 onclick。
              document.addEventListener("click", function (e) {
                var btn = e.target && e.target.closest &&
                  e.target.closest('#gdAcctList button[data-act="web"]');
                if (!btn) return;
                if (!(window.GdMusicAcct && window.GdMusicAcct.openLogin)) return;
                var cards = document.querySelectorAll("#gdAcctList .src-card");
                var idx = Array.prototype.indexOf.call(cards, btn.closest(".src-card"));
                var plat = PLATS[idx];
                if (!plat) return;
                e.preventDefault();
                e.stopPropagation();
                e.stopImmediatePropagation();
                window.GdMusicAcct.openLogin(plat.id);
              }, true);
              // 原生登录页抓到 cookie 回写：存 gd_acct_v1 后自动点该卡「检测」，
              // 会员检测与卡片状态全走 acct360 原逻辑。
              window.__gdAcctFromNative = function (plat, cookie) {
                try {
                  var a = JSON.parse(localStorage.getItem("gd_acct_v1") || "{}") || {};
                  a[plat] = { cookie: cookie, ok: false, vip: false, name: "", checkedAt: 0 };
                  localStorage.setItem("gd_acct_v1", JSON.stringify(a));
                } catch (e) {}
                build();
                openPage();
                var idx = -1;
                PLATS.forEach(function (p, i) { if (p.id === plat) idx = i; });
                var cards = document.querySelectorAll("#gdAcctList .src-card");
                var card = cards[idx];
                var check = card && card.querySelector('button[data-act="check"]');
                if (check) setTimeout(function () { check.click(); }, 80);
                setTimeout(refreshSummary, 1600);
                setTimeout(refreshSummary, 4500);
              };
              var timer = setInterval(function () {
                if (build()) refreshSummary();
              }, 800);
              build();
            })();
        """.trimIndent()
        return appJsBytes + "\n".toByteArray(Charsets.UTF_8) +
            extra.toByteArray(Charsets.UTF_8) +
            StationMusicJs.JS.toByteArray(Charsets.UTF_8)
    }

    // ---------- [音] 站源路由（当前接口通道，不写死端口） ----------
    private fun queryOf(rawPath: String): Map<String, String> =
        rawPath.substringAfter('?', "").split('&').filter { it.contains('=') }
            .associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                    URLDecoder.decode(it.substringAfter('='), "UTF-8")
            }

    private fun jsJson(out: OutputStream, block: () -> org.json.JSONObject) {
        val json = runCatching { JSONObject().put("ok", true).put("data", block()) }
            .getOrElse {
                JSONObject().put("ok", false)
                    .put("error", it.message ?: "站源请求失败")
            }
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    private fun jsPending(out: OutputStream) {
        val raw = runCatching { Hawk.get("gdmusic_pending", "") }.getOrDefault("")
        runCatching { Hawk.delete("gdmusic_pending") }
        val data = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        val json = JSONObject().put("ok", true).put("data", data)
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    private fun jsDetail(out: OutputStream, rawPath: String) {
        val q = queryOf(rawPath)
        jsJson(out) {
            val album = JsMusicApi.detail(q["key"].orEmpty(), q["id"].orEmpty())
            JSONObject()
                .put("title", album.title).put("cover", album.cover)
                .put("artist", album.artist).put("intro", album.intro)
                .put("lines", org.json.JSONArray().apply {
                    album.lines.forEach { line ->
                        put(JSONObject().put("flag", line.flag)
                            .put("songs", org.json.JSONArray().apply {
                                line.songs.forEach { (id, name) ->
                                    put(JSONObject().put("id", id).put("name", name))
                                }
                            }))
                    }
                })
        }
    }

    private fun jsPlay(out: OutputStream, rawPath: String) {
        val q = queryOf(rawPath)
        jsJson(out) {
            val play = JsMusicApi.play(q["key"].orEmpty(), q["song"].orEmpty())
            JSONObject()
                .put("url", play.url).put("lyric", play.lyric)
                .put("qualities", org.json.JSONArray().apply {
                    play.qualities.forEach {
                        put(JSONObject().put("label", it.label).put("url", it.url))
                    }
                })
        }
    }

    /** 网盘歌单同款代理通道：fileId=js|源key|集id 即站源歌。 */
    private fun jsStreamFileId(rawPath: String): Triple<String, String, Int>? {
        val q = queryOf(rawPath)
        val fileId = q["fileId"].orEmpty()
        if (!fileId.startsWith("js|")) return null
        val rest = fileId.removePrefix("js|")
        val key = rest.substringBefore('|')
        val song = rest.substringAfter('|', "")
        if (key.isEmpty() || song.isEmpty()) return null
        return Triple(key, song, q["qi"]?.toIntOrNull() ?: 0)
    }

    private fun jsStream(out: OutputStream, rawPath: String, headers: Map<String, String>) {
        val (key, song, qi) = jsStreamFileId(rawPath) ?: run {
            respond(out, 400, "text/plain", "bad fileId".toByteArray()); return
        }
        runCatching {
            val play = JsMusicApi.play(key, song)
            val target = play.qualities.getOrNull(qi)?.url ?: play.url
            val conn = URL(target).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
            )
            play.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            headers["range"]?.let { conn.setRequestProperty("Range", it) }
            streamResponse(out, conn)
        }.onFailure {
            respond(
                out, 502, "text/plain",
                ("站源取链失败：" + (it.message ?: "")).toByteArray(),
            )
        }
    }

    /** 账号与会员：带本机 Cookie 转发官方域名白名单，不存服务端。 */
    private fun acctForward360(out: OutputStream, body: ByteArray) {
        val allow = setOf(
            "u.y.qq.com", "music.163.com", "antiserver.kuwo.cn", "www.kuwo.cn",
            "wwwapi.kugou.com", "kugouvip.kugou.com", "app.c.nf.migu.cn",
            "music.migu.cn", "api.qishui.com",
        )
        runCatching {
            val req = JSONObject(String(body, Charsets.UTF_8))
            val target = req.optString("url")
            val u = URL(target)
            if (u.protocol != "https" || u.host !in allow) {
                respond(out, 400, "application/json; charset=utf-8",
                    JSONObject().put("status", 400).put("body", "bad host").toString().toByteArray())
                return
            }
            val conn = u.openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            conn.requestMethod = req.optString("method", "GET")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            conn.setRequestProperty("Accept", "application/json")
            val extra = req.optJSONObject("headers")
            if (extra != null) {
                val keys = extra.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k.equals("referer", true) || k.equals("content-type", true)) {
                        conn.setRequestProperty(k, extra.optString(k))
                    }
                }
            }
            val cookie = req.optString("cookie")
            if (cookie.isNotEmpty()) conn.setRequestProperty("Cookie", cookie)
            val payload = req.optString("body")
            if (payload.isNotEmpty()) {
                conn.doOutput = true
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
            respond(out, 200, "application/json; charset=utf-8",
                JSONObject().put("status", code).put("body", text).toString().toByteArray())
        }.onFailure {
            respond(out, 502, "application/json; charset=utf-8",
                JSONObject().put("status", 502).put("body", it.message ?: "forward failed").toString().toByteArray())
        }
    }

    /** 网易/汽水转发：先转猫包本地服务，猫包没开就本地直连目标。 */
    private fun forwardOrDirect(out: OutputStream, rawPath: String) {
        if (forwardCat(out, "GET", rawPath, emptyMap(), ByteArray(0), quiet = true)) return
        val query = rawPath.substringAfter('?', "")
        val target = query.split('&').firstOrNull { it.startsWith("u=") }
            ?.substring(2)?.let { URLDecoder.decode(it, "UTF-8") }
        if (target.isNullOrBlank()) {
            respond(out, 400, "text/plain", "missing u".toByteArray())
            return
        }
        runCatching {
            val conn = URL(target).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
            )
            runCatching {
                val u = URL(target)
                conn.setRequestProperty("Referer", "${u.protocol}://${u.host}/")
            }
            streamResponse(out, conn)
        }.onFailure {
            respond(out, 502, "text/plain", "forward failed".toByteArray())
        }
    }

    /**
     * 转给当前猫源接口的 website 服务（网盘歌单/转发接口都在那）：
     * 地址取本体桥的当前 Node 接口实际服务地址，不再写死 1344；
     * 当前接口不是猫源（Py/在线）时明确中文提示，quiet 时回 false
     * 让上层直连兜底。流式透传：网盘 stream 大文件不整读进内存，
     * Range 原样带过去。
     */
    private fun forwardCat(
        out: OutputStream,
        method: String,
        rawPath: String,
        headers: Map<String, String>,
        body: ByteArray,
        quiet: Boolean = false,
    ): Boolean {
        val base = runCatching {
            com.github.tvbox.osc.mobile.extension.PluginSpiderBridge.ensureNodeBase()
        }.getOrDefault("")
        if (base.isEmpty()) {
            if (!quiet) {
                val json = JSONObject()
                    .put("ok", false)
                    .put("error", "网盘歌单需要猫源接口，当前接口不是猫源，请切换到猫源接口后再打开")
                respond(out, 503, "application/json; charset=utf-8", json.toString().toByteArray())
            }
            return false
        }
        return try {
            val conn = URL("$base$rawPath").openConnection() as HttpURLConnection
            conn.connectTimeout = 3_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            headers["range"]?.let { conn.setRequestProperty("Range", it) }
            headers["content-type"]?.let { conn.setRequestProperty("Content-Type", it) }
            if (body.isNotEmpty()) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body) }
            }
            streamResponse(out, conn)
            true
        } catch (e: Exception) {
            if (!quiet) {
                val json = JSONObject()
                    .put("ok", false)
                    .put("error", "猫源接口没响应，网盘歌单不可用，请确认接口已选好后重试")
                respond(out, 503, "application/json; charset=utf-8", json.toString().toByteArray())
            }
            false
        }
    }

    private fun streamResponse(out: OutputStream, conn: HttpURLConnection) {
        val code = conn.responseCode
        val extra = mutableMapOf<String, String>()
        conn.getHeaderField("Location")?.let { extra["Location"] = it }
        conn.getHeaderField("Content-Range")?.let { extra["Content-Range"] = it }
        conn.getHeaderField("Accept-Ranges")?.let { extra["Accept-Ranges"] = it }
        val stream = if (code in 200..399) conn.inputStream else conn.errorStream
        val length = conn.contentLengthLong
        writeHead(out, code, conn.contentType ?: "application/octet-stream", length, extra)
        stream?.use { it.copyTo(out, 32 * 1024) }
        out.flush()
    }

    private fun respond(
        out: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        extra: Map<String, String> = emptyMap(),
    ) {
        writeHead(out, code, contentType, body.size.toLong(), extra)
        out.write(body)
        out.flush()
    }

    private fun writeHead(
        out: OutputStream,
        code: Int,
        contentType: String,
        length: Long,
        extra: Map<String, String>,
    ) {
        val reason = when (code) {
            200 -> "OK"; 206 -> "Partial Content"; 302 -> "Found"
            400 -> "Bad Request"; 404 -> "Not Found"; 502 -> "Bad Gateway"
            503 -> "Service Unavailable"; else -> "Status"
        }
        val head = StringBuilder()
            .append("HTTP/1.1 $code $reason\r\n")
            .append("Content-Type: $contentType\r\n")
        if (length >= 0) head.append("Content-Length: $length\r\n")
        head.append("Access-Control-Allow-Origin: *\r\n")
            .append("Cache-Control: no-cache\r\n")
            .append("Connection: close\r\n")
        for ((k, v) in extra) head.append("$k: $v\r\n")
        head.append("\r\n")
        out.write(head.toString().toByteArray(Charsets.UTF_8))
    }
}

/**
 * 站源直达返回桥：JS 详情/播放页关闭时调用，经 holder 转发到当前组合的
 * onBack 交回壳子站源列表，中间不露 GD音乐主页。不暂停播放（保活照常）。
 */
class GdMusicNavBridge {
    @android.webkit.JavascriptInterface
    fun exitToStation() {
        GdMusicKeepAlive.onExitToStation?.invoke()
    }
}

/**
 * GD音乐保活+全局迷你条状态：WebView 实例保留不销毁，切 tab/返回壳子
 * 播放不断；Handler 轮询页面 audio/#mini 状态写 Hawk 供壳子迷你条读，
 * 播放中启动壳子前台服务+媒体会话（通知栏/锁屏控制），暂停停服务。
 * 壳子/通知栏命令经 Hawk gdmusic_cmd 下发，这里执行页面按钮。
 */
object GdMusicKeepAlive {
    @Volatile var onHistoryChanged: ((Boolean) -> Unit)? = null
    @Volatile var onExitToStation: (() -> Unit)? = null
    @Volatile var onShelfShow: ((List<GdShelfItem>) -> Unit)? = null
    @Volatile var onAcctLogin: ((String) -> Unit)? = null
    @Volatile var retained: WebView? = null
        private set
    private var appContext: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private var polling = false
    @Volatile private var title = ""
    @Volatile private var playing = false
    @Volatile private var serviceOn = false

    /** 切回插件恢复插件内迷你条：有歌名就补 .show 并清 inline 残留，不动队列/播放。 */
    fun restoreMini(view: WebView) {
        view.evaluateJavascript(
            "(function(){var m=document.getElementById('mini');" +
                "var n=document.getElementById('miniName');" +
                "var a=document.getElementById('audio');" +
                "if(m&&n&&n.textContent&&n.textContent!=='未在播放'&&a&&a.src){" +
                "m.classList.add('show');" +
                "m.style.height='';m.style.minHeight='';m.style.width='';" +
                "m.style.transform='';m.style.opacity='';m.style.visibility='visible';" +
                "var d=document.querySelector('.dock');if(d)d.classList.remove('collapsed');" +
                "}window.dispatchEvent(new Event('resize'));})()",
            null,
        )
    }

    fun attach(context: Context, view: WebView) {
        appContext = context
        retained = view
        if (!polling) { polling = true; handler.post(poll) }
    }

    private val poll = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 1000)
            val view = retained ?: return
            // 壳子迷你条/通知栏命令
            val cmd = runCatching { Hawk.get("gdmusic_cmd", "") }.getOrDefault("")
            if (cmd.isNotEmpty()) {
                runCatching { Hawk.delete("gdmusic_cmd") }
                val js = when (cmd) {
                    "toggle" -> "document.getElementById('miniPlay')?.click()"
                    "next" -> "document.getElementById('miniNext')?.click()"
                    "open" -> "document.getElementById('mini')?.click()"
                    else -> ""
                }
                if (js.isNotEmpty()) view.evaluateJavascript(js, null)
            }
            view.evaluateJavascript(
                "(function(){var a=document.getElementById('audio');" +
                    "var n=document.getElementById('miniName');" +
                    "var sub=document.getElementById('miniArtist')||document.getElementById('miniSub');" +
                    "var art=document.getElementById('miniArt');" +
                    "var mini=document.getElementById('mini');" +
                    "return JSON.stringify({title:n?n.textContent:'',artist:sub?sub.textContent:''," +
                    "cover:art?art.src:'',playing:!!(a&&!a.paused&&!a.ended&&a.src)," +
                    "bg:(window.__gdJsBg?window.__gdJsBg():true)," +
                    "show:!!(mini&&mini.classList.contains('show'))});})()",
            ) { raw ->
                runCatching {
                    val json = JSONObject(org.json.JSONTokener(raw).nextValue().toString())
                    val t = json.optString("title")
                    val hasSong = t.isNotBlank() && t != "未在播放"
                    if (hasSong && !json.optBoolean("show")) restoreMini(view)
                    val show = hasSong
                    title = if (show) t else ""
                    playing = show && json.optBoolean("playing")
                    val state = JSONObject()
                        .put("title", title)
                        .put("artist", if (show) json.optString("artist") else "")
                        .put("cover", if (show) json.optString("cover") else "")
                        .put("playing", playing)
                    Hawk.put("gdmusic_state", state.toString())
                    val ctx = appContext ?: return@runCatching
                    val bgAllowed = json.optBoolean("bg", true)
                    if (playing && bgAllowed && !serviceOn) {
                        serviceOn = true
                        BackgroundPlaybackService.enableMusic(
                            ctx,
                            title = { if (title.isBlank()) "GD音乐" else title },
                            isPlaying = { playing },
                            play = { Hawk.put("gdmusic_cmd", "toggle") },
                            pause = { Hawk.put("gdmusic_cmd", "toggle") },
                            next = { Hawk.put("gdmusic_cmd", "next") },
                        )
                    } else if ((!playing || !bgAllowed) && serviceOn) {
                        serviceOn = false
                        BackgroundPlaybackService.disableMusic(ctx)
                    }
                }
            }
        }
    }
}

/**
 * 账号与会员原生登录桥：页面卡片点「网页登录」经此桥打开插件内
 * WebView 登录页，不跳外部网页。照汇璟抖音官方登录
 * （HuijingDouyinWeb.DyOfficialLogin）写法：桌面 UA 打开官方页，
 * 短信/扫码/滑块都在官方页完成，轮询 CookieManager 检测到登录态
 * cookie 即收下回写 gd_acct_v1 并触发会员检测。
 */
class GdMusicAcctBridge {
    @android.webkit.JavascriptInterface
    fun openLogin(plat: String) {
        GdMusicKeepAlive.onAcctLogin?.invoke(plat)
    }
}

class GdAcctPlat(
    val id: String,
    val name: String,
    val loginUrl: String,
    /** 合并抓 cookie 的域名（父域在前、主域在后，同名后者覆盖）。 */
    val cookieUrls: List<String>,
    /** 强登录态 cookie 名：任一组合命中即自动收下。 */
    val strongKeys: List<List<String>>,
    val hint: String,
)

val GD_ACCT_PLATS = listOf(
    GdAcctPlat(
        id = "qq", name = "QQ音乐",
        loginUrl = "https://y.qq.com/",
        cookieUrls = listOf("https://qq.com", "https://y.qq.com"),
        strongKeys = listOf(listOf("qqmusic_key"), listOf("qm_keyst")),
        hint = "在 QQ音乐官方页扫码或账号登录，登录成功自动收下",
    ),
    GdAcctPlat(
        id = "kugou", name = "酷狗",
        loginUrl = "https://www.kugou.com/",
        cookieUrls = listOf("https://kugou.com", "https://www.kugou.com"),
        strongKeys = listOf(listOf("token", "userid")),
        hint = "在酷狗官方页扫码或账号登录，登录成功自动收下",
    ),
    GdAcctPlat(
        id = "kuwo", name = "酷我",
        loginUrl = "https://www.kuwo.cn/",
        cookieUrls = listOf("https://kuwo.cn", "https://www.kuwo.cn"),
        strongKeys = listOf(listOf("userid", "websid"), listOf("userid", "kw_token")),
        hint = "在酷我官方页扫码或账号登录，登录成功自动收下；没自动收下就点右上「完成」",
    ),
    GdAcctPlat(
        id = "netease", name = "网易云",
        loginUrl = "https://music.163.com/",
        cookieUrls = listOf("https://163.com", "https://music.163.com"),
        strongKeys = listOf(listOf("MUSIC_U")),
        hint = "在网易云官方页扫码或验证码登录，登录成功自动收下",
    ),
    GdAcctPlat(
        id = "migu", name = "咪咕",
        loginUrl = "https://music.migu.cn/",
        cookieUrls = listOf("https://migu.cn", "https://music.migu.cn"),
        strongKeys = listOf(
            listOf("migu_music_token"), listOf("passport_token"), listOf("token", "uid"),
        ),
        hint = "在咪咕官方页登录，登录成功自动收下；没自动收下就点右上「完成」",
    ),
    GdAcctPlat(
        // 汽水官网只有下载落地页、无网页版登录（2027-01-01 实测）；
        // 汽水账号即抖音账号，改开抖音官方页登录收 sessionid，
        // 回卡片由 acct360 检测接口验证，粘贴 Cookie 兜底保留。
        id = "qishui", name = "汽水",
        loginUrl = "https://www.douyin.com/",
        cookieUrls = listOf(
            "https://qishui.com", "https://www.qishui.com",
            "https://douyin.com", "https://www.douyin.com",
        ),
        strongKeys = listOf(listOf("sessionid"), listOf("sessionid_ss"), listOf("sid_tt")),
        hint = "汽水账号即抖音账号，在抖音官方页短信或扫码登录，登录成功自动收下",
    ),
)

/** 合并多域名 cookie：同名后者覆盖，值不进日志。 */
internal fun gdAcctMergedCookie(plat: GdAcctPlat): String {
    val cm = CookieManager.getInstance()
    val map = LinkedHashMap<String, String>()
    for (url in plat.cookieUrls) {
        val raw = runCatching { cm.getCookie(url) }.getOrNull() ?: continue
        for (pair in raw.split(";")) {
            val p = pair.trim()
            val i = p.indexOf('=')
            if (i > 0) map[p.substring(0, i).trim()] = p.substring(i + 1)
        }
    }
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

internal fun gdAcctHasStrongKey(plat: GdAcctPlat, cookie: String): Boolean {
    val names = cookie.split(";").map { it.trim().substringBefore("=") }
        .filter { it.isNotEmpty() }.toSet()
    return plat.strongKeys.any { combo -> combo.all { it in names } }
}

private const val GD_ACCT_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

/**
 * 官方登录全屏页：铺满含导航栏区、背景与设置页同色（深色 #0B0B0D，
 * 照 pst-page），返回逐级关回账号卡片页。检测到强登录态 cookie
 * 自动收下；「完成」手动收下（cookie 与打开时快照不同才收，
 * 防把游客 cookie 当登录态）。外部 App scheme 拦截留在插件内。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GdAcctLoginScreen(plat: GdAcctPlat, onClose: () -> Unit, onCaptured: (String) -> Unit) {
    var status by remember(plat.id) { mutableStateOf(plat.hint) }
    var webView by remember(plat.id) { mutableStateOf<WebView?>(null) }
    var snapshot by remember(plat.id) { mutableStateOf<String?>(null) }
    var done by remember(plat.id) { mutableStateOf(false) }
    LaunchedEffect(plat.id) {
        while (!done) {
            delay(1500)
            val cookie = gdAcctMergedCookie(plat)
            if (cookie.isNotEmpty() && gdAcctHasStrongKey(plat, cookie)) {
                done = true
                CookieManager.getInstance().flush()
                onCaptured(cookie)
                break
            }
        }
    }
    DisposableEffect(plat.id) {
        onDispose {
            webView?.let { it.stopLoading(); it.destroy() }
            webView = null
        }
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF0B0B0D))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "‹", color = Color.White, fontSize = 26.sp,
                modifier = Modifier.clickable { onClose() },
            )
            Spacer(Modifier.width(8.dp))
            Text(
                plat.name + "官方登录", color = Color.White, fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "完成", color = Color.White, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(Color(0xFFFA2D48)).clickable {
                        if (done) return@clickable
                        val cookie = gdAcctMergedCookie(plat)
                        val snap = snapshot
                        if (cookie.isNotEmpty() &&
                            (gdAcctHasStrongKey(plat, cookie) ||
                                (snap != null && cookie != snap && cookie.length > 40))
                        ) {
                            done = true
                            CookieManager.getInstance().flush()
                            onCaptured(cookie)
                        } else {
                            status = "还没检测到登录态，先在官方页完成扫码/验证码登录"
                        }
                    }.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
        Text(
            status, color = Color(0xFF8E8E9A), fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(6.dp))
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.White)) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webView = this
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.userAgentString = GD_ACCT_DESKTOP_UA
                        settings.mixedContentMode =
                            WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: android.webkit.WebResourceRequest,
                            ): Boolean {
                                val scheme = request.url?.scheme?.lowercase()
                                // 只在插件内打开 http/https，外部 App 跳转拦截。
                                return scheme != "http" && scheme != "https"
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                if (snapshot == null) {
                                    snapshot = gdAcctMergedCookie(plat)
                                }
                                // 自动点官方页「登录」，弹出扫码/验证码登录框
                                //（照 DyOfficialLogin；每页只点一次）。
                                view.postDelayed({
                                    view.evaluateJavascript(
                                        "(function(){if(window.__gdAcctLoginClicked)return;" +
                                            "var els=document.querySelectorAll('button,a,div,span,li');" +
                                            "for(var i=0;i<els.length;i++){" +
                                            "var t=(els[i].textContent||'').trim();" +
                                            "if(t==='登录'||t==='登录/注册'||t==='立即登录'){" +
                                            "window.__gdAcctLoginClicked=true;els[i].click();break;}}})()",
                                        null,
                                    )
                                }, 1200)
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: android.webkit.WebResourceRequest,
                                error: android.webkit.WebResourceError,
                            ) {
                                if (request.isForMainFrame) {
                                    status = plat.name + "官方页加载失败：" +
                                        error.description + "，可返回后粘贴 Cookie"
                                }
                            }
                        }
                        loadUrl(plat.loginUrl)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
