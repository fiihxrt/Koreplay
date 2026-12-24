package com.github.tvbox.osc.mobile.ext.huijing

import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 全程诊断日志：脱敏（cookie/token/签名不进日志），我的页可查看/复制/导出。 */
object HjLog {
    val lines = mutableStateListOf<String>()
    fun add(tag: String, msg: String) {
        val clean = msg.replace(Regex("(?i)(sessionid|sid_tt|uid_tt|cookie|token|a_bogus|msToken)=[^&;\\s]+"), "$1=***")
            .take(300)
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA).format(java.util.Date())
        synchronized(lines) {
            lines.add(0, "$t [$tag] $clean")
            while (lines.size > 300) lines.removeAt(lines.lastIndex)
        }
        android.util.Log.i("Huijing", "[$tag] $clean")
    }
    fun text(): String = synchronized(lines) { lines.reversed().joinToString("\n") }
}

/** 汇璟数据层：自写适配。红果/漫画走猫包本地 spider，音乐走猫包解析，抖音走 web feed。 */
object HuijingApi {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun get(url: String, referer: String = "", cookie: String = "", ua: String = UA): String =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 12000; c.readTimeout = 18000
            c.setRequestProperty("User-Agent", ua)
            if (referer.isNotEmpty()) c.setRequestProperty("Referer", referer)
            if (cookie.isNotEmpty()) c.setRequestProperty("Cookie", cookie)
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            HjLog.add("http", "$code ${url.substringBefore('?')} len=${text.length}")
            text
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
        HjLog.add("hongguo", "home 请求猫包 127.0.0.1:36987/spider/hongguo_kore/3/home")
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
        HjLog.add("hongguo", "home 分类${cats.size} 海报${list.size}")
        return cats to list
    }

    suspend fun hongguoCategory(tid: String, page: Int): List<Drama> {
        val r = postJson(
            "http://127.0.0.1:36987/spider/hongguo_kore/3/category",
            // 猫包 hkCategory 把 inReq 传给原 category 读 body.id，只传 tid 时
            // id 为空恒回退排行榜，五分类同一批（本地启动猫包实测）；id+tid 都传才真换。
            JSONObject().put("id", tid).put("tid", tid).put("pg", page).put("page", page),
        )
        val out = parseDramas(r.optJSONArray("list"))
        HjLog.add("hongguo", "category tid=$tid 海报${out.size}")
        return out
    }

    suspend fun hongguoSearch(keyword: String): List<Drama> {
        val r = postJson(
            "http://127.0.0.1:36987/spider/hongguo_kore/3/search",
            JSONObject().put("wd", keyword).put("keyword", keyword),
        )
        val out = parseDramas(r.optJSONArray("list"))
        HjLog.add("hongguo", "search 海报${out.size}")
        return out
    }

    /** 相关作品：按核心剧名搜索同系列各季（实测搜索返回各季条目），按季号排序。 */
    suspend fun hongguoRelated(drama: Drama): List<Drama> {
        val core = drama.name.replace(Regex("第[0-9一二三四五六七八九十百]+季.*$"), "").trim()
        if (core.isEmpty()) return emptyList()
        val hits = runCatching { hongguoSearch(core) }.getOrDefault(emptyList())
            .filter { it.name.startsWith(core) }
        val cn = mapOf('一' to 1,'二' to 2,'三' to 3,'四' to 4,'五' to 5,'六' to 6,'七' to 7,'八' to 8,'九' to 9)
        fun seasonNum(name: String): Int {
            val m = Regex("第([0-9]+)季").find(name)
            if (m != null) return m.groupValues[1].toIntOrNull() ?: 99
            val c = Regex("第([一二三四五六七八九十]+)季").find(name)?.groupValues?.get(1) ?: return 1
            if (c == "十") return 10
            if (c.startsWith("十")) return 10 + (cn[c.last()] ?: 0)
            if (c.endsWith("十")) return (cn[c.first()] ?: 1) * 10
            if (c.contains("十")) return (cn[c.first()] ?: 1) * 10 + (cn[c.last()] ?: 0)
            return cn[c.first()] ?: 99
        }
        val out = hits.distinctBy { it.id }.sortedBy { seasonNum(it.name) }
        HjLog.add("hongguo", "相关作品 core=$core n=${out.size} ${out.joinToString("/") { it.name }}")
        return out
    }

    /** 猜你喜欢：homeVod 热榜海报，排除当前剧。 */
    suspend fun hongguoGuess(excludeId: String): List<Drama> {
        val list = runCatching { hongguoHome().second }.getOrDefault(emptyList())
            .filter { it.id != excludeId }
        HjLog.add("hongguo", "猜你喜欢 n=${list.size}")
        return list
    }

    /** 红果一集：集名 + vid（detail vod_play_url 解析）。 */
    data class Episode(val name: String, val vid: String)

    /** 红果详情：来源 key/线路 flag/集数列表，插件内选集播放用，不跳壳子详情。 */
    data class Season(val flag: String, val episodes: List<Episode>)

    data class DramaDetail(
        val key: String, val flag: String, val episodes: List<Episode>,
        val name: String, val pic: String, val remark: String, val content: String,
        // 全部季（头像点击看）：各季线路分组，排除全季连播聚合线；选集抽屉仍用当前季 episodes
        val seasons: List<Season> = emptyList(),
        // 逐集真点赞/评论数（猫包 v305 vod_detail.ep_stats，App详情 video_list digged_count/comment_count）
        val likeByVid: Map<String, Long> = emptyMap(),
        val commentByVid: Map<String, Long> = emptyMap(),
        val followedCnt: Long = 0, // 追剧/收藏人数 followed_cnt
        val score: String = "", // 红果分，无字段为空显未开分
        val reviews: List<HgReview> = emptyList(),
        val reviewCount: Long = 0, // 剧评总数 review_count（原生9180那种）
        val stats: List<Pair<String, String>> = emptyList(), // 播放/热度/追剧
        val celebrities: List<Pair<String, String>> = emptyList(), // 演员名 to 头像
        val subTitles: List<String> = emptyList(),
    )
    data class HgReview(val author: String, val avatar: String, val content: String,
        val score: Double, val likes: Long, val time: String = "", val replies: Long = 0)
    data class HgReviewPage(val total: Long, val list: List<HgReview>,
        val cursor: String, val hasMore: Boolean)

    // detail 缓存：实测单次 detail 约 1.7s/178KB，选集抽屉每次打开都重拉是卡顿主因之一。
    private val detailCache = java.util.concurrent.ConcurrentHashMap<String, DramaDetail>()

    /**
     * detail 取集数：kore 源失败/空集自动试另一个红果源 hongguo（猫包 v300 游客重置在 spider 内）。
     * 线路选择：detail 首线常是「全季连播1232集」聚合线（实测《伪人降临第八季》8 线：
     * 全季连播1232/第八季295/第一季136…），旧代码取首线导致选集 1426 集全季聚合。
     * 改取与剧名季号匹配的线路（如「第八季」），其次集数与 vod_remarks「全295集」吻合的
     * 非聚合线，再其次首条非聚合线。
     */
    suspend fun hongguoDetail(dramaId: String, force: Boolean = false): DramaDetail {
        if (!force) detailCache[dramaId]?.let { return it }
        var lastError: Exception? = null
        for (key in listOf("hongguo_kore", "hongguo")) {
            try {
                val detail = postJson(
                    "http://127.0.0.1:36987/spider/$key/3/detail",
                    JSONObject().put("id", dramaId),
                )
                val vod = detail.optJSONArray("list")?.optJSONObject(0) ?: detail
                val name = vod.optString("vod_name")
                val remarks = vod.optString("vod_remarks")
                val flags = vod.optString("vod_play_from").split("$$$")
                val lines = vod.optString("vod_play_url").split("$$$")
                fun parseEps(line: String) = line.split("#").mapNotNull { part ->
                    val vid = part.substringAfterLast("$").trim()
                    if (vid.isEmpty()) null
                    else Episode(part.substringBeforeLast("$").trim().ifEmpty { "第${vid}集" }, vid)
                }
                val remarkCount = Regex("(\\d+)\\s*集").find(remarks)?.groupValues?.get(1)?.toIntOrNull()
                val candidates = lines.indices.map { i ->
                    Triple(flags.getOrElse(i) { "" }, i, parseEps(lines[i]))
                }.filter { it.third.isNotEmpty() }
                val picked = candidates.firstOrNull { (flag, _, _) ->
                    flag.isNotEmpty() && name.contains(flag)
                } ?: candidates.firstOrNull { (flag, _, eps) ->
                    !flag.contains("全季") && !flag.contains("连播") && remarkCount != null && eps.size == remarkCount
                } ?: candidates.firstOrNull { (flag, _, _) ->
                    !flag.contains("全季") && !flag.contains("连播")
                } ?: candidates.firstOrNull()
                check(picked != null) { "红果详情无集数" }
                val (flag, _, eps) = picked
                HjLog.add(
                    "hongguo",
                    "$key detail id=$dramaId 线路=$flag 集数=${eps.size} 全部线=" +
                        candidates.joinToString("/") { "${it.first}:${it.third.size}" },
                )
                val seasons = candidates
                    .filter { (f, _, _) -> !f.contains("全季") && !f.contains("连播") }
                    .map { (f, _, e) -> Season(f.ifEmpty { "正片" }, e) }
                val vd = vod.optJSONObject("vod_detail") ?: JSONObject()
                val epStats = vd.optJSONObject("ep_stats")
                val likeByVid = mutableMapOf<String, Long>()
                val commentByVid = mutableMapOf<String, Long>()
                if (epStats != null) {
                    val keys = epStats.keys()
                    while (keys.hasNext()) {
                        val vid = keys.next(); val o = epStats.optJSONObject(vid) ?: continue
                        likeByVid[vid] = o.optLong("like"); commentByVid[vid] = o.optLong("comment")
                    }
                }
                val revArr = vd.optJSONArray("reviews")
                val reviews = if (revArr == null) emptyList() else List(revArr.length()) { i ->
                    val o = revArr.optJSONObject(i) ?: JSONObject()
                    HgReview(o.optString("author"), o.optString("avatar"), o.optString("content"),
                        o.optDouble("star", o.optDouble("score", 0.0)), o.optLong("likes"),
                        o.optString("time"), o.optLong("replies"))
                }.filter { it.content.isNotEmpty() }
                HjLog.add("hongguo", "detail真数 epStats=${likeByVid.size} followed=${vd.optLong("followed_cnt")} score=${vd.optString("score")} reviews=${reviews.size}")
                // 收藏兜底：followed_cnt 没透传时从数据条「追剧 152.6万」解析真数
                val statsList = (vd.optJSONArray("stats")?.let { a -> List(a.length()) { i ->
                    val o = a.optJSONObject(i) ?: JSONObject()
                    o.optString("label") to o.optString("value") } } ?: emptyList())
                val followed = vd.optLong("followed_cnt").takeIf { it > 0 }
                    ?: statsList.firstOrNull { it.first.contains("追剧") }?.second?.let { v ->
                        val n = v.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: 0.0
                        when {
                            v.contains("亿") -> (n * 100000000).toLong()
                            v.contains("万") -> (n * 10000).toLong()
                            else -> n.toLong()
                        }
                    } ?: 0
                val out = DramaDetail(
                    key, flag, eps, name, vod.optString("vod_pic"),
                    remarks, vod.optString("vod_content"), seasons,
                    likeByVid, commentByVid, followed,
                    vd.optString("score"), reviews, vd.optLong("review_count"),
                    statsList,
                    (vd.optJSONArray("celebrities")?.let { a -> List(a.length()) { i ->
                        val o = a.optJSONObject(i) ?: JSONObject()
                        o.optString("name") to o.optString("avatar") } } ?: emptyList())
                        .filter { it.first.isNotEmpty() },
                    (vd.optJSONArray("sub_titles")?.let { a -> List(a.length()) { a.optString(it) } }
                        ?: emptyList()),
                )
                // 点赞真数为空不缓存（app详情偶发失败），下次打开重拉补真数
                if (likeByVid.isNotEmpty() || followed > 0) detailCache[dramaId] = out
                return out
            } catch (e: Exception) {
                lastError = e
                HjLog.add("hongguo", "$key detail失败 ${e.javaClass.simpleName} ${e.message}")
            }
        }
        throw lastError ?: IllegalStateException("红果详情失败")
    }

    /** 点集取流：play 拿代理流，画质多档挑中间档首帧快。 */
    suspend fun hongguoEpisodePlayUrl(detail: DramaDetail, ep: Episode): String {
        val play = postJson(
            "http://127.0.0.1:36987/spider/${detail.key}/3/play",
            JSONObject().put("flag", detail.flag).put("id", ep.vid),
        )
        val urlNode = play.opt("url")
        val urls = when (urlNode) {
            is JSONArray -> (1 until urlNode.length() step 2).map { urlNode.optString(it) }
                .filter { it.isNotEmpty() }
            else -> listOf(play.optString("url")).filter { it.isNotEmpty() }
        }.map { if (it.startsWith("/")) "http://127.0.0.1:36987$it" else it }
        val url = urls.getOrNull(urls.size / 2) ?: ""
        HjLog.add("hongguo", "${detail.key} play ${ep.name} 档数=${urls.size} 流=${if (url.isEmpty()) "空" else url.substringBefore('?').takeLast(60)}")
        check(url.isNotEmpty()) { "红果 play 无流地址" }
        return url
    }

    data class HgComment(val id: String, val author: String, val avatar: String,
        val content: String, val timeText: String, val likeCount: Long, val replyCount: Long)
    data class HgCommentPage(val total: Long, val list: List<HgComment>, val hasMore: Boolean)

    /**
     * 红果逐集评论（猫包 hongguo_kore 扩展 comment，集级池 ct=4 游客可读）：
     * 实测返回 total=真评论数、每条 likeCount=该评论点赞；集本身点赞总数接口不给，不造假。
     */
    suspend fun hongguoComments(sid: String, vid: String, page: Int = 1): HgCommentPage {
        val r = postJson(
            "http://127.0.0.1:36987/spider/hongguo_kore/3/comment",
            JSONObject().put("ids", org.json.JSONArray().put(sid).put(vid)).put("page", page),
        )
        val arr = r.optJSONArray("list")
        val list = if (arr == null) emptyList() else List(arr.length()) { i ->
            val o = arr.optJSONObject(i) ?: JSONObject()
            val au = o.optJSONObject("author") ?: JSONObject()
            HgComment(o.optString("id"), au.optString("name"), au.optString("avatar"),
                o.optString("content"), o.optString("timeText"),
                o.optLong("likeCount"), o.optLong("replyCount"))
        }.filter { it.content.isNotEmpty() }
        val total = r.optLong("total")
        HjLog.add("hongguo", "逐集评论 sid=$sid vid=$vid total=$total n=${list.size}")
        return HgCommentPage(total, list, r.optBoolean("hasMore"))
    }

    /**
     * 剧级剧评列表（猫包 hongguo_kore 扩展 dramaReview，commentList 游标分页）：
     * detail 里 reviews 只是 3 条预览，完整列表走这里一页 20 条，total 为真总数。
     */
    suspend fun hongguoReviews(sid: String, cursor: String = ""): HgReviewPage {
        val r = postJson(
            "http://127.0.0.1:36987/spider/hongguo_kore/3/dramaReview",
            JSONObject().put("id", sid).put("cursor", cursor),
        )
        val arr = r.optJSONArray("list")
        val list = if (arr == null) emptyList() else List(arr.length()) { i ->
            val o = arr.optJSONObject(i) ?: JSONObject()
            HgReview(o.optString("author"), o.optString("avatar"), o.optString("content"),
                o.optDouble("star", o.optDouble("score", 0.0)), o.optLong("likes"),
                o.optString("time"), o.optLong("replies"))
        }.filter { it.content.isNotEmpty() }
        val total = r.optLong("total")
        HjLog.add("hongguo", "剧评 sid=$sid total=$total n=${list.size} hasMore=${r.optBoolean("hasMore")}")
        return HgReviewPage(total, list, r.optString("cursor"), r.optBoolean("hasMore"))
    }

    /** 聚推真播放：detail 首集 -> play 代理流。 */
    suspend fun hongguoFirstPlayUrl(dramaId: String): String {
        val detail = hongguoDetail(dramaId)
        return hongguoEpisodePlayUrl(detail, detail.episodes.first())
    }

    // ---------- 阅漫：鸭鸭漫画（光鸭「漫画」夹，猫包 gn-gy） ----------
    data class Comic(val id: String, val name: String, val cover: String)

    suspend fun comicList(): List<Comic> {
        // 鸭鸭漫画是 GN webhome 源（光鸭 漫画/分类/部名.zip），猫包 /gn-gy/* 在主服务；
        // 旧写法 8888/spider/mymovie/3/gn-gy/list 查无此路由。逐个试主服务候选并记日志。
        val candidates = listOf(
            "http://127.0.0.1:36987/gn-gy/list",
            "http://127.0.0.1:8888/gn-gy/list",
            "http://127.0.0.1:36987/website/guangyapan/gn-gy/list",
        )
        for (url in candidates) {
            val list = runCatching {
                val r = postJson(url, JSONObject())
                val arr = r.optJSONArray("list") ?: r.optJSONArray("data") ?: JSONArray()
                List(arr.length()) { i ->
                    val o = arr.optJSONObject(i) ?: JSONObject()
                    Comic(
                        o.optString("id").ifEmpty { o.optString("name") },
                        o.optString("name").ifEmpty { o.optString("title") },
                        o.optString("cover").ifEmpty { o.optString("pic") },
                    )
                }.filter { it.name.isNotEmpty() }
            }.onFailure { HjLog.add("comic", "$url 失败 ${it.javaClass.simpleName} ${it.message}") }
                .getOrDefault(emptyList())
            HjLog.add("comic", "$url 返回${list.size}部")
            if (list.isNotEmpty()) return list
        }
        return emptyList()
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
        val collectCount: Long = 0,
        val width: Int = 0, val height: Int = 0,
    )

    data class DyComment(
        val id: String, val text: String, val author: String, val avatar: String,
        val likeCount: Long, val timeText: String,
    )

    /** 评论一页：cursor 为下一页游标（响应字段 cursor），hasMore 来自响应 has_more。 */
    data class DyCommentPage(
        val comments: List<DyComment>, val cursor: Long, val hasMore: Boolean,
        val total: Long, val source: String,
    )

    /**
     * 评论分页：cursor 续拉、每页 count=20。
     * 首选 App 域（VM 实测无签名返回空），再 web 域带登录 cookie；都空由官方页拦截兜底。
     * source 非空时只拉该来源（续页游标不能跨来源混用）；拉不到返回 null 由 UI 提示重试。
     */
    suspend fun douyinComments(awemeId: String, cursor: Long = 0, source: String = ""): DyCommentPage? {
        if (source.isEmpty() || source == "app") {
            runCatching {
                val url = "https://aweme.snssdk.com/aweme/v1/comment/list/?aweme_id=$awemeId" +
                    "&cursor=$cursor&count=20&device_platform=android&version_name=13.2.0&version_code=130200&aid=1128"
                val page = parseDyCommentPage(get(url, ua = "okhttp/3.12.1"), "app", cursor)
                HjLog.add("dycomment", "app域评论 cursor=$cursor ${page?.comments?.size ?: -1}条 " +
                    "next=${page?.cursor} hasMore=${page?.hasMore} total=${page?.total}")
                if (page != null && page.comments.isNotEmpty()) return page
            }.onFailure { HjLog.add("dycomment", "app域评论失败 cursor=$cursor ${it.message}") }
            if (source == "app") return null
        }
        if (source.isEmpty() || source == "web") {
            runCatching {
                val url = "https://www.douyin.com/aweme/v1/web/comment/list/?device_platform=webapp&aid=6383" +
                    "&channel=channel_pc_web&aweme_id=$awemeId&cursor=$cursor&count=20"
                val page = parseDyCommentPage(
                    get(url, referer = "https://www.douyin.com/video/$awemeId", cookie = HuijingStore.dyCookie),
                    "web", cursor,
                )
                HjLog.add("dycomment", "web评论 cursor=$cursor ${page?.comments?.size ?: -1}条 " +
                    "next=${page?.cursor} hasMore=${page?.hasMore} total=${page?.total}")
                if (page != null && page.comments.isNotEmpty()) return page
            }.onFailure { HjLog.add("dycomment", "web评论失败 cursor=$cursor ${it.message}") }
        }
        return null
    }

    /** 解析评论响应：comments[] + cursor（下一页）+ has_more + total；无 comments 字段返回 null。 */
    fun parseDyCommentPage(body: String, source: String, requestCursor: Long = 0): DyCommentPage? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!root.has("comments")) return null
        val nextCursor = root.optLong("cursor", requestCursor)
        val comments = parseDyComments(body)
        val hasMore = when {
            comments.isEmpty() -> false
            root.has("has_more") -> root.optInt("has_more") == 1 && nextCursor != requestCursor
            else -> nextCursor != requestCursor
        }
        return DyCommentPage(comments, nextCursor, hasMore, root.optLong("total"), source)
    }

    fun parseDyComments(body: String): List<DyComment> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("comments") ?: return emptyList()
        return List(arr.length()) { i ->
            val c = arr.optJSONObject(i) ?: JSONObject()
            val user = c.optJSONObject("user")
            DyComment(
                c.optString("cid").ifEmpty { c.optString("comment_id") },
                c.optString("text"),
                user?.optString("nickname") ?: "",
                user?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0) ?: "",
                c.optLong("digg_count"),
                c.optString("create_time_text"),
            )
        }.filter { it.text.isNotEmpty() }
    }

    suspend fun douyinFeed(category: String = "推荐"): List<DyVideo> {
        val cookieNames = HuijingStore.dyCookie.split(";").map { it.trim().substringBefore("=") }
            .filter { it.isNotEmpty() }
        HjLog.add("dy", "feed 类目=$category 登录cookie=${if (cookieNames.isEmpty()) "无" else cookieNames.joinToString(",")}")
        if (category != "推荐") {
            // 类目/自定义关键词流：按关键词拉，不拿推荐流冒充。
            // App 搜索 VM 实测 2483 需登录、web 搜索 blocked；先试 web tab/feed tag + web 搜索（带登录 cookie），
            // 都空返回空，由官方页拦截按 tag 兜底，拦不到明确报错。
            runCatching {
                val url = "https://www.douyin.com/aweme/v1/web/tab/feed/?device_platform=webapp&aid=6383" +
                    "&channel=channel_pc_web&count=10&pull_type=1&refresh_index=1&tag=${enc(category)}"
                val body = get(url, referer = "https://www.douyin.com/", cookie = HuijingStore.dyCookie)
                val list = parseDyFeed(body)
                HjLog.add("dy", "类目web feed 解析${list.size}条 status=${runCatching { JSONObject(body).optInt("status_code", -1) }.getOrDefault(-9)}")
                if (list.isNotEmpty()) return list
            }.onFailure { HjLog.add("dy", "类目web feed失败 ${it.message}") }
            runCatching {
                val url = "https://www.douyin.com/aweme/v1/web/search/item/?device_platform=webapp&aid=6383" +
                    "&channel=channel_pc_web&keyword=${enc(category)}&count=20&offset=0&search_source=normal_search"
                val body = get(url, referer = "https://www.douyin.com/search/${enc(category)}", cookie = HuijingStore.dyCookie)
                val list = parseDyFeed(body)
                HjLog.add("dy", "类目web搜索 解析${list.size}条 status=${runCatching { JSONObject(body).optInt("status_code", -1) }.getOrDefault(-9)}")
                if (list.isNotEmpty()) return list
            }.onFailure { HjLog.add("dy", "类目web搜索失败 ${it.message}") }
            return emptyList()
        }
        // 推荐主路：抖音 App 域推荐 feed，无需 a_bogus 签名（VM 实测 200/status_code=0/带 play_addr）。
        runCatching {
            val url = "https://aweme.snssdk.com/aweme/v1/feed/?device_platform=android" +
                "&version_name=13.2.0&version_code=130200&aid=1128&count=20&type=0&max_cursor=0"
            val body = get(url, ua = "okhttp/3.12.1")
            val list = parseDyFeed(body)
            HjLog.add("dy", "app域feed 解析${list.size}条 status=${runCatching { JSONObject(body).optInt("status_code", -1) }.getOrDefault(-9)}")
            if (list.isNotEmpty()) return list
        }.onFailure { HjLog.add("dy", "app域feed失败 ${it.message}") }
        return emptyList()
    }

    private val prefetched = mutableSetOf<String>()

    /** 预取视频首段（Range 256KB，当前页播稳后才预取不抢带宽）暖 CDN，滑动到该条时首帧更快；同地址只预取一次。 */
    suspend fun prefetchHead(url: String) {
        if (url.isEmpty() || !synchronized(prefetched) { prefetched.add(url) }) return
        withContext(Dispatchers.IO) {
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 12000
                c.setRequestProperty("User-Agent", "okhttp/3.12.1")
                c.setRequestProperty("Range", "bytes=0-262143")
                val t0 = System.currentTimeMillis()
                var n = 0L
                c.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = input.read(buf); if (r < 0) break; n += r
                    }
                }
                HjLog.add("dy", "预取首段 ${n / 1024}KB ${System.currentTimeMillis() - t0}ms")
            }.onFailure { HjLog.add("dy", "预取失败 ${it.javaClass.simpleName}") }
        }
    }

    /** 解析 aweme feed JSON（原生/拦截共用）；递归收集带 video.play_addr 的对象，兼容 v1/v2 module 嵌套。 */
    fun parseDyFeed(body: String): List<DyVideo> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<DyVideo>()
        val seen = mutableSetOf<String>()
        fun walk(node: Any?, depth: Int) {
            if (depth > 8 || out.size >= 30) return
            when (node) {
                is JSONObject -> {
                    val video = node.optJSONObject("video")
                    // 码率档：bit_rate 多档挑清晰档（<=1.5Mbps 里最高一档，没有就最低档），不为速度降到糊，
                    // 不默认 play_addr 最高档拖慢首帧；无 bit_rate 时回退 play_addr。
                    val gears = video?.optJSONArray("bit_rate")
                    var play = ""
                    if (gears != null && gears.length() > 0) {
                        val options = (0 until gears.length()).mapNotNull { i ->
                            val g = gears.optJSONObject(i) ?: return@mapNotNull null
                            val u = g.optJSONObject("play_addr")?.optJSONArray("url_list")?.optString(0) ?: ""
                            if (u.isEmpty()) null else g.optLong("bit_rate") to u
                        }.sortedBy { it.first }
                        play = (options.lastOrNull { it.first in 1..1_500_000 } ?: options.firstOrNull())?.second ?: ""
                    }
                    if (play.isEmpty()) {
                        play = video?.optJSONObject("play_addr")?.optJSONArray("url_list")?.optString(0) ?: ""
                    }
                    val id = node.optString("aweme_id")
                    if (play.isNotEmpty() && id.isNotEmpty() && seen.add(id)) {
                        val author = node.optJSONObject("author")
                        out += DyVideo(
                            id, node.optString("desc"),
                            author?.optString("nickname") ?: "",
                            author?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0) ?: "",
                            video?.optJSONObject("cover")?.optJSONArray("url_list")?.optString(0) ?: "",
                            play,
                            node.optJSONObject("statistics")?.optLong("digg_count") ?: 0,
                            node.optJSONObject("statistics")?.optLong("comment_count") ?: 0,
                            node.optJSONObject("statistics")?.optLong("collect_count") ?: 0,
                            video?.optInt("width") ?: 0,
                            video?.optInt("height") ?: 0,
                        )
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) walk(node.opt(keys.next()), depth + 1)
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), depth + 1)
            }
        }
        walk(root, 0)
        return out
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
