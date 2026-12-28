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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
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
    BackHandler(enabled = layerOpen || canGoBack || onBack != null) {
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
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).padding(bottom = bottomPadding)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GdMusicKeepAlive.retained?.let { old ->
                    (old.parent as? android.view.ViewGroup)?.removeView(old)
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
                    GdMusicKeepAlive.attach(ctx.applicationContext, view)
                    view.loadUrl("http://127.0.0.1:$port/Music/")
                }
            },
        )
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

private const val PLUGIN_CACHE_VERSION = "1.0.23"

/**
 * 页面层级状态：播放页/详情/sheet/音质定时弹窗/平台菜单开着，
 * 或不在主页子页（搜索/资料库/设置），返回都要先在插件内逐级退。
 */
private const val BACK_STATE_JS = """
(function () {
  function open(id) { var e = document.getElementById(id); return !!(e && e.classList.contains('open')); }
  if (open('np') || open('detailPage') || open('sheetMask') || open('qPopMask') || open('platWrap')) return '1';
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
  if (!open('np') && window.__gdJsBack && window.__gdJsBack() === 'handled') return 'handled';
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
                respond(out, 200, "application/javascript; charset=utf-8", appJsWithPending())
            path.endsWith("/assets/style.css") ->
                respond(out, 200, "text/css; charset=utf-8", styleCssBytes)
            path == "/Music/settings" -> settings(out, method, body)
            path == "/Music/pending" -> jsPending(out)
            path == "/Music/jssources" -> jsSources(out)
            path == "/Music/jshome" -> jsHome(out, rawPath)
            path == "/Music/jscategory" -> jsCategory(out, rawPath)
            path == "/Music/jssearch" -> jsSearch(out, rawPath)
            path == "/Music/jsdetail" -> jsDetail(out, rawPath)
            path == "/Music/jsplay" -> jsPlay(out, rawPath)
            path.startsWith("/website/guangyapan/") -> forwardOrDirect(out, rawPath)
            // 网盘歌单/歌词缓存/封面预取都在猫包本地服务上，原样转发。
            path.startsWith("/spider/panpl/") && queryOf(rawPath)["fileId"]?.startsWith("js:") == true ->
                jsStream(out, rawPath, headers)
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
        val html = String(indexBytes, Charsets.UTF_8)
        val injected = html.replace(
            "\"initialized\":false,\"values\":{}",
            "\"initialized\":${values.length() > 0},\"values\":$values",
        )
        return injected.toByteArray(Charsets.UTF_8)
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
     * 音乐源归类：app.js 原件不动，尾部追加——[音]/手动归类源进右上角
     * 平台下拉与六平台并列，切过去主页分类=源分类、列表/搜索/详情/
     * 播放走当前接口，点歌用 AQ.play 进原播放页，歌词源有才显；
     * pending 直达播放。失败 toast 提示，不假播放。
     */
    private fun appJsWithPending(): ByteArray {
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
              /* [音]/手动归类音乐源：app.js 原件不动，尾部追加。
                 右上角平台下拉与 QQ/网易/酷我/酷狗/咪咕/汽水并列（几个多几个，
                 无归类源不加行）；切过去主页分类=源 home class，列表/
                 搜索/详情/播放走当前接口，点歌进现有播放页（歌词三行/波浪进度/
                 返回喜欢音质定时切源底栏全是原页）；歌词源有才显、没有清掉跨站
                 匹配不假显；pending 直达播放。 */
              var sources = [], active = null; /* {key,name} */
              var cats = [], curCat = null, homeList = [], items = [], page = 1, loading = false;
              var homeBox = null, detailBox = null, detailOpen = false;
              var lyricSongId = "", lyricLines = null, lyricObserver = null;

              function get(u) {
                return fetch(u).then(function (r) { return r.json(); })
                  .then(function (j) { if (!j.ok) throw new Error(j.error || "请求失败"); return j.data; });
              }
              function esc(s) {
                return String(s == null ? "" : s).replace(/[&<>"]/g, function (c) {
                  return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c];
                });
              }
              function shortName(n) {
                var s = String(n || "").replace(/\[音\]/g, "").trim();
                return s || String(n || "");
              }
              function toast(msg) {
                var t = document.getElementById("toast");
                if (!t) { document.title = "GD音乐 · " + msg; return; }
                t.textContent = msg;
                t.classList.add("show");
                setTimeout(function () { t.classList.remove("show"); }, 2200);
              }
              function songOf(key, x, album) {
                return {
                  id: "js:" + key + ":" + x.id, songmid: "js:" + x.id, name: x.name,
                  artist: album.artist || album.title || "", album: album.title || "",
                  cover: album.cover || "", pic: album.cover || "", source: "pan",
                  _jsKey: key, _jsSong: x.id,
                  _pan: { fileId: "js:" + key + ":" + x.id, gcid: "", ext: ".mp3", fileName: x.name }
                };
              }

              /* ---------- 主页容器：JS 源时藏原主页块、显源分类+列表 ---------- */
              function ensureHomeBox() {
                if (homeBox) return homeBox;
                var home = document.getElementById("p-home");
                if (!home) return null;
                homeBox = document.createElement("div");
                homeBox.id = "gdJsHome";
                homeBox.style.display = "none";
                home.insertBefore(homeBox, home.firstChild);
                return homeBox;
              }
              function showHomeBox(on) {
                var box = ensureHomeBox();
                if (!box) return;
                var home = document.getElementById("p-home");
                Array.prototype.forEach.call(home.children, function (c) {
                  if (c === box) return;
                  if (on) {
                    if (c.dataset.gdDisp == null) c.dataset.gdDisp = c.style.display || "";
                    c.style.display = "none";
                  } else {
                    c.style.display = c.dataset.gdDisp || "";
                    delete c.dataset.gdDisp;
                  }
                });
                box.style.display = on ? "" : "none";
              }
              function itemRow(it) {
                var el = document.createElement("div");
                el.className = "song";
                el.innerHTML =
                  '<img class="song-art" alt="" referrerpolicy="no-referrer" />' +
                  '<div class="song-meta"><div class="song-name"></div>' +
                  '<div class="song-sub"><span class="song-src"></span>' +
                  '<span class="song-sub-text"></span></div></div>' +
                  '<div class="song-side"><span class="song-dur"></span></div>';
                var img = el.querySelector(".song-art");
                img.onerror = function () { img.style.visibility = "hidden"; };
                if (it.pic) img.src = it.pic; else img.style.visibility = "hidden";
                el.querySelector(".song-name").textContent = it.name;
                el.querySelector(".song-src").textContent = shortName(active.name);
                el.querySelector(".song-sub-text").textContent =
                  [it.sub, it.remarks].filter(Boolean).join(" · ");
                el.addEventListener("click", function () { openDetail(it); });
                return el;
              }
              function renderHome(msg) {
                var box = ensureHomeBox();
                if (!box || !active) return;
                var tabs = "";
                if (homeList.length) {
                  tabs += '<button type="button" class="ch-tab' + (curCat === null ? " on" : "") +
                    '" data-gdcat="">推荐</button>';
                }
                cats.forEach(function (c) {
                  tabs += '<button type="button" class="ch-tab' +
                    (curCat && curCat.id === c.id ? " on" : "") +
                    '" data-gdcat="' + esc(c.id) + '">' + esc(c.name) + "</button>";
                });
                box.innerHTML =
                  '<div class="sec"><div class="sec-head">' +
                  '<div class="sec-title">' + esc(shortName(active.name)) + "</div>" +
                  (curCat ? '<button class="sec-link" id="gdJsMore">加载更多</button>' : "") +
                  "</div>" +
                  (tabs ? '<div class="ch-tabs" style="overflow-x:auto;max-width:100%">' + tabs + "</div>" : "") +
                  '<div id="gdJsList"></div></div>';
                box.querySelectorAll("[data-gdcat]").forEach(function (b) {
                  b.addEventListener("click", function () {
                    var id = b.dataset.gdcat;
                    if (!id) { curCat = null; items = homeList; page = 1; renderHome(); return; }
                    curCat = cats.filter(function (c) { return c.id === id; })[0] || null;
                    loadCategory(1);
                  });
                });
                var more = document.getElementById("gdJsMore");
                if (more) more.addEventListener("click", function () { loadCategory(page + 1); });
                var listEl = document.getElementById("gdJsList");
                if (msg) { listEl.innerHTML = '<div class="empty">' + esc(msg) + "</div>"; return; }
                if (!items.length) {
                  listEl.innerHTML = '<div class="empty">这个分类暂时没内容</div>';
                  return;
                }
                items.forEach(function (it) { listEl.appendChild(itemRow(it)); });
              }
              function loadCategory(pg) {
                if (!active || !curCat || loading) return;
                loading = true;
                if (pg === 1) renderHome("加载中…");
                get("/Music/jscategory?key=" + encodeURIComponent(active.key) +
                  "&tid=" + encodeURIComponent(curCat.id) + "&pg=" + pg)
                  .then(function (list) {
                    loading = false;
                    page = pg;
                    items = pg === 1 ? (list || []) : items.concat(list || []);
                    renderHome();
                    if (pg > 1 && !(list || []).length) toast("没有更多了");
                  })
                  .catch(function (e) { loading = false; renderHome("加载失败：" + e.message); });
              }
              function enterSource(src, stayPage) {
                active = src;
                try { localStorage.setItem("gd_js_plat", src.key); } catch (e) {}
                var nameEl = document.getElementById("platName");
                if (nameEl) nameEl.textContent = shortName(src.name);
                var btn = document.getElementById("btnPlat");
                if (btn) btn.setAttribute("data-plat", "js:" + src.key);
                var wrap = document.getElementById("platWrap");
                if (wrap) wrap.classList.remove("open");
                var q = document.getElementById("qInput");
                if (q) q.placeholder = "搜索" + shortName(src.name);
                showHomeBox(true);
                if (!stayPage && window.AQ && window.AQ.go) window.AQ.go("home");
                cats = []; curCat = null; homeList = []; items = []; page = 1;
                renderHome("加载中…");
                get("/Music/jshome?key=" + encodeURIComponent(src.key))
                  .then(function (home) {
                    if (!active || active.key !== src.key) return;
                    cats = home.classes || [];
                    homeList = home.list || [];
                    if (homeList.length) { items = homeList; renderHome(); }
                    else if (cats.length) { curCat = cats[0]; loadCategory(1); }
                    else renderHome("该源主页无分类无列表");
                  })
                  .catch(function (e) { renderHome("加载失败：" + e.message"); });
                toast("已切换至 " + shortName(src.name));
              }
              function exitSource() {
                active = null;
                try { localStorage.removeItem("gd_js_plat"); } catch (e) {}
                closeDetail();
                showHomeBox(false);
                var q = document.getElementById("qInput");
                if (q) q.placeholder = "歌曲、歌手、歌单";
              }

              /* ---------- 平台下拉并列 ---------- */
              function decorateMenu() {
                var menu = document.getElementById("platMenu");
                if (!menu || !sources.length) return;
                if (menu.querySelector("[data-gdjs]")) return;
                sources.forEach(function (src) {
                  var btn = document.createElement("button");
                  btn.type = "button";
                  btn.setAttribute("data-gdjs", src.key);
                  btn.setAttribute("data-plat", "js:" + src.key);
                  if (active && active.key === src.key) btn.className = "on";
                  btn.innerHTML = "<span>" + esc(shortName(src.name)) + "</span>" +
                    '<span class="plat-src-hint">归类</span>';
                  btn.addEventListener("click", function (e) {
                    e.stopPropagation();
                    var tab = document.querySelector(".tab.on");
                    var stay = tab && tab.dataset && tab.dataset.p === "search";
                    enterSource(src, stay);
                    if (stay) runSearch();
                  });
                  menu.appendChild(btn);
                });
              }
              function watchMenu() {
                var menu = document.getElementById("platMenu");
                if (!menu) return;
                decorateMenu();
                new MutationObserver(function () { decorateMenu(); })
                  .observe(menu, { childList: true });
                /* 点原平台先退出 JS 源，原 onclick 照常切平台刷主页/搜索 */
                menu.addEventListener("click", function (e) {
                  var b = e.target.closest ? e.target.closest("button") : null;
                  if (b && !b.hasAttribute("data-gdjs") && active) exitSource();
                }, true);
              }

              /* ---------- 详情：歌单内歌曲，点歌进现有播放页 ---------- */
              function ensureDetailBox() {
                if (detailBox) return detailBox;
                detailBox = document.createElement("div");
                detailBox.id = "gdJsDetail";
                detailBox.style.cssText =
                  "position:fixed;inset:0;z-index:56;display:none;flex-direction:column;" +
                  "background:var(--bg);color:var(--label)";
                document.body.appendChild(detailBox);
                return detailBox;
              }
              function closeDetail() {
                detailOpen = false;
                if (detailBox) detailBox.style.display = "none";
              }
              function openDetail(it) {
                if (!active) return;
                var box = ensureDetailBox();
                detailOpen = true;
                box.style.display = "flex";
                box.innerHTML =
                  '<div class="detail-topbar" style="display:flex;align-items:center;gap:8px;' +
                  'padding:calc(8px + var(--safe-t)) 16px 8px">' +
                  '<button type="button" class="detail-back" id="gdJsDetailBack" aria-label="返回">' +
                  '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg></button>' +
                  '<div class="detail-top-title" style="opacity:1">' + esc(it.name) + "</div></div>" +
                  '<div class="detail-scroll" style="flex:1;overflow-y:auto;' +
                  'padding:0 16px calc(var(--nav) + var(--mini) + var(--safe-b) + 28px)">' +
                  '<div class="empty">加载中…</div></div>';
                document.getElementById("gdJsDetailBack")
                  .addEventListener("click", closeDetail);
                var key = active.key;
                get("/Music/jsdetail?key=" + encodeURIComponent(key) +
                  "&id=" + encodeURIComponent(it.id) +
                  "&sourceName=" + encodeURIComponent(active.name))
                  .then(function (d) {
                    if (!detailOpen) return;
                    var songs = (d.songs || []).map(function (x) { return songOf(key, x, d); });
                    var scroll = box.querySelector(".detail-scroll");
                    scroll.innerHTML =
                      '<div class="sec"><div class="sec-head"><div class="sec-title">' +
                      esc(d.title || it.name) + "</div>" +
                      (songs.length
                        ? '<button class="sec-link" id="gdJsPlayAll">播放全部</button>' : "") +
                      "</div>" +
                      (d.artist ? '<div class="empty" style="padding:4px 0;text-align:left">' +
                        esc(d.artist) + "</div>" : "") +
                      '<div id="gdJsSongs"></div></div>';
                    var listEl = document.getElementById("gdJsSongs");
                    if (!songs.length) {
                      listEl.innerHTML = '<div class="empty">该条目无歌曲</div>';
                      return;
                    }
                    songs.forEach(function (song, i) {
                      var el = document.createElement("div");
                      el.className = "song";
                      el.innerHTML =
                        '<img class="song-art" alt="" referrerpolicy="no-referrer" />' +
                        '<div class="song-meta"><div class="song-name"></div>' +
                        '<div class="song-sub"><span class="song-src"></span>' +
                        '<span class="song-sub-text"></span></div></div>' +
                        '<div class="song-side"><span class="song-dur">' + (i + 1) + "</span></div>";
                      var img = el.querySelector(".song-art");
                      img.onerror = function () { img.style.visibility = "hidden"; };
                      if (song.cover) img.src = song.cover; else img.style.visibility = "hidden";
                      el.querySelector(".song-name").textContent = song.name;
                      el.querySelector(".song-src").textContent = shortName(active.name);
                      el.querySelector(".song-sub-text").textContent =
                        [song.artist, song.album].filter(Boolean).join(" · ");
                      el.addEventListener("click", function () { playSongs(song, songs); });
                      listEl.appendChild(el);
                    });
                    var all = document.getElementById("gdJsPlayAll");
                    if (all) all.addEventListener("click", function () {
                      playSongs(songs[0], songs);
                    });
                  })
                  .catch(function (e) {
                    if (!detailOpen) return;
                    box.querySelector(".detail-scroll").innerHTML =
                      '<div class="empty">详情加载失败：' + esc(e.message) + "</div>";
                  });
              }
              function playSongs(song, songs) {
                if (window.AQ && window.AQ.play) window.AQ.play(song, songs);
                var mini = document.getElementById("mini");
                if (mini) setTimeout(function () { mini.click(); }, 120);
              }

              /* ---------- 搜索：归类源时走当前接口 search ---------- */
              var searchTimer = 0;
              function runSearch() {
                if (!active) return;
                var q = document.getElementById("qInput");
                var out = document.getElementById("searchOut");
                if (!q || !out) return;
                var kw = (q.value || "").trim();
                if (!kw) {
                  out.innerHTML = '<div class="empty">搜索' + esc(shortName(active.name)) + "</div>";
                  return;
                }
                out.innerHTML = '<div class="empty">搜索中…</div>';
                var key = active.key;
                get("/Music/jssearch?key=" + encodeURIComponent(key) +
                  "&wd=" + encodeURIComponent(kw) + "&pg=1")
                  .then(function (list) {
                    if (!active || active.key !== key) return;
                    out.innerHTML = "";
                    if (!(list || []).length) {
                      out.innerHTML = '<div class="empty">没搜到「' + esc(kw) + "」</div>";
                      return;
                    }
                    list.forEach(function (it) { out.appendChild(itemRow(it)); });
                  })
                  .catch(function (e) {
                    out.innerHTML = '<div class="empty">搜索失败：' + esc(e.message) + "</div>";
                  });
              }
              document.addEventListener("input", function (e) {
                if (!active || !e.target || e.target.id !== "qInput") return;
                e.stopPropagation();
                clearTimeout(searchTimer);
                searchTimer = setTimeout(runSearch, 350);
              }, true);
              document.addEventListener("click", function (e) {
                if (!active || !e.target.closest) return;
                if (e.target.closest("#searchTabs")) { e.stopPropagation(); e.preventDefault(); }
              }, true);

              /* ---------- 歌词：源有才显，没有清掉跨站匹配 ---------- */
              function parseLrc(text) {
                var lines = [];
                String(text || "").split(/\n/).forEach(function (row) {
                  var m = row.match(/\[(\d+):(\d+(?:\.\d+)?)\](.*)/);
                  if (m && m[3].trim()) {
                    lines.push({ t: Number(m[1]) * 60 + Number(m[2]), text: m[3].trim() });
                  }
                });
                return lines.sort(function (a, b) { return a.t - b.t; });
              }
              function renderLyric() {
                var box = document.getElementById("npLyrics");
                if (!box) return;
                if (lyricObserver) lyricObserver.disconnect();
                if (!lyricLines || !lyricLines.length) {
                  box.innerHTML = '<div class="ly-empty">暂无歌词</div>';
                } else {
                  var pad = Math.max(80, Math.floor((box.clientHeight || 160) * 0.42));
                  var html = '<div class="ly-spacer" style="height:' + pad + 'px"></div>';
                  lyricLines.forEach(function (line, i) {
                    html += '<div class="ly" data-gdt="' + line.t + '" data-i="' + i + '">' +
                      esc(line.text) + "</div>";
                  });
                  html += '<div class="ly-spacer" style="height:' + pad + 'px"></div>';
                  box.innerHTML = '<div class="np-ly-track">' + html + "</div>";
                }
                var miniCur = document.getElementById("miniLyCur");
                var miniNext = document.getElementById("miniLyNext");
                if (miniCur) miniCur.textContent = "";
                if (miniNext) miniNext.textContent = "";
                if (lyricObserver) {
                  lyricObserver.observe(box, { childList: true, subtree: true });
                }
              }
              function watchLyric() {
                var box = document.getElementById("npLyrics");
                if (box && !lyricObserver) {
                  lyricObserver = new MutationObserver(function () {
                    if (!lyricSongId) return;
                    var cur = window.AQ && window.AQ.S && window.AQ.S.queue
                      ? window.AQ.S.queue[window.AQ.S.idx] : null;
                    if (!cur || cur.id !== lyricSongId) return;
                    var has = lyricLines && lyricLines.length
                      ? box.querySelector("[data-gdt]")
                      : box.querySelector(".ly-empty");
                    if (!has) renderLyric();
                  });
                  lyricObserver.observe(box, { childList: true, subtree: true });
                }
                setInterval(function () {
                  var cur = window.AQ && window.AQ.S && window.AQ.S.queue
                    ? window.AQ.S.queue[window.AQ.S.idx] : null;
                  if (!cur || !cur._jsKey) {
                    if (lyricSongId) { lyricSongId = ""; lyricLines = null; }
                    return;
                  }
                  if (cur.id === lyricSongId) return;
                  lyricSongId = cur.id;
                  lyricLines = null;
                  renderLyric();
                  get("/Music/jsplay?key=" + encodeURIComponent(cur._jsKey) +
                    "&song=" + encodeURIComponent(cur._jsSong))
                    .then(function (play) {
                      if (lyricSongId !== cur.id) return;
                      lyricLines = parseLrc(play.lyric || "");
                      renderLyric();
                    })
                    .catch(function () {
                      if (lyricSongId === cur.id) { lyricLines = []; renderLyric(); }
                    });
                }, 800);
                var audio = document.getElementById("audio");
                if (audio) {
                  audio.addEventListener("timeupdate", function () {
                    if (!lyricSongId || !lyricLines || !lyricLines.length) return;
                    var box = document.getElementById("npLyrics");
                    if (!box) return;
                    var t = audio.currentTime || 0, curI = -1;
                    lyricLines.forEach(function (line, i) { if (line.t <= t) curI = i; });
                    box.querySelectorAll("[data-gdt]").forEach(function (el, i) {
                      el.classList.toggle("ly-cur", i === curI);
                      el.classList.toggle("ly-on", i === curI);
                    });
                    var curEl = box.querySelectorAll("[data-gdt]")[curI];
                    if (curEl && document.getElementById("np").classList.contains("open")) {
                      curEl.scrollIntoView({ block: "center", behavior: "smooth" });
                    }
                    var miniCur = document.getElementById("miniLyCur");
                    var miniNext = document.getElementById("miniLyNext");
                    if (miniCur) miniCur.textContent =
                      curI >= 0 ? lyricLines[curI].text : "";
                    if (miniNext) miniNext.textContent =
                      lyricLines[curI + 1] ? lyricLines[curI + 1].text : "";
                  });
                }
              }

              /* ---------- 返回逐级：JS 详情先关 ---------- */
              window.__gdJsLayer = function () { return detailOpen ? "1" : "0"; };
              window.__gdJsBack = function () {
                if (detailOpen) { closeDetail(); return "handled"; }
                return "none";
              };

              /* ---------- 启动：归类源列表 + pending 直达 / 上次 JS 源恢复 ---------- */
              setTimeout(function () {
                watchMenu();
                watchLyric();
                get("/Music/jssources").then(function (list) {
                  sources = list || [];
                  decorateMenu();
                  return get("/Music/pending");
                }).then(function (p) {
                  if (p && p.sourceKey && p.vodId) {
                    var src = sources.filter(function (s) {
                      return s.key === p.sourceKey;
                    })[0] || { key: p.sourceKey, name: p.sourceName || p.sourceKey };
                    if (!sources.some(function (s) { return s.key === src.key; })) {
                      sources.push(src);
                      decorateMenu();
                    }
                    enterSource(src);
                    return get("/Music/jsdetail?key=" + encodeURIComponent(p.sourceKey) +
                      "&id=" + encodeURIComponent(p.vodId) +
                      "&sourceName=" + encodeURIComponent(p.sourceName || p.sourceKey))
                      .then(function (d) {
                        var songs = (d.songs || []).map(function (x) {
                          var s = songOf(p.sourceKey, x, d);
                          if (!s.cover && p.pic) { s.cover = p.pic; s.pic = p.pic; }
                          return s;
                        });
                        if (!songs.length) throw new Error("JS音乐源无歌曲");
                        return get("/Music/jsplay?key=" + encodeURIComponent(p.sourceKey) +
                          "&song=" + encodeURIComponent(songs[0]._jsSong))
                          .then(function (play) {
                            if (window.AQ && window.AQ.play) {
                              window.AQ.play(songs[0], songs, play.url);
                            }
                            var mini = document.getElementById("mini");
                            if (mini) setTimeout(function () { mini.click(); }, 150);
                          });
                      });
                  }
                  var lastKey = "";
                  try { lastKey = localStorage.getItem("gd_js_plat") || ""; } catch (e) {}
                  var last = sources.filter(function (s) { return s.key === lastKey; })[0];
                  if (last) enterSource(last);
                }).catch(function (e) {
                  toast(e.message || "JS音乐源打开失败");
                });
              }, 800);
            })();
        """.trimIndent()
        return appJsBytes + "\n".toByteArray(Charsets.UTF_8) + extra.toByteArray(Charsets.UTF_8)
    }

    private fun queryOf(rawPath: String): Map<String, String> =
        rawPath.substringAfter('?', "").split('&').mapNotNull { pair ->
            val i = pair.indexOf('=')
            if (i < 0) null
            else URLDecoder.decode(pair.substring(0, i), "UTF-8") to
                URLDecoder.decode(pair.substring(i + 1), "UTF-8")
        }.toMap()

    private fun jsJson(out: OutputStream, data: Any) {
        val json = JSONObject().put("ok", true).put("data", data)
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    private fun jsFail(out: OutputStream, e: Throwable) {
        val json = JSONObject().put("ok", false)
            .put("error", e.message ?: e.javaClass.simpleName)
        respond(out, 200, "application/json; charset=utf-8", json.toString().toByteArray())
    }

    /** 音乐源归类跳转待打开条目：壳子写 Hawk，这里读走并清除。 */
    private fun jsPending(out: OutputStream) {
        runCatching {
            val raw = Hawk.get("gdmusic_pending", "")
            if (raw.isEmpty()) { jsJson(out, JSONObject()); return }
            Hawk.delete("gdmusic_pending")
            jsJson(out, JSONObject(raw))
        }.onFailure { jsFail(out, it) }
    }

    /** [音]/手动归类音乐源：host SourceAssignments.sources(MUSIC)，无则空。 */
    private fun jsSources(out: OutputStream) {
        runCatching {
            val arr = JSONArray()
            JsMusicApi.assignedSources().forEach { (key, name) ->
                arr.put(JSONObject().put("key", key).put("name", name))
            }
            jsJson(out, arr)
        }.onFailure { jsFail(out, it) }
    }

    private fun vodJson(list: List<JsMusicApi.JsVod>): JSONArray {
        val arr = JSONArray()
        list.forEach { v ->
            arr.put(
                JSONObject().put("id", v.id).put("name", v.name).put("pic", v.pic)
                    .put("remarks", v.remarks).put("sub", v.sub),
            )
        }
        return arr
    }

    private fun jsHome(out: OutputStream, rawPath: String) {
        runCatching {
            val key = queryOf(rawPath)["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val home = JsMusicApi.home(key)
            val classes = JSONArray()
            home.classes.forEach { c ->
                classes.put(JSONObject().put("id", c.id).put("name", c.name))
            }
            jsJson(out, JSONObject().put("classes", classes).put("list", vodJson(home.list)))
        }.onFailure { jsFail(out, it) }
    }

    private fun jsCategory(out: OutputStream, rawPath: String) {
        runCatching {
            val q = queryOf(rawPath)
            val key = q["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val tid = q["tid"] ?: throw IllegalStateException("缺少分类 id")
            val page = q["pg"]?.toIntOrNull() ?: 1
            jsJson(out, vodJson(JsMusicApi.category(key, tid, page)))
        }.onFailure { jsFail(out, it) }
    }

    private fun jsSearch(out: OutputStream, rawPath: String) {
        runCatching {
            val q = queryOf(rawPath)
            val key = q["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val wd = q["wd"].orEmpty()
            if (wd.isEmpty()) { jsJson(out, JSONArray()); return }
            val page = q["pg"]?.toIntOrNull() ?: 1
            jsJson(out, vodJson(JsMusicApi.search(key, wd, page)))
        }.onFailure { jsFail(out, it) }
    }

    private fun jsDetail(out: OutputStream, rawPath: String) {
        runCatching {
            val q = queryOf(rawPath)
            val key = q["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val id = q["id"] ?: throw IllegalStateException("缺少歌单 id")
            val d = JsMusicApi.detail(key, id)
            val songs = JSONArray()
            d.songs.forEach { (sid, name) ->
                songs.put(JSONObject().put("id", sid).put("name", name))
            }
            jsJson(
                out, JSONObject()
                    .put("id", id).put("title", d.title).put("cover", d.cover)
                    .put("artist", d.artist).put("intro", d.intro)
                    .put("sourceName", q["sourceName"] ?: key).put("songs", songs),
            )
        }.onFailure { jsFail(out, it) }
    }

    private fun jsPlay(out: OutputStream, rawPath: String) {
        runCatching {
            val q = queryOf(rawPath)
            val key = q["key"] ?: throw IllegalStateException("缺少 JS 源 key")
            val song = q["song"] ?: throw IllegalStateException("缺少歌曲 id")
            val play = JsMusicApi.play(key, song)
            val headers = JSONObject()
            play.headers.forEach { (k, v) -> headers.put(k, v) }
            jsJson(
                out, JSONObject().put("url", play.url)
                    .put("lyric", play.lyric).put("headers", headers),
            )
        }.onFailure { jsFail(out, it) }
    }

    /** JS 音乐源音频流：play 拿真实地址后带头 Range 代理，下一首同样走这里。 */
    private fun jsStream(out: OutputStream, rawPath: String, headers: Map<String, String>) {
        runCatching {
            val fileId = queryOf(rawPath)["fileId"] ?: throw IllegalStateException("缺少 fileId")
            val rest = fileId.removePrefix("js:")
            val key = rest.substringBefore(':')
            val song = rest.substringAfter(':', "")
            val play = JsMusicApi.play(key, song)
            val conn = URL(play.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            headers["range"]?.let { conn.setRequestProperty("Range", it) }
            play.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            streamResponse(out, conn)
        }.onFailure {
            runCatching {
                respond(out, 502, "text/plain", (it.message ?: "js stream failed").toByteArray())
            }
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
 * GD音乐保活+全局迷你条状态：WebView 实例保留不销毁，切 tab/返回壳子
 * 播放不断；Handler 轮询页面 audio/#mini 状态写 Hawk 供壳子迷你条读，
 * 播放中启动壳子前台服务+媒体会话（通知栏/锁屏控制），暂停停服务。
 * 壳子/通知栏命令经 Hawk gdmusic_cmd 下发，这里执行页面按钮。
 */
object GdMusicKeepAlive {
    @Volatile var onHistoryChanged: ((Boolean) -> Unit)? = null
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
                    if (playing && !serviceOn) {
                        serviceOn = true
                        BackgroundPlaybackService.enableMusic(
                            ctx,
                            title = { if (title.isBlank()) "GD音乐" else title },
                            isPlaying = { playing },
                            play = { Hawk.put("gdmusic_cmd", "toggle") },
                            pause = { Hawk.put("gdmusic_cmd", "toggle") },
                            next = { Hawk.put("gdmusic_cmd", "next") },
                        )
                    } else if (!playing && serviceOn) {
                        serviceOn = false
                        BackgroundPlaybackService.disableMusic(ctx)
                    }
                }
            }
        }
    }
}
