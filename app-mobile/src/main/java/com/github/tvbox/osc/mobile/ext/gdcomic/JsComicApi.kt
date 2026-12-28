package com.github.tvbox.osc.mobile.ext.gdcomic

import com.github.tvbox.osc.mobile.data.assignments.AssignmentKind
import com.github.tvbox.osc.mobile.data.assignments.SourceAssignments
import com.github.tvbox.osc.mobile.extension.PluginSpiderBridge
import org.json.JSONArray
import org.json.JSONObject

/**
 * 漫画源归类（[画] 自动识别 + 手动归类）数据层：归类名单以壳子
 * SourceAssignments 为准（与设置页「漫画源归类」同一份），抽屉里与内置源并列；
 * 数据走本体 PluginSpiderBridge 统一通道（当前接口 Py/猫源/在线都支持，
 * 不再写死猫包端口）。
 * detail 章节取 vod_play_from/vod_play_url（集名$集id，# 分隔，多线 $$$ 分隔，
 * 取第一条有集的线，flag 编进章节 id）；play 页图按字段优先级解析：
 * pics/images/pages 数组 > url 数组 > url 字符串（分隔符拼接/单图）。
 * 拿不到页图抛明确错误，不假装有图。
 */
object JsComicApi {

    data class JsSource(val key: String, val name: String)
    data class JsBook(
        val id: String, val title: String, val author: String,
        val cover: String, val latest: String, val category: String,
    )
    data class JsHome(val categories: List<Pair<String, String>>, val books: List<JsBook>)

    private val MARKS = listOf("[画]", "[漫]", "[说]", "[书]", "[听]", "[音]")

    /** 抽屉里与内置源并列的归类漫画源。 */
    fun sources(): List<JsSource> {
        // 进插件先拉起当前接口再列源；未选接口抛中文提示给 HTML
        PluginSpiderBridge.ensureInterfaceLoaded()
        return runCatching { SourceAssignments.sources(AssignmentKind.COMIC) }
            .getOrDefault(emptyList())
            .filter { it.key.isNotEmpty() }
            .map { bean ->
                var name = bean.name
                for (mark in MARKS) name = name.replace(mark, "")
                JsSource(bean.key, name.trim().ifEmpty { bean.key })
            }
    }

    private fun spider(key: String, route: String, body: JSONObject): JSONObject =
        PluginSpiderBridge.call(key, route, body)

    /**
     * 存量追更/历史条目的 id 可能带旧本地端口（如 7788）的绝对地址：
     * 剥掉本地 origin 只留路径，详情/页图按当前接口重拉；
     * 非本地地址原样。封面走 PluginSpiderBridge.absUrl 归一化。
     */
    private fun normalizeLocal(u: String): String =
        u.replace(Regex("""^https?://(127\.0\.0\.1|localhost)(:\d+)?(?=/)"""), "")

    private fun parseBooks(key: String, arr: JSONArray?): List<JsBook> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i ->
            val o = arr.optJSONObject(i) ?: JSONObject()
            JsBook(
                id = normalizeLocal(o.optString("vod_id")),
                title = o.optString("vod_name"),
                author = o.optString("vod_actor").ifEmpty { o.optString("vod_director") },
                cover = absCat(key, o.optString("vod_pic")),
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
        var books = parseBooks(key, json.optJSONArray("list"))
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
        return parseBooks(key, json.optJSONArray("list"))
    }

    fun search(key: String, keyword: String): List<JsBook> {
        val json = spider(
            key, "search",
            JSONObject().put("wd", keyword).put("keyword", keyword)
                .put("key", keyword).put("quick", false).put("pg", 1),
        )
        return parseBooks(key, json.optJSONArray("list"))
    }

    data class JsDetail(
        val title: String, val cover: String, val author: String,
        val intro: String, val chapters: List<Pair<String, String>>,
    )

