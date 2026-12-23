package com.github.tvbox.osc.mobile.ext.huijing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 汇璟数据层：自写适配。红果/漫画走猫包本地 spider，音乐走猫包解析，抖音走 web feed。 */
object HuijingApi {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun get(url: String, referer: String = "", cookie: String = ""): String =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 12000; c.readTimeout = 18000
            c.setRequestProperty("User-Agent", UA)
            if (referer.isNotEmpty()) c.setRequestProperty("Referer", referer)
            if (cookie.isNotEmpty()) c.setRequestProperty("Cookie", cookie)
            c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

    suspend fun postJson(url: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 12000; c.readTimeout = 25000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", UA)
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val text = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "{}"
        JSONObject(text)
    }

    // ---------- 红果剧场（猫包 hongguo_kore spider） ----------
    data class Drama(val id: String, val name: String, val pic: String, val remark: String)

    private fun parseDramas(arr: JSONArray?): List<Drama> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i ->
            val o = arr.optJSONObject(i) ?: JSONObject()
            Drama(
                o.optString("vod_id"), o.optString("vod_name"),
                o.optString("vod_pic"), o.optString("vod_remarks"),
            )
        }.filter { it.id.isNotEmpty() && it.name.isNotEmpty() }
    }

    suspend fun hongguoHome(): Pair<List<Pair<String, String>>, List<Drama>> {
        val r = postJson("http://127.0.0.1:36987/spider/hongguo_kore/3/home", JSONObject())
        val classes = r.optJSONArray("class")
        val cats = if (classes == null) emptyList() else List(classes.length()) { i ->
            val o = classes.optJSONObject(i) ?: JSONObject()
            o.optString("type_id") to o.optString("type_name")
        }.filter { it.first.isNotEmpty() }
        var list = parseDramas(r.optJSONArray("list"))
        if (list.isEmpty()) {
            val v = postJson("http://127.0.0.1:36987/spider/hongguo_kore/3/homeVod", JSONObject())
            list = parseDramas(v.optJSONArray("list"))
        }
        return cats to list
    }

    suspend fun hongguoCategory(tid: String, page: Int): List<Drama> {
        val r = postJson(
            "http://127.0.0.1:36987/spider/hongguo_kore/3/category",
            JSONObject().put("tid", tid).put("pg", page).put("page", page),
        )
        return parseDramas(r.optJSONArray("list"))
    }

    suspend fun hongguoSearch(keyword: String): List<Drama> {
        val r = postJson(
            "http://127.0.0.1:36987/spider/hongguo_kore/3/search",
            JSONObject().put("wd", keyword).put("keyword", keyword),
        )
        return parseDramas(r.optJSONArray("list"))
    }

    // ---------- 阅漫：鸭鸭漫画（光鸭「漫画」夹，猫包 gn-gy） ----------
    data class Comic(val id: String, val name: String, val cover: String)

    suspend fun comicList(): List<Comic> {
        val r = postJson("http://127.0.0.1:8888/spider/mymovie/3/gn-gy/list", JSONObject())
        val arr = r.optJSONArray("list") ?: r.optJSONArray("data") ?: JSONArray()
        return List(arr.length()) { i ->
            val o = arr.optJSONObject(i) ?: JSONObject()
            Comic(
                o.optString("id").ifEmpty { o.optString("name") },
                o.optString("name").ifEmpty { o.optString("title") },
                o.optString("cover").ifEmpty { o.optString("pic") },
            )
        }.filter { it.name.isNotEmpty() }
    }

    // ---------- 音乐：网易搜索 + 猫包 LX 解析 ----------
    data class Track(val id: String, val title: String, val artist: String, val cover: String, val durationMs: Long)

    suspend fun musicSearch(keyword: String): List<Track> {
        val body = get("https://music.163.com/api/cloudsearch/pc?s=${enc(keyword)}&type=1&limit=30&offset=0")
        val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return List(songs.length()) { i ->
            val s = songs.getJSONObject(i)
            val ar = s.optJSONArray("ar")
            val artist = if (ar == null) "" else List(ar.length()) { ar.getJSONObject(it).optString("name") }
                .filter { it.isNotEmpty() }.joinToString(" / ")
            Track(
                s.optLong("id").toString(), s.optString("name"), artist,
                s.optJSONObject("al")?.optString("picUrl") ?: "", s.optLong("dt"),
            )
        }
    }

    suspend fun musicResolve(t: Track): String {
        val q = "source=netease&id=${enc(t.id)}&name=${enc(t.title)}&artist=${enc(t.artist)}" +
            "&cover=${enc(t.cover)}&duration=${t.durationMs}"
        val r = JSONObject(get("http://127.0.0.1:1344/website/guangyapan/amresolve297?$q"))
        return r.optString("url")
    }

    // ---------- 抖音竖屏流（web feed，游客） ----------
    data class DyVideo(
        val id: String, val desc: String, val author: String, val avatar: String,
        val cover: String, val playUrl: String, val likeCount: Long, val commentCount: Long,
    )

    suspend fun douyinFeed(category: String = "推荐"): List<DyVideo> {
        val url = "https://www.douyin.com/aweme/v1/web/tab/feed/?device_platform=webapp&aid=6383" +
            "&channel=channel_pc_web&count=10&pull_type=1&refresh_index=1&tag=${enc(category)}"
        val body = get(url, referer = "https://www.douyin.com/", cookie = HuijingStore.dyCookie)
        return parseDyFeed(body)
    }

    /** 解析 aweme feed JSON（原生请求与官方页拦截共用）；无 play_addr 的条目丢弃。 */
    fun parseDyFeed(body: String): List<DyVideo> {
        val root = JSONObject(body)
        val arr = root.optJSONArray("aweme_list") ?: root.optJSONArray("data") ?: JSONArray()
        val out = mutableListOf<DyVideo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val aweme = o.optJSONObject("aweme_info") ?: o
            val video = aweme.optJSONObject("video") ?: continue
            val play = video.optJSONObject("play_addr")?.optJSONArray("url_list")?.optString(0) ?: ""
            if (play.isEmpty()) continue
            val author = aweme.optJSONObject("author")
            out += DyVideo(
                aweme.optString("aweme_id"), aweme.optString("desc"),
                author?.optString("nickname") ?: "",
                author?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0) ?: "",
                video.optJSONObject("cover")?.optJSONArray("url_list")?.optString(0) ?: "",
                play,
                aweme.optJSONObject("statistics")?.optLong("digg_count") ?: 0,
                aweme.optJSONObject("statistics")?.optLong("comment_count") ?: 0,
            )
        }
        return out
    }

    // ---------- 抖音登录（手机号验证码 / 扫码，用户在插件内填） ----------
    suspend fun dySendCode(phone: String): String {
        val body = get(
            "https://www.douyin.com/passport/web/send_code/?aid=6383&mobile=${enc(phone)}" +
                "&type=3731&is6Digits=1",
            referer = "https://www.douyin.com/",
        )
        val r = JSONObject(body)
        val desc = r.optString("description").ifEmpty { r.optString("message") }
        check(r.optInt("error_code", -1) == 0) { desc.ifEmpty { "发码失败（可能需图形验证码/签名）" } }
        return "验证码已发送"
    }

    suspend fun dyLogin(phone: String, code: String): String {
        val body = get(
            "https://www.douyin.com/passport/web/login/?aid=6383&mobile=${enc(phone)}&code=${enc(code)}",
            referer = "https://www.douyin.com/",
        )
        val r = JSONObject(body)
        check(r.optInt("error_code", -1) == 0) {
            r.optString("description").ifEmpty { "登录失败（验证码错误或需图形验证）" }
        }
        return body
    }

    // ---------- 听书：酷我听书公开接口 ----------
    data class Book(val id: String, val name: String, val cover: String, val author: String)

    suspend fun audioSearch(keyword: String): List<Book> {
        val body = get(
            "https://search.kuwo.cn/r.s?all=${enc(keyword)}&ft=album&itemset=web_2013" +
                "&client=kt&pn=0&rn=30&rformat=json&encoding=utf8",
        )
        val arr = JSONObject(body).optJSONArray("abslist") ?: return emptyList()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Book(
                o.optString("ALBUMID"), o.optString("NAME"),
                o.optString("hts_PIC").ifEmpty { o.optString("PIC") }, o.optString("ARTIST"),
            )
        }.filter { it.name.isNotEmpty() }
    }
}
