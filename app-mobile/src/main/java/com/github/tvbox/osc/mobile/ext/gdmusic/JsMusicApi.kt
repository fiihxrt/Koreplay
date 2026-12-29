package com.github.tvbox.osc.mobile.ext.gdmusic

import com.github.tvbox.osc.mobile.extension.PluginSpiderBridge
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * [音] 站源数据层：走本体 PluginSpiderBridge 统一通道
 * （当前接口 Py/猫源/在线/t4 都支持，不写死端口）。
 * detail 集=歌曲（vod_play_from/vod_play_url 按 $$$ 分线路、
 * # 分集、歌名$集id）；play 取音频直链（字符串或标签/地址交错数组，
 * 交错数组即音质档），拿不到明确报错不假播放。
 * 音乐不进特殊源归类页签，[音] 点条目经 gdmusic_pending 直达这里。
 */
object JsMusicApi {

    data class JsLine(val flag: String, val songs: List<Pair<String, String>>)

    data class JsAlbum(
        val title: String, val cover: String, val artist: String,
        val intro: String, val lines: List<JsLine>,
    )

    // 详情缓存 10 分钟 + 在途去重：直达时 index 下发就并行预取，
    // JS 来要时多半已热；重复进同一歌单秒出，不再等站源。
    private val detailCache = ConcurrentHashMap<String, Pair<Long, JsAlbum>>()
    private val detailLocks = ConcurrentHashMap<String, Any>()
    private val prefetchPool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "gdmusic-prefetch").apply { isDaemon = true }
    }

    fun prefetchDetail(sourceKey: String, vodId: String) {
        if (sourceKey.isEmpty() || vodId.isEmpty()) return
        prefetchPool.execute { runCatching { detail(sourceKey, vodId) } }
    }

    fun detail(sourceKey: String, vodId: String): JsAlbum {
        val cacheKey = "$sourceKey|$vodId"
        detailCache[cacheKey]?.let { (at, album) ->
            if (System.currentTimeMillis() - at < 10 * 60_000L) return album
        }
        val lock = detailLocks.getOrPut(cacheKey) { Any() }
        synchronized(lock) {
            detailCache[cacheKey]?.let { (at, album) ->
                if (System.currentTimeMillis() - at < 10 * 60_000L) return album
            }
            val album = detailUncached(sourceKey, vodId)
            detailCache[cacheKey] = System.currentTimeMillis() to album
            return album
        }
    }

    private fun detailUncached(sourceKey: String, vodId: String): JsAlbum {
        val json = PluginSpiderBridge.call(
            sourceKey, "detail", JSONObject().put("id", vodId),
        )
        val vod = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val title = vod.optString("vod_name")
        if (title.isEmpty()) throw IllegalStateException("音乐源详情无标题")
        val flags = vod.optString("vod_play_from").split("$$$")
        val rawLines = vod.optString("vod_play_url").split("$$$")
        val lines = rawLines.mapIndexedNotNull { i, raw ->
            val flag = flags.getOrElse(i) { "" }.trim()
            val songs = raw.split('#').mapNotNull { part ->
                val entry = part.trim()
                if (entry.isEmpty()) return@mapNotNull null
                val sep = entry.indexOf('$')
                val name = if (sep >= 0) entry.substring(0, sep).trim() else ""
                val epId = if (sep >= 0) entry.substring(sep + 1).trim() else entry
                if (epId.isEmpty()) null
                else (flag + "\u0001" + epId) to name.ifEmpty { title }
            }
            if (songs.isEmpty()) null else JsLine(flag, songs)
        }
        if (lines.isEmpty()) throw IllegalStateException("音乐源详情无歌曲")
        return JsAlbum(
            title = title,
            cover = PluginSpiderBridge.absUrl(sourceKey, vod.optString("vod_pic")),
            artist = vod.optString("vod_actor").ifEmpty { vod.optString("vod_director") },
            intro = vod.optString("vod_content"),
            lines = lines,
        )
    }

    data class JsQuality(val label: String, val url: String)

    data class JsPlay(
        val url: String, val lyric: String,
        val headers: Map<String, String>, val qualities: List<JsQuality>,
    )

    fun play(sourceKey: String, songId: String): JsPlay {
        val flag = songId.substringBefore("\u0001", "")
        val epId = songId.substringAfter("\u0001", songId)
        val json = PluginSpiderBridge.call(
            sourceKey, "play", JSONObject().put("flag", flag).put("id", epId),
        )
        val lyric = json.optString("lrc").ifEmpty { json.optString("lyric") }
        // gymusic 真音频在 extra.audio / urls[0].audioUrl，url 是海报 HLS 不能喂 audio
        val extraAudio = json.optJSONObject("extra")?.optString("audio")?.trim().orEmpty()
        val urlsAudio = json.optJSONArray("urls")?.optJSONObject(0)
            ?.optString("audioUrl")?.trim().orEmpty()
        if (extraAudio.isNotEmpty() || urlsAudio.isNotEmpty()) {
            val u = extraAudio.ifEmpty { urlsAudio }
            val abs = PluginSpiderBridge.absUrl(sourceKey, u).ifEmpty { u }
            return JsPlay(abs, lyric, emptyMap(), listOf(JsQuality("原音", abs)))
        }
        if (json.optInt("parse", 0) == 1) {
            throw IllegalStateException("该源 play 只返回网页地址、需嗅探，GD音乐无法直接播放")
        }
        val qualities = mutableListOf<JsQuality>()
        when (val urlNode = json.opt("url")) {
            is JSONArray -> {
                var i = 0
                while (i < urlNode.length()) {
                    val a = urlNode.optString(i).trim()
                    val b = urlNode.optString(i + 1).trim()
                    when {
                        // 标签/地址交错：["无损", "http..", "高品", "http.."]
                        a.isNotEmpty() && !a.startsWith("http") && !a.startsWith("/") &&
                            (b.startsWith("http") || b.startsWith("/")) -> {
                            val abs = PluginSpiderBridge.absUrl(sourceKey, b).ifEmpty { b }
                            qualities.add(JsQuality(a, abs)); i += 2
                        }
                        a.startsWith("http") || a.startsWith("/") -> {
                            val abs = PluginSpiderBridge.absUrl(sourceKey, a).ifEmpty { a }
                            qualities.add(JsQuality("原音", abs)); i += 1
                        }
                        else -> i += 1
                    }
                }
            }
            is String -> {
                val u = urlNode.trim()
                if (u.isNotEmpty()) {
                    val abs = PluginSpiderBridge.absUrl(sourceKey, u).ifEmpty { u }
                    qualities.add(JsQuality("原音", abs))
                }
            }
        }
        val first = qualities.firstOrNull()
            ?: throw IllegalStateException("音乐源 play 未返回播放地址")
        val headers = mutableMapOf<String, String>()
        json.optJSONObject("header")?.let { h ->
            for (k in h.keys()) headers[k] = h.optString(k)
        }
        return JsPlay(first.url, lyric, headers, qualities)
    }
}
