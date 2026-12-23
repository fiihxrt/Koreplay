package com.github.tvbox.osc.mobile.ext.gdmusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 平台：tx=QQ wy=网易 kg=酷狗 kw=酷我（与猫包 Apple Music 的平台代号一致） */
enum class Platform(val code: String, val label: String) {
    TX("tx", "QQ"), WY("wy", "网易"), KG("kg", "酷狗"), KW("kw", "酷我")
}

data class Song(
    val id: String,
    val platform: Platform,
    val title: String,
    val artist: String,
    val album: String = "",
    val cover: String = "",
    val durationMs: Long = 0,
    val hash: String = "",
    val mid: String = "",
) {
    val key: String get() = "${platform.code}:$id"
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("p", platform.code).put("t", title).put("a", artist)
        .put("al", album).put("c", cover).put("d", durationMs).put("h", hash).put("m", mid)

    companion object {
        fun fromJson(o: JSONObject): Song = Song(
            id = o.optString("id"),
            platform = Platform.entries.firstOrNull { it.code == o.optString("p") } ?: Platform.WY,
            title = o.optString("t"), artist = o.optString("a"), album = o.optString("al"),
            cover = o.optString("c"), durationMs = o.optLong("d"),
            hash = o.optString("h"), mid = o.optString("m"),
        )
    }
}

data class LyricLine(val timeMs: Long, val text: String, val trans: String = "")

object MusicApi {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private suspend fun get(url: String, referer: String = ""): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        repeat(2) {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 12000
                conn.readTimeout = 15000
                conn.setRequestProperty("User-Agent", UA)
                if (referer.isNotEmpty()) conn.setRequestProperty("Referer", referer)
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { return@withContext it.readText() }
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("请求失败")
    }

    suspend fun search(platform: Platform, keyword: String, page: Int = 1): List<Song> = when (platform) {
        Platform.WY -> searchWy(keyword, page)
        Platform.KG -> searchKg(keyword, page)
        Platform.KW -> searchKw(keyword, page)
        Platform.TX -> searchTx(keyword, page)
    }

    private suspend fun searchWy(keyword: String, page: Int): List<Song> {
        val offset = (page - 1) * 30
        val body = get("https://music.163.com/api/cloudsearch/pc?s=${enc(keyword)}&type=1&limit=30&offset=$offset")
        val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return List(songs.length()) { i ->
            val s = songs.getJSONObject(i)
            val ar = s.optJSONArray("ar")
            val artist = if (ar != null) List(ar.length()) { ar.getJSONObject(it).optString("name") }
                .filter { it.isNotEmpty() }.joinToString(" / ") else ""
            Song(
                id = s.optLong("id").toString(), platform = Platform.WY,
                title = s.optString("name"), artist = artist,
                album = s.optJSONObject("al")?.optString("name") ?: "",
                cover = s.optJSONObject("al")?.optString("picUrl") ?: "",
                durationMs = s.optLong("dt"),
            )
        }
    }

    private suspend fun searchKg(keyword: String, page: Int): List<Song> {
        val body = get("https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=${enc(keyword)}&page=$page&pagesize=30&showtype=1")
        val info = JSONObject(body).optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        return List(info.length()) { i ->
            val s = info.getJSONObject(i)
            Song(
                id = s.optString("hash"), platform = Platform.KG,
                title = s.optString("songname").ifEmpty { s.optString("filename") },
                artist = s.optString("singername"),
                album = s.optString("album_name"),
                cover = s.optString("imgurl").replace("{size}", "240"),
                durationMs = s.optLong("duration") * 1000,
                hash = s.optString("hash"),
            )
        }
    }

    private suspend fun searchKw(keyword: String, page: Int): List<Song> {
        val body = get(
            "https://search.kuwo.cn/r.s?all=${enc(keyword)}&ft=music&itemset=web_2013&client=kt" +
                "&pn=${page - 1}&rn=30&rformat=json&encoding=utf8"
        )
        // 酷我返回单引号伪 JSON，统一转双引号再解析（字段内单引号极少，失败回空）
        val fixed = body.replace('\'', '"')
        val list = runCatching { JSONObject(fixed).optJSONArray("abslist") }.getOrNull() ?: return emptyList()
        return List(list.length()) { i ->
            val s = list.getJSONObject(i)
            Song(
                id = s.optString("MUSICRID").removePrefix("MUSIC_"), platform = Platform.KW,
                title = s.optString("SONGNAME").ifEmpty { s.optString("NAME") },
                artist = s.optString("ARTIST").replace("&nbsp;", " "),
                album = s.optString("ALBUM"),
                cover = s.optString("web_albumpic_short").let {
                    if (it.isEmpty()) "" else "https://img1.kuwo.cn/star/albumcover/$it"
                },
                durationMs = s.optString("DURATION").toLongOrNull()?.times(1000) ?: 0,
            )
        }
    }

