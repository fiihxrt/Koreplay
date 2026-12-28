package com.github.tvbox.osc.mobile.ext.gdnovel

import com.github.tvbox.osc.mobile.data.assignments.AssignmentKind
import com.github.tvbox.osc.mobile.data.assignments.SourceAssignments
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 小说源归类（[说] 自动识别 + 手动归类）的 JS 猫源数据层：
 * 归类名单以壳子 SourceAssignments 为准（与设置页「小说源归类」同一份），
 * 再剔除同时被归类为听书（[书]）的源——听书源绝不进 GD小说抽屉与聚合搜索。
 * 数据走猫包本地 spider：POST 127.0.0.1:36987/spider/{key}/3/home|category|search|detail|play
 * （照 GD漫画 JsComicApi / 汇璟调猫包 spider 的写法）。
 * detail 章节取 vod_play_from/vod_play_url（章名$章id，# 分隔，多线 $$$ 分隔，
 * 取第一条有章的线，flag 编进章节 id）；play 正文按 content/text/txt 字段 >
 * url（novel:// 正文 / 纯文本 / http 文本页）解析，拿不到抛明确错误，不假装有正文。
 */
object JsNovelApi {

    data class JsSource(val key: String, val name: String)
    data class JsBook(
        val id: String, val title: String, val author: String,
        val cover: String, val latest: String, val category: String,
    )
    data class JsHome(val categories: List<Pair<String, String>>, val books: List<JsBook>)
    data class JsDetail(
        val title: String, val cover: String, val author: String,
        val intro: String, val category: String, val status: String,
        val chapters: List<Pair<String, String>>,
    )
    data class JsChapter(val title: String, val paragraphs: List<String>)

    private val MARKS = listOf("[说]", "[书]", "[画]", "[漫]", "[听]", "[音]")

    /** 抽屉里与内置 5 源并列的归类小说源（听书归类一律剔除）。 */
    fun sources(): List<JsSource> {
        val audioKeys = runCatching {
            SourceAssignments.sources(AssignmentKind.AUDIO).map { it.key }.toSet()
        }.getOrDefault(emptySet())
        return runCatching { SourceAssignments.sources(AssignmentKind.NOVEL) }
            .getOrDefault(emptyList())
            .filter { it.key.isNotEmpty() && it.key !in audioKeys }
            .map { bean ->
                var name = bean.name
                for (mark in MARKS) name = name.replace(mark, "")
                JsSource(bean.key, name.trim().ifEmpty { bean.key })
            }
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 60_000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        if (code !in 200..299) throw IllegalStateException("JS源请求失败 HTTP $code")
        return JSONObject(text)
    }

    private fun spider(key: String, route: String, body: JSONObject): JSONObject = try {
        postJson("http://127.0.0.1:36987/spider/$key/3/$route", body)
    } catch (e: Exception) {
        throw IllegalStateException("JS小说源 $route 失败（猫源未运行？）：${e.message}")
    }

