package com.github.tvbox.osc.mobile.ext.huijing

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import java.net.URLEncoder

// 抖音官方页：桌面 UA 打开 www.douyin.com，短信/扫码/滑块都在官方页完成，只收 cookie。
// feed 替代路：jingxuan 页官方 JS 签名后，拦截 fetch/XHR 的 aweme 响应喂原生竖屏流。
internal const val DY_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

@SuppressLint("SetJavaScriptEnabled")
internal fun WebView.configureDouyin() {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.databaseEnabled = true
    settings.userAgentString = DY_DESKTOP_UA
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    settings.mediaPlaybackRequiresUserGesture = false
    settings.loadWithOverviewMode = true
    settings.useWideViewPort = true
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    cm.setAcceptThirdPartyCookies(this, true)
    if (HuijingStore.dyCookie.isNotEmpty()) {
        HuijingStore.dyCookie.split(";").forEach { pair ->
            val p = pair.trim()
            if (p.contains("=")) cm.setCookie("https://www.douyin.com", p)
        }
        cm.flush()
    }
}

internal fun douyinCookie(): String {
    val raw = CookieManager.getInstance().getCookie("https://www.douyin.com") ?: return ""
    val hasSession = raw.split(";").any {
        val name = it.trim().substringBefore("=")
        name == "sessionid" || name == "sessionid_ss" || name == "sid_tt" || name == "uid_tt"
    }
    return if (hasSession) raw else ""
}

internal fun clearDouyinCookies() {
    val cm = CookieManager.getInstance()
    listOf("https://www.douyin.com", "https://douyin.com").forEach { url ->
        (cm.getCookie(url) ?: "").split(";").forEach { pair ->
            val name = pair.trim().substringBefore("=")
            if (name.isNotEmpty()) cm.setCookie(url, "$name=; Max-Age=0; Path=/")
        }
    }
    cm.flush()
}

private const val HOOK_JS = """
(function(){
  if (window.__hjHooked) return; window.__hjHooked = true;
  function send(u, t){
    try {
      if (!t || t.length < 20) return;
      if (u.indexOf('/aweme/') < 0) return;
      var m = t.match(/"status_code"\s*:\s*(-?\d+)/);
      window.HjBridge && window.HjBridge.onDiag('拦截 ' + u.split('?')[0] + ' len=' + t.length + ' status=' + (m ? m[1] : '?'));
      if (t.indexOf('play_addr') >= 0) window.HjBridge && window.HjBridge.onFeed(t);
      if (u.indexOf('/comment/') >= 0 && t.indexOf('"comments"') >= 0) {
        window.HjBridge && window.HjBridge.onFeed(t);
        window.HjBridge && window.HjBridge.onComment && window.HjBridge.onComment(u, t);
      }
    } catch(e) {}
  }
  var of = window.fetch;
  if (of) window.fetch = function(){
    var url = '';
    try { url = (arguments[0] && arguments[0].url) || arguments[0] || ''; } catch(e) {}
    return of.apply(this, arguments).then(function(r){
      try { r.clone().text().then(function(t){ send(String(url), t); }); } catch(e) {}
      return r;
    });
  };
  var oo = XMLHttpRequest.prototype.open, os = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function(m, u){ this.__hjUrl = u; return oo.apply(this, arguments); };
  XMLHttpRequest.prototype.send = function(){
    var x = this;
    x.addEventListener('load', function(){ try { send(String(x.__hjUrl||''), x.responseText); } catch(e) {} });
    return os.apply(this, arguments);
  };
})();
"""

private class FeedBridge(
    private val handler: (String) -> Unit,
    private val commentHandler: ((String, String) -> Unit)? = null,
) {
    @JavascriptInterface
    fun onFeed(json: String) {
        handler(json)
    }
    @JavascriptInterface
    fun onComment(url: String, json: String) {
        commentHandler?.invoke(url, json)
    }
    @JavascriptInterface
    fun onDiag(msg: String) {
        HjLog.add("dyweb", msg)
    }
}

/**
 * 隐藏 WebView 打开 jingxuan，让官方 JS 签名，拦截 feed 响应。
 * 拿到含 play_addr 的 aweme 列表回调 onVideos；超时/失败回调 onError，明确报错不 stub。
 */