    fun detail(sourceKey: String, vodId: String): JsDetail {
        val json = PluginSpiderBridge.call(
            sourceKey, "detail", JSONObject().put("id", normalizeLocal(vodId)),
        )
        val vod = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val title = vod.optString("vod_name")
        if (title.isEmpty()) throw IllegalStateException("漫画源详情无标题")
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
                else (flag + "\u0001" + epId) to name.ifEmpty { "第${epId}话" }
            }
            if (eps.isNotEmpty()) { chapters = eps; break }
        }
        if (chapters.isEmpty()) throw IllegalStateException("漫画源详情无章节")
        return JsDetail(
            title = title,
            cover = absCat(sourceKey, vod.optString("vod_pic")),
            author = vod.optString("vod_actor").ifEmpty { vod.optString("vod_director") },
            intro = vod.optString("vod_content"),
            chapters = chapters,
        )
    }

    fun pages(sourceKey: String, chapterId: String): List<String> {
        val flag = chapterId.substringBefore("\u0001", "")
        val epId = chapterId.substringAfter("\u0001", chapterId)
        val json = PluginSpiderBridge.call(
            sourceKey, "play",
            JSONObject().put("flag", flag).put("id", normalizeLocal(epId)),
        )
        val images = parseImages(sourceKey, json)
        if (images.isEmpty()) {
            throw IllegalStateException("漫画源 play 未返回页图（url/pics/images/pages 都没有可用图片）")
        }
        return images
    }

    private fun parseImages(key: String, json: JSONObject): List<String> {
        // drpy/TVBox 漫画源正牌形态：url = "pics://图1&&图2"（或 comic://）
        val rawUrl = json.optString("url").trim()
        if (rawUrl.startsWith("pics://") || rawUrl.startsWith("comic://")) {
            val rest = rawUrl.substringAfter("://").trim()
            val list = if (rest.startsWith("{")) {
                val o = runCatching { JSONObject(rest) }.getOrNull()
                val arr = o?.optJSONArray("pics") ?: o?.optJSONArray("images")
                if (arr == null) emptyList()
                else (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() }
            } else rest.split("&&").map { it.trim() }.filter { it.isNotEmpty() }
            if (list.isNotEmpty()) return list.map { absCat(key, it) }
        }
        if (json.optInt("parse", 0) == 1) {
            throw IllegalStateException("该源 play 只返回网页地址、需嗅探，阅读器无法直接取页图")
        }
        for (field in listOf("pics", "images", "pages", "pic", "img")) {
            val node = json.opt(field) ?: continue
            val list = when (node) {
                is JSONArray -> (0 until node.length()).mapNotNull { i ->
                    val item = node.opt(i)
                    when (item) {
                        is String -> item
                        is JSONObject -> item.optString("url").ifEmpty { item.optString("src") }
                        else -> null
                    }?.trim()?.takeIf { it.isNotEmpty() }
                }
                is String -> splitUrls(node)
                else -> emptyList()
            }
            val imgs = list.filter(::looksLikeImage)
            if (imgs.isNotEmpty()) return imgs.map { absCat(key, it) }
        }
        val urlNode = json.opt("url")
        val urls = when (urlNode) {
            is JSONArray -> (0 until urlNode.length()).map { urlNode.optString(it).trim() }
                .filter { it.isNotEmpty() }
            is String -> splitUrls(urlNode)
            else -> emptyList()
        }
        // TVBox 多档 url 数组是标签/地址交错；漫画页图数组则全是图片。
        val imgs = urls.filter(::looksLikeImage)
        return imgs.map { absCat(key, it) }
    }

    private fun splitUrls(s: String): List<String> =
        s.split(Regex("[#|\\n]")).map { it.trim() }.filter { it.isNotEmpty() }

    private fun looksLikeImage(u: String): Boolean =
        (u.startsWith("http") || u.startsWith("/")) &&
            !Regex("\\.(html?|php|aspx?)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)

    private fun absCat(key: String, u: String): String = PluginSpiderBridge.absUrl(key, u)
}
