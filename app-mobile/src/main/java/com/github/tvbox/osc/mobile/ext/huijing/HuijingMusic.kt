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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
// 照猫包 Apple Music 原版抄（Kimura 截图 workspace/user/files/1001494745_1_pni3.jpg）：
// 浅色底、现在就听+右上平台胶囊、猜你喜欢/听歌雷达双大卡、为你推荐换一批、
// 频道换一批+频道/歌单分段、九宫格频道卡、底栏主页/资料库/统计/搜索。
// 尺寸照 GD音乐已量原版值：标题26、底栏高56图标24字10圆角28、迷你58封面44、
// 歌曲行封面56圆角8名16副13。横屏紧凑竖屏原样。
private val HjBg = Color(0xFFF7F5F2)
private val HjFg = Color(0xFF1A1C22)
private val HjDim = Color(0xFF7A7F8C)
private val HjCard = Color.White
private val HjLine = Color(0xFFE6E1DA)
private val HjAccent = Color(0xFFE5484D)
private val HjErrorRed = Color(0xFFE5484D)

private enum class HjMusicTab(val label: String) {
    HOME("主页"), LIBRARY("资料库"), STATS("统计"), SEARCH("搜索")
}

private fun hjFmtTime(ms: Long): String {
    if (ms <= 0) return ""
    val sec = ms / 1000
    return "%d:%02d".format(sec / 60, sec % 60)
}

