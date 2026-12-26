package com.github.tvbox.osc.mobile.ext.gdshua

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * GD刷刷原生播放层（Kimura 2026-12-26 定：刷刷播放改原生，不做黑盖）。
 *
 * 照汇璟 DyPlayer 抄：Media3 ExoPlayer + TextureView，三实例池（上/当前/下），
 * 预载预算 ShortDramaLoadControl（2 秒/4MB 封顶不抢当前），原始比例 fit
 * 不裁切，首帧前封面遮罩盖在播放器上层、onRenderedFirstFrame 才撤——
 * WebView video 的灰底大播放图标占位从根上没了。
 *
 * 形态：原生层在 WebView 下层铺满，HTML 只留信息层（右栏/文案/底栏/抽屉），
 * 滑动偏移由 JS layout() 同步 translationY，画面跟手。JS 经 ShuaNative
 * 桥下发 setItem/play/pause/seek/layout，状态轮询 state()，事件回 JS
 * window.__shuaNativeEvent(type,pos,key)。
 */
internal class ShuaPlayer(
    context: Context,
    val pos: Int,
    private val onEvent: (String, Int, String) -> Unit,
) {
    @Volatile var key: String = ""
        private set
    private var url: String = ""
    private var coverUrl: String = ""
    private var loop: Boolean = false
    private var wantPlay: Boolean = false
    private var prepareStarted: Boolean = false
    private var released: Boolean = false
    @Volatile var firstFrame: Boolean = false
        private set
    @Volatile var error: String = ""
        private set
    @Volatile var videoW: Int = 0
        private set
    @Volatile var videoH: Int = 0
        private set

    val slot: FrameLayout = FrameLayout(context).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
    }
    private val blurView: ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        alpha = 0.45f
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
        if (Build.VERSION.SDK_INT >= 31) {
            setRenderEffect(
                android.graphics.RenderEffect.createBlurEffect(
                    36f, 36f, android.graphics.Shader.TileMode.CLAMP,
                ),
            )
        }
    }
    val textureView: TextureView = TextureView(context).apply {
        isClickable = false
        isFocusable = false
        alpha = 0f
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
    }
    /** 首帧遮罩：封面盖在播放器上层，onRenderedFirstFrame 才撤（照汇璟）。 */
    private val coverView: ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundColor(android.graphics.Color.BLACK)
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
    }

    private val loadControl = xyz.doikki.videoplayer.exo.ShortDramaLoadControl()
    private val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setLoadControl(loadControl)
        .build()

    init {
        slot.addView(blurView)
        slot.addView(textureView)
        slot.addView(coverView)
        exo.repeatMode = Player.REPEAT_MODE_OFF
        exo.playWhenReady = false
        exo.setVideoTextureView(textureView)
        exo.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val rotated = videoSize.unappliedRotationDegrees == 90 ||
                    videoSize.unappliedRotationDegrees == 270
                val w = if (rotated) videoSize.height else videoSize.width
                val h = if (rotated) videoSize.width else videoSize.height
                if (w > 0 && h > 0 && (w != videoW || h != videoH)) {
                    videoW = w
                    videoH = h
                    applyCrop()
                }
            }

            override fun onRenderedFirstFrame() {
                firstFrame = true
                android.util.Log.i("GDShua", "首帧 pos=$pos key=$key 实际分辨率=${videoW}x$videoH")
                refreshCrop()
                coverView.visibility = View.GONE
                onEvent("firstFrame", pos, key)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && wantPlay && !released && !loop) {
                    onEvent("ended", pos, key)
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName
                android.util.Log.e("GDShua", "原生播放错误 pos=$pos ${e.errorCodeName} ${e.message}")
                onEvent("error", pos, key)
            }
        })
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                if (!released) runCatching { exo.setVideoTextureView(textureView) }
                applyCrop()
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                applyCrop()
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (!released) runCatching { exo.clearVideoTextureView(textureView) }
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        textureView.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if (r - l != orr - ol || b - t != ob - ot) applyCrop()
        }
    }

    /** 原地切流（照汇璟 switchTo）：同播放器同 TextureView 换 MediaItem。 */
    fun setItem(newKey: String, newUrl: String, newCover: String, newLoop: Boolean) {
        if (released || newUrl.isEmpty()) return
        if (newKey == key && newUrl == url) {
            loop = newLoop
            exo.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            return
        }
        key = newKey
        url = newUrl
        loop = newLoop
        error = ""
        firstFrame = false
        prepareStarted = true
        videoW = 0
        videoH = 0
        textureView.alpha = 0f
        coverView.visibility = View.VISIBLE
        if (newCover != coverUrl) {
            coverUrl = newCover
            loadCover(newCover)
        }
        runCatching {
            exo.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            exo.setMediaItem(MediaItem.fromUri(newUrl))
            exo.prepare()
            exo.playWhenReady = wantPlay
        }.onFailure {
            error = it.javaClass.simpleName
            onEvent("error", pos, key)
        }
    }

    fun prepare() {
        if (prepareStarted || released || url.isEmpty()) return
        prepareStarted = true
        runCatching {
            exo.setMediaItem(MediaItem.fromUri(url))
            exo.prepare()
        }
    }

    private fun applyState() {
        if (released) return
        runCatching {
            loadControl.setPreloadMode(!wantPlay)
            exo.playWhenReady = wantPlay
        }
    }

    fun setPlaying(play: Boolean) {
        if (wantPlay == play) {
            applyState()
            return
        }
        wantPlay = play
        if (play) {
            prepare()
            if (!released && exo.playbackState == Player.STATE_ENDED) {
                runCatching { exo.seekTo(0) }
            }
        }
        applyState()
    }

    fun seekTo(sec: Double) {
        if (released) return
        runCatching { exo.seekTo((sec * 1000).toLong().coerceAtLeast(0)) }
    }

    // 状态缓存：JS 桥在非主线程读，ExoPlayer 只能主线程访问，主线程定时刷新缓存。
    @Volatile var cachedPosSec: Double = 0.0
        private set
    @Volatile var cachedDurSec: Double = 0.0
        private set
    @Volatile var cachedPlaying: Boolean = false
        private set

    fun refreshStateCache() {
        if (released) return
        cachedPosSec = exo.currentPosition.coerceAtLeast(0) / 1000.0
        cachedDurSec = if (exo.duration <= 0) 0.0 else exo.duration / 1000.0
        cachedPlaying = exo.isPlaying
    }

    /** 原始比例 fit 不裁切（照汇璟 applyCrop）。 */
    private fun applyCrop() {
        val w = textureView.width
        val h = textureView.height
        if (w <= 0 || h <= 0 || videoW <= 0 || videoH <= 0) {
            if (videoW > 0 && videoH > 0) textureView.post { applyCrop() }
            return
        }
        val ratio = (videoW.toFloat() / videoH) / (w.toFloat() / h)
        val sx = if (ratio > 1f) 1f else ratio
        val sy = if (ratio > 1f) 1f / ratio else 1f
        textureView.setTransform(Matrix().apply { setScale(sx, sy, w / 2f, h / 2f) })
        if (textureView.alpha != 1f) textureView.alpha = 1f
    }

    private fun refreshCrop() {
        applyCrop()
        textureView.postDelayed({ applyCrop() }, 120)
        textureView.postDelayed({ applyCrop() }, 350)
    }

    private fun loadCover(cover: String) {
        coverView.setImageDrawable(null)
        blurView.setImageDrawable(null)
        if (cover.isEmpty()) return
        val want = cover
        coverPool.execute {
            val bmp = runCatching {
                val conn = URL(cover).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("Referer", "https://www.douyin.com/")
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@execute
            Handler(Looper.getMainLooper()).post {
                if (!released && coverUrl == want) {
                    coverView.setImageBitmap(bmp)
                    blurView.setImageBitmap(bmp)
                }
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { exo.stop() }
        runCatching { exo.release() }
        (slot.parent as? android.view.ViewGroup)?.removeView(slot)
    }

    companion object {
        private val coverPool = Executors.newFixedThreadPool(2) { r ->
            Thread(r, "gdshua-cover").apply { isDaemon = true }
        }
    }
}

/**
 * JS 桥：HTML 信息层下发播放指令，原生三实例池执行。
 * 所有方法切主线程；state() 同步回 JSON 供 JS 200ms 进度轮询。
 */
internal class ShuaNativeBridge(
    private val context: Context,
    private val container: FrameLayout,
) {
    @Volatile var webView: WebView? = null
    private val main = Handler(Looper.getMainLooper())
    private val players = HashMap<Int, ShuaPlayer>()
    @Volatile private var currentPos: Int = 0
    @Volatile private var dragPx: Float = 0f
    @Volatile private var heightPx: Float = 0f

    @Volatile private var destroyed = false
    private val stateLoop = object : Runnable {
        override fun run() {
            if (destroyed) return
            players.values.forEach { it.refreshStateCache() }
            main.postDelayed(this, 200)
        }
    }

    init {
        // 主线程 200ms 刷新各实例状态缓存，供 JS 进度轮询同步读。
        main.post(stateLoop)
    }

    private fun onEvent(type: String, pos: Int, key: String) {
        main.post {
            webView?.evaluateJavascript(
                "window.__shuaNativeEvent && window.__shuaNativeEvent(" +
                    JSONObject.quote(type) + "," + pos + "," + JSONObject.quote(key) + ")",
                null,
            )
        }
    }

    private fun playerFor(pos: Int): ShuaPlayer {
        players[pos]?.let { return it }
        val p = ShuaPlayer(context, pos, ::onEvent)
        players[pos] = p
        container.addView(p.slot)
        positionSlot(p, animate = false)
        return p
    }

    private fun positionSlot(p: ShuaPlayer, animate: Boolean) {
        val h = if (heightPx > 0) heightPx else container.height.toFloat()
        if (h <= 0) return
        val target = (p.pos - currentPos) * h + dragPx
        p.slot.animate().cancel()
        if (animate) {
            p.slot.animate().translationY(target).setDuration(280)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .start()
        } else {
            p.slot.translationY = target
        }
    }

    /** JS layout() 同步：当前位、拖拽偏移、屏高（CSS px≈dp，桥内乘密度）。 */
    @JavascriptInterface
    fun setLayout(cp: Int, dragCssPx: Double, heightCssPx: Double, animate: Boolean) {
        val density = context.resources.displayMetrics.density
        main.post {
            currentPos = cp
            dragPx = (dragCssPx * density).toFloat()
            heightPx = (heightCssPx * density).toFloat()
            players.values.forEach { positionSlot(it, animate) }
        }
    }

    @JavascriptInterface
    fun setItem(pos: Int, key: String, url: String, cover: String, loop: Boolean) {
        main.post { if (!destroyed) playerFor(pos).setItem(key, url, cover, loop) }
    }

    @JavascriptInterface
    fun setPlaying(pos: Int, play: Boolean) {
        main.post { if (!destroyed) players[pos]?.setPlaying(play) }
    }

    @JavascriptInterface
    fun pauseOthers(cp: Int) {
        main.post {
            players.values.forEach { if (it.pos != cp) it.setPlaying(false) }
        }
    }

    @JavascriptInterface
    fun seek(pos: Int, sec: Double) {
        main.post { players[pos]?.seekTo(sec) }
    }

    /** 只留上/当前/下三实例，其余释放（照汇璟三页池）。 */
    @JavascriptInterface
    fun releaseExcept(cp: Int) {
        main.post {
            val drop = players.keys.filter { kotlin.math.abs(it - cp) > 1 }
            drop.forEach { players.remove(it)?.release() }
        }
    }

    @JavascriptInterface
    fun releaseAll() {
        main.post {
            players.values.forEach { it.release() }
            players.clear()
        }
    }

    /** 同步状态 JSON：{key,pos,dur,firstFrame,error,playing}，无实例回 {}。 */
    @JavascriptInterface
    fun state(pos: Int): String {
        val p = players[pos] ?: return "{}"
        return JSONObject()
            .put("key", p.key)
            .put("pos", p.cachedPosSec)
            .put("dur", p.cachedDurSec)
            .put("firstFrame", p.firstFrame)
            .put("error", p.error)
            .put("playing", p.cachedPlaying)
            .put("videoWidth", p.videoW)
            .put("videoHeight", p.videoH)
            .toString()
    }

    /**
     * 退出彻底停声：同步暂停并释放全部播放器（dispose 在主线程调用）。
     * 旧 destroy() 异步 post，再进新播放器先播、旧声音没停就双声。
     */
    fun destroyNow() {
        destroyed = true
        main.removeCallbacks(stateLoop)
        webView = null
        players.values.forEach {
            it.setPlaying(false)
            it.release()
        }
        players.clear()
    }

    fun destroy() {
        if (Looper.myLooper() == Looper.getMainLooper()) destroyNow()
        else main.post { destroyNow() }
    }
}
