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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.github.tvbox.osc.mobile.ext.zhuiju.data.BlindQuota
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import org.json.JSONArray
import org.json.JSONObject

/**
 * 盲盒电影整块 WebView：CSS/骰子/尺寸原样搬定版效果页
 * (~/workspace/your_files/推荐页效果-心情自动滚.html, Kimura 2026-12-30 22:48 定版),
 * 不再原生 Canvas 近似重画。真数据/次数/观影奖励经桥接原生 BlindQuota,
 * 「就看它」经桥回原生 onOpen。演示重置按钮是效果页专属, 壳子里不带。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun BlindBoxWeb(
    pool: List<Pair<String, RecommendItem>>,
    landscape: Boolean,
    onOpen: (RecommendItem) -> Unit,
) {
    var heightDp by remember { mutableFloatStateOf(if (landscape) 204f else 288f) }
    var appliedLand by remember { mutableStateOf<Boolean?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val bridge = remember {
        object {
            @JavascriptInterface
            fun consume(): Int = BlindQuota.consume()?.left ?: -1

            @JavascriptInterface
            fun left(): Int = BlindQuota.load().left

            @JavascriptInterface
            fun watch(idx: Int) {
                val item = poolRef.getOrNull(idx)?.second ?: return
                mainHandler.post { onOpenRef(item) }
            }

            @JavascriptInterface
            fun height(px: Float) {
                // 只收元素实高且变化>1.5dp 才改, 防高度回报循环抖动
                if (px > 0f) mainHandler.post {
                    if (kotlin.math.abs(px - heightDp) > 1.5f) heightDp = px
                }
            }
        }
    }
    // 桥闭包转发到最新 pool/onOpen, 避免 WebView 保留旧组合数据
    poolRef = pool
    onOpenRef = onOpen

    fun pushData() {
        val view = webView ?: return
        if (!pageReady) return
        val arr = JSONArray()
        pool.forEach { (label, item) ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("label", label)
                    .put("t", item.title)
                    .put("y", item.year.orEmpty())
                    .put("r", (item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 })
                        ?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "")
                    .put("g", item.genreTitle.orEmpty())
                    .put("img", item.fullPosterPath.ifEmpty { item.fullBackdropPath }),
            )
        }
        view.evaluateJavascript(
            "window.setBlindData($arr, ${BlindQuota.load().left}, ${BlindQuota.MAX_PER_DAY})",
            null,
        )
    }

    LaunchedEffect(pool, pageReady, landscape) { pushData() }

    // 回到推荐页刷新次数 (观影奖励/跨零点重置)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) pushData()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
                    // 定版效果页 meta width=device-width initial-scale=1:
                    // CSS px 与 dp 1:1, 红卡/骰子尺寸与效果图一致, 不做宽视口缩放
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
                addJavascriptInterface(bridge, "BlindBridge")
                webViewClient = object : WebViewClient() {
                    // 豆瓣海报防盗链: 无 Referer 418 裂图(紫块), 拦截带豆瓣 Referer 拉图
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: android.webkit.WebResourceRequest,
                    ): android.webkit.WebResourceResponse? {
                        val url = request.url.toString()
                        if (!url.contains("doubanio.com")) return null
                        return try {
                            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                            conn.setRequestProperty("Referer", "https://movie.douban.com/")
                            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                            conn.connectTimeout = 8000
                            conn.readTimeout = 8000
                            if (conn.responseCode !in 200..299) null
                            else android.webkit.WebResourceResponse(
                                conn.contentType?.substringBefore(";") ?: "image/jpeg",
                                null,
                                conn.inputStream,
                            )
                        } catch (_: Exception) {
                            null
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        pageReady = true
                        appliedLand = landscape
                        pushData()
                    }
                }
                webView = this
                loadDataWithBaseURL(
                    "https://blind.local/",
                    blindHtml(landscape),
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        },
        update = { view ->
            if (webView !== view) webView = view
            // 横竖切换只切一次 class 重算高度, 不重建 WebView 不丢结果
            if (pageReady && appliedLand != landscape) {
                appliedLand = landscape
                view.evaluateJavascript("window.setLand($landscape)", null)
            }
        },
        onRelease = { view ->
            view.removeJavascriptInterface("BlindBridge")
            view.destroy()
            if (webView === view) webView = null
        },
    )
}

// 桥转发引用 (单推荐页实例, 主线程写/桥线程读)
@Volatile
private var poolRef: List<Pair<String, RecommendItem>> = emptyList()

@Volatile
private var onOpenRef: (RecommendItem) -> Unit = {}

/** 定版效果页盲盒整块 HTML: CSS 数值逐项照抄, 只换海报为真图 img、数据走桥 */
private fun blindHtml(landscape: Boolean): String = """
<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<style>
*{margin:0;padding:0;box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{background:transparent;overflow:hidden}
body{font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;padding:2px 0 16px}
.poster{position:relative;border-radius:14px;overflow:hidden;color:#fff;background:linear-gradient(160deg,#8a5cf6,#3b2a7a)}
.poster img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;display:block}
.poster .pt{position:absolute;left:10px;right:8px;bottom:9px;font-weight:800;line-height:1.25;text-shadow:0 2px 10px rgba(0,0,0,.55)}
.poster .py{position:absolute;left:10px;top:8px;font-size:10px;font-weight:700;letter-spacing:1px;opacity:.85;text-shadow:0 1px 6px rgba(0,0,0,.6)}
.blind{margin:0 14px;border-radius:22px;padding:30px 18px 16px;color:#fff;position:relative;overflow:hidden;background:linear-gradient(120deg,#7b1e8f 0%,#c21847 42%,#f0342c 72%,#ff7a1a 100%);box-shadow:0 14px 30px rgba(214,40,60,.32)}
.blind::after{content:"";position:absolute;inset:0;pointer-events:none;background:radial-gradient(circle at 88% 0%,rgba(255,255,255,.28),transparent 42%)}
.fan{display:flex;justify-content:center;height:118px;margin-top:4px;position:relative;z-index:1}
.fan .poster{width:74px;height:104px;border-radius:9px;margin:0 -9px;transform-origin:50% 130%;box-shadow:0 10px 22px rgba(60,0,20,.45);border:2px solid rgba(255,255,255,.35)}
.fan .poster .pt{font-size:11px;left:6px;bottom:6px}
.fan .f1{transform:rotate(-17deg) translateY(12px)}
.fan .f2{transform:rotate(-8.5deg) translateY(3px)}
.fan .f3{transform:rotate(0deg);z-index:2}
.fan .f4{transform:rotate(8.5deg) translateY(3px)}
.fan .f5{transform:rotate(17deg) translateY(12px)}
.blind.shuffling .fan .poster{animation:shuffle .16s ease-in-out infinite alternate}
.blind.shuffling .fan .f2{animation-delay:.05s}.blind.shuffling .fan .f3{animation-delay:.1s}
.blind.shuffling .fan .f4{animation-delay:.15s}.blind.shuffling .fan .f5{animation-delay:.2s}
@keyframes shuffle{from{margin-top:0}to{margin-top:-14px}}
.blind-bottom{display:flex;align-items:flex-end;justify-content:space-between;position:relative;z-index:1;margin-top:6px}
.dice{display:flex;align-items:flex-end;gap:14px;padding:10px 4px 8px 8px;perspective:520px}
.die{position:relative;flex:0 0 auto}
.die.big{width:46px;height:46px;--half:23px}
.die.small{width:32px;height:32px;--half:16px;margin-bottom:2px}
.die::after{content:"";position:absolute;left:6%;right:6%;bottom:-9px;height:9px;border-radius:50%;background:rgba(50,0,18,.45);filter:blur(4px)}
.cube{position:absolute;inset:0;transform-style:preserve-3d;transition:transform 1.55s cubic-bezier(.12,.82,.18,1);will-change:transform}
.cube .face{position:absolute;inset:0;border-radius:17%;backface-visibility:hidden;border:1px solid rgba(120,90,110,.28);box-shadow:inset 0 0 0 2px rgba(255,255,255,.65),inset -6px -8px 14px rgba(90,60,90,.18),inset 5px 6px 12px rgba(255,255,255,.9)}
.cube .f-front{transform:rotateY(0deg) translateZ(var(--half));background:linear-gradient(145deg,#ffffff,#f1eef2)}
.cube .f-back{transform:rotateY(180deg) translateZ(var(--half));background:linear-gradient(145deg,#e6e2ea,#cfc9d6)}
.cube .f-right{transform:rotateY(90deg) translateZ(var(--half));background:linear-gradient(145deg,#ece8f0,#d4cedd)}
.cube .f-left{transform:rotateY(-90deg) translateZ(var(--half));background:linear-gradient(145deg,#ddd7e4,#c2baca)}
.cube .f-top{transform:rotateX(90deg) translateZ(var(--half));background:linear-gradient(145deg,#ffffff,#e9e4ee)}
.cube .f-bottom{transform:rotateX(-90deg) translateZ(var(--half));background:linear-gradient(145deg,#d8d2df,#bdb4c8)}
.cube .face i{position:absolute;width:19%;aspect-ratio:1;border-radius:50%;background:radial-gradient(circle at 35% 30%,#ff6b7d,#c8102e 62%,#8f0a20);box-shadow:inset 0 2px 3px rgba(0,0,0,.35),0 1px 1px rgba(255,255,255,.7);transform:translate(-50%,-50%)}
.cube .face[data-v="1"] i{width:30%}
.blind-info{text-align:right}
.blind-info h2{font-size:25px;font-weight:900;letter-spacing:2px;text-shadow:0 2px 12px rgba(90,0,30,.4)}
.blind-info p{font-size:12px;opacity:.92;margin:3px 0 10px}
.open-btn{background:#fff;color:#d81f3c;border:0;border-radius:999px;font-size:14px;font-weight:800;padding:0 20px;min-height:38px;cursor:pointer;box-shadow:0 8px 18px rgba(90,0,30,.35);font-family:inherit}
.open-btn:active{transform:scale(.96)}
.open-btn:disabled{opacity:.55;cursor:default;box-shadow:none}
.open-btn:disabled:active{transform:none}
.blind-quota{font-size:11.5px;opacity:.92;margin-top:8px}
.blind-result{display:none;position:relative;z-index:1;margin-top:16px;background:rgba(255,255,255,.16);border:1px solid rgba(255,255,255,.35);border-radius:16px;padding:12px}
.blind-result.show{display:flex;gap:13px;align-items:center;animation:flipIn .55s cubic-bezier(.2,1.4,.4,1)}
@keyframes flipIn{from{transform:perspective(700px) rotateY(88deg) scale(.9);opacity:0}to{transform:perspective(700px) rotateY(0) scale(1);opacity:1}}
.blind-result .poster{width:58px;height:82px;border-radius:9px;flex:0 0 auto}
.blind-result .poster .pt{font-size:10px;left:5px;bottom:5px}
.blind-result .rt{font-size:18px;font-weight:800}
.blind-result .rs{font-size:12.5px;opacity:.94;margin-top:4px;line-height:1.55}
.blind-result .rs b{color:#ffd76a}
.blind-tag{display:inline-block;background:rgba(255,215,106,.92);color:#7a2b00;font-size:10.5px;font-weight:800;border-radius:999px;padding:2px 8px;margin-left:7px;vertical-align:2px}
.watch-btn{margin-left:auto;flex:0 0 auto;background:#fff;color:#d81f3c;border:0;border-radius:999px;font-size:13px;font-weight:800;padding:0 15px;min-height:38px;cursor:pointer;font-family:inherit}
/* 横屏适配: 扇形与信息左右排, 竖屏照定版不变; body.land 旋转时切 */
body.land .blind{display:flex;flex-wrap:wrap;align-items:center}
body.land .fan{flex:1 1 46%}
body.land .blind-bottom{flex:1 1 46%;margin-top:0}
body.land .blind-result{flex:1 1 100%}
</style></head>
<body class="${if (landscape) "land" else ""}">
<div class="blind" id="blind">
  <div class="fan" id="fan"></div>
  <div class="blind-bottom">
    <div class="dice" aria-hidden="true">
      <div class="die big" id="dieBig"></div>
      <div class="die small" id="dieSmall"></div>
    </div>
    <div class="blind-info">
      <h2>盲盒电影</h2>
      <p>未知的下一部，是命运的安排</p>
      <button class="open-btn" id="openBtn" disabled>加载中…</button>
      <div class="blind-quota" id="blindQuota"></div>
    </div>
  </div>
  <div class="blind-result" id="blindResult"></div>
</div>
<script>
var ${'$'}=function(id){return document.getElementById(id);};
function esc(s){return String(s||'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/"/g,'&quot;');}
function poster(it,cls){
  return '<div class="poster '+(cls||'')+'">'+(it.img?'<img src="'+esc(it.img)+'" alt="">':'')
    +'<span class="py">'+esc(it.y)+'</span><span class="pt">'+esc(it.t)+'</span></div>';
}
var PIP={1:[[50,50]],2:[[28,28],[72,72]],3:[[26,26],[50,50],[74,74]],4:[[28,28],[72,28],[28,72],[72,72]],5:[[26,26],[74,26],[50,50],[26,74],[74,74]],6:[[28,24],[72,24],[28,50],[72,50],[28,76],[72,76]]};
var FACE_POS=[[1,'front'],[6,'back'],[3,'right'],[4,'left'],[5,'top'],[2,'bottom']];
var FACE_ROT={1:[0,0],6:[0,180],3:[0,-90],4:[0,90],5:[-90,0],2:[90,0]};
function buildDie(el,face,tiltX,tiltY){
  el.innerHTML='<div class="cube">'+FACE_POS.map(function(fp){
    return '<div class="face f-'+fp[1]+'" data-v="'+fp[0]+'">'+PIP[fp[0]].map(function(pt){
      return '<i style="left:'+pt[0]+'%;top:'+pt[1]+'%"></i>';}).join('')+'</div>';
  }).join('')+'</div>';
  el.dataset.face=face;el.dataset.rx=FACE_ROT[face][0]+(tiltX||0);el.dataset.ry=FACE_ROT[face][1]+(tiltY||0);
  applyDie(el,false);
}
function applyDie(el,animate){
  var cube=el.querySelector('.cube');
  if(!animate)cube.style.transition='none';
  cube.style.transform='rotateX('+(+el.dataset.rx)+'deg) rotateY('+(+el.dataset.ry)+'deg)';
  if(!animate)requestAnimationFrame(function(){cube.style.transition='';});
}
function rollDie(el,face,spinX,spinY){
  var curX=+el.dataset.rx,curY=+el.dataset.ry,tgt=FACE_ROT[face];
  var nx=tgt[0]+360*Math.ceil((curX+360*spinX-tgt[0])/360);
  var ny=tgt[1]+360*Math.ceil((curY+360*spinY-tgt[1])/360);
  el.dataset.rx=nx;el.dataset.ry=ny;el.dataset.face=face;
  applyDie(el,true);
  el.animate([{transform:'translateY(0)'},{transform:'translateY(-26px)',offset:.28},{transform:'translateY(0)',offset:.52},{transform:'translateY(-13px)',offset:.72},{transform:'translateY(0)',offset:.88},{transform:'translateY(-4px)',offset:.95},{transform:'translateY(0)'}],{duration:1550,easing:'ease-out'});
}
function rollFace(){return 1+Math.floor(Math.random()*6);}
buildDie(${'$'}('dieBig'),5,-11,-15);buildDie(${'$'}('dieSmall'),2,-14,18);

var blindPool=[],blindLeft=0,blindMax=5,blindOpened=false,blindBusy=false,lastPick=-1;
var lastH=0;
function reportHeight(){
  /* 量卡片元素实高+body上下padding, 不用 body.scrollHeight
     (它随 WebView 视口高变, 回报改高再触发回报=横屏抖动循环) */
  var h=document.getElementById('blind').offsetHeight+18;
  if(Math.abs(h-lastH)>1){lastH=h;if(window.BlindBridge)BlindBridge.height(h);}
}
window.setLand=function(l){document.body.classList.toggle('land',!!l);reportHeight();};
new ResizeObserver(reportHeight).observe(document.getElementById('blind'));
function renderQuota(){
  var q=${'$'}('blindQuota'),btn=${'$'}('openBtn');
  q.textContent=blindLeft>blindMax?('今日剩余 '+blindLeft+' 次（含观影奖励）')
    :('今日剩余 '+blindLeft+'/'+blindMax+' 次');
  if(blindBusy)return;
  if(!blindPool.length){btn.disabled=true;btn.textContent='加载中…';}
  else if(blindLeft<=0){btn.disabled=true;btn.textContent='今日次数已用完，明天再来';}
  else{btn.disabled=false;btn.innerHTML=blindOpened?'↻&nbsp; 再开一次':'▶&nbsp; 开启未知';}
}
window.setBlindData=function(pool,left,max){
  blindPool=pool||[];blindLeft=left;blindMax=max||5;
  if(blindPool.length&&!blindOpened){
    var fan=blindPool.slice().sort(function(){return Math.random()-.5;}).slice(0,5);
    ${'$'}('fan').innerHTML=fan.map(function(it,i){return poster(it,'f'+(i+1));}).join('');
  }
  renderQuota();reportHeight();
};
/* 跨零点: 30 秒查一次原生次数, 日期变原生自动重置 5 次 */
setInterval(function(){
  if(window.BlindBridge&&!blindBusy){blindLeft=BlindBridge.left();renderQuota();}
},30000);
${'$'}('openBtn').addEventListener('click',function(){
  if(blindBusy||!blindPool.length)return;
  var left=window.BlindBridge?BlindBridge.consume():-1;
  if(left<0){blindLeft=0;renderQuota();return;}
  blindLeft=left;blindBusy=true;
  var btn=${'$'}('openBtn'),box=${'$'}('blind'),res=${'$'}('blindResult');
  btn.disabled=true;btn.textContent='命运转动中…';
  res.classList.remove('show');res.innerHTML='';reportHeight();
  box.classList.add('shuffling');
  var d1=rollFace(),d2=rollFace();
  rollDie(${'$'}('dieBig'),d1,3,2);
  rollDie(${'$'}('dieSmall'),d2,2,3);
  var fan=${'$'}('fan').children,ticks=0;
  var iv=setInterval(function(){
    for(var i=0;i<fan.length;i++){
      var it=blindPool[Math.floor(Math.random()*blindPool.length)];
      fan[i].outerHTML=poster(it,'f'+(i+1));
    }
    if(++ticks>=12){
      clearInterval(iv);
      box.classList.remove('shuffling');
      var idx;do{idx=Math.floor(Math.random()*blindPool.length);}while(blindPool.length>1&&idx===lastPick);
      lastPick=idx;var pick=blindPool[idx];blindOpened=true;
      var meta=[pick.r?('<b>★ '+esc(pick.r)+'</b>'):'',esc(pick.y),esc(pick.g)].filter(Boolean).join(' · ');
      res.innerHTML=poster(pick)+'<div><div class="rt">'+esc(pick.t)
        +(pick.label?'<span class="blind-tag">'+esc(pick.label)+'</span>':'')+'</div>'
        +'<div class="rs">'+meta+'<br>🎲 '+d1+' + '+d2+' = '+(d1+d2)+' 点，命运挑的，就它了</div></div>'
        +'<button class="watch-btn" id="watchBtn">就看它</button>';
      res.classList.add('show');
      ${'$'}('watchBtn').addEventListener('click',function(){
        if(window.BlindBridge)BlindBridge.watch(idx);
      });
      blindBusy=false;renderQuota();reportHeight();
    }
  },118);
});
reportHeight();
</script></body></html>
""".trimIndent()