    private fun parseBooks(arr: JSONArray?): List<JsBook> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i ->
            val o = arr.optJSONObject(i) ?: JSONObject()
            JsBook(
                id = o.optString("vod_id"),
                title = o.optString("vod_name"),
                author = o.optString("vod_actor").ifEmpty { o.optString("vod_director") },
                cover = absCat(o.optString("vod_pic")),
                latest = o.optString("vod_remarks"),
                category = o.optString("type_name").ifEmpty { o.optString("vod_class") },
            )
        }.filter { it.id.isNotEmpty() && it.title.isNotEmpty() }
            .distinctBy { it.id }
    }

    fun home(key: String): JsHome {
        val json = spider(key, "home", JSONObject())
        val classes = json.optJSONArray("class")
        val cats = if (classes == null) emptyList() else List(classes.length()) { i ->
            val o = classes.optJSONObject(i) ?: JSONObject()
            o.optString("type_id") to o.optString("type_name")
        }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
        var books = parseBooks(json.optJSONArray("list"))
        // TVBox home 常只回分类不回列表：取第一个分类的列表当主页，不假装有数据
        if (books.isEmpty() && cats.isNotEmpty()) {
            books = runCatching { category(key, cats.first().first, 1) }.getOrDefault(emptyList())
        }
        return JsHome(cats, books)
    }

    fun category(key: String, tid: String, page: Int): List<JsBook> {
        val json = spider(
            key, "category",
            // id+tid、pg+page 都传：不同 spider 读的字段不一（汇璟实测只传 tid 会回退榜单）
            JSONObject().put("id", tid).put("tid", tid)
                .put("pg", page).put("page", page)
                .put("extend", JSONObject()).put("filter", JSONObject()),
        )
        return parseBooks(json.optJSONArray("list"))
    }

    fun search(key: String, keyword: String): List<JsBook> {
        val json = spider(
            key, "search",
            JSONObject().put("wd", keyword).put("keyword", keyword)
                .put("key", keyword).put("quick", false).put("pg", 1),
        )
        return parseBooks(json.optJSONArray("list"))
    }

    fun detail(key: String, vodId: String): JsDetail {
        val json = spider(key, "detail", JSONObject().put("id", vodId))
        val vod = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val title = vod.optString("vod_name")
        if (title.isEmpty()) throw IllegalStateException("JS小说源详情无标题")
        val flags = vod.optString("vod_play_from").split("$$$")
        val lines = vod.optString("vod_play_url").split("$$$")
        var chapters: List<Pair<String, String>> = emptyList()
        for (i in lines.indices) {
            val flag = flags.getOrElse(i) { "" }.trim()
            val eps = lines[i].split('#').mapNotNull { part ->
                val entry = part.trim()
                if (entry.isEmpty()) return@mapNotNull null
                val sep = entry.indexOf('$')
                val name = if (sep >= 0) entry.substring(0, sep).trim() else ""
                val epId = if (sep >= 0) entry.substring(sep + 1).trim() else entry
                if (epId.isEmpty()) null
                else (flag + "\u0001" + epId) to name.ifEmpty { "第${epId}章" }
            }
            if (eps.isNotEmpty()) { chapters = eps; break }
        }
        if (chapters.isEmpty()) throw IllegalStateException("JS小说源详情无章节")
        return JsDetail(
            title = title,
            cover = absCat(vod.optString("vod_pic")),
            author = vod.optString("vod_actor").ifEmpty { vod.optString("vod_director") },
            intro = stripHtml(vod.optString("vod_content")),
            category = vod.optString("type_name").ifEmpty { vod.optString("vod_class") },
            status = vod.optString("vod_remarks"),
            chapters = chapters,
        )
    }

    fun chapter(key: String, chapterId: String): JsChapter {
        val flag = chapterId.substringBefore("\u0001", "")
        val epId = chapterId.substringAfter("\u0001", chapterId)
        val json = spider(
            key, "play",
            JSONObject().put("flag", flag).put("id", epId),
        )
        val paragraphs = parseContent(json)
        if (paragraphs.isEmpty()) {
            throw IllegalStateException("JS小说源 play 未返回正文（content/text/url 都没有可用正文）")
        }
        return JsChapter(
            title = json.optString("title").ifEmpty { json.optString("name") },
            paragraphs = paragraphs,
        )
    }

    /** play 正文解析：content/text/txt/body 字段优先，其次 url 形态。 */
    private fun parseContent(json: JSONObject): List<String> {
        for (field in listOf("content", "text", "txt", "body", "data")) {
            val node = json.opt(field) ?: continue
            val paras = when (node) {
                is JSONArray -> (0 until node.length()).flatMap { i ->
                    when (val item = node.opt(i)) {
                        is String -> splitParagraphs(item)
                        is JSONObject -> splitParagraphs(
                            item.optString("content").ifEmpty { item.optString("text") },
                        )
                        else -> emptyList()
                    }
                }
                is String -> splitParagraphs(node)
                is JSONObject -> splitParagraphs(
                    node.optString("content").ifEmpty { node.optString("text") },
                )
                else -> emptyList()
            }
            if (paras.isNotEmpty()) return paras
        }
        if (json.optInt("parse", 0) == 1) {
            throw IllegalStateException("该源 play 只返回网页地址、需嗅探，阅读器无法直接取正文")
        }
        val urlNode = json.opt("url")
        val urls = when (urlNode) {
            is JSONArray -> (0 until urlNode.length()).map { urlNode.optString(it).trim() }
                .filter { it.isNotEmpty() }
            is String -> listOf(urlNode.trim()).filter { it.isNotEmpty() }
            else -> emptyList()
        }
        for (u in urls) {
            // drpy/TVBox 小说源正牌形态：url = "novel://正文"（或 JSON 包正文）
            if (u.startsWith("novel://") || u.startsWith("text://")) {
                val rest = u.substringAfter("://").trim()
                val paras = if (rest.startsWith("{")) {
                    val o = runCatching { JSONObject(rest) }.getOrNull()
                    splitParagraphs(
                        o?.optString("content")?.ifEmpty { o.optString("text") } ?: "",
                    )
                } else splitParagraphs(rest)
                if (paras.isNotEmpty()) return paras
                continue
            }
            if (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("/")) {
                val paras = fetchTextPage(absCat(u), json.optJSONObject("header"))
                if (paras.isNotEmpty()) return paras
                continue
            }
            // url 直接就是正文纯文本（非链接的长文本）
            if (u.length >= 20) {
                val paras = splitParagraphs(u)
                if (paras.isNotEmpty()) return paras
            }
        }
        return emptyList()
    }

    /** url 是 http 文本页时取回剥标签；音视频/二进制明确报错不假装正文。 */
    private fun fetchTextPage(url: String, header: JSONObject?): List<String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        )
        if (header != null) {
            header.keys().forEach { k ->
                runCatching { conn.setRequestProperty(k, header.optString(k)) }
            }
        }
        val code = conn.responseCode
        if (code !in 200..299) throw IllegalStateException("JS小说源正文页 HTTP $code")
        val type = (conn.contentType ?: "").lowercase()
        if (type.startsWith("audio/") || type.startsWith("video/") ||
            type.startsWith("image/") || type.contains("octet-stream")
        ) {
            throw IllegalStateException("该源 play 返回的是媒体地址（$type），不是小说正文")
        }
        val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        // 接口式 JSON 正文页
        if (text.trimStart().startsWith("{")) {
            val o = runCatching { JSONObject(text) }.getOrNull()
            if (o != null) {
                val paras = splitParagraphs(
                    o.optString("content").ifEmpty { o.optString("text") },
                )
                if (paras.isNotEmpty()) return paras
            }
        }
        return splitParagraphs(text)
    }

    private fun splitParagraphs(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val text = raw
            .replace(Regex("(?i)<script[\\s\\S]*?</script>"), " ")
            .replace(Regex("(?i)<style[\\s\\S]*?</style>"), " ")
            .replace(Regex("(?i)</(p|div|li|h\\d)>"), "\n")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("<[^>]+>"), "")
        return decodeEntities(text).split("\n")
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length > 1 }
    }

    private fun stripHtml(raw: String): String =
        splitParagraphs(raw).joinToString("\n")

    private fun decodeEntities(s: String): String = s
        .replace("&nbsp;", " ").replace("&amp;", "&")
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")

    private fun absCat(u: String): String =
        if (u.startsWith("/")) "http://127.0.0.1:36987$u" else u
}
