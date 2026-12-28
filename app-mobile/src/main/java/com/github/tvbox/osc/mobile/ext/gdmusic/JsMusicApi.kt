package com.github.tvbox.osc.mobile.ext.gdmusic

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 音乐源归类跳过来的 JS 猫源数据层：照汇璟调猫包 spider 的写法，
 * POST 127.0.0.1:36987/spider/{key}/3/detail|play。
 * detail 集=歌曲（vod_play_from/vod_play_url，歌名$集id），
 * play 取音频直链 url（字符串或标签/地址交错数组），拿不到明确报错不假播放。
 */
object JsMusicApi {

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

    data class JsAlbum(
        val title: String, val cover: String, val artist: String,
        val intro: String, val songs: List<Pair<String, String>>,
    )

    fun detail(sourceKey: String, vodId: String): JsAlbum {
        val json = try {
            postJson(
                "http://127.0.0.1:36987/spider/$sourceKey/3/detail",
                JSONObject().put("id", vodId),
            )
        } catch (e: Exception) {
            throw IllegalStateException("JS音乐源详情失败（猫源未运行？）：${e.message}")
        }
        val vod = json.optJSONArray("list")?.optJSONObject(0) ?: json
        val title = vod.optString("vod_name")
        if (title.isEmpty()) throw IllegalStateException("JS音乐源详情无标题")
        val flags = vod.optString("vod_play_from").split("$$$")
        val lines = vod.optString("vod_play_url").split("$$$")
        var songs: List<Pair<String, String>> = emptyList()
        for (i in lines.indices) {
            val flag = flags.getOrElse(i) { "" }.trim()
            val eps = lines[i].split('#').mapNotNull { part ->
                val entry = part.trim()
                if (entry.isEmpty()) return@mapNotNull null
                val sep = entry.indexOf('$')
                val name = if (sep >= 0) entry.substring(0, sep).trim() else ""
                val epId = if (sep >= 0) entry.substring(sep + 1).trim() else entry
                if (epId.isEmpty()) null
                else (flag + "\u0001" + epId) to name.ifEmpty { title }
            }
            if (eps.isNotEmpty()) { songs = eps; break }
        }
        if (songs.isEmpty()) throw IllegalStateException("JS音乐源详情无歌曲")
        return JsAlbum(
            title = title,
            cover = vod.optString("vod_pic"),
            artist = vod.optString("vod_actor").ifEmpty { vod.optString("vod_director") },
            intro = vod.optString("vod_content"),
            songs = songs,
        )
    }

    /**
     * [音]/手动归类音乐源列表：读 host SourceAssignments.sources(MUSIC)。
     * ext 插件与 host 分开打包、imports.host 须是 host exports 子集，
     * SourceAssignments 是新 host 类、旧 host 未必导出，故反射调用不
     * 编译期引用；host 没有该类/方法时回空列表（下拉不加假行）。
     */
    fun assignedSources(): List<Pair<String, String>> = runCatching {
        val kindClass = Class.forName(
            "com.github.tvbox.osc.mobile.data.assignments.AssignmentKind",
        )
        val music = kindClass.enumConstants.first { (it as Enum<*>).name == "MUSIC" }
        val holder = Class.forName(
            "com.github.tvbox.osc.mobile.data.assignments.SourceAssignments",
        )
        val instance = holder.getField("INSTANCE").get(null)
        val list = holder.getMethod("sources", kindClass).invoke(instance, music) as List<*>
        list.mapNotNull { bean ->
            if (bean == null) return@mapNotNull null
            val key = bean.javaClass.getMethod("getKey").invoke(bean)?.toString().orEmpty()
            val name = bean.javaClass.getMethod("getName").invoke(bean)?.toString().orEmpty()
            if (key.isEmpty()) null else key to name.ifEmpty { key }
        }
    }.getOrDefault(emptyList())

    data class JsClass(val id: String, val name: String)
    data class JsVod(
        val id: String, val name: String, val pic: String,
        val remarks: String, val sub: String,
    )
    data class JsHome(val classes: List<JsClass>, val list: List<JsVod>)