    private suspend fun searchTx(keyword: String, page: Int): List<Song> {
        val data = JSONObject()
            .put("comm", JSONObject().put("ct", 24).put("cv", 0))
            .put(
                "search", JSONObject()
                    .put("method", "DoSearchForQQMusicDesktop")
                    .put("module", "music.search.SearchCgiService")
                    .put(
                        "param", JSONObject().put("num_per_page", 30).put("page_num", page)
                            .put("query", keyword).put("search_type", 0)
                    )
            )
        val body = get("https://u.y.qq.com/cgi-bin/musicu.fcg?data=${enc(data.toString())}", "https://y.qq.com/")
        val list = JSONObject(body).optJSONObject("search")?.optJSONObject("data")
            ?.optJSONObject("body")?.optJSONObject("song")?.optJSONArray("list") ?: return emptyList()
        return List(list.length()) { i ->
            val s = list.getJSONObject(i)
            val singer = s.optJSONArray("singer")
            val artist = if (singer != null) List(singer.length()) { singer.getJSONObject(it).optString("name") }
                .filter { it.isNotEmpty() }.joinToString(" / ") else ""
            val albMid = s.optJSONObject("album")?.optString("mid") ?: ""
            Song(
                id = s.optString("mid"), platform = Platform.TX,
                title = s.optString("name"), artist = artist,
                album = s.optJSONObject("album")?.optString("name") ?: "",
                cover = if (albMid.isEmpty()) "" else
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albMid.jpg",
                durationMs = s.optLong("interval") * 1000,
                mid = s.optString("mid"),
            )
        }
    }

    /** 首页榜单：网易热歌榜 / 飙升榜 / 新歌榜 */
    suspend fun chart(chartId: String): List<Song> {
        val body = get("https://music.163.com/api/playlist/detail?id=$chartId")
        val tracks = JSONObject(body).optJSONObject("result")?.optJSONArray("tracks") ?: return emptyList()
        return List(minOf(tracks.length(), 50)) { i ->
            val s = tracks.getJSONObject(i)
            val ar = s.optJSONArray("artists")
            val artist = if (ar != null) List(ar.length()) { ar.getJSONObject(it).optString("name") }
                .filter { it.isNotEmpty() }.joinToString(" / ") else ""
            Song(
                id = s.optLong("id").toString(), platform = Platform.WY,
                title = s.optString("name"), artist = artist,
                album = s.optJSONObject("album")?.optString("name") ?: "",
                cover = s.optJSONObject("album")?.optString("picUrl") ?: "",
                durationMs = s.optLong("duration"),
            )
        }
    }

    /** 官方取链。版权曲官方可能不给整曲，返回 null 由界面提示换平台。 */
    suspend fun playUrl(song: Song): String? = runCatching {
        when (song.platform) {
            Platform.WY -> {
                val body = get(
                    "https://music.163.com/api/song/enhance/player/url?id=${song.id}" +
                        "&ids=%5B${song.id}%5D&br=320000"
                )
                JSONObject(body).optJSONArray("data")?.optJSONObject(0)?.optString("url")
                    ?.takeIf { it.isNotEmpty() && it != "null" }
            }
            Platform.KG -> {
                val body = get(
                    "https://wwwapi.kugou.com/yy/index.php?r=play/getdata&hash=${song.hash}",
                    "https://www.kugou.com/",
                )
                JSONObject(body).optJSONObject("data")?.optString("play_url")
                    ?.takeIf { it.isNotEmpty() }
            }
            Platform.KW -> {
                val body = get(
                    "https://www.kuwo.cn/api/v1/www/music/playUrl?mid=${song.id}&type=music&httpsStatus=1",
                    "https://www.kuwo.cn/",
                )
                JSONObject(body).optJSONObject("data")?.optString("url")?.takeIf { it.isNotEmpty() }
            }
            Platform.TX -> {
                val guid = (1000000000L + (Math.random() * 9000000000L).toLong()).toString()
                val data = JSONObject()
                    .put("comm", JSONObject().put("ct", 24).put("cv", 0))
                    .put(
                        "req_1", JSONObject()
                            .put("method", "GetVkey")
                            .put("module", "vkey.GetVkeyServer")
                            .put(
                                "param", JSONObject()
                                    .put("guid", guid).put("songmid", JSONArray().put(song.mid))
                                    .put("songtype", JSONArray().put(0)).put("uin", "0")
                                    .put("loginflag", 1).put("platform", "20")
                            )
                    )
                val body = get("https://u.y.qq.com/cgi-bin/musicu.fcg?data=${enc(data.toString())}", "https://y.qq.com/")
                val midurl = JSONObject(body).optJSONObject("req_1")?.optJSONObject("data")
                    ?.optJSONArray("midurlinfo")?.optJSONObject(0)?.optString("purl") ?: ""
                if (midurl.isEmpty()) null else "https://ws.stream.qqmusic.qq.com/$midurl"
            }
        }
    }.getOrNull()

    suspend fun lyric(song: Song): List<LyricLine> = runCatching {
        if (song.platform != Platform.WY) {
            // 非网易：按歌名+歌手去网易搜同名歌拿歌词
            val hit = searchWy("${song.title} ${song.artist}", 1).firstOrNull() ?: return emptyList()
            return lyric(hit)
        }
        val body = get("https://music.163.com/api/song/lyric?id=${song.id}&lv=1&tv=1&rv=1")
        val o = JSONObject(body)
        val main = parseLrc(o.optJSONObject("lrc")?.optString("lyric") ?: "")
        val trans = parseLrc(o.optJSONObject("tlyric")?.optString("lyric") ?: "")
            .associate { it.timeMs to it.text }
        main.map { it.copy(trans = trans[it.timeMs] ?: "") }
    }.getOrDefault(emptyList())

    private fun parseLrc(lrc: String): List<LyricLine> {
        val re = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?](.*)""")
        return lrc.lineSequence().mapNotNull { line ->
            val m = re.find(line) ?: return@mapNotNull null
            val text = m.groupValues[4].trim()
            if (text.isEmpty()) return@mapNotNull null
            val ms = m.groupValues[1].toLong() * 60000 + m.groupValues[2].toLong() * 1000 +
                m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull().let { it ?: 0 }
            LyricLine(ms, text)
        }.sortedBy { it.timeMs }.toList()
    }
}
