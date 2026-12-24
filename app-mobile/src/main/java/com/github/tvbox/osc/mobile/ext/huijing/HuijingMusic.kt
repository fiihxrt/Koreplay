package com.github.tvbox.osc.mobile.ext.huijing

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 汇璟音乐：Apple Music 六平台（QQ/网易/酷我/酷狗/咪咕/汽水）。
 * 搜索与榜单照 GD音乐 ext/gdmusic/MusicApi.kt 复制适配（类名加 Hj 前缀防冲突），
 * 取链照猫包 Apple Music LX 解析 amresolve297（平台名 qq/netease/kugou/kuwo/migu/qishui），
 * 解析失败再走各平台官方取链兜底。父代理把 HuijingScreen 的 MusicPane() 换成 HjMusicPane() 集成。
 */

/** 六平台与猫包 Apple Music 一致，含各平台 LX 音源数；resolveName 是 amresolve297 的 source 参数 */
enum class HjPlatform(
    val code: String,
    val label: String,
    val sourceCount: Int,
    val resolveName: String,
) {
    TX("tx", "QQ", 9, "qq"),
    WY("wy", "网易", 8, "netease"),
    KW("kw", "酷我", 9, "kuwo"),
    KG("kg", "酷狗", 9, "kugou"),
    MG("mg", "咪咕", 9, "migu"),
    QS("qs", "汽水", 2, "qishui"),
}

data class HjSong(
    val id: String,
    val platform: HjPlatform,
    val title: String,
    val artist: String,
    val album: String = "",
    val cover: String = "",
    val durationMs: Long = 0,
    val hash: String = "",
    val mid: String = "",
) {
    val key: String get() = "${platform.code}:$id"
}

/** 主页榜单随平台：三组都是当前平台自己的榜单/热歌，不拿网易冒充 */
data class HjHomeCharts(
    val hotName: String, val hot: List<HjSong>,
    val recName: String, val rec: List<HjSong>,
    val freshName: String, val fresh: List<HjSong>,
)

