package com.github.tvbox.osc.mobile.ext.gdmusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 平台与猫包 Apple Music 一致：QQ/网易/酷我/酷狗/咪咕/汽水，含各平台音源数 */
enum class Platform(val code: String, val label: String, val sourceCount: Int) {
    TX("tx", "QQ", 9), WY("wy", "网易", 8), KW("kw", "酷我", 9),
    KG("kg", "酷狗", 9), MG("mg", "咪咕", 9), QS("qs", "汽水", 2)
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
        Platform.MG -> searchMg(keyword, page)
        Platform.QS -> searchQs(keyword, page)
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


    private fun stripEm(s: String): String = s.replace(Regex("<[^>]+>"), "").trim()

    /** 咪咕搜索：照猫包 Apple Music searchMigu */
    private suspend fun searchMg(keyword: String, page: Int): List<Song> {
        val sw = enc("{\"song\":1,\"album\":0,\"singer\":0,\"tagSong\":0,\"mvSong\":0,\"songlist\":0,\"bestShow\":0}")
        val body = get(
            "https://pd.musicapp.migu.cn/MIGUM3.0/v1.0/content/search_all.do?text=${enc(keyword)}" +
                "&pageNo=$page&pageSize=30&searchSwitch=$sw",
            "https://music.migu.cn/",
        )
        val root = JSONObject(body)
        val result = root.optJSONObject("songResultData")?.optJSONArray("result")
            ?: root.optJSONObject("data")?.optJSONObject("songResultData")?.optJSONArray("result")
            ?: return emptyList()
        return List(result.length()) { i ->
            val s = result.getJSONObject(i)
            val mid = s.optString("copyrightId").ifEmpty { s.optString("songId") }
                .ifEmpty { s.optString("contentId") }.ifEmpty { s.optString("id") }
            val singers = s.optJSONArray("singerList") ?: s.optJSONArray("singers")
            val artist = if (singers != null) List(singers.length()) {
                val a = singers.opt(it)
                if (a is JSONObject) a.optString("name").ifEmpty { a.optString("singerName") } else a?.toString() ?: ""
            }.filter { it.isNotEmpty() }.joinToString(" / ") else s.optString("singerName")
            val imgs = s.optJSONArray("imgItems") ?: s.optJSONArray("imgs") ?: s.optJSONArray("albumImgItems")
            var pic = if (imgs != null && imgs.length() > 0) {
                val im = imgs.optJSONObject(0)
                im?.optString("img")?.ifEmpty { im.optString("url") }?.ifEmpty { im.optString("pic") } ?: ""
            } else ""
            if (pic.isEmpty()) pic = s.optString("cover").ifEmpty { s.optString("pic") }
                .ifEmpty { s.optString("imgUrl") }.ifEmpty { s.optString("albumPic") }
            Song(
                id = mid, platform = Platform.MG,
                title = stripEm(s.optString("songName").ifEmpty { s.optString("name") }.ifEmpty { s.optString("title") }),
                artist = stripEm(artist).ifEmpty { "未知" },
                album = stripEm(s.optString("albumName").ifEmpty { s.optString("album") }),
                cover = pic.replaceFirst("http:", "https:"),
                mid = mid,
            )
        }.filter { it.id.isNotEmpty() && it.title.isNotEmpty() }
    }

    private fun qsCover(o: JSONObject?): String {
        if (o == null) return ""
        val uri = o.optString("uri")
        val urls = o.optJSONArray("urls")
        if (uri.isNotEmpty() && urls != null && urls.length() > 0) {
            return urls.optString(0) + uri + "~tplv-b829550vbb-crop-center:400:400.jpeg"
        }
        return ""
    }

    private fun qsSong(t: JSONObject?): Song? {
        if (t == null) return null
        val id = t.optString("id")
        val name = stripEm(t.optString("name"))
        if (id.isEmpty() || name.isEmpty()) return null
        val artists = t.optJSONArray("artists")
        val artist = if (artists != null) List(artists.length()) {
            artists.optJSONObject(it)?.optString("name") ?: ""
        }.filter { it.isNotEmpty() }.joinToString(" / ") else ""
        val album = t.optJSONObject("album")
        return Song(
            id = id, platform = Platform.QS, title = name,
            artist = stripEm(artist).ifEmpty { "未知" },
            album = stripEm(album?.optString("name") ?: ""),
            cover = qsCover(album?.optJSONObject("url_cover")),
            durationMs = t.optLong("duration"),
            mid = id,
        )
    }

    private suspend fun qsGetJson(url: String): JSONObject? {
        // 先走猫包本地 /qs294 转发，失败直连官方
        runCatching {
            val local = get("http://127.0.0.1:1344/website/guangyapan/qs294?u=${enc(url)}")
            val d = JSONObject(local)
            if (d.has("result_groups") || d.has("media_resources") || d.has("lyric")) return d
        }
        return runCatching { JSONObject(get(url, "https://www.qishui.com/")) }.getOrNull()
    }

