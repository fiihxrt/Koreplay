package com.github.tvbox.osc.mobile.ext.gdmusic

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

enum class PlayMode(val label: String) { ORDER("顺序"), LOOP("单曲循环"), SHUFFLE("随机") }

/** 本地资料库：收藏 / 最近播放 / 听歌统计 / 设置，SharedPreferences 存 JSON */
object MusicStore {
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) prefs = context.getSharedPreferences("gdmusic", Context.MODE_PRIVATE)
    }

    private fun loadSongs(key: String): MutableList<Song> {
        val raw = prefs?.getString(key, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { Song.fromJson(arr.getJSONObject(it)) }
    }

    private fun saveSongs(key: String, songs: List<Song>) {
        val arr = JSONArray()
        songs.forEach { arr.put(it.toJson()) }
        prefs?.edit()?.putString(key, arr.toString())?.apply()
    }

    val favorites = mutableStateListOf<Song>()
    val history = mutableStateListOf<Song>()
    var totalPlays by mutableStateOf(0)
    var totalSeconds by mutableStateOf(0L)
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        favorites.addAll(loadSongs("favorites"))
        history.addAll(loadSongs("history"))
        totalPlays = prefs?.getInt("totalPlays", 0) ?: 0
        totalSeconds = prefs?.getLong("totalSeconds", 0) ?: 0
    }

    fun isFavorite(song: Song): Boolean = favorites.any { it.key == song.key }

    fun toggleFavorite(song: Song) {
        if (isFavorite(song)) favorites.removeAll { it.key == song.key } else favorites.add(0, song)
        saveSongs("favorites", favorites)
    }

    fun recordPlay(song: Song) {
        history.removeAll { it.key == song.key }
        history.add(0, song)
        while (history.size > 100) history.removeAt(history.lastIndex)
        saveSongs("history", history)
        totalPlays += 1
        prefs?.edit()?.putInt("totalPlays", totalPlays)?.apply()
    }

    fun addSeconds(sec: Long) {
        totalSeconds += sec
        prefs?.edit()?.putLong("totalSeconds", totalSeconds)?.apply()
    }

    fun getString(key: String, def: String): String = prefs?.getString(key, def) ?: def
    fun putString(key: String, value: String) { prefs?.edit()?.putString(key, value)?.apply() }
    fun getBoolean(key: String, def: Boolean): Boolean = prefs?.getBoolean(key, def) ?: def
    fun putBoolean(key: String, value: Boolean) { prefs?.edit()?.putBoolean(key, value)?.apply() }
}

/** 原生播放器：MediaPlayer + 队列 + 模式 + 进度 */
object MusicPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var listenedSec = 0L
    // 播放代次：切歌后旧歌的异步取链/播放器回调一律作废，不能把错误写到新歌上
    private var playGeneration = 0

    val queue = mutableStateListOf<Song>()
    var currentIndex by mutableStateOf(-1)
    var playing by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var positionMs by mutableStateOf(0L)
    var durationMs by mutableStateOf(0L)
    var mode by mutableStateOf(PlayMode.ORDER)
    var error by mutableStateOf<String?>(null)
    var lyrics by mutableStateOf<List<LyricLine>>(emptyList())

    val current: Song? get() = queue.getOrNull(currentIndex)

    fun playList(songs: List<Song>, index: Int) {
        if (songs.isEmpty()) return
        queue.clear(); queue.addAll(songs)
        playAt(index)
    }

    fun playAt(index: Int) {
        val song = queue.getOrNull(index) ?: return
        val generation = ++playGeneration
        currentIndex = index
        error = null
        loading = true
        playing = false
        positionMs = 0
        durationMs = song.durationMs
        lyrics = emptyList()
        listenedSec = 0
        scope.launch {
            val url = MusicApi.playUrl(song)
            if (generation != playGeneration || current?.key != song.key) return@launch
            if (url.isNullOrEmpty()) {
                loading = false
                error = "这首在${song.platform.label}拿不到整曲，换个平台试试"
                return@launch
            }
            error = null
            startPlayer(url, song, generation)
        }
        scope.launch {
            val lines = MusicApi.lyric(song)
            if (generation == playGeneration && current?.key == song.key) lyrics = lines
        }
    }

    private fun startPlayer(url: String, song: Song, generation: Int) {
        runCatching {
            player?.release()
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            mp.setDataSource(url)
            mp.setOnPreparedListener {
                if (generation != playGeneration) return@setOnPreparedListener
                loading = false
                error = null
                durationMs = it.duration.toLong().coerceAtLeast(0)
                it.start()
                playing = true
                error = null
                MusicStore.recordPlay(song)
                startTicker()
            }
            mp.setOnCompletionListener {
                if (generation != playGeneration) return@setOnCompletionListener
                flushListened()
                when (mode) {
                    PlayMode.LOOP -> playAt(currentIndex)
                    PlayMode.SHUFFLE -> if (queue.size > 1) {
                        var next = currentIndex
                        while (next == currentIndex) next = queue.indices.random()
                        playAt(next)
                    } else playAt(0)
                    PlayMode.ORDER -> if (currentIndex < queue.lastIndex) playAt(currentIndex + 1)
                    else { playing = false; positionMs = 0 }
                }
            }
            mp.setOnErrorListener { p, _, _ ->
                if (generation != playGeneration) return@setOnErrorListener true
                // 已在出声时来的瞬时错误不算失败，别让红字残留在正在播的歌上
                if (runCatching { p.isPlaying }.getOrDefault(false)) {
                    error = null
                    return@setOnErrorListener true
                }
                loading = false; playing = false
                error = "播放失败，换个平台试试"
                true
            }
            player = mp
            mp.prepareAsync()
        }.onFailure {
            if (generation != playGeneration) return@onFailure
            loading = false
            error = "播放失败：${it.message ?: "未知错误"}"
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            var lastSec = -1L
            while (true) {
                val mp = player ?: break
                runCatching {
                    if (mp.isPlaying && error != null) error = null
                    positionMs = mp.currentPosition.toLong()
                    if (mp.duration > 0) durationMs = mp.duration.toLong()
                    val sec = positionMs / 1000
                    if (playing && sec != lastSec) { lastSec = sec; listenedSec += 1 }
                }
                delay(500)
            }
        }
    }

    private fun flushListened() {
        if (listenedSec > 0) MusicStore.addSeconds(listenedSec)
        listenedSec = 0
    }

    fun toggle() {
        val mp = player ?: return
        if (playing) { mp.pause(); playing = false; flushListened() }
        else { mp.start(); playing = true; error = null }
    }

    fun next() { if (queue.isNotEmpty()) playAt((currentIndex + 1) % queue.size) }
    fun prev() { if (queue.isNotEmpty()) playAt((currentIndex - 1 + queue.size) % queue.size) }

    fun seekTo(ms: Long) {
        runCatching { player?.seekTo(ms.toInt()) }
        positionMs = ms
    }

    fun cycleMode() {
        mode = when (mode) {
            PlayMode.ORDER -> PlayMode.LOOP
            PlayMode.LOOP -> PlayMode.SHUFFLE
            PlayMode.SHUFFLE -> PlayMode.ORDER
        }
    }
}
