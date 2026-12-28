package com.github.tvbox.osc.mobile.ext.gdting

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.assignments.AssignmentKind
import com.github.tvbox.osc.mobile.data.assignments.SourceAssignments
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 归类听书源数据层：读壳子 SourceAssignments.sources(AUDIO)
 * （[听] 前缀/category/genre 自动识别 + 手动归类，与抽屉里酷我/懒人并列，
 * 归类几个多几个），数据走猫包本地 spider（照 JsComicApi/HuijingApi 写法）：
 * POST 127.0.0.1:36987/spider/{key}/3/home|category|search|detail|play。
 * ext 可引用 host 类的先例：TingScreen 已引用 BackgroundPlaybackService、
 * zhuiju 引用 TmdbStore；新符号的契约门在构建时校验，升版时绑定 minHost。
 *
 * 返回统一归一化 JSON 给 HTML：书目 {vodId,title,cover,narrator,remarks,
 * intro,cat}，详情带全部线路 lines[{flag,eps[{name,id}]}]（线路真切换），
 * play 带多档 urls[{label,url}] 与 header（音质真切换/代理带头）。
 */
object JsTingApi {

    data class CatSource(val key: String, val name: String, val type: Int)

    fun sources(): List<CatSource> =
        SourceAssignments.sources(AssignmentKind.AUDIO)
            .map { CatSource(it.key, it.name, it.type) }

    private fun checkSpider(key: String) {
        val source = ApiConfig.get().getSource(key)
        if (source != null && source.type != 3) {
            throw IllegalStateException(
                "「${source.name}」不是猫源 JS 源（type=${source.type}），GD听书暂只支持猫源听书源",
            )
        }
    }

    private fun postJson(key: String, action: String, body: JSONObject): JSONObject {
        checkSpider(key)
        val conn = URL("http://127.0.0.1:36987/spider/$key/3/$action")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 60_000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        if (code !in 200..299) {
            throw IllegalStateException("猫源 $action 请求失败 HTTP $code（猫源接口开着么）")
        }
        return runCatching { JSONObject(text) }.getOrElse {
            throw IllegalStateException("猫源 $action 返回不是 JSON")
        }
    }

    private fun absCat(u: String): String = when {
        u.startsWith("//") -> "https:$u"
        u.startsWith("/") -> "http://127.0.0.1:36987$u"
        else -> u
    }

    private fun stripHtml(s: String): String = s
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&")
        .trim()

    private fun bookJson(vod: JSONObject): JSONObject? {
        val id = vod.optString("vod_id").ifEmpty { vod.optString("id") }
        val title = vod.optString("vod_name").ifEmpty { vod.optString("name") }
        if (id.isEmpty() || title.isEmpty()) return null
        return JSONObject()
            .put("vodId", id)
            .put("title", title)
            .put("cover", absCat(vod.optString("vod_pic")))
            .put(
                "narrator",
                vod.optString("vod_actor").ifEmpty { vod.optString("vod_director") },
            )
            .put("remarks", vod.optString("vod_remarks"))
            .put("intro", stripHtml(vod.optString("vod_content")))
            .put(
                "cat",
                vod.optString("vod_class").ifEmpty { vod.optString("type_name") },
            )
    }