@Composable
internal fun DyWebFeedLoader(
    category: String,
    onVideos: (List<HuijingApi.DyVideo>) -> Unit,
    onError: (String) -> Unit,
) {
    var done by remember(category) { mutableStateOf(false) }
    LaunchedEffect(category) {
        val names = (CookieManager.getInstance().getCookie("https://www.douyin.com") ?: "")
            .split(";").map { it.trim().substringBefore("=") }.filter { it.isNotEmpty() }
        HjLog.add("dyweb", "隐藏WebView启动 类目=$category cookie名=${names.joinToString(",").ifEmpty { "无" }}")
    }
    var webView by remember(category) { mutableStateOf<WebView?>(null) }
    LaunchedEffect(category) {
        delay(28000)
        if (!done) {
            done = true
            onError("抖音官方页没拦到 feed（可能需登录/滑块验证，或类目无流），去我的里官方登录后再试")
        }
    }
    DisposableEffect(category) {
        onDispose {
            webView?.let { it.stopLoading(); it.destroy() }
            webView = null
        }
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                webView = this
                configureDouyin()
                addJavascriptInterface(
                    FeedBridge(handler = { json ->
                        val videos = runCatching { HuijingApi.parseDyFeed(json) }.getOrDefault(emptyList())
                        HjLog.add("dyweb", "拦截响应解析${videos.size}条 len=${json.length}")
                        if (videos.isNotEmpty() && !done) {
                            done = true
                            post { onVideos(videos) }
                        }
                    }),
                    "HjBridge",
                )
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        view.evaluateJavascript(HOOK_JS, null)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        HjLog.add("dyweb", "页面加载完 ${url?.substringBefore('?')}")
                        view.evaluateJavascript(HOOK_JS, null)
                        // hook 可能装在官方首个 feed 请求之后：每2秒重装+滚动触发官方后续请求
                        for (i in 1..6) view.postDelayed({
                            view.evaluateJavascript(HOOK_JS, null)
                            view.evaluateJavascript(
                                "window.scrollTo(0, document.body.scrollHeight);" +
                                    "document.querySelectorAll('video').forEach(function(v){v.muted=true;v.pause()});",
                                null,
                            )
                        }, i * 2000L)
                        val tag = URLEncoder.encode(category, "UTF-8")
                        // 页面内同源 fetch，官方 bdms 拦截器负责签名；再滚一屏触发官方自己的 feed 请求兜底。
                        view.postDelayed({
                            view.evaluateJavascript(
                                "fetch('/aweme/v1/web/tab/feed/?device_platform=webapp&aid=6383" +
                                    "&channel=channel_pc_web&count=10&pull_type=1&refresh_index=1&tag=$tag'," +
                                    "{credentials:'include'}).then(function(r){return r.text()})" +
                                    ".then(function(t){window.HjBridge&&window.HjBridge.onDiag('手动fetch len='+t.length+' head='+t.slice(0,120));" +
                                    "window.HjBridge&&window.HjBridge.onFeed(t)})" +
                                    ".catch(function(e){window.HjBridge&&window.HjBridge.onDiag('手动fetch失败 '+e)});" +
                                    "window.scrollTo(0, document.body.scrollHeight);",
                                null,
                            )
                        }, 3500)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame && !done) {
                            done = true
                            onError("抖音官方页加载失败：${error.description}")
                        }
                    }
                }
                loadUrl("https://www.douyin.com/jingxuan?recommend=1")
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** 官方登录全屏页：桌面 UA，短信/扫码/滑块都在官方页；检测到 session cookie 即收下存本地。 */
@Composable
internal fun DyOfficialLogin(onDone: (String) -> Unit, onClose: () -> Unit) {
    var status by remember { mutableStateOf("在官方页里用短信验证码或扫码登录，登录成功自动收下") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            val cookie = douyinCookie()
            if (cookie.isNotEmpty()) {
                HjLog.add("dylogin", "官方登录收到cookie 名=" + cookie.split(";")
                    .map { it.trim().substringBefore("=") }.filter { it.isNotEmpty() }.joinToString(","))
                HuijingStore.updateDyCookie(cookie)
                onDone(cookie)
                break
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            webView?.let { it.stopLoading(); it.destroy() }
            webView = null
        }
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF0A0A0E))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹", color = Color.White, fontSize = 26.sp, modifier = Modifier.clickable { onClose() })
            Spacer(Modifier.width(8.dp))
            Text("抖音官方登录", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                "完成", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFF2B54)).clickable {
                    val cookie = douyinCookie()
                    if (cookie.isNotEmpty()) {
                        HuijingStore.updateDyCookie(cookie)
                        onDone(cookie)
                    } else {
                        status = "还没检测到登录态，先在官方页完成短信/扫码登录"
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
                        configureDouyin()
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                // 自动点官方页右上角「登录」，弹出短信/扫码登录框
                                view.postDelayed({
                                    view.evaluateJavascript(
                                        "(function(){var els=document.querySelectorAll('button,a,div,span');" +
                                            "for(var i=0;i<els.length;i++){var t=(els[i].textContent||'').trim();" +
                                            "if(t==='登录'){els[i].click();break;}}})()",
                                        null,
                                    )
                                }, 1200)
                            }
                        }
                        loadUrl("https://www.douyin.com/")
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * 评论兜底：隐藏 WebView 打开官方视频页，官方 JS 签名后拦截 comment/list 响应，
 * 并页面内同源 fetch 评论接口（cursor 续拉、count=20）。超时明确报错，不 stub。
 * 续页时只认请求 cursor 匹配的响应，官方页自己首屏那页（cursor=0）不冒充续页。
 */