@Composable
fun HjMusicPane() {
    val landscape = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(HjMusicTab.HOME) }
    var platform by remember { mutableStateOf(HjPlatform.WY) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    var charts by remember { mutableStateOf<HjHomeCharts?>(null) }
    var results by remember { mutableStateOf<List<HjSong>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var searchLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loadGeneration by remember { mutableIntStateOf(0) }
    var guessOffset by remember { mutableIntStateOf(0) }
    var recOffset by remember { mutableIntStateOf(0) }
    var channelOffset by remember { mutableIntStateOf(0) }
    var channelMode by remember { mutableStateOf(0) } // 0频道 1歌单
    var channelLoading by remember { mutableStateOf<String?>(null) }

    var queue by remember { mutableStateOf<List<HjSong>>(emptyList()) }
    var queueIndex by remember { mutableIntStateOf(-1) }
    var isPlaying by remember { mutableStateOf(false) }
    var playLoading by remember { mutableStateOf(false) }
    var playError by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playGeneration by remember { mutableIntStateOf(0) }
    val current: HjSong? = queue.getOrNull(queueIndex)

    BackHandler(enabled = tab != HjMusicTab.HOME) { tab = HjMusicTab.HOME }
    DisposableEffect(Unit) {
        onDispose {
            playGeneration++
            runCatching { player?.release() }
            player = null
        }
    }

    suspend fun loadCharts(p: HjPlatform) {
        val generation = ++loadGeneration
        charts = null; loading = true; error = null
        guessOffset = 0; recOffset = 0
        runCatching {
            val c = HjMusicApi.homeCharts(p)
            if (generation != loadGeneration) return
            charts = c
            HjLog.add("music", "${p.label}榜单 ${c.hotName}${c.hot.size}/${c.recName}${c.rec.size}/${c.freshName}${c.fresh.size}")
            if (c.hot.isEmpty() && c.rec.isEmpty() && c.fresh.isEmpty())
                error = "${p.label}榜单加载失败，检查网络后重试"
        }.onFailure {
            if (generation != loadGeneration) return
            error = "${p.label}榜单加载失败：${it.message ?: ""}"
        }
        if (generation == loadGeneration) loading = false
    }

    suspend fun doSearch(p: HjPlatform, kw: String) {
        val generation = ++loadGeneration
        results = emptyList(); searchLoading = true; error = null
        runCatching {
            val list = HjMusicApi.search(p, kw)
            if (generation != loadGeneration) return
            results = list
            HjLog.add("music", "${p.label}搜索「$kw」返回${list.size}首")
            if (list.isEmpty()) error = "${p.label}没搜到「$kw」，换个词或换个平台试试"
        }.onFailure {
            if (generation != loadGeneration) return
            error = "${p.label}搜索失败：${it.message ?: ""}"
        }
        if (generation == loadGeneration) searchLoading = false
    }

    LaunchedEffect(platform, reloadKey) {
        loadCharts(platform)
        if (keyword.isNotBlank()) doSearch(platform, keyword)
    }

    fun togglePlay() {
        val mp = player ?: return
        runCatching {
            if (isPlaying) { mp.pause(); isPlaying = false }
            else { mp.start(); isPlaying = true; playError = null }
        }.onFailure { playError = "播放失败：${it.message ?: "未知错误"}" }
    }

    fun playAt(index: Int) {
        val song = queue.getOrNull(index) ?: return
        val generation = ++playGeneration
        queueIndex = index; playError = null; playLoading = true; isPlaying = false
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
                    playLoading = false; playError = null
                    it.start(); isPlaying = true
                    HuijingStore.addHistory(song.title)
                    HjLog.add("music", "播放 ${song.platform.label} ${song.title} - ${song.artist}")
                }
                mp.setOnCompletionListener {
                    if (generation != playGeneration) return@setOnCompletionListener
                    if (queueIndex < queue.lastIndex) playAt(queueIndex + 1) else isPlaying = false
                }
                mp.setOnErrorListener { p, _, _ ->
                    if (generation != playGeneration) return@setOnErrorListener true
                    if (runCatching { p.isPlaying }.getOrDefault(false)) {
                        playError = null; return@setOnErrorListener true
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
        if (current?.key == songs.getOrNull(index)?.key && player != null && !playLoading) {
            togglePlay(); return
        }
        queue = songs; playAt(index)
    }

    fun playChannel(name: String, kw: String) {
        if (channelLoading != null) return
        channelLoading = name; error = null
        scope.launch {
            val songs = runCatching { HjMusicApi.search(platform, kw) }.getOrDefault(emptyList())
            channelLoading = null
            if (songs.isNotEmpty()) playList(songs, 0)
            else error = "${platform.label}$name 频道没取到歌曲，换个平台试试"
        }
    }

    Column(Modifier.fillMaxSize().background(HjBg)) {
        // 顶栏：主页=现在就听，其它页签同字号标题；右上平台胶囊（原版形态）
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = if (landscape) 6.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (tab == HjMusicTab.HOME) "现在就听" else tab.label,
                color = HjFg, fontSize = if (landscape) 22.sp else 26.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            HjPlatformPill(platform) { platform = it }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                HjMusicTab.HOME -> HjHomeTab(
                    charts, loading, error, landscape,
                    guessOffset, recOffset, channelOffset, channelMode, channelLoading,
                    current?.key, isPlaying,
                    onRetry = { reloadKey++ },
                    onGuessBatch = { guessOffset++ },
                    onRecBatch = { recOffset += 6 },
                    onChannelBatch = { channelOffset += 3 },
                    onChannelMode = { channelMode = it },
                    onPlayList = { songs, i -> playList(songs, i) },
                    onChannel = { name, kw -> playChannel(name, kw) },
                )
                HjMusicTab.LIBRARY -> HjLibraryTab(charts, current?.key, isPlaying) { songs, i ->
                    playList(songs, i)
                }
                HjMusicTab.STATS -> HjStatsTab(queue.size, platform)
                HjMusicTab.SEARCH -> HjSearchTab(
                    platform, results, searchLoading, error, landscape,
                    current?.key, isPlaying,
                    onSearch = { kw ->
                        keyword = kw
                        scope.launch { doSearch(platform, kw) }
                    },
                    onPlayList = { songs, i -> playList(songs, i) },
                )
            }
        }
        playError?.let { msg ->
            Text(
                msg, color = HjErrorRed, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        current?.let { song ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 2.dp).height(58.dp)
                    .shadow(8.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(HjCard, Color(0xFFFFE3E6))))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    song.cover, song.title,
                    Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF2A2D36)),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = HjFg, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${song.artist} · ${song.platform.label}", color = HjAccent, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (playLoading) CircularProgressIndicator(Modifier.size(24.dp), color = HjAccent)
                Icon(Icons.Rounded.SkipPrevious, "上一首", tint = HjFg,
                    modifier = Modifier.size(30.dp).clickable {
                        if (queue.isNotEmpty()) playAt((queueIndex - 1 + queue.size) % queue.size)
                    })
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "播放暂停",
                    tint = HjFg, modifier = Modifier.size(32.dp).clickable { togglePlay() },
                )
                Icon(Icons.Rounded.SkipNext, "下一首", tint = HjFg,
                    modifier = Modifier.size(30.dp).clickable {
                        if (queue.isNotEmpty()) playAt((queueIndex + 1) % queue.size)
                    })
            }
        }
        // 底栏照原版：高56圆角28渐变，主页/资料库/统计/搜索
        Row(
            Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, top = 4.dp, bottom = 4.dp)
                .height(56.dp).shadow(10.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFFFFF3E2), Color(0xFFE8F6EC), Color(0xFFFFE9EC))
                    )
                ).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            val icons = mapOf(
                HjMusicTab.HOME to Icons.Rounded.Home,
                HjMusicTab.LIBRARY to Icons.Rounded.LibraryMusic,
                HjMusicTab.STATS to Icons.Rounded.BarChart,
                HjMusicTab.SEARCH to Icons.Rounded.Search,
            )
            HjMusicTab.entries.forEach { t ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { tab = t }
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Icon(icons[t]!!, t.label, tint = if (t == tab) HjAccent else HjDim,
                        modifier = Modifier.size(24.dp))
                    Text(t.label, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1,
                        color = if (t == tab) HjAccent else HjDim)
                }
            }
        }
    }
}