    private fun vodList(json: JSONObject): List<JsVod> {
        val arr = json.optJSONArray("list") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("vod_id").ifEmpty { o.optString("id") }
            val name = o.optString("vod_name").ifEmpty { o.optString("name") }
            if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
            val sub = listOf(
                o.optString("vod_actor"), o.optString("vod_year"),
                o.optString("type_name"), o.optString("vod_director"),
            ).firstOrNull { it.isNotEmpty() }.orEmpty()
            JsVod(id, name, o.optString("vod_pic"), o.optString("vod_remarks"), sub)
        }
    }

    private fun spider(key: String, action: String, body: JSONObject): JSONObject = try {
        postJson("http://127.0.0.1:36987/spider/$key/3/$action", body)
    } catch (e: Exception) {
        throw IllegalStateException("JS音乐源$action 失败（猫源未运行？）：${e.message}")
    }

    fun home(sourceKey: String): JsHome {
        val json = spider(sourceKey, "home", JSONObject())
        val arr = json.optJSONArray("class") ?: JSONArray()
        val classes = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("type_id").ifEmpty { o.optString("id") }
            val name = o.optString("type_name").ifEmpty { o.optString("name") }
            if (id.isEmpty() || name.isEmpty()) null else JsClass(id, name)
        }
        return JsHome(classes, vodList(json))
    }

    fun category(sourceKey: String, tid: String, page: Int): List<JsVod> = vodList(
        spider(
            sourceKey, "category",
            JSONObject().put("id", tid).put("tid", tid)
                .put("pg", page).put("page", page).put("extend", JSONObject()),
        ),
    )

    fun search(sourceKey: String, keyword: String, page: Int): List<JsVod> = vodList(
        spider(
            sourceKey, "search",
            JSONObject().put("wd", keyword).put("keyword", keyword)
                .put("pg", page).put("page", page),
        ),
    )

    data class JsPlay(val url: String, val lyric: String, val headers: Map<String, String>)

    fun play(sourceKey: String, songId: String): JsPlay {
        val flag = songId.substringBefore("\u0001", "")
        val epId = songId.substringAfter("\u0001", songId)
        val json = try {
            postJson(
                "http://127.0.0.1:36987/spider/$sourceKey/3/play",
                JSONObject().put("flag", flag).put("id", epId),
            )
        } catch (e: Exception) {
            throw IllegalStateException("JS音乐源取播放地址失败（猫源未运行？）：${e.message}")
        }
        // gymusic 真音频在 extra.audio / urls[0].audioUrl，url 是海报 HLS 不能喂 audio
        val extraAudio = json.optJSONObject("extra")?.optString("audio")?.trim().orEmpty()
        val urlsAudio = json.optJSONArray("urls")?.optJSONObject(0)
            ?.optString("audioUrl")?.trim().orEmpty()
        if (extraAudio.isNotEmpty() || urlsAudio.isNotEmpty()) {
            val u = extraAudio.ifEmpty { urlsAudio }
            return JsPlay(
                url = if (u.startsWith("/")) "http://127.0.0.1:36987$u" else u,
                lyric = json.optString("lrc").ifEmpty { json.optString("lyric") },
                headers = emptyMap(),
            )
        }
        if (json.optInt("parse", 0) == 1) {
            throw IllegalStateException("该源 play 只返回网页地址、需嗅探，GD音乐无法直接播放")
        }
        val urlNode = json.opt("url")
        val urls = when (urlNode) {
            is JSONArray -> (0 until urlNode.length()).map { urlNode.optString(it).trim() }
                .filter { it.startsWith("http") || it.startsWith("/") }
            is String -> listOf(urlNode.trim()).filter { it.isNotEmpty() }
            else -> emptyList()
        }
        val url = urls.firstOrNull()
            ?: throw IllegalStateException("JS音乐源 play 未返回播放地址")
        val headers = mutableMapOf<String, String>()
        json.optJSONObject("header")?.let { h ->
            for (k in h.keys()) headers[k] = h.optString(k)
        }
        return JsPlay(
            url = if (url.startsWith("/")) "http://127.0.0.1:36987$url" else url,
            lyric = json.optString("lrc").ifEmpty { json.optString("lyric") },
            headers = headers,
        )
    }
}
