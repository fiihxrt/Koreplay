package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import org.json.JSONArray
import org.json.JSONObject

/**
 * 心情选影整块 WebView: CSS/标签宽/75-85 秒慢滚/触摸暂停/默认不展开
 * 原样搬定版效果页 (Kimura 2026-12-30 23:23 确认, 照盲盒整块搬法),
 * 不再原生 Row 近似 (原生轨道没 width:max-content 等价把标签挤成窄条)。
 * 点标签经桥回原生 loadMood, 真数据海报经桥注入展开, 点海报回原生 onOpen。
 * 横屏 landscape 单排慢滚, 竖屏照定版两排反向。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MoodWeb(
    moodItems: Map<String, List<RecommendItem>>,
    landscape: Boolean,
    onSelectMood: (String) -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    var heightDp by remember { mutableFloatStateOf(if (landscape) 150f else 190f) }
    var appliedLand by remember { mutableStateOf<Boolean?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val bridge = remember {
        object {
            @JavascriptInterface
            fun pick(name: String) {
                mainHandler.post { moodPickRef(name) }
            }

            @JavascriptInterface
            fun open(id: String) {
                val item = moodItemsRef.values.flatten().firstOrNull { it.id == id } ?: return
                mainHandler.post { moodOpenRef(item) }
            }

            @JavascriptInterface
            fun height(px: Float) {
                if (px > 0f) mainHandler.post {
                    if (kotlin.math.abs(px - heightDp) > 1.5f) heightDp = px
                }
            }
        }
    }
    moodItemsRef = moodItems
    moodPickRef = onSelectMood
    moodOpenRef = onOpen

    fun pushData() {
        val view = webView ?: return
        if (!pageReady) return
        val root = JSONObject()
        moodItems.forEach { (name, items) ->
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("t", item.title)
                        .put("y", item.year.orEmpty())
                        .put("r", (item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 })
                            ?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "")
                        .put("img", item.fullPosterPath.ifEmpty { item.fullBackdropPath }),
                )
            }
            root.put(name, arr)
        }
        view.evaluateJavascript("window.setMoodData($root)", null)
    }

    LaunchedEffect(moodItems, pageReady, landscape) { pushData() }

    AndroidView(
        modifier = Modifier.fillMaxWidth().height(heightDp.dp),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = WebView.OVER_SCROLL_NEVER
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    useWideViewPort = false
                    loadWithOverviewMode = false
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    textZoom = 100
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    setDefaultTextEncodingName("utf-8")
                }
                addJavascriptInterface(bridge, "MoodBridge")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        pageReady = true
                        appliedLand = landscape
                        pushData()
                    }
                }
                webView = this
                loadDataWithBaseURL(
                    "https://mood.local/",
                    moodHtml(landscape),
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        },
        update = { view ->
            if (webView !== view) webView = view
            if (pageReady && appliedLand != landscape) {
                appliedLand = landscape
                view.evaluateJavascript("window.setLand($landscape)", null)
            }
        },
        onRelease = { view ->
            view.removeJavascriptInterface("MoodBridge")
            view.destroy()
            if (webView === view) webView = null
        },
    )
}

@Volatile
private var moodItemsRef: Map<String, List<RecommendItem>> = emptyMap()

@Volatile
private var moodPickRef: (String) -> Unit = {}

@Volatile
private var moodOpenRef: (RecommendItem) -> Unit = {}

/** 定版效果页心情整块 HTML: CSS/JS 数值逐项照抄, 海报换真图 img、数据走桥 */
private fun moodHtml(landscape: Boolean): String = """
<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<style>
:root{color-scheme:light;--bg:#eef0f4;--ink:#14161a;--sub:#7a7f8a;--gold:#f5a623}
*{margin:0;padding:0;box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{background:transparent}
body{font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;color:var(--ink)}
section{margin-top:26px}
.sec-head{display:flex;align-items:baseline;justify-content:space-between;padding:0 18px}
.sec-head h2{font-size:22px;font-weight:800;letter-spacing:.5px}
.sec-sub{padding:3px 18px 0;font-size:12px;color:var(--sub)}
.row{display:flex;gap:12px;overflow-x:auto;padding:14px 18px 6px;scrollbar-width:none;scroll-snap-type:x proximity;scroll-padding-left:18px}
.row::-webkit-scrollbar{display:none}
.row>*{flex:0 0 auto;scroll-snap-align:start}
.poster{position:relative;border-radius:14px;overflow:hidden;color:#fff;background:#d8dbe2}
.poster img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}
.mood-tags{display:flex;flex-direction:column;gap:9px;overflow:hidden;padding:14px 0 4px;-webkit-mask-image:linear-gradient(90deg,transparent,#000 18px,#000 calc(100% - 18px),transparent);mask-image:linear-gradient(90deg,transparent,#000 18px,#000 calc(100% - 18px),transparent)}
.mood-line{display:flex;gap:0;width:max-content;will-change:transform;animation:moodScroll 75s linear infinite}
.mood-line.rev{animation:moodScrollRev 85s linear infinite}
.mood-tags.paused .mood-line{animation-play-state:paused}
.mood-line .tag{margin-right:9px;flex:0 0 auto}
@keyframes moodScroll{from{transform:translateX(18px)}to{transform:translateX(calc(-50% + 18px))}}
@keyframes moodScrollRev{from{transform:translateX(calc(-50% + 18px))}to{transform:translateX(18px)}}
.tag{border:0;border-radius:13px;color:#fff;font-size:14px;font-weight:700;min-height:42px;padding:0 24px;cursor:pointer;transition:transform .15s,box-shadow .15s;font-family:inherit}
.tag:active{transform:scale(.94)}
.tag.on{box-shadow:0 0 0 2.5px var(--bg),0 0 0 5px var(--ink);transform:scale(1.04)}
.mood-note{display:none;padding:10px 18px 0;font-size:13px;color:var(--sub)}
.mood-note.show{display:block}
.mood-note b{color:var(--ink)}
#moodRow{display:none}
#moodRow.show{display:flex}
.mood-row .item{width:104px;cursor:pointer}
.mood-row .poster{width:104px;height:146px}
.meta{margin-top:8px}
.meta .t{font-size:14px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.meta .s{font-size:12px;color:var(--sub);margin-top:2px}
.meta .s b{color:var(--gold);font-weight:700}
.swap .item{animation:pop .4s ease both}
@keyframes pop{from{opacity:0;transform:translateY(14px) scale(.94)}to{opacity:1;transform:none}}
</style></head><body>
<section id="moodSec">
<div class="sec-head"><h2>心情选影</h2></div>
<p class="sec-sub">以心情为引，寻一部共鸣</p>
<div class="mood-tags" id="moodTags"></div>
<p class="mood-note" id="moodNote"></p>
<div class="row mood-row" id="moodRow"></div>
</section>
<script>
var moods=[
 {name:'emo',c:'linear-gradient(120deg,#7c6cf0,#9b7ff2)'},
 {name:'深夜',c:'linear-gradient(120deg,#23262f,#3d4152)'},
 {name:'运动',c:'linear-gradient(120deg,#2fbf71,#57d98d)'},
 {name:'专注',c:'linear-gradient(120deg,#37b6e8,#6fd3f2)'},
 {name:'治愈',c:'linear-gradient(120deg,#f2a65a,#f7c873)'},
 {name:'热血',c:'linear-gradient(120deg,#f0442e,#ff7a45)'},
 {name:'清晨',c:'linear-gradient(120deg,#f5c518,#ffd94d)'},
 {name:'雨天',c:'linear-gradient(120deg,#4aa8e0,#7cc7ee)'},
 {name:'派对',c:'linear-gradient(120deg,#ec2e8c,#ff5fa8)'},
 {name:'下饭',c:'linear-gradient(120deg,#8a5cf6,#b07ff2)'}];
var moodFilms={},currentMood=null;
function esc(s){return String(s==null?'':s).replace(/[&<>"']/g,function(c){return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c];});}
function tagBtn(m){return '<button class="tag" data-mood="'+m.name+'" style="background:'+m.c+'">'+m.name+'</button>';}
function moodLine(list,rev){var half='';for(var i=0;i<3;i++)half+=list.map(tagBtn).join('');return '<div class="mood-line'+(rev?' rev':'')+'">'+half+half+'</div>';}
var LANDSCAPE=${if (landscape) "true" else "false"};
function buildTags(){
 document.getElementById('moodTags').innerHTML=LANDSCAPE?moodLine(moods,false):moodLine(moods.slice(0,5),false)+moodLine(moods.slice(5),true);
 document.querySelectorAll('.tag').forEach(function(b){
  b.classList.toggle('on',b.dataset.mood===currentMood);
  b.addEventListener('click',function(){pickMood(b.dataset.mood);});
 });
}
buildTags();
window.setLand=function(l){if(LANDSCAPE===!!l)return;LANDSCAPE=!!l;buildTags();reportHeight();};
(function(){var box=document.getElementById('moodTags'),timer=null;
 function pause(){clearTimeout(timer);box.classList.add('paused');}
 function resume(){clearTimeout(timer);timer=setTimeout(function(){box.classList.remove('paused');},350);}
 box.addEventListener('touchstart',pause,{passive:true});
 box.addEventListener('touchend',resume,{passive:true});
 box.addEventListener('touchcancel',resume,{passive:true});
 box.addEventListener('pointerdown',pause);
 box.addEventListener('pointerup',resume);
 box.addEventListener('pointercancel',resume);
})();
var lastH=0;
function reportHeight(){
 /* 量 section 实高+上边距, 不用 body.scrollHeight 防高度回报循环抖动 */
 var h=document.getElementById('moodSec').offsetHeight+26;
 if(Math.abs(h-lastH)>1){lastH=h;if(window.MoodBridge)MoodBridge.height(h);}
}
function renderMood(){
 var note=document.getElementById('moodNote'),row=document.getElementById('moodRow');
 if(!currentMood){note.className='mood-note';row.className='row mood-row';row.innerHTML='';reportHeight();return;}
 var films=moodFilms[currentMood];
 if(!films){note.innerHTML='正在为你挑…';note.className='mood-note show';row.className='row mood-row';row.innerHTML='';reportHeight();return;}
 note.innerHTML='<b>'+esc(currentMood)+'</b> 的时候，为你挑了 '+films.length+' 部';
 note.className='mood-note show';
 row.innerHTML=films.map(function(it){
  return '<div class="item" data-id="'+esc(it.id)+'"><div class="poster">'+(it.img?'<img src="'+esc(it.img)+'" referrerpolicy="no-referrer">':'')+'</div>'+
   '<div class="meta"><div class="t">'+esc(it.t)+'</div><div class="s">'+esc(it.y)+(it.r?' · <b>★ '+esc(it.r)+'</b>':'')+'</div></div></div>';
 }).join('');
 row.className='row mood-row show swap';row.scrollLeft=0;
 row.querySelectorAll('.item').forEach(function(el){el.addEventListener('click',function(){if(window.MoodBridge)MoodBridge.open(el.dataset.id);});});
 reportHeight();
}
function pickMood(name){
 currentMood=(currentMood===name)?null:name;
 document.querySelectorAll('.tag').forEach(function(b){b.classList.toggle('on',b.dataset.mood===currentMood);});
 if(currentMood&&window.MoodBridge)MoodBridge.pick(currentMood);
 renderMood();
}
window.setMoodData=function(data){moodFilms=data||{};renderMood();};
new ResizeObserver(reportHeight).observe(document.getElementById('moodSec'));
reportHeight();
</script></body></html>
""".trimIndent()