    /** 汽水搜索：照猫包 Apple Music searchQishui（search/all + 歌单聚合） */
    private suspend fun searchQs(keyword: String, page: Int): List<Song> {
        val tail = "&aid=386088&device_platform=web&channel=pc_web"
        val songs = linkedMapOf<String, Song>()
        val playlists = mutableListOf<String>()
        fun push(t: JSONObject?) { qsSong(t)?.let { songs.putIfAbsent(it.id, it) } }
        val d1 = qsGetJson("https://api.qishui.com/luna/search/all?q=${enc(keyword)}$tail")
        val groups = d1?.optJSONArray("result_groups")
        if (groups != null) for (gi in 0 until groups.length()) {
            val data = groups.optJSONObject(gi)?.optJSONArray("data") ?: continue
            for (di in 0 until data.length()) {
                val e = data.optJSONObject(di)?.optJSONObject("entity") ?: continue
                push(e.optJSONObject("track_wrapper")?.optJSONObject("track") ?: e.optJSONObject("track"))
                e.optJSONObject("playlist")?.optString("id")?.takeIf { it.isNotEmpty() }?.let { playlists.add(it) }
            }
        }
        if (songs.size < 12 && playlists.isNotEmpty()) {
            val start = maxOf(0, (page - 1) * 2)
            val take = playlists.drop(start).take(3).ifEmpty { playlists.take(3) }
            for (pid in take) {
                val d = qsGetJson("https://api.qishui.com/luna/playlist/detail?playlist_id=${enc(pid)}$tail")
                val media = d?.optJSONArray("media_resources") ?: continue
                for (mi in 0 until media.length()) {
                    val e = media.optJSONObject(mi)?.optJSONObject("entity") ?: continue
                    push(e.optJSONObject("track_wrapper")?.optJSONObject("track") ?: e.optJSONObject("track"))
                }
            }
        }
        val tokens = keyword.split(Regex("\\s+")).filter { it.isNotEmpty() }
        fun score(s: Song): Int {
            var sc = 0
            tokens.forEach { tk ->
                if (s.title.contains(tk)) sc += 3
                if (s.artist.contains(tk)) sc += 2
                if (s.album.contains(tk)) sc += 1
            }
            if (s.title == keyword) sc += 5
            return sc
        }
        val scored = songs.values.filter { score(it) > 0 }
        return (scored.ifEmpty { songs.values.toList() }).sortedByDescending { score(it) }.take(30)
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

    /**
     * 取链先走猫包 Apple Music 解析（本地 /amresolve297，同一套 LX 音源竞速，
     * 六平台 QQ9/网易8/酷我9/酷狗9/咪咕9/汽水2 源）；猫包未更新或解析失败再走官方兜底。
     */
    suspend fun playUrl(song: Song): String? {
        appleMusicResolve(song)?.let { return it }
        return officialPlayUrl(song)
    }

    private suspend fun appleMusicResolve(song: Song): String? = runCatching {
        val plat = when (song.platform) {
            Platform.TX -> "qq"; Platform.WY -> "netease"; Platform.KG -> "kugou"
            Platform.KW -> "kuwo"; Platform.MG -> "migu"; Platform.QS -> "qishui"
        }
        val q = "source=$plat&id=${enc(song.id)}&name=${enc(song.title)}&artist=${enc(song.artist)}" +
            "&album=${enc(song.album)}&cover=${enc(song.cover)}&duration=${song.durationMs / 1000}" +
            "&hash=${enc(song.hash)}&mid=${enc(song.mid.ifEmpty { song.id })}&quality=320k"
        val body = get("http://127.0.0.1:1344/website/guangyapan/amresolve297?$q")
        JSONObject(body).optString("url").takeIf { it.startsWith("http") }
            ?.substringBefore("#aq_q=")
    }.getOrNull()

    /** 官方取链兜底。版权曲官方可能不给整曲，返回 null 由界面提示换平台。 */
    private suspend fun officialPlayUrl(song: Song): String? = runCatching {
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
            Platform.MG, Platform.QS -> null
        }
    }.getOrNull()

    suspend fun lyric(song: Song): List<LyricLine> = runCatching {
        if (song.platform == Platform.MG) {
            // 照 Apple Music API_lyricMigu
            val urls = listOf(
                "https://music.migu.cn/v3/api/music/audioPlayer/getLyric?copyrightId=${enc(song.id)}",
                "https://app.c.nf.migu.cn/MIGUM2.0/strategy/lyric/v2.0?copyrightId=${enc(song.id)}",
            )
            for (u in urls) {
                val d = runCatching { JSONObject(get(u, "https://music.migu.cn/")) }.getOrNull() ?: continue
                val lrc = d.optString("lyric").ifEmpty { d.optString("lrc") }
                    .ifEmpty { d.optJSONObject("data")?.optString("lyric") ?: "" }
                    .ifEmpty { d.optJSONObject("data")?.optString("lrc") ?: "" }
                if (lrc.replace(Regex("\\s+"), "").length > 4) return parseLrc(lrc)
            }
            return emptyList()
        }
        if (song.platform == Platform.QS) {
            // 照 Apple Music API_lyricQishui：seo_track 逐字转 LRC
            val d = qsGetJson("https://api.qishui.com/luna/h5/seo_track?track_id=${enc(song.id)}&aid=386088")
            val content = d?.optJSONObject("lyric")?.optString("content") ?: return emptyList()
            val lines = mutableListOf<String>()
            content.split(Regex("\\r?\\n")).forEach { line ->
                val m = Regex("^\\[(\\d+)\\s*,\\s*\\d+\\](.*)$").find(line) ?: return@forEach
                val startMs = m.groupValues[1].toLongOrNull() ?: return@forEach
                val text = m.groupValues[2].replace(Regex("<[^>]*>"), "").trim()
                if (text.isEmpty()) return@forEach
                val sec = startMs / 1000.0
                val mm = (sec / 60).toInt()
                val ss = sec - mm * 60
                lines.add("[%02d:%05.2f]%s".format(mm, ss, text))
            }
            return if (lines.size < 2) emptyList() else parseLrc(lines.joinToString("\n"))
        }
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