@Composable
internal fun DyWebCommentLoader(
    awemeId: String,
    cursor: Long = 0,
    onComments: (HuijingApi.DyCommentPage) -> Unit,
    onError: (String) -> Unit,
) {
    var done by remember(awemeId, cursor) { mutableStateOf(false) }
    var webView by remember(awemeId, cursor) { mutableStateOf<WebView?>(null) }
    LaunchedEffect(awemeId, cursor) {
        HjLog.add("dycomment", "官方页拦截评论启动 aweme=$awemeId cursor=$cursor")
        delay(25000)
        if (!done) {
            done = true
            onError("评论没拉到（官方页拦截超时，可能需登录/滑块验证），去我的里官方登录后再试，日志在我的→诊断日志")
        }
    }
    DisposableEffect(awemeId, cursor) {
        onDispose {
            webView?.let { it.stopLoading(); it.destroy() }
            webView = null
        }
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                webView = this
                configureDouyin()
                addJavascriptInterface(
                    FeedBridge(
                        handler = {},
                        commentHandler = { url, json ->
                            val reqCursor = Regex("[?&]cursor=(\\d+)").find(url)
                                ?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                            val page = runCatching {
                                HuijingApi.parseDyCommentPage(json, "webview", reqCursor)
                            }.getOrNull()
                            HjLog.add("dycomment", "拦截评论 reqCursor=$reqCursor 目标cursor=$cursor " +
                                "${page?.comments?.size ?: -1}条 next=${page?.cursor} " +
                                "hasMore=${page?.hasMore} total=${page?.total} len=${json.length}")
                            // 首屏认任意一页；续页只认 cursor 匹配的那页，空页也认（到底）
                            val accept = page != null && !done &&
                                (if (cursor == 0L) page.comments.isNotEmpty() else reqCursor == cursor)
                            if (accept) {
                                done = true
                                post { onComments(page!!) }
                            }
                        },
                    ),
                    "HjBridge",
                )
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        view.evaluateJavascript(HOOK_JS, null)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        HjLog.add("dycomment", "视频页加载完 ${url?.substringBefore('?')}")
                        view.evaluateJavascript(HOOK_JS, null)
                        for (i in 1..5) view.postDelayed({
                            view.evaluateJavascript(HOOK_JS, null)
                            view.evaluateJavascript("window.scrollTo(0, document.body.scrollHeight);", null)
                        }, i * 2000L)
                        view.postDelayed({
                            view.evaluateJavascript(
                                "fetch('/aweme/v1/web/comment/list/?device_platform=webapp&aid=6383" +
                                    "&channel=channel_pc_web&aweme_id=$awemeId&cursor=$cursor&count=20'," +
                                    "{credentials:'include'}).then(function(r){return r.text()})" +
                                    ".then(function(t){window.HjBridge&&window.HjBridge.onDiag('评论fetch len='+t.length+' head='+t.slice(0,120));" +
                                    "window.HjBridge&&window.HjBridge.onFeed(t)})" +
                                    ".catch(function(e){window.HjBridge&&window.HjBridge.onDiag('评论fetch失败 '+e)});",
                                null,
                            )
                        }, 3500)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame && !done) {
                            done = true
                            onError("抖音官方视频页加载失败：${error.description}")
                        }
                    }
                }
                loadUrl("https://www.douyin.com/video/$awemeId")
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