@Composable
private fun HjPlatformPill(platform: HjPlatform, onChange: (HjPlatform) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.shadow(4.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                .background(HjCard).clickable { open = !open }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(HjAccent))
            Spacer(Modifier.width(7.dp))
            Text(platform.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = HjFg)
            Text("  ▾", fontSize = 13.sp, color = HjAccent)
        }
        if (open) {
            Column(
                Modifier.padding(top = 46.dp).clip(RoundedCornerShape(14.dp)).background(HjCard)
                    .shadow(8.dp, RoundedCornerShape(14.dp)).padding(6.dp)
            ) {
                HjPlatform.entries.forEach { p ->
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .background(if (p == platform) HjAccent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onChange(p); open = false }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(p.label, fontSize = 15.sp,
                            color = if (p == platform) HjAccent else HjFg)
                        Spacer(Modifier.width(36.dp))
                        Text("${p.sourceCount}源", fontSize = 13.sp, color = HjDim)
                    }
                }
            }
        }
    }
}

private data class HjChannel(val name: String, val label: String, val color: Color, val keyword: String)

private val HjChannels = listOf(
    HjChannel("热歌", "热歌", Color(0xFFF0567A), "热门歌曲"),
    HjChannel("流行", "网络流行", Color(0xFF7B5CF0), "流行歌曲"),
    HjChannel("情歌", "情歌", Color(0xFFF2789F), "情歌"),
    HjChannel("KTV", "KTV必点", Color(0xFF4A7DFF), "KTV必点"),
    HjChannel("经典", "经典", Color(0xFF22335C), "经典老歌"),
    HjChannel("摇滚", "摇滚", Color(0xFFE4572E), "摇滚"),
    HjChannel("古风", "古风", Color(0xFFB89B5E), "古风歌曲"),
    HjChannel("官方", "官方", Color(0xFF2FBF71), "官方推荐"),
    HjChannel("民谣", "民谣", Color(0xFFE8A33D), "民谣"),
)

