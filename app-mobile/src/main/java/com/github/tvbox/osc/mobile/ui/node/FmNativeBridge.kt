package com.github.tvbox.osc.mobile.ui.node

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.Toast
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * WebHome 原生加载（FongMi window.fm 协议）：
 * 网页站源（type=7）不再只是 WebView 打开网页，壳子在页面脚本执行前注入
 * window.fm 原生桥——fm.req 走原生 HTTP（无 CORS、可带任意头），
 * fm.play/search/vod 交壳子原生播放/搜索/详情，cache/back/toast 原生实现。
 * 注入时机：主文档拦截改写（脚本在 <head> 最前面），onPageStarted 再兜底注入一次。
 */
class FmNativeBridge(
    private val context: Context,
    private val title: String?,
    private val onPlay: (String) -> Unit,
    private val onSearch: (String) -> Unit,
    private val onVod: (String, String, String, String) -> Unit,
    private val onBackRequest: () -> Unit,
    private val onChrome: (Boolean) -> Unit,
) {
    @Volatile var webView: WebView? = null
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    private val prefs = context.getSharedPreferences("fm_webhome_cache", Context.MODE_PRIVATE)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun resolve(id: String, payload: JSONObject) {
        val view = webView ?: return
        val json = JSONObject.quote(payload.toString())
        main.post {
            runCatching {
                view.evaluateJavascript(
                    "window.__gdFmResolve && window.__gdFmResolve(" + JSONObject.quote(id) + "," + json + ")",
                    null,
                )
            }
        }
    }

    private fun fail(id: String, message: String) =
        resolve(id, JSONObject().put("__error", message))

    @JavascriptInterface
    fun call(id: String, op: String, json: String) {
        val data = runCatching { JSONObject(json) }.getOrElse { JSONObject() }
        when (op) {
            "req" -> io.execute { doReq(id, data) }
            "toast" -> main.post {
                Toast.makeText(context, data.optString("text"), Toast.LENGTH_SHORT).show()
                resolve(id, JSONObject().put("ok", true))
            }
            "back" -> main.post { onBackRequest(); resolve(id, JSONObject().put("ok", true)) }
            "play", "push", "direct" -> main.post {
                val url = data.optString("url")
                if (url.isBlank()) fail(id, "缺少播放地址")
                else { onPlay(url); resolve(id, JSONObject().put("ok", true)) }
            }
            "search" -> main.post {
                onSearch(data.optString("keyword")); resolve(id, JSONObject().put("ok", true))
            }
            "vod" -> main.post {
                onVod(
                    data.optString("key"), data.optString("id"),
                    data.optString("title"), data.optString("pic"),
                )
                resolve(id, JSONObject().put("ok", true))
            }
            "chrome" -> main.post {
                onChrome(data.optBoolean("hidden")); resolve(id, JSONObject().put("ok", true))
            }
            "cacheGet" -> {
                val v = prefs.getString(cacheKey(data), null)
                resolve(id, JSONObject().put("value", v ?: JSONObject.NULL))
            }
            "cacheSet" -> {
                prefs.edit().putString(cacheKey(data), data.optString("value")).apply()
                resolve(id, JSONObject().put("ok", true))
            }
            "cacheDel" -> {
                prefs.edit().remove(cacheKey(data)).apply()
                resolve(id, JSONObject().put("ok", true))
            }
            else -> resolve(id, JSONObject().put("ok", true))
        }
    }

    private fun cacheKey(data: JSONObject): String =
        data.optString("ns") + "\u0000" + data.optString("key")

    private fun doReq(id: String, data: JSONObject) {
        try {
            val url = data.optString("url")
            val method = data.optString("method", "GET").uppercase()
            val headers = data.optJSONObject("headers") ?: JSONObject()
            val builder = Request.Builder().url(url)
            var hasUa = false
            headers.keys().forEach { k ->
                if (k.equals("User-Agent", true)) hasUa = true
                runCatching { builder.header(k, headers.optString(k)) }
            }
            if (!hasUa) builder.header("User-Agent", FM_UA)
            CookieManager.getInstance().getCookie(url)?.let { builder.header("Cookie", it) }
            val bodyText = data.optString("body")
            val body = if (method == "GET" || method == "HEAD") null else
                RequestBody.create(
                    MediaType.parse(
                        headers.optString("Content-Type").ifBlank { "application/x-www-form-urlencoded" }
                    ),
                    bodyText,
                )
            builder.method(method, body)
            client.newCall(builder.build()).execute().use { resp ->
                val bytes = resp.body()?.bytes() ?: ByteArray(0)
                val headerJson = JSONObject()
                resp.headers().names().forEach { k -> headerJson.put(k.lowercase(), resp.header(k) ?: "") }
                // Set-Cookie 同步回 WebView
                resp.headers("Set-Cookie").forEach {
                    CookieManager.getInstance().setCookie(url, it)
                }
                val contentType = resp.header("Content-Type") ?: ""
                val payload = JSONObject()
                    .put("ok", resp.isSuccessful())
                    .put("status", resp.code())
                    .put("headers", headerJson)
                    .put("contentType", contentType)
                    .put("finalUrl", resp.request().url().toString())
                    .put("bodyB64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                resolve(id, payload)
            }
        } catch (e: Exception) {
            Log.w("FmNative", "req failed: ${e.message}")
            fail(id, e.message ?: "请求失败")
        }
    }

    /**
     * 主文档拦截：原生取回 HTML，把 fm 桥脚本插到 <head> 最前面，
     * 页面自己的脚本执行时 window.fm 已就绪（和 FongMi 原生加载一致）。
     * 取回失败返回 null，WebView 按原样加载，onPageStarted 兜底注入。
     */
    fun interceptDocument(request: WebResourceRequest): WebResourceResponse? {
        if (!request.isForMainFrame) return null
        if (!request.method.equals("GET", true)) return null
        val url = request.url.toString()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        return try {
            val builder = Request.Builder().url(url).header("User-Agent", FM_UA)
            request.requestHeaders?.forEach { (k, v) ->
                if (!k.equals("User-Agent", true) && !k.equals("Accept-Encoding", true)) {
                    runCatching { builder.header(k, v) }
                }
            }
            CookieManager.getInstance().getCookie(url)?.let { builder.header("Cookie", it) }
            val resp = client.newCall(builder.build()).execute()
            val contentType = resp.header("Content-Type") ?: ""
            if (!contentType.contains("html", true)) { resp.close(); return null }
            val charset = Regex("charset=([\\w-]+)").find(contentType)?.groupValues?.get(1) ?: "UTF-8"
            val html = resp.body()?.bytes()?.toString(charset(charset)) ?: run { resp.close(); return null }
            resp.headers("Set-Cookie").forEach { CookieManager.getInstance().setCookie(url, it) }
            val status = resp.code()
            val reason = resp.message().ifBlank { "OK" }
            val respHeaders = mutableMapOf<String, String>()
            resp.headers().names().forEach { k ->
                if (!k.equals("Content-Encoding", true) && !k.equals("Content-Length", true)) {
                    respHeaders[k] = resp.header(k) ?: ""
                }
            }
            resp.close()
            val injected = injectIntoHtml(html, title)
            WebResourceResponse(
                "text/html", "UTF-8", status, reason, respHeaders,
                ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8)),
            )
        } catch (e: Exception) {
            Log.w("FmNative", "document intercept failed, fallback: ${e.message}")
            null
        }
    }

    companion object {
        const val FM_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36 FongMi/1.0 GDriplay/1.6.0"

        fun injectIntoHtml(html: String, title: String?): String {
            val script = "<script>" + shimScript(title) + "</script>"
            val headEnd = Regex("(?i)<head[^>]*>").find(html)
            return if (headEnd != null) {
                html.substring(0, headEnd.range.last + 1) + script + html.substring(headEnd.range.last + 1)
            } else {
                script + html
            }
        }

        fun shimScript(title: String?): String {
            val safeTitle = JSONObject.quote(title ?: "")
            return SHIM.replace("__GD_TITLE__", safeTitle)
        }

        // window.fm 桥（FongMi WebHome 协议子集，与 plugin-sdk webpages bridge.js 对齐）
        private val SHIM = """
(function(){
  if (window.__gdFmInstalled) return; window.__gdFmInstalled = true;
  var seq = 0, pending = {};
  window.__gdFmResolve = function(id, json){
    var p = pending[id]; if (!p) return; delete pending[id];
    var data; try { data = JSON.parse(json); } catch(e){ p.reject(e); return; }
    if (data && data.__error) p.reject(new Error(data.__error)); else p.resolve(data);
  };
  function call(op, data){
    return new Promise(function(resolve, reject){
      var id = 'fm' + (++seq);
      pending[id] = {resolve:resolve, reject:reject};
      try { window.__gdFmNative.call(id, op, JSON.stringify(data || {})); }
      catch(e){ delete pending[id]; reject(e); }
    });
  }
  function b64ToBytes(b64){
    var bin = atob(b64 || ''), bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return bytes;
  }
  async function req(input, opts){
    opts = opts || {};
    if (input && typeof input === 'object' && !(input instanceof URL)) { opts = input; input = opts.url; }
    var url = new URL(String(input), location.href).href;
    var method = String(opts.method || 'GET').toUpperCase();
    var headers = {};
    try { new Headers(opts.headers || {}).forEach(function(v,k){ headers[k] = v; }); } catch(e){}
    var body = opts.body == null ? opts.data : opts.body;
    if (body != null && typeof body !== 'string')
      body = body instanceof URLSearchParams ? body.toString() : JSON.stringify(body);
    var r = await call('req', {url:url, method:method, headers:headers, body:body || ''});
    var bytes = b64ToBytes(r.bodyB64);
    var typeName = String(opts.responseType || 'text').toLowerCase();
    var value;
    if (typeName === 'arraybuffer') value = bytes.buffer;
    else if (typeName === 'blob') value = new Blob([bytes], {type:r.contentType || ''});
    else {
      var charset = opts.charset || ((/charset=["']?([^;"'\s]+)/i.exec(r.contentType || '') || [])[1]) || 'utf-8';
      var decoder; try { decoder = new TextDecoder(charset); } catch(e){ decoder = new TextDecoder(); }
      value = decoder.decode(bytes);
      if (typeName === 'json') { try { value = JSON.parse(value); } catch(e){ if (r.ok) throw e; } }
    }
    var hdrs = r.headers || {}; hdrs['content-type'] = r.contentType || '';
    return {ok:r.ok, status:r.status, headers:hdrs, url:r.finalUrl, finalUrl:r.finalUrl, body:value, data:value};
  }
  function res(input){ 
    if (!input || /^(blob:|data:)/i.test(input)) return input;
    try { return new URL(String(input), location.href).href; } catch(e){ return input; }
  }
  var cache = {
    get: async function(k, ns){ var r = await call('cacheGet', {key:String(k), ns:ns || ''});
      return r.value == null ? null : JSON.parse(r.value); },
    set: async function(k, v, ns){ await call('cacheSet', {key:String(k), ns:ns || '', value:JSON.stringify(v)}); return true; },
    del: async function(k, ns){ await call('cacheDel', {key:String(k), ns:ns || ''}); return true; }
  };
  function play(input, title, opts){
    opts = opts || {};
    if (title && typeof title === 'object') opts = title;
    if (input && typeof input === 'object') opts = input;
    var raw = typeof input === 'string' ? input : (opts.url || opts.playUrl || opts.pageUrl);
    if (!raw) return Promise.reject(new Error('缺少播放地址'));
    raw = String(raw).trim();
    if (/^push:\/\//i.test(raw)) raw = raw.slice(7).trim();
    return call('play', {url:raw, title:typeof title === 'string' ? title : (opts.title || opts.name || '')});
  }
  async function vodInline(p){
    p = p || {}; var eps = p.episodes || [];
    var ep = eps.filter(function(e){ return e.name === p.mark; })[0] || eps[0];
    if (!ep) throw new Error('没有可播放的选集');
    var url = ep.url || ep.playUrl || ep.pageUrl;
    if (typeof window.__fmWebHomeInlineResolver === 'function') {
      try { var r = await window.__fmWebHomeInlineResolver(ep);
        if (r && (r.url || r.playUrl)) url = r.url || r.playUrl;
      } catch(e){ if (!url) throw e; }
    }
    return play(url, p.vod_name || ep.name || '');
  }
  var onBackHandler = null;
  window.__gdFmBack = async function(){
    var h = onBackHandler || window.__onBackPressed;
    if (typeof h === 'function') { try { return (await h()) === true; } catch(e){ return false; } }
    return false;
  };
  var viewport = function(){ return {width:innerWidth, height:innerHeight, safeTop:0, safeBottom:0, safeLeft:0, safeRight:0, chromeMode:'immersive'}; };
  var fm = {version:'1.0.0', platform:'Android', mode:'app', isNative:true,
    req:req, request:req, fetch:req, http:req, res:res, proxy:res, cache:cache,
    getValue: async function(k,d){ var v = await cache.get(k); return v == null ? d : v; },
    setValue:cache.set, deleteValue:cache.del,
    play:play, playUrl:play, playVod:play, vodInline:vodInline,
    pan:{check: async function(items){ return {results:(items || []).map(function(i){
      var o = {}; for (var k in i) o[k] = i[k]; o.normalized_url = i.url; o.state = 'idle'; return o; })}; },
      play:function(p){ return play(typeof p === 'string' ? p : (p && (p.url || p.playUrl))); }},
    site: async function(){ return {key:location.hostname, name:__GD_TITLE__}; },
    config: async function(){ return {}; }, history: async function(){ return []; },
    search:function(keyword){ return call('search', {keyword:String(keyword || '')}); },
    vod:function(key,id,title,pic){ return call('vod', {key:key || '', id:id || '', title:title || '', pic:pic || ''}); },
    back:function(){ return call('back', {}); },
    toast:function(text){ return call('toast', {text:String(text)}); },
    ui:{getViewport: async function(){ return viewport(); },
      setChrome:function(o){ return call('chrome', {hidden:['edge','immersive','fullscreen'].indexOf(o && o.mode) >= 0}).then(viewport); },
      restoreChrome:function(){ return call('chrome', {hidden:false}).then(viewport); },
      onBack:function(handler){ onBackHandler = handler; },
      setToolbar:function(o){ return fm.ui.setChrome(o || {}); }},
    log:function(){ console.log.apply(console, arguments); },
    reload:function(){ location.reload(); }};
  window.fongmiClient = {mode:'mobile', isLeanback:false, platform:'Android', device:{type:1}};
  window.fongmiBridge = {}; window.fongmi = window.fm = fm;
  if (document.documentElement) document.documentElement.classList.add('fm-native');
})();
""".trimIndent()
    }
}