    private fun books(arr: JSONArray?): JSONArray {
        val out = JSONArray()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { bookJson(it)?.let(out::put) }
        }
        return out
    }

    /** home：class 分类（源自己的分类，如精选/有声书/儿童/音乐）+ 推荐列表。 */
    fun home(key: String): JSONObject {
        val json = postJson(key, "home", JSONObject())
        val cats = JSONArray()
        val classes = json.optJSONArray("class")
        if (classes != null) {
            for (i in 0 until classes.length()) {
                val o = classes.optJSONObject(i) ?: continue
                val id = o.optString("type_id").ifEmpty { o.optString("id") }
                val name = o.optString("type_name").ifEmpty { o.optString("name") }
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    cats.put(JSONObject().put("id", id).put("name", name))
                }
            }
        }
        var list = books(json.optJSONArray("list"))
        if (list.length() == 0) {
            // 部分 spider home 只回分类、推荐在 homeVod（照汇璟红果写法兜底）
            runCatching { postJson(key, "homeVod", JSONObject()) }
                .onSuccess { list = books(it.optJSONArray("list")) }
        }
        return JSONObject().put("cats", cats).put("list", list)
    }

    fun category(key: String, tid: String, page: Int): JSONObject {
        // id+tid 都传（汇璟实测：只传 tid 时部分 spider id 为空恒回退默认列表）
        val json = postJson(
            key, "category",
            JSONObject().put("id", tid).put("tid", tid)
                .put("pg", page).put("page", page).put("extend", JSONObject()),
        )
        return JSONObject()
            .put("list", books(json.optJSONArray("list")))
            .put("page", json.optInt("page", page))
            .put("pagecount", json.optInt("pagecount", page))
    }

    fun search(key: String, wd: String, page: Int): JSONObject {
        val json = postJson(
            key, "search",
            JSONObject().put("wd", wd).put("keyword", wd)
                .put("pg", page).put("page", page).put("quick", false),
        )
        return JSONObject()
            .put("list", books(json.optJSONArray("list")))
            .put("page", json.optInt("page", page))
            .put("pagecount", json.optInt("pagecount", page))
    }

    /** detail：全部线路都回（不只首线），HTML 线路切换/选集 pill 用。 */
    fun detail(key: String, vodId: String): JSONObject {
        val json = postJson(key, "detail", JSONObject().put("id", vodId))
        val vod = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val title = vod.optString("vod_name")
        if (title.isEmpty()) throw IllegalStateException("猫源听书详情无标题")
        val flags = vod.optString("vod_play_from").split("$$$")
        val lines = vod.optString("vod_play_url").split("$$$")
        val outLines = JSONArray()
        for (i in lines.indices) {
            val flag = flags.getOrElse(i) { "" }.trim().ifEmpty { "线路${i + 1}" }
            val eps = JSONArray()
            lines[i].split('#').forEach { part ->
                val entry = part.trim()
                if (entry.isEmpty()) return@forEach
                val sep = entry.indexOf('$')
                val name = if (sep >= 0) entry.substring(0, sep).trim() else ""
                val epId = if (sep >= 0) entry.substring(sep + 1).trim() else entry
                if (epId.isNotEmpty()) {
                    eps.put(
                        JSONObject().put("id", epId)
                            .put("name", name.ifEmpty { "第${eps.length() + 1}集" }),
                    )
                }
            }
            if (eps.length() > 0) {
                outLines.put(JSONObject().put("flag", flag).put("eps", eps))
            }
        }
        if (outLines.length() == 0) throw IllegalStateException("猫源听书详情无集数")
        return JSONObject()
            .put("title", title)
            .put("cover", absCat(vod.optString("vod_pic")))
            .put(
                "author",
                vod.optString("vod_actor").ifEmpty { vod.optString("vod_director") },
            )
            .put("intro", stripHtml(vod.optString("vod_content")))
            .put("remarks", vod.optString("vod_remarks"))
            .put(
                "cat",
                vod.optString("vod_class").ifEmpty { vod.optString("type_name") },
            )
            .put("lines", outLines)
    }

    /** play：url 字符串或 [标签,地址,…] 交错多档；header 透传给音频代理。 */
    fun play(key: String, flag: String, epId: String): JSONObject {
        val json = postJson(
            key, "play",
            JSONObject().put("flag", flag).put("id", epId),
        )
        val urls = JSONArray()
        when (val node = json.opt("url")) {
            is JSONArray -> {
                val items = (0 until node.length()).map { node.optString(it).trim() }
                    .filter { it.isNotEmpty() }
                val paired = items.size >= 2 && items.size % 2 == 0 &&
                    items.filterIndexed { i, _ -> i % 2 == 1 }.all(::looksLikeUrl) &&
                    items.filterIndexed { i, _ -> i % 2 == 0 }.none(::looksLikeUrl)
                if (paired) {
                    for (i in items.indices step 2) {
                        urls.put(
                            JSONObject().put("label", items[i])
                                .put("url", absCat(items[i + 1])),
                        )
                    }
                } else {
                    items.filter(::looksLikeUrl).forEachIndexed { i, u ->
                        urls.put(
                            JSONObject()
                                .put("label", if (items.size > 1) "档${i + 1}" else "默认")
                                .put("url", absCat(u)),
                        )
                    }
                }
            }
            is String -> if (node.isNotBlank()) {
                urls.put(JSONObject().put("label", "默认").put("url", absCat(node.trim())))
            }
        }
        if (urls.length() == 0) {
            if (json.optInt("parse", 0) == 1) {
                throw IllegalStateException("该源 play 只返回网页地址、需嗅探，听书无法直接播放")
            }
            throw IllegalStateException("猫源听书 play 未返回播放地址")
        }
        val headers = when (val h = json.opt("header")) {
            is JSONObject -> h
            is String -> runCatching { JSONObject(h) }.getOrDefault(JSONObject())
            else -> JSONObject()
        }
        return JSONObject()
            .put("url", urls.getJSONObject(0).optString("url"))
            .put("urls", urls)
            .put("headers", headers)
    }

    private fun looksLikeUrl(u: String): Boolean =
        u.startsWith("http://") || u.startsWith("https://") || u.startsWith("/")
}