@Composable
private fun HjSectionHead(title: String, landscape: Boolean, onBatch: (() -> Unit)? = null,
                          extra: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (landscape) 8.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = HjFg, fontSize = if (landscape) 18.sp else 21.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        if (onBatch != null) {
            Text("换一批", color = HjAccent, fontSize = 15.sp,
                modifier = Modifier.clickable { onBatch() }.padding(horizontal = 6.dp, vertical = 4.dp))
        }
        extra?.invoke()
    }
}

@Composable
private fun HjBigCard(badge: String, badgeColor: Color, song: HjSong?, landscape: Boolean,
                      modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.aspectRatio(if (landscape) 1.5f else 0.92f)
            .clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2D36))
            .clickable(enabled = song != null) { onClick() }
    ) {
        if (song != null) {
            AsyncImage(song.cover, song.title, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                    )
                )
            )
        }
        Row(
            Modifier.padding(12.dp).clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.35f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(3.dp).height(12.dp).clip(RoundedCornerShape(2.dp)).background(badgeColor))
            Spacer(Modifier.width(6.dp))
            Text(badge, color = Color.White, fontSize = 12.sp)
        }
        if (song != null) {
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Text(song.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun HjHomeTab(
    charts: HjHomeCharts?, loading: Boolean, error: String?, landscape: Boolean,
    guessOffset: Int, recOffset: Int, channelOffset: Int, channelMode: Int,
    channelLoading: String?, currentKey: String?, isPlaying: Boolean,
    onRetry: () -> Unit, onGuessBatch: () -> Unit, onRecBatch: () -> Unit,
    onChannelBatch: () -> Unit, onChannelMode: (Int) -> Unit,
    onPlayList: (List<HjSong>, Int) -> Unit, onChannel: (String, String) -> Unit,
) {
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = HjAccent)
        }
        return
    }
    if (error != null && charts == null) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(error, color = HjDim, fontSize = 14.sp)
            Spacer(Modifier.height(14.dp))
            Text("重试", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(HjAccent)
                    .clickable { onRetry() }.padding(horizontal = 28.dp, vertical = 9.dp))
        }
        return
    }
    val c = charts ?: return
    val guess = c.hot.getOrNull(if (c.hot.isEmpty()) 0 else guessOffset % c.hot.size)
    val radar = c.rec.getOrNull(if (c.rec.isEmpty()) 0 else guessOffset % c.rec.size)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            error?.let {
                Text(it, color = HjAccent, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            // 猜你喜欢 / 听歌雷达双大卡，点卡整榜队列播放，换一批轮换封面歌
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HjBigCard("猜你喜欢", HjAccent, guess, landscape, Modifier.weight(1f)) {
                    guess?.let { onPlayList(c.hot, c.hot.indexOf(it)) }
                }
                HjBigCard("听歌雷达", Color(0xFF4A7DFF), radar, landscape, Modifier.weight(1f)) {
                    radar?.let { onPlayList(c.rec, c.rec.indexOf(it)) }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Text("换一批", color = HjAccent, fontSize = 14.sp,
                    modifier = Modifier.clickable { onGuessBatch() }
                        .padding(horizontal = 6.dp, vertical = 4.dp))
            }
        }
        item {
            HjSectionHead("为你推荐", landscape, onRecBatch)
            val recSongs = if (c.rec.isEmpty()) emptyList()
                else List(minOf(12, c.rec.size)) { c.rec[(recOffset + it) % c.rec.size] }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(recSongs) { song ->
                    Column(Modifier.width(128.dp).clickable {
                        onPlayList(c.rec, c.rec.indexOf(song))
                    }) {
                        AsyncImage(song.cover, song.title,
                            Modifier.fillMaxWidth().aspectRatio(1f)
                                .clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A2D36)),
                            contentScale = ContentScale.Crop)
                        Text(song.title, color = HjFg, fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        Text(song.artist, color = HjDim, fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item {
            HjSectionHead("频道", landscape, onChannelBatch) {
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFEDEAE4)).padding(3.dp)
                ) {
                    listOf("频道", "歌单").forEachIndexed { i, label ->
                        Text(
                            label, fontSize = 14.sp,
                            color = if (channelMode == i) HjFg else HjDim,
                            fontWeight = if (channelMode == i) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(if (channelMode == i) HjCard else Color.Transparent)
                                .clickable { onChannelMode(i) }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            if (channelMode == 0) {
                val channels = List(HjChannels.size) {
                    HjChannels[(channelOffset + it) % HjChannels.size]
                }
                Column(
                    Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    channels.chunked(if (landscape) 6 else 3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { ch ->
                                Column(Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier.fillMaxWidth().aspectRatio(1f)
                                            .clip(RoundedCornerShape(16.dp)).background(ch.color)
                                            .clickable(enabled = channelLoading == null) {
                                                onChannel(ch.name, ch.keyword)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (channelLoading == ch.name) {
                                            CircularProgressIndicator(color = Color.White)
                                        } else {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(ch.name, color = Color.White,
                                                    fontSize = if (landscape) 18.sp else 24.sp,
                                                    fontWeight = FontWeight.Bold)
                                                Text("CHANNEL",
                                                    color = Color.White.copy(alpha = 0.8f),
                                                    fontSize = 10.sp)
                                            }
                                        }
                                    }
                                    Text(ch.label, color = HjFg, fontSize = 13.sp,
                                        modifier = Modifier.padding(top = 5.dp))
                                }
                            }
                            repeat((if (landscape) 6 else 3) - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                // 歌单：当前平台三榜真歌单，点开整榜队列播放
                val playlists = listOf(
                    c.hotName to c.hot, c.recName to c.rec, c.freshName to c.fresh,
                ).filter { it.second.isNotEmpty() }
                Column(
                    Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    playlists.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { (name, songs) ->
                                Column(Modifier.weight(1f).clickable { onPlayList(songs, 0) },
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    AsyncImage(songs.firstOrNull()?.cover ?: "", name,
                                        Modifier.fillMaxWidth().aspectRatio(1f)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color(0xFF2A2D36)),
                                        contentScale = ContentScale.Crop)
                                    Text(name, color = HjFg, fontSize = 13.sp, maxLines = 1,
                                        modifier = Modifier.padding(top = 5.dp))
                                    Text("${songs.size} 首", color = HjDim, fontSize = 12.sp)
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        item { HjSectionHead(c.freshName, landscape) }
        itemsIndexed(c.fresh.take(30)) { i, song ->
            HjSongRow(song, i, currentKey == song.key, isPlaying, landscape) {
                onPlayList(c.fresh, i)
            }
        }
    }
}

@Composable
private fun HjSearchTab(
    platform: HjPlatform, results: List<HjSong>, loading: Boolean, error: String?,
    landscape: Boolean, currentKey: String?, isPlaying: Boolean,
    onSearch: (String) -> Unit, onPlayList: (List<HjSong>, Int) -> Unit,
) {
    var q by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = q, onValueChange = { q = it },
                placeholder = { Text("在${platform.label}搜歌名、歌手", color = HjDim) },
                singleLine = true, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = HjFg, unfocusedTextColor = HjFg,
                    focusedContainerColor = HjCard, unfocusedContainerColor = HjCard,
                    focusedBorderColor = HjAccent, unfocusedBorderColor = HjLine,
                ),
            )
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(HjAccent)
                    .clickable { if (q.isNotBlank()) onSearch(q.trim()) }
                    .padding(horizontal = 20.dp, vertical = 13.dp)
            ) {
                Text("搜索", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = HjAccent)
            }
        }
        error?.let {
            Text(it, color = HjAccent, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
        }
        if (!loading && results.isEmpty() && error == null) {
            Text("切平台在右上角，搜到的歌点开直接播", color = HjDim, fontSize = 14.sp,
                modifier = Modifier.padding(20.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(results) { i, song ->
                HjSongRow(song, i, currentKey == song.key, isPlaying, landscape) {
                    onPlayList(results, i)
                }
            }
        }
    }
}

@Composable
private fun HjLibraryTab(
    charts: HjHomeCharts?, currentKey: String?, isPlaying: Boolean,
    onPlayList: (List<HjSong>, Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(setOf("recent")) }
    fun toggle(key: String) {
        expanded = if (key in expanded) expanded - key else expanded + key
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        // 最近播放：真实播放历史（歌名），点开在当前榜单里找同名歌播放，找不到不假播
        item {
            HjLibraryHead(Icons.Rounded.History, "最近播放", HuijingStore.history.size,
                "recent" in expanded) { toggle("recent") }
        }
        if ("recent" in expanded) {
            if (HuijingStore.history.isEmpty()) {
                item {
                    Text("还没有播放记录", color = HjDim, fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                }
            } else {
                items(HuijingStore.history.toList()) { title ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val all = (charts?.hot ?: emptyList()) +
                                (charts?.rec ?: emptyList()) + (charts?.fresh ?: emptyList())
                            val idx = all.indexOfFirst { it.title == title }
                            if (idx >= 0) onPlayList(all, idx)
                        }.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = HjAccent,
                            modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(title, color = HjFg, fontSize = 16.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(0.7.dp)
                        .background(HjDim.copy(alpha = 0.18f)))
                }
            }
        }
        // 榜单歌单：当前平台三榜，数量真实，展开点歌播放
        val playlists = listOfNotNull(
            charts?.let { "hot" to (it.hotName to it.hot) },
            charts?.let { "rec" to (it.recName to it.rec) },
            charts?.let { "fresh" to (it.freshName to it.fresh) },
        )
        playlists.forEach { (key, pair) ->
            val (name, songs) = pair
            item(key = "lib-$key") {
                HjLibraryHead(Icons.Rounded.MusicNote, name, songs.size, key in expanded) {
                    toggle(key)
                }
            }
            if (key in expanded) {
                itemsIndexed(songs.take(30), key = { _, s -> "lib-$key-${s.key}" }) { i, song ->
                    HjSongRow(song, i, currentKey == song.key, isPlaying, false) {
                        onPlayList(songs, i)
                    }
                }
            }
        }
    }
}

@Composable
private fun HjLibraryHead(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String,
                          count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { onToggle() }
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, title, tint = HjAccent, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(18.dp))
            Text(title, color = HjFg, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("$count", color = HjDim, fontSize = 16.sp)
            Spacer(Modifier.width(6.dp))
            Icon(
                if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.ChevronRight,
                if (expanded) "收起" else "展开", tint = HjDim, modifier = Modifier.size(19.dp),
            )
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(0.7.dp)
            .background(HjDim.copy(alpha = 0.18f)))
    }
}

@Composable
private fun HjStatsTab(queueSize: Int, platform: HjPlatform) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        listOf(
            "最近播放" to "${HuijingStore.history.size} 首",
            "当前队列" to "$queueSize 首",
            "当前平台" to "${platform.label} · ${platform.sourceCount}源",
        ).forEach { (title, value) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HjCard)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, color = HjDim, fontSize = 15.sp)
                Spacer(Modifier.weight(1f))
                Text(value, color = HjFg, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("统计只存在本机", color = HjDim, fontSize = 13.sp)
    }
}

/** 歌曲行照原版尺寸：封面56圆角8、名16、副13，横屏紧凑一档 */
@Composable
private fun HjSongRow(
    song: HjSong, index: Int, isCurrent: Boolean, isPlaying: Boolean,
    landscape: Boolean, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = if (landscape) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${index + 1}", color = if (index < 3) HjAccent else HjDim,
            fontSize = if (landscape) 13.sp else 15.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.width(if (landscape) 24.dp else 30.dp),
        )
        AsyncImage(
            song.cover, song.title,
            Modifier.size(if (landscape) 44.dp else 56.dp)
                .clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2D36)),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(if (landscape) 9.dp else 12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, color = if (isCurrent) HjAccent else HjFg,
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
}