object HjMusicApi {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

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
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalStateException("请求失败")
    }

    suspend fun search(platform: HjPlatform, keyword: String, page: Int = 1): List<HjSong> =
        when (platform) {
            HjPlatform.WY -> searchWy(keyword, page)
            HjPlatform.KG -> searchKg(keyword, page)
            HjPlatform.KW -> searchKw(keyword, page)
            HjPlatform.TX -> searchTx(keyword, page)
            HjPlatform.MG -> searchMg(keyword, page)
            HjPlatform.QS -> searchQs(keyword, page)
        }

    private suspend fun searchWy(keyword: String, page: Int): List<HjSong> {
        val offset = (page - 1) * 30
        val body = get("https://music.163.com/api/cloudsearch/pc?s=${enc(keyword)}&type=1&limit=30&offset=$offset")
        val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return List(songs.length()) { i ->
            val s = songs.getJSONObject(i)
            val ar = s.optJSONArray("ar")
            val artist = if (ar != null) List(ar.length()) { ar.getJSONObject(it).optString("name") }
                .filter { it.isNotEmpty() }.joinToString(" / ") else ""
            HjSong(
                id = s.optLong("id").toString(), platform = HjPlatform.WY,
                title = s.optString("name"), artist = artist,
                album = s.optJSONObject("al")?.optString("name") ?: "",
                cover = s.optJSONObject("al")?.optString("picUrl") ?: "",
                durationMs = s.optLong("dt"),
            )
        }
    }

    private suspend fun searchKg(keyword: String, page: Int): List<HjSong> {
        val body = get(
            "https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=${enc(keyword)}" +
                "&page=$page&pagesize=30&showtype=1"
        )
        val info = JSONObject(body).optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        return List(info.length()) { i ->
            val s = info.getJSONObject(i)
            HjSong(
                id = s.optString("hash"), platform = HjPlatform.KG,
                title = s.optString("songname").ifEmpty { s.optString("filename") },
                artist = s.optString("singername"),
                album = s.optString("album_name"),
                cover = s.optString("imgurl").replace("{size}", "240"),
                durationMs = s.optLong("duration") * 1000,
                hash = s.optString("hash"),
            )
        }
    }

    private suspend fun searchKw(keyword: String, page: Int): List<HjSong> {
        val body = get(
            "https://search.kuwo.cn/r.s?all=${enc(keyword)}&ft=music&itemset=web_2013&client=kt" +
                "&pn=${page - 1}&rn=30&rformat=json&encoding=utf8"
        )
        // 酷我返回单引号伪 JSON，统一转双引号再解析（字段内单引号极少，失败回空）
        val fixed = body.replace('\'', '"')
        val list = runCatching { JSONObject(fixed).optJSONArray("abslist") }.getOrNull() ?: return emptyList()
        return List(list.length()) { i ->
            val s = list.getJSONObject(i)
            HjSong(
                id = s.optString("MUSICRID").removePrefix("MUSIC_"), platform = HjPlatform.KW,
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

    private suspend fun searchTx(keyword: String, page: Int): List<HjSong> {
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
            HjSong(
                id = s.optString("mid"), platform = HjPlatform.TX,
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
    private suspend fun searchMg(keyword: String, page: Int): List<HjSong> {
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
                if (a is JSONObject) a.optString("name").ifEmpty { a.optString("singerName") }
                else a?.toString() ?: ""
            }.filter { it.isNotEmpty() }.joinToString(" / ") else s.optString("singerName")
            val imgs = s.optJSONArray("imgItems") ?: s.optJSONArray("imgs") ?: s.optJSONArray("albumImgItems")
            var pic = if (imgs != null && imgs.length() > 0) {
                val im = imgs.optJSONObject(0)
                im?.optString("img")?.ifEmpty { im.optString("url") }?.ifEmpty { im.optString("pic") } ?: ""
            } else ""
            if (pic.isEmpty()) pic = s.optString("cover").ifEmpty { s.optString("pic") }
                .ifEmpty { s.optString("imgUrl") }.ifEmpty { s.optString("albumPic") }
            HjSong(
                id = mid, platform = HjPlatform.MG,
                title = stripEm(
                    s.optString("songName").ifEmpty { s.optString("name") }.ifEmpty { s.optString("title") }
                ),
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

    private fun qsSong(t: JSONObject?): HjSong? {
        if (t == null) return null
        val id = t.optString("id")
        val name = stripEm(t.optString("name"))
        if (id.isEmpty() || name.isEmpty()) return null
        val artists = t.optJSONArray("artists")
        val artist = if (artists != null) List(artists.length()) {
            artists.optJSONObject(it)?.optString("name") ?: ""
        }.filter { it.isNotEmpty() }.joinToString(" / ") else ""
        val album = t.optJSONObject("album")
        return HjSong(
            id = id, platform = HjPlatform.QS, title = name,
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
    private suspend fun searchQs(keyword: String, page: Int): List<HjSong> {
        val tail = "&aid=386088&device_platform=web&channel=pc_web"
        val songs = linkedMapOf<String, HjSong>()
        val playlists = mutableListOf<String>()
        fun push(t: JSONObject?) {
            qsSong(t)?.let { songs.putIfAbsent(it.id, it) }
        }
        val d1 = qsGetJson("https://api.qishui.com/luna/search/all?q=${enc(keyword)}$tail")
        val groups = d1?.optJSONArray("result_groups")
        if (groups != null) for (gi in 0 until groups.length()) {
            val data = groups.optJSONObject(gi)?.optJSONArray("data") ?: continue
            for (di in 0 until data.length()) {
                val e = data.optJSONObject(di)?.optJSONObject("entity") ?: continue
                push(e.optJSONObject("track_wrapper")?.optJSONObject("track") ?: e.optJSONObject("track"))
                e.optJSONObject("playlist")?.optString("id")?.takeIf { it.isNotEmpty() }
                    ?.let { playlists.add(it) }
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
        fun score(s: HjSong): Int {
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

    /**
     * 取链先走猫包 Apple Music 解析（本地 /amresolve297，同一套 LX 音源竞速，
     * 六平台 QQ9/网易8/酷我9/酷狗9/咪咕9/汽水2 源）；猫包未更新或解析失败再走官方兜底。
     */
    suspend fun playUrl(song: HjSong): String? {
        appleMusicResolve(song)?.let { return it }
        return officialPlayUrl(song)
    }

    private suspend fun appleMusicResolve(song: HjSong): String? = runCatching {
        val q = "source=${song.platform.resolveName}&id=${enc(song.id)}&name=${enc(song.title)}" +
            "&artist=${enc(song.artist)}&album=${enc(song.album)}&cover=${enc(song.cover)}" +
            "&duration=${song.durationMs / 1000}&hash=${enc(song.hash)}" +
            "&mid=${enc(song.mid.ifEmpty { song.id })}&quality=320k"
        val body = get("http://127.0.0.1:1344/website/guangyapan/amresolve297?$q")
        JSONObject(body).optString("url").takeIf { it.startsWith("http") }
            ?.substringBefore("#aq_q=")
    }.getOrNull()

    /** 官方取链兜底。版权曲官方可能不给整曲，返回 null 由界面提示换平台。 */
    private suspend fun officialPlayUrl(song: HjSong): String? = runCatching {
        when (song.platform) {
            HjPlatform.WY -> {
                val body = get(
                    "https://music.163.com/api/song/enhance/player/url?id=${song.id}" +
                        "&ids=%5B${song.id}%5D&br=320000"
                )
                JSONObject(body).optJSONArray("data")?.optJSONObject(0)?.optString("url")
                    ?.takeIf { it.isNotEmpty() && it != "null" }
            }
            HjPlatform.KG -> {
                val body = get(
                    "https://wwwapi.kugou.com/yy/index.php?r=play/getdata&hash=${song.hash}",
                    "https://www.kugou.com/",
                )
                JSONObject(body).optJSONObject("data")?.optString("play_url")
                    ?.takeIf { it.isNotEmpty() }
            }
            HjPlatform.KW -> {
                val body = get(
                    "https://www.kuwo.cn/api/v1/www/music/playUrl?mid=${song.id}&type=music&httpsStatus=1",
                    "https://www.kuwo.cn/",
                )
                JSONObject(body).optJSONObject("data")?.optString("url")?.takeIf { it.isNotEmpty() }
            }
            HjPlatform.TX -> {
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
                val body = get(
                    "https://u.y.qq.com/cgi-bin/musicu.fcg?data=${enc(data.toString())}",
                    "https://y.qq.com/",
                )
                val midurl = JSONObject(body).optJSONObject("req_1")?.optJSONObject("data")
                    ?.optJSONArray("midurlinfo")?.optJSONObject(0)?.optString("purl") ?: ""
                if (midurl.isEmpty()) null else "https://ws.stream.qqmusic.qq.com/$midurl"
            }
            HjPlatform.MG, HjPlatform.QS -> null
        }
    }.getOrNull()

    // ---------- 主页榜单随平台（照 Apple Music 网页版官方榜单） ----------
    suspend fun homeCharts(platform: HjPlatform): HjHomeCharts = when (platform) {
        HjPlatform.WY -> HjHomeCharts(
            "热歌榜", chart("3778678"), "飙升榜", chart("19723756"), "新歌榜", chart("3779629")
        )
        HjPlatform.TX -> HjHomeCharts(
            "热歌榜", qqChart(26), "飙升榜", qqChart(62), "新歌榜", qqChart(27)
        )
        HjPlatform.KW -> HjHomeCharts(
            "酷我热歌榜", kuwoChart("16"), "酷我飙升榜", kuwoChart("93"), "酷我新歌榜", kuwoChart("17")
        )
        HjPlatform.KG -> HjHomeCharts(
            "TOP500", kugouChart("8888"), "飙升榜", kugouChart("6666"), "新歌榜", kugouChart("74534")
        )
        // 网页版咪咕/汽水没有官方榜单主页（fetchToplistOverview 只 QQ/网易/酷我/酷狗），
        // 用该平台自己的搜索热歌/新歌，不拿网易冒充，徽标与封面都是本平台的。
        HjPlatform.MG -> HjHomeCharts(
            "咪咕热歌", searchMg("热歌", 1), "咪咕流行", searchMg("流行", 1), "咪咕新歌", searchMg("新歌", 1)
        )
        HjPlatform.QS -> HjHomeCharts(
            "汽水热歌", searchQs("热歌", 1), "汽水流行", searchQs("流行", 1), "汽水新歌", searchQs("新歌", 1)
        )
    }

    /** 网易榜单：热歌榜 / 飙升榜 / 新歌榜 */
    private suspend fun chart(chartId: String): List<HjSong> {
        val body = get("https://music.163.com/api/playlist/detail?id=$chartId")
        val tracks = JSONObject(body).optJSONObject("result")?.optJSONArray("tracks") ?: return emptyList()
        return List(minOf(tracks.length(), 50)) { i ->
            val s = tracks.getJSONObject(i)
            val ar = s.optJSONArray("artists")
            val artist = if (ar != null) List(ar.length()) { ar.getJSONObject(it).optString("name") }
                .filter { it.isNotEmpty() }.joinToString(" / ") else ""
            HjSong(
                id = s.optLong("id").toString(), platform = HjPlatform.WY,
                title = s.optString("name"), artist = artist,
                album = s.optJSONObject("album")?.optString("name") ?: "",
                cover = s.optJSONObject("album")?.optString("picUrl") ?: "",
                durationMs = s.optLong("duration"),
            )
        }
    }

    private suspend fun qqChart(topId: Int): List<HjSong> = runCatching {
        val data = JSONObject()
            .put("comm", JSONObject().put("ct", 24).put("cv", 0))
            .put(
                "req_0", JSONObject()
                    .put("module", "musicToplist.ToplistInfoServer").put("method", "GetDetail")
                    .put(
                        "param", JSONObject().put("topId", topId).put("offset", 0)
                            .put("num", 50).put("period", "")
                    )
            )
        val body = get("https://u.y.qq.com/cgi-bin/musicu.fcg?data=${enc(data.toString())}", "https://y.qq.com/")
        val list = JSONObject(body).optJSONObject("req_0")?.optJSONObject("data")
            ?.optJSONArray("songInfoList") ?: return emptyList()
        List(list.length()) { i ->
            val s = list.getJSONObject(i)
            val singer = s.optJSONArray("singer")
            val artist = if (singer != null) List(singer.length()) { singer.getJSONObject(it).optString("name") }
                .filter { it.isNotEmpty() }.joinToString(" / ") else ""
            val albMid = s.optJSONObject("album")?.optString("mid") ?: ""
            HjSong(
                id = s.optString("mid"), platform = HjPlatform.TX,
                title = s.optString("title").ifEmpty { s.optString("name") }, artist = artist,
                album = s.optJSONObject("album")?.optString("title") ?: "",
                cover = if (albMid.isEmpty()) "" else
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albMid.jpg",
                durationMs = s.optLong("interval") * 1000, mid = s.optString("mid"),
            )
        }.filter { it.id.isNotEmpty() }
    }.getOrDefault(emptyList())

    private suspend fun kuwoChart(bangId: String): List<HjSong> = runCatching {
        val body = get(
            "https://wapi.kuwo.cn/api/www/bang/bang/musicList?bangId=$bangId&pn=0&rn=50&httpsStatus=1",
            "https://www.kuwo.cn/",
        )
        var list = JSONObject(body).optJSONObject("data")?.optJSONArray("musicList")
        if (list == null || list.length() == 0) {
            // 网页版备用榜单接口（无逐首封面，封面为空不拿别平台冒充）
            val b2 = get(
                "https://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=0&rn=50&type=bang&id=$bangId",
                "https://www.kuwo.cn/",
            )
            list = JSONObject(b2).optJSONArray("musiclist")
        }
        if (list == null) return emptyList()
        List(list.length()) { i ->
            val s = list.getJSONObject(i)
            HjSong(
                id = s.optString("rid").ifEmpty { s.optString("musicrid").removePrefix("MUSIC_") },
                platform = HjPlatform.KW,
                title = s.optString("name"), artist = s.optString("artist"),
                album = s.optString("album"),
                cover = s.optString("pic").ifEmpty { s.optString("albumpic") },
                durationMs = (s.optLong("duration").takeIf { it > 10 } ?: s.optLong("song_duration")) * 1000,
            )
        }.filter { it.id.isNotEmpty() && it.title.isNotEmpty() }
    }.getOrDefault(emptyList())

    private suspend fun kugouChart(rankId: String): List<HjSong> = runCatching {
        val body = get(
            "https://mobileservice.kugou.com/api/v3/rank/song?version=9108&ranktype=1&rankid=$rankId" +
                "&page=1&pagesize=50&area_code=1&apiver=6&with_cover=1",
            "https://www.kugou.com/",
        )
        val list = JSONObject(body).optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        List(list.length()) { i ->
            val s = list.getJSONObject(i)
            val authors = s.optJSONArray("authors")
            var artist = if (authors != null) List(authors.length()) {
                authors.optJSONObject(it)?.optString("author_name") ?: ""
            }.filter { it.isNotEmpty() }.joinToString(" / ") else ""
            var title = s.optString("songname")
            val fn = s.optString("filename")
            if (fn.contains(" - ")) {
                if (artist.isEmpty()) artist = fn.substringBefore(" - ")
                if (title.isEmpty()) title = fn.substringAfter(" - ")
            }
            HjSong(
                id = s.optString("hash"), platform = HjPlatform.KG,
                title = title, artist = artist,
                cover = s.optString("album_sizable_cover").replace("{size}", "240")
                    .replaceFirst("http:", "https:"),
                durationMs = s.optLong("duration") * 1000, hash = s.optString("hash"),
            )
        }.filter { it.id.isNotEmpty() && it.title.isNotEmpty() }
    }.getOrDefault(emptyList())
}

// ---------------- 界面 ----------------
// HuijingScreen 里的 Bg/Card/Line/Dim/Accent/SearchBar/LoadingError 都是 private，
// 同 package 也看不见，故本文件自带同值同形的 Hj 前缀组件，不改原文件。
private val HjBg = Color(0xFF0A0A0E)
private val HjCard = Color(0xFF1C1C25) // 原版 --card
private val HjLine = Color(0xFF26262F)
private val HjDim = Color(0xFF9A9AA8) // 原版 --dim
private val HjAccent = Color(0xFFFF2B54)
private val HjErrorRed = Color(0xFFFF5252)

@Composable
private fun HjLoadingError(loading: Boolean, error: String?, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(color = HjAccent)
            error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, color = HjDim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 32.dp))
                Spacer(Modifier.height(14.dp))
                Text(
                    "重试", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(HjAccent)
                        .clickable { onRetry() }.padding(horizontal = 28.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun HjSearchBar(hint: String, compact: Boolean, onSearch: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            q, { q = it }, placeholder = { Text(hint, color = HjDim, fontSize = 14.sp) },
            singleLine = true, modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedContainerColor = HjCard, unfocusedContainerColor = HjCard,
                focusedBorderColor = HjAccent, unfocusedBorderColor = HjLine,
            ),
        )
        Text(
            "搜索", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(HjAccent)
                .clickable { if (q.isNotBlank()) onSearch(q.trim()) }
                .padding(horizontal = 18.dp, vertical = if (compact) 7.dp else 10.dp),
        )
    }
}

private fun hjFmtTime(ms: Long): String {
    if (ms <= 0) return ""
    val sec = ms / 1000
    return "%d:%02d".format(sec / 60, sec % 60)
}

/**
 * 汇璟音乐页：六平台 chips 切换（真重拉、清旧封面）、搜索、榜单/结果列表、点播、迷你播放器。
 * 横屏紧凑（封面/字号/间距缩小让列表多露几行），竖屏照 GD音乐尺寸（封面56圆角8、名16、副13）。
 */
@Composable
fun HjMusicPane() {
    val landscape = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val scope = rememberCoroutineScope()

    var platform by remember { mutableStateOf(HjPlatform.TX) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf("") }
    var charts by remember { mutableStateOf<HjHomeCharts?>(null) }
    var results by remember { mutableStateOf<List<HjSong>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    // 加载代次：切平台后旧平台的迟到响应一律作废，不能把旧封面写回新平台
    var loadGeneration by remember { mutableIntStateOf(0) }

    var queue by remember { mutableStateOf<List<HjSong>>(emptyList()) }
    var queueIndex by remember { mutableIntStateOf(-1) }
    var isPlaying by remember { mutableStateOf(false) }
    var playLoading by remember { mutableStateOf(false) }
    var playError by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    // 播放代次：切歌后旧歌的异步取链/播放器回调一律作废，不能把错误写到新歌上
    var playGeneration by remember { mutableIntStateOf(0) }
    val current: HjSong? = queue.getOrNull(queueIndex)

    DisposableEffect(Unit) {
        onDispose {
            playGeneration++
            runCatching { player?.release() }
            player = null
        }
    }

    suspend fun loadCurrent(p: HjPlatform, kw: String, inSearch: Boolean) {
        val generation = ++loadGeneration
        // 切平台/重搜先清旧列表与旧封面，再拉当前平台的，不留上一平台残影
        charts = null
        results = emptyList()
        loading = true
        error = null
        runCatching {
            if (inSearch) {
                val list = HjMusicApi.search(p, kw)
                if (generation != loadGeneration) return
                results = list
                HjLog.add("music", "${p.label}搜索「$kw」返回${list.size}首")
                if (list.isEmpty()) error = "${p.label}没搜到「$kw」，换个词或换个平台试试"
            } else {
                val c = HjMusicApi.homeCharts(p)
                if (generation != loadGeneration) return
                charts = c
                HjLog.add(
                    "music",
                    "${p.label}榜单 ${c.hotName}${c.hot.size}/${c.recName}${c.rec.size}/${c.freshName}${c.fresh.size}",
                )
                if (c.hot.isEmpty() && c.rec.isEmpty() && c.fresh.isEmpty())
                    error = "${p.label}榜单加载失败，检查网络后重试"
            }
        }.onFailure {
            if (generation != loadGeneration) return
            error = if (inSearch) "${p.label}搜索失败：${it.message ?: ""}"
            else "${p.label}榜单加载失败：${it.message ?: ""}"
            HjLog.add("music", error ?: "")
        }
        if (generation == loadGeneration) loading = false
    }

    // 进页与切平台都走这里：搜索中切平台用同一关键词在新平台重搜，不在搜索中拉新平台榜单
    LaunchedEffect(platform, reloadKey) {
        loadCurrent(platform, keyword, searching)
    }

    fun togglePlay() {
        val mp = player ?: return
        runCatching {
            if (isPlaying) {
                mp.pause(); isPlaying = false
            } else {
                mp.start(); isPlaying = true; playError = null
            }
        }.onFailure { playError = "播放失败：${it.message ?: "未知错误"}" }
    }

    fun playAt(index: Int) {
        val song = queue.getOrNull(index) ?: return
        val generation = ++playGeneration
        queueIndex = index
        playError = null
        playLoading = true
        isPlaying = false
        scope.launch {
            val url = HjMusicApi.playUrl(song)
            if (generation != playGeneration) return@launch
            if (url.isNullOrEmpty()) {
                playLoading = false
                playError = "这首在${song.platform.label}拿不到整曲，换个平台试试"
                HjLog.add("music", "取链失败 ${song.platform.label} ${song.title}")
                return@launch
            }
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
                    playLoading = false
                    playError = null // 成功即清红字，不残留到正在播的歌上
                    it.start()
                    isPlaying = true
                    HuijingStore.addHistory(song.title)
                    HjLog.add("music", "播放 ${song.platform.label} ${song.title} - ${song.artist}")
                }
                mp.setOnCompletionListener {
                    if (generation != playGeneration) return@setOnCompletionListener
                    if (queueIndex < queue.lastIndex) playAt(queueIndex + 1)
                    else isPlaying = false
                }
                mp.setOnErrorListener { p, _, _ ->
                    if (generation != playGeneration) return@setOnErrorListener true
                    // 已在出声时来的瞬时错误不算失败，别让红字残留在正在播的歌上
                    if (runCatching { p.isPlaying }.getOrDefault(false)) {
                        playError = null
                        return@setOnErrorListener true
                    }
                    playLoading = false; isPlaying = false
                    playError = "播放失败，换个平台试试"
                    true
                }
                player = mp
                mp.prepareAsync()
            }.onFailure {
                if (generation != playGeneration) return@onFailure
                playLoading = false
                playError = "播放失败：${it.message ?: "未知错误"}"
            }
        }
    }

    fun playList(songs: List<HjSong>, index: Int) {
        if (songs.isEmpty()) return
        // 点正在播的同一首 = 暂停/继续，不重新取链
        if (current?.key == songs.getOrNull(index)?.key && player != null && !playLoading) {
            togglePlay()
            return
        }
        queue = songs
        playAt(index)
    }

    Column(Modifier.fillMaxSize().background(HjBg)) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = if (landscape) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "音乐", color = Color.White,
                fontSize = if (landscape) 17.sp else 20.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "${platform.label} · ${platform.sourceCount}源", color = HjDim,
                fontSize = if (landscape) 12.sp else 13.sp,
            )
        }
        // 平台切换行：六平台 chips，切换真重拉当前榜单/搜索并清旧封面
        LazyRow(
            contentPadding = PaddingValues(
                horizontal = 12.dp, vertical = if (landscape) 6.dp else 10.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(HjPlatform.entries) { p ->
                val on = p == platform
                Text(
                    "${p.label} ${p.sourceCount}源",
                    color = if (on) Color.White else HjDim,
                    fontSize = if (landscape) 13.sp else 14.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (on) HjAccent else HjCard)
                        .clickable {
                            if (p == platform) reloadKey++ else platform = p
                        }
                        .padding(
                            horizontal = if (landscape) 12.dp else 14.dp,
                            vertical = if (landscape) 5.dp else 7.dp,
                        ),
                )
            }
        }
        HjSearchBar("搜歌名、歌手", landscape) { kw ->
            searching = true
            keyword = kw
            scope.launch { loadCurrent(platform, kw, true) }
        }
        if (searching) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "‹ 返回榜单", color = HjAccent,
                    fontSize = if (landscape) 13.sp else 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        searching = false
                        keyword = ""
                        reloadKey++
                    }.padding(horizontal = 6.dp, vertical = 4.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${platform.label}搜索：$keyword", color = HjDim,
                    fontSize = if (landscape) 12.sp else 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                loading -> HjLoadingError(true, null) {}
                error != null -> HjLoadingError(false, error) { reloadKey++ }
                else -> LazyColumn(
                    contentPadding = PaddingValues(
                        start = 12.dp, end = 12.dp, bottom = if (landscape) 8.dp else 16.dp
                    ),
                ) {
                    if (searching) {
                        itemsIndexed(results) { i, song ->
                            HjSongRow(song, i, current?.key == song.key, isPlaying, landscape) {
                                playList(results, i)
                            }
                        }
                    } else {
                        charts?.let { c ->
                            val sections = listOf(
                                c.hotName to c.hot, c.recName to c.rec, c.freshName to c.fresh,
                            ).filter { it.second.isNotEmpty() }
                            sections.forEach { (name, songs) ->
                                item {
                                    Text(
                                        name, color = Color.White,
                                        fontSize = if (landscape) 16.sp else 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(
                                            start = 2.dp,
                                            top = if (landscape) 10.dp else 16.dp,
                                            bottom = if (landscape) 2.dp else 6.dp,
                                        ),
                                    )
                                }
                                itemsIndexed(songs) { i, song ->
                                    HjSongRow(song, i, current?.key == song.key, isPlaying, landscape) {
                                        playList(songs, i)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 播放失败红字：下次播放成功（onPrepared）即清除
        playError?.let { msg ->
            Text(
                msg, color = HjErrorRed, fontSize = if (landscape) 12.sp else 13.sp,
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = if (landscape) 3.dp else 6.dp),
            )
        }
        // 迷你播放器
        current?.let { song ->
            Row(
                Modifier.fillMaxWidth().background(HjCard)
                    .padding(
                        horizontal = 14.dp,
                        vertical = if (landscape) 6.dp else 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    song.cover, song.title,
                    Modifier.size(if (landscape) 36.dp else 44.dp)
                        .clip(CircleShape).background(HjLine),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title, color = Color.White,
                        fontSize = if (landscape) 13.sp else 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${song.artist} · ${song.platform.label}", color = HjDim,
                        fontSize = if (landscape) 11.sp else 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (playLoading) {
                    CircularProgressIndicator(
                        Modifier.size(if (landscape) 20.dp else 24.dp), color = HjAccent,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Icon(
                    Icons.Rounded.SkipPrevious, "上一首", tint = Color.White,
                    modifier = Modifier.size(if (landscape) 26.dp else 30.dp).clickable {
                        if (queue.isNotEmpty())
                            playAt((queueIndex - 1 + queue.size) % queue.size)
                    },
                )
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "播放暂停",
                    tint = Color.White,
                    modifier = Modifier.size(if (landscape) 28.dp else 32.dp)
                        .clickable { togglePlay() },
                )
                Icon(
                    Icons.Rounded.SkipNext, "下一首", tint = Color.White,
                    modifier = Modifier.size(if (landscape) 26.dp else 30.dp).clickable {
                        if (queue.isNotEmpty()) playAt((queueIndex + 1) % queue.size)
                    },
                )
            }
        }
    }
}

/** 歌曲行：竖屏照 GD音乐 SongRow（封面56圆角8、名16、副13），横屏紧凑一档 */
@Composable
private fun HjSongRow(
    song: HjSong,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    landscape: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = if (landscape) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${index + 1}",
            color = if (index < 3) HjAccent else HjDim,
            fontSize = if (landscape) 13.sp else 15.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.width(if (landscape) 24.dp else 30.dp),
        )
        AsyncImage(
            song.cover, song.title,
            Modifier.size(if (landscape) 44.dp else 56.dp)
                .clip(RoundedCornerShape(8.dp)).background(HjCard),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(if (landscape) 9.dp else 12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, color = if (isCurrent) HjAccent else Color.White,
                fontSize = if (landscape) 14.sp else 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${song.artist}${if (song.album.isNotEmpty()) " · ${song.album}" else ""}",
                color = HjDim, fontSize = if (landscape) 12.sp else 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            song.platform.label, color = HjAccent, fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(5.dp))
                .background(HjAccent.copy(alpha = 0.1f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(8.dp))
        if (song.durationMs > 0) Text(
            hjFmtTime(song.durationMs), color = HjDim,
            fontSize = if (landscape) 11.sp else 12.sp,
        )
        if (isCurrent) {
            Spacer(Modifier.width(6.dp))
            Icon(
                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                "播放状态", tint = HjAccent,
                modifier = Modifier.size(if (landscape) 20.dp else 24.dp),
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(HjLine))
}
