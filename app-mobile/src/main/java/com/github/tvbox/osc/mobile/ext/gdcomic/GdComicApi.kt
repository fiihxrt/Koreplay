package com.github.tvbox.osc.mobile.ext.gdcomic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * GD漫画内置漫画源数据层（照汇璟漫画源端点写法，6 源 + 鸭鸭漫画）。
 *
 * 端点与字段照抄 Venera 源 ~/workspace/comic-sources-repo/sources/{mxs,copy_manga,
 * guazimanhua,baozi,wnacg}.js；神漫画 sqmh.net 按站点 HTML 解析（Next.js SSR，
 * 章节全表在详情页 flight payload 的 chapters 数组里）。
 * 插件无 jsoup/okhttp 依赖：HttpURLConnection + 正则 + org.json（与 HuijingApi 同写法）。
 * 失败一律抛 IllegalStateException（带源名与状态码/原因），不返回假数据；
 * 搜索无结果返回空列表（真空结果不算失败）。
 */
enum class GdComicSource(val label: String) {
    MXS("漫小肆"),
    COPY("拷贝"),
    GUAZI("瓜子"),
    BAOZI("包子"),
    WNACG("绅士"),
    SQMH("神漫画"),
    YAYA("鸭鸭漫画"),
}

data class GdComic(
    val id: String,
    val name: String,
    val cover: String,
    val author: String = "",
    val latest: String = "",
)

data class GdChapter(val id: String, val title: String)

data class GdComicDetail(
    val name: String,
    val cover: String,
    val intro: String,
    val chapters: List<GdChapter>,
)

object GdComicApi {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    // ---------- 通用 HTTP / 文本工具 ----------

    private data class Resp(val code: Int, val body: String, val finalUrl: String)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** 原始 GET：IO 异常直接抛，HTTP 状态码原样返回（调用方决定兜底/报错）。 */
    private suspend fun getRaw(
        url: String,
        headers: Map<String, String> = emptyMap(),
        referer: String = "",
    ): Resp = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000
        c.readTimeout = 25000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "text/html,application/json,*/*")
        if (referer.isNotEmpty()) c.setRequestProperty("Referer", referer)
        for ((k, v) in headers) c.setRequestProperty(k, v)
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        Resp(code, text, c.url.toString())
    }

    /** GET 并要求 2xx，否则抛带源名的明确错误。 */
    private suspend fun getText(
        source: GdComicSource,
        url: String,
        headers: Map<String, String> = emptyMap(),
        referer: String = "",
    ): Resp {
        val r = try {
            getRaw(url, headers, referer)
        } catch (e: Exception) {
            throw IllegalStateException("${source.label}请求失败：${e.message ?: e.javaClass.simpleName}（$url）", e)
        }
        if (r.code !in 200..299) {
            throw IllegalStateException("${source.label}请求失败：HTTP ${r.code}（$url）")
        }
        return r
    }

    private fun unescapeHtml(s: String): String {
        var out = s
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
            .replace("&hellip;", "…").replace("&nbsp;", " ")
        out = Regex("""&#(\d+);""").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.let { it.toChar().toString() } ?: m.value
        }
        out = Regex("""&#x([0-9a-fA-F]+);""").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { it.toChar().toString() } ?: m.value
        }
        return out
    }

    private fun cleanText(html: String?): String =
        unescapeHtml((html ?: "").replace(Regex("""<[^>]+>"""), " "))
            .replace(Regex("""\s+"""), " ").trim()

    /** 去掉 style/script，避免 CSS/JS 里的类名污染正则解析（JSON-LD 需先单独提取）。 */
    private fun stripStyleScript(html: String): String =
        html.replace(Regex("""(?is)<style.*?</style>"""), "")
            .replace(Regex("""(?is)<script.*?</script>"""), "")

    private fun absUrl(base: String, url: String): String {
        val u = unescapeHtml(url.trim())
        return when {
            u.isEmpty() -> ""
            u.startsWith("//") -> "https://" + u.trimStart('/')
            u.startsWith("http://") || u.startsWith("https://") -> u
            u.startsWith("/") -> base.trimEnd('/') + u
            else -> base.trimEnd('/') + "/" + u
        }
    }

    private fun firstGroup(html: String, regex: Regex, group: Int = 1): String =
        regex.find(html)?.groupValues?.getOrNull(group)?.trim() ?: ""

    // ---------- 对外 API ----------

    suspend fun home(source: GdComicSource): List<GdComic> = when (source) {
        GdComicSource.MXS -> mxsList("/")
        GdComicSource.COPY -> copyHome()
        GdComicSource.GUAZI -> guaziList("$GUAZI_BASE/")
        GdComicSource.BAOZI -> baoziList("$BAOZI_BASE/")
        GdComicSource.WNACG -> wnacgList("$WNACG_BASE/")
        GdComicSource.SQMH -> sqmhList("$SQMH_BASE/ranking?type=hot")
        GdComicSource.YAYA -> yayaList("")
    }

    suspend fun search(source: GdComicSource, kw: String): List<GdComic> {
        val keyword = kw.trim()
        if (keyword.isEmpty()) return emptyList()
        return when (source) {
            GdComicSource.MXS -> mxsList("/search?keyword=${enc(keyword)}", allowEmpty = true)
            GdComicSource.COPY -> copySearch(keyword)
            GdComicSource.GUAZI -> guaziList("$GUAZI_BASE/category.php?keyword=${enc(keyword)}&page=1", allowEmpty = true)
            GdComicSource.BAOZI -> baoziList("$BAOZI_BASE/search?q=${enc(keyword)}", allowEmpty = true)
            GdComicSource.WNACG -> wnacgList(
                "$WNACG_BASE/search/?q=${enc(keyword)}&f=_all&s=create_time_DESC&syn=yes",
                allowEmpty = true,
            )
            GdComicSource.SQMH -> sqmhList("$SQMH_BASE/search?query=${enc(keyword)}", allowEmpty = true)
            GdComicSource.YAYA -> yayaList(keyword)
        }
    }

    suspend fun detail(source: GdComicSource, id: String): GdComicDetail = when (source) {
        GdComicSource.MXS -> mxsDetail(id)
        GdComicSource.COPY -> copyDetail(id)
        GdComicSource.GUAZI -> guaziDetail(id)
        GdComicSource.BAOZI -> baoziDetail(id)
        GdComicSource.WNACG -> wnacgDetail(id)
        GdComicSource.SQMH -> sqmhDetail(id)
        GdComicSource.YAYA -> yayaDetail(id)
    }

    suspend fun chapterImages(source: GdComicSource, comicId: String, chapterId: String): List<String> =
        when (source) {
            GdComicSource.MXS -> mxsImages(chapterId)
            GdComicSource.COPY -> copyImages(comicId, chapterId)
            GdComicSource.GUAZI -> guaziImages(chapterId)
            GdComicSource.BAOZI -> baoziImages(comicId, chapterId)
            GdComicSource.WNACG -> wnacgImages(chapterId.ifEmpty { comicId })
            GdComicSource.SQMH -> sqmhImages(comicId, chapterId)
            GdComicSource.YAYA -> yayaImages(comicId, chapterId)
        }

    // ---------- 漫小肆（mxs.js：默认域名 jjmh.top，/book/{id} /chapter/{id}） ----------

    private val MXS_DOMAINS = listOf(
        "https://www.jjmh.top", "https://www.mxshm.top", "https://www.jjmhw1.top",
        "https://www.jjmh.cc", "https://www.wzd1.cc", "https://www.wzdhm1.cc",
        "https://www.ikanwzd.cc",
    )

    /** 按 JS 域名表顺序逐个试，返回 (命中的域名, 正文)；全失败抛错。 */
    private suspend fun mxsGet(path: String): Pair<String, String> {
        var lastErr = ""
        for (base in MXS_DOMAINS) {
            try {
                val r = getRaw(base + path)
                if (r.code in 200..299 && r.body.length > 500) return base to r.body
                lastErr = "HTTP ${r.code}"
            } catch (e: Exception) {
                lastErr = e.message ?: e.javaClass.simpleName
            }
        }
        throw IllegalStateException("漫小肆全部域名请求失败（$path，最后错误：$lastErr）")
    }

    private suspend fun mxsList(path: String, allowEmpty: Boolean = false): List<GdComic> {
        val (base, html) = mxsGet(path)
        val body = stripStyleScript(html)
        val out = LinkedHashMap<String, GdComic>()
        // 卡片：<div class="mh-item"> 内含 /book/{id}、.title a、.chapter（JS parseComicList）
        for (rawSeg in body.split(Regex("""<div class="mh-item["> ]""")).drop(1)) {
            val seg = rawSeg.take(3000)
            val id = firstGroup(seg, Regex("""href="/book/(\d+)""""))
            if (id.isEmpty() || out.containsKey(id)) continue
            val title = cleanText(firstGroup(seg, Regex("""(?s)class="title">\s*<a[^>]*>(.*?)</a>""")))
            if (title.isEmpty()) continue
            val chapterRaw = cleanText(firstGroup(seg, Regex("""(?s)class="chapter"[^>]*>(.*?)</p>""")))
            val chapter = if (chapterRaw.startsWith("更新时间")) {
                chapterRaw.substringAfter(":").substringAfter("：").trim()
            } else {
                chapterRaw.replace(Regex("""^更新\s+"""), "").trim()
            }
            out[id] = GdComic(
                id = id,
                name = title,
                cover = "$base/static/upload/book/$id/cover.jpg",
                latest = chapter.take(60),
            )
        }
        if (out.isEmpty() && !allowEmpty) throw IllegalStateException("漫小肆列表解析为空（$path，页面结构可能已变）")
        return out.values.toList()
    }

    private suspend fun mxsDetail(id: String): GdComicDetail {
        val (base, html) = mxsGet("/book/$id")
        val body = stripStyleScript(html)
        val title = cleanText(firstGroup(body, Regex("""(?s)class="info">.*?<h1>(.*?)</h1>""")))
        if (title.isEmpty()) throw IllegalStateException("漫小肆详情解析失败：无标题（id=$id）")
        var author = ""
        for (m in Regex("""(?s)class="subtitle"[^>]*>(.*?)</""").findAll(body)) {
            val t = cleanText(m.groupValues[1])
            if (t.contains("作者：")) author = t.substringAfter("作者：").trim()
        }
        val intro = cleanText(firstGroup(body, Regex("""(?s)class="info">.*?class="content"[^>]*>(.*?)</div>""")))
        // 章节：#detail-list-select li a（JS loadInfo），无此容器时退到全页 /chapter/ 链接
        val segStart = body.indexOf("detail-list-select")
        val seg = if (segStart >= 0) body.substring(segStart) else body
        val chapters = LinkedHashMap<String, GdChapter>()
        for (m in Regex("""href="/chapter/(\d+)"[^>]*>([^<]+)</a>""").findAll(seg)) {
            val cid = m.groupValues[1]
            val name = cleanText(m.groupValues[2])
            if (name.isEmpty() || name == "开始阅读" || chapters.containsKey(cid)) continue
            chapters[cid] = GdChapter(cid, name)
        }
        if (chapters.isEmpty()) throw IllegalStateException("漫小肆详情无章节（id=$id）")
        return GdComicDetail(
            name = title,
            cover = "$base/static/upload/book/$id/cover.jpg",
            intro = listOf(author.takeIf { it.isNotEmpty() }?.let { "作者：$it" } ?: "", intro)
                .filter { it.isNotEmpty() }.joinToString("\n"),
            chapters = chapters.values.toList(),
        )
    }

    private suspend fun mxsImages(chapterId: String): List<String> {
        val (base, html) = mxsGet("/chapter/$chapterId")
        val images = ArrayList<String>()
        // JS loadEp：img.lazy 的 data-original，域名换成当前 baseUrl
        for (m in Regex("""<img[^>]*class="[^"]*lazy[^"]*"[^>]*>""").findAll(html)) {
            val tag = m.value
            val src = firstGroup(tag, Regex("""data-original="([^"]+)""""))
                .ifEmpty { firstGroup(tag, Regex("""data-src="([^"]+)"""")) }
                .ifEmpty { firstGroup(tag, Regex("""src="([^"]+)"""")) }
            if (src.isEmpty()) continue
            images.add(src.replace(Regex("""^https?://[^/]+"""), base))
        }
        if (images.isEmpty()) throw IllegalStateException("漫小肆章节无图片（chapterId=$chapterId）")
        return images.distinct()
    }

    // ---------- 拷贝（copy_manga.js：api.copy2000.online + App 签名头） ----------

    private const val COPY_API = "https://api.copy2000.online"

    // JS realDevicePool（节选）：风控/空回复时轮换指纹重试（JS autoResetDeviceFingerprint）
    private val COPY_DEVICES = listOf(
        "3371150V-9327" to "EB0O.675141.548",
        "4482161V-8412" to "SM-S9180.827361.012",
        "5593272V-7523" to "23127PN0CC.918234.331",
        "6604383V-6634" to "V2309A.547182.194",
        "7712265V-3218" to "SM-S9110.332418.905",
        "8823374V-2564" to "2201123C.681220.114",
        "9934483V-7412" to "LIO-AL00.419362.207",
        "1045592V-1856" to "PHK110.755014.426",
    )
    private val copyDeviceIdx = AtomicInteger(0)

    private fun copyHeaders(deviceIdx: Int): Map<String, String> {
        val ts = (System.currentTimeMillis() / 1000).toString()
        val secret = Base64.getDecoder().decode("M2FmMDg1OTAzMTEwMzJlZmUwNjYwNTUwYTA1NjNhNTM=")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        val sig = mac.doFinal(ts.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val (deviceinfo, device) = COPY_DEVICES[deviceIdx % COPY_DEVICES.size]
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val pseudoid = (1..16).map { chars.random() }.joinToString("")
        return linkedMapOf(
            "User-Agent" to "COPY/3.0.9",
            "source" to "copyApp",
            "deviceinfo" to deviceinfo,
            "dt" to SimpleDateFormat("yyyy.MM.dd", Locale.US).format(Date()),
            "platform" to "3",
            "referer" to "com.copymanga.app-3.0.9",
            "version" to "3.0.9",
            "device" to device,
            "pseudoid" to pseudoid,
            "Accept" to "application/json",
            "region" to "0",
            "authorization" to "Token",
            "umstring" to "b4c89ca4104ea9a97750314d791520ac",
            "x-auth-timestamp" to ts,
            "x-auth-signature" to sig,
        )
    }

    /**
     * 拷贝 API GET：210 硬风控 / 200 但 results 为 null（软风控）/ 空回复时
     * 轮换设备指纹重试（照 JS），4 次仍失败抛明确错误。返回 results 对象。
     */
    private suspend fun copyGet(path: String): JSONObject {
        var lastErr = ""
        repeat(4) { attempt ->
            try {
                val r = getRaw(COPY_API + path, copyHeaders(copyDeviceIdx.getAndIncrement()))
                when {
                    r.code == 210 -> lastErr = "210 风控（访问过于频繁）"
                    r.code !in 200..299 -> lastErr = "HTTP ${r.code}"
                    else -> {
                        val json = JSONObject(r.body)
                        val results = json.optJSONObject("results")
                        if (results != null) return results
                        lastErr = "软风控（results 为空）：" + json.optString("message")
                    }
                }
            } catch (e: Exception) {
                lastErr = e.message ?: e.javaClass.simpleName
            }
            if (attempt < 3) delay(800L * (attempt + 1))
        }
        throw IllegalStateException("拷贝请求失败（$path）：$lastErr，请稍后重试")
    }

    private fun copyParseComic(item: JSONObject): GdComic? {
        // JS parseComic：条目可能包一层 comic，外层 name 是最新章节名
        val outerName = item.optString("name")
        val wrapped = item.optJSONObject("comic")
        val comic = wrapped ?: item
        val id = comic.optString("path_word")
        val name = comic.optString("name")
        if (id.isEmpty() || name.isEmpty()) return null
        val authors = comic.optJSONArray("author")
        val author = if (authors != null && authors.length() > 0) {
            authors.optJSONObject(0)?.optString("name") ?: ""
        } else {
            comic.optString("author_alias")
        }
        val latest = comic.optString("last_chapter_name")
            .ifEmpty { if (wrapped != null) outerName else "" }
            .ifEmpty { comic.optString("datetime_updated") }
        return GdComic(id, name, comic.optString("cover"), author, latest)
    }

    private fun copyParseList(arr: JSONArray?, into: LinkedHashMap<String, GdComic>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i)?.let { copyParseComic(it) } ?: continue
            if (!into.containsKey(c.id)) into[c.id] = c
        }
    }

    private suspend fun copyHome(): List<GdComic> {
        val results = copyGet("/api/v3/h5/homeIndex")
        val out = LinkedHashMap<String, GdComic>()
        copyParseList(results.optJSONObject("recComics")?.optJSONArray("list"), out)
        copyParseList(results.optJSONArray("hotComics"), out)
        copyParseList(results.optJSONArray("newComics"), out)
        copyParseList(results.optJSONObject("finishComics")?.optJSONArray("list"), out)
        if (out.isEmpty()) throw IllegalStateException("拷贝首页解析为空（homeIndex 无可用列表）")
        return out.values.toList()
    }

    private suspend fun copySearch(kw: String): List<GdComic> {
        val results = copyGet("/api/v3/search/comic?limit=30&offset=0&q=${enc(kw)}&q_type=")
        val out = LinkedHashMap<String, GdComic>()
        copyParseList(results.optJSONArray("list"), out)
        return out.values.toList()
    }

    private suspend fun copyDetail(id: String): GdComicDetail {
        // region=0 时 JS getReqID 返回空串，request_id 传空
        val results = copyGet("/api/v3/comic2/$id?in_mainland=true&request_id=&platform=3")
        val comic = results.optJSONObject("comic")
            ?: throw IllegalStateException("拷贝详情无 comic 数据（id=$id）")
        val groups = results.optJSONObject("groups")
            ?: throw IllegalStateException("拷贝详情无章节分组（id=$id）")
        val groupKeys = groups.keys().asSequence().toList()
            .sortedBy { if (it == "default") 0 else 1 }
        val chapters = ArrayList<GdChapter>()
        for (key in groupKeys) {
            val group = groups.optJSONObject(key) ?: continue
            val path = group.optString("path_word").ifEmpty { key }
            val groupName = group.optString("name")
            var offset = 0
            var total = Int.MAX_VALUE
            while (offset < total) {
                val page = copyGet(
                    "/api/v3/comic/$id/group/$path/chapters?limit=100&offset=$offset&in_mainland=true&request_id="
                )
                total = page.optInt("total", 0)
                val list = page.optJSONArray("list") ?: break
                if (list.length() == 0) break
                for (i in 0 until list.length()) {
                    val e = list.optJSONObject(i) ?: continue
                    val uuid = e.optString("uuid")
                    var title = e.optString("name")
                    if (uuid.isEmpty() || title.isEmpty()) continue
                    if (groupKeys.size > 1 && groupName.isNotEmpty()) title = "[$groupName] $title"
                    chapters.add(GdChapter(uuid, title))
                }
                offset += 100
            }
        }
        if (chapters.isEmpty()) throw IllegalStateException("拷贝详情无章节（id=$id）")
        val authors = comic.optJSONArray("author")
        val authorNames = if (authors == null) "" else
            (0 until authors.length()).mapNotNull { authors.optJSONObject(it)?.optString("name") }
                .filter { it.isNotEmpty() }.joinToString("、")
        return GdComicDetail(
            name = comic.optString("name"),
            cover = comic.optString("cover"),
            intro = listOf(
                authorNames.takeIf { it.isNotEmpty() }?.let { "作者：$it" } ?: "",
                comic.optString("brief"),
            ).filter { it.isNotEmpty() }.joinToString("\n"),
            chapters = chapters,
        )
    }

    private suspend fun copyImages(comicId: String, chapterId: String): List<String> {
        val results = copyGet("/api/v3/comic/$comicId/chapter2/$chapterId?in_mainland=true&request_id=")
        val chapter = results.optJSONObject("chapter")
            ?: throw IllegalStateException("拷贝章节无数据（comicId=$comicId chapterId=$chapterId）")
        val contents = chapter.optJSONArray("contents")
            ?: throw IllegalStateException("拷贝章节无图片列表（chapterId=$chapterId）")
        val words = chapter.optJSONArray("words")
        // JS loadEp：图片质量换 c1500x.webp，按 words 数组重排顺序
        val urls = (0 until contents.length()).map { i ->
            val url = contents.optJSONObject(i)?.optString("url") ?: ""
            url.replace(Regex("""([./])c\d+x\.[a-zA-Z]+$"""), "$1c1500x.webp")
        }
        val ordered = if (words != null && words.length() == urls.size) {
            val arr = arrayOfNulls<String>(urls.size)
            for (i in urls.indices) {
                val pos = words.optInt(i, i)
                if (pos in urls.indices) arr[pos] = urls[i]
            }
            arr.mapIndexed { i, v -> v ?: urls[i] }
        } else {
            urls
        }
        val images = ordered.filter { it.isNotEmpty() }
        if (images.isEmpty()) throw IllegalStateException("拷贝章节无图片（chapterId=$chapterId）")
        return images
    }

    // ---------- 瓜子（guazimanhua.js：guazimanhua.com，comic.php/chapter.php） ----------

    private const val GUAZI_BASE = "https://www.guazimanhua.com"

    private suspend fun guaziList(url: String, allowEmpty: Boolean = false): List<GdComic> {
        val body = stripStyleScript(getText(GdComicSource.GUAZI, url).body)
        val out = LinkedHashMap<String, GdComic>()
        // 卡片 article.card / article.comic-card / article.mobile-comic-card（JS parseStandardCard/parseHomeCard）
        for (rawSeg in body.split(Regex("""<article class="(?:card|comic-card|mobile-comic-card|revisit-card)"""")).drop(1)) {
            val seg = rawSeg.take(3000)
            val id = firstGroup(seg, Regex("""comic\.php\?id=(\d+)"""))
            if (id.isEmpty() || out.containsKey(id)) continue
            val title = cleanText(firstGroup(seg, Regex("""(?s)<h3><a[^>]*>(.*?)</a></h3>""")))
            if (title.isEmpty()) continue
            val cover = absUrl(
                GUAZI_BASE,
                firstGroup(seg, Regex("""<img class="cover[^"]*"[^>]*src="([^"]+)""""))
                    .ifEmpty { firstGroup(seg, Regex("""<img[^>]*data-original="([^"]+)"""")) }
                    .ifEmpty { firstGroup(seg, Regex("""<img[^>]*src="([^"]+)"""")) },
            )
            // 搜索/分类卡 .meta = "作者 · 题材"；首页卡 <p> = 题材或最新章节
            val meta = cleanText(firstGroup(seg, Regex("""(?s)class="meta"[^>]*>(.*?)</div>""")))
            val pText = cleanText(firstGroup(seg, Regex("""(?s)<p>(.*?)</p>""")))
            val author = if (meta.isNotEmpty()) meta.substringBefore("·").trim() else ""
            out[id] = GdComic(id, title, cover, author, pText.ifEmpty { meta.substringAfter("·", "").trim() })
        }
        if (out.isEmpty() && !allowEmpty) throw IllegalStateException("瓜子列表解析为空（$url，页面结构可能已变）")
        return out.values.toList()
    }

    /** 提取 JSON-LD 里指定 @type 的对象（瓜子 ComicStory / 神漫画备用）。 */
    private fun jsonLdOfType(html: String, type: String): JSONObject? {
        for (m in Regex("""(?is)<script[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""").findAll(html)) {
            val root = try {
                JSONObject(m.groupValues[1].trim())
            } catch (e: Exception) {
                continue
            }
            val graph = root.optJSONArray("@graph")
            val items = if (graph != null) {
                (0 until graph.length()).mapNotNull { graph.optJSONObject(it) }
            } else {
                listOf(root)
            }
            for (item in items) {
                val t = item.opt("@type")
                if (t == type) return item
                if (t is JSONArray && (0 until t.length()).any { t.optString(it) == type }) return item
            }
        }
        return null
    }

    private suspend fun guaziDetail(id: String): GdComicDetail {
        val html = getText(GdComicSource.GUAZI, "$GUAZI_BASE/comic.php?id=$id").body
        val body = stripStyleScript(html)
        if (Regex("""漫画不存在|不存在或章节已被删除|页面不存在""").containsMatchIn(cleanText(body))) {
            throw IllegalStateException("瓜子漫画不存在（id=$id）")
        }
        val ld = jsonLdOfType(html, "ComicStory")
        val title = ld?.optString("name")?.takeIf { it.isNotEmpty() }
            ?: cleanText(firstGroup(body, Regex("""(?s)<h1[^>]*>(.*?)</h1>""")))
        if (title.isEmpty()) throw IllegalStateException("瓜子详情解析失败：无标题（id=$id）")
        val cover = absUrl(
            GUAZI_BASE,
            ld?.optString("image")?.takeIf { it.isNotEmpty() }
                ?: firstGroup(body, Regex("""<img[^>]*class="cover[^"]*"[^>]*src="([^"]+)"""")),
        )
        val author = ld?.optJSONObject("author")?.optString("name") ?: ""
        val intro = ld?.optString("description")?.takeIf { it.isNotEmpty() }
            ?: unescapeHtml(firstGroup(body, Regex("""<meta[^>]*name="description"[^>]*content="([^"]*)"""")))
        // 章节：div.mobile-chapter-grid 内倒序（最新在前），去重后反转成正序（JS loadInfo）
        val gridStart = body.indexOf("mobile-chapter-grid")
        val seg = if (gridStart >= 0) body.substring(gridStart) else body
        val seen = LinkedHashMap<String, GdChapter>()
        for (m in Regex("""(?s)chapter\.php\?id=(\d+)"[^>]*>(.*?)</a>""").findAll(seg)) {
            val cid = m.groupValues[1]
            var name = cleanText(m.groupValues[2]).removeSuffix("阅读").trim()
            if (name.isEmpty() || Regex("""开始阅读|继续阅读""").containsMatchIn(name)) continue
            if (!seen.containsKey(cid)) seen[cid] = GdChapter(cid, name)
        }
        val chapters = seen.values.reversed()
        if (chapters.isEmpty()) throw IllegalStateException("瓜子详情无章节（id=$id）")
        return GdComicDetail(
            name = title,
            cover = cover,
            intro = listOf(author.takeIf { it.isNotEmpty() }?.let { "作者：$it" } ?: "", intro)
                .filter { it.isNotEmpty() }.joinToString("\n"),
            chapters = chapters,
        )
    }

    private suspend fun guaziImages(chapterId: String): List<String> {
        val html = getText(GdComicSource.GUAZI, "$GUAZI_BASE/chapter.php?id=$chapterId").body
        val seen = LinkedHashSet<String>()
        // JS loadEp：先 JSON-LD ItemList 图片，再 .reading-image 兜底
        val ld = jsonLdOfType(html, "ItemList")
        val elements = ld?.optJSONArray("itemListElement")
        if (elements != null) {
            for (i in 0 until elements.length()) {
                val e = elements.optJSONObject(i) ?: continue
                val url = e.optJSONObject("item")?.optString("url")?.takeIf { it.isNotEmpty() }
                    ?: e.optString("url")
                if (url.isNotEmpty() && Regex("""\.(webp|jpg|jpeg|png|gif)""", RegexOption.IGNORE_CASE).containsMatchIn(url)) {
                    seen.add(absUrl(GUAZI_BASE, url))
                }
            }
        }
        for (m in Regex("""<img[^>]*class="[^"]*reading-image[^"]*"[^>]*>""").findAll(html)) {
            val tag = m.value
            val src = firstGroup(tag, Regex("""src="([^"]+)""""))
                .ifEmpty { firstGroup(tag, Regex("""data-src="([^"]+)"""")) }
                .ifEmpty { firstGroup(tag, Regex("""data-original="([^"]+)"""")) }
            if (src.isNotEmpty() && !Regex("""loading|placeholder|logo|icon|cover""", RegexOption.IGNORE_CASE).containsMatchIn(src)) {
                seen.add(absUrl(GUAZI_BASE, src))
            }
        }
        val images = seen.toMutableList()
        // 总页数补全：meta「本章共N张」+ URL 规律 _页码（JS loadEp 第三步）
        val total = firstGroup(html, Regex("""本章共\s*(\d+)\s*张""")).toIntOrNull() ?: 0
        if (total > images.size && images.isNotEmpty()) {
            val m = Regex("""^(.+?)_(\d+)\.(webp|jpg|jpeg|png|gif)$""", RegexOption.IGNORE_CASE)
                .find(images.first())
            if (m != null) {
                for (i in 1..total) {
                    val url = "${m.groupValues[1]}_$i.${m.groupValues[3]}"
                    if (!seen.contains(url)) {
                        seen.add(url)
                        images.add(url)
                    }
                }
            }
        }
        images.sortBy { Regex("""_(\d+)\.""").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        if (images.isEmpty()) throw IllegalStateException("瓜子章节无图片（chapterId=$chapterId）")
        return images
    }

    // ---------- 包子（baozi.js：cn.webmota.com，章节 id = section_slot） ----------

    private const val BAOZI_BASE = "https://cn.webmota.com"
    private const val BAOZI_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36"

    private suspend fun baoziList(url: String, allowEmpty: Boolean = false): List<GdComic> {
        val body = stripStyleScript(getText(GdComicSource.BAOZI, url).body)
        val out = LinkedHashMap<String, GdComic>()
        // 卡片 div.comics-card：a href=/comic/{id}、h3 标题、amp-img 封面、small 作者/更新（JS parseComic）
        for (rawSeg in body.split(Regex("""<div class="comics-card """)).drop(1)) {
            val seg = rawSeg.take(3000)
            val id = firstGroup(seg, Regex("""href="/comic/([^"/]+)""""))
            if (id.isEmpty() || id == "sitemap" || out.containsKey(id)) continue
            val title = cleanText(firstGroup(seg, Regex("""(?s)<h3[^>]*>(.*?)</h3>""")))
            if (title.isEmpty()) continue
            val cover = Regex("""<amp-img[^>]*src="([^"]+)"""").findAll(seg)
                .map { unescapeHtml(it.groupValues[1]) }
                .firstOrNull { !it.contains("default_cover") } ?: ""
            val small = cleanText(firstGroup(seg, Regex("""(?s)<small[^>]*>(.*?)</small>""")))
            val isLatest = small.startsWith("更新")
            out[id] = GdComic(
                id = id,
                name = title,
                cover = cover,
                author = if (isLatest) "" else small,
                latest = if (isLatest) small else "",
            )
        }
        if (out.isEmpty() && !allowEmpty) throw IllegalStateException("包子列表解析为空（$url，页面结构可能已变）")
        return out.values.toList()
    }

    private suspend fun baoziDetail(id: String): GdComicDetail {
        val body = stripStyleScript(getText(GdComicSource.BAOZI, "$BAOZI_BASE/comic/$id").body)
        val title = cleanText(firstGroup(body, Regex("""(?s)<h1 class="comics-detail__title"[^>]*>(.*?)</h1>""")))
        if (title.isEmpty()) throw IllegalStateException("包子详情解析失败：无标题（id=$id）")
        val cover = unescapeHtml(
            firstGroup(body, Regex("""(?s)l-content.*?<amp-img[^>]*src="([^"]+)""""))
                .ifEmpty { firstGroup(body, Regex("""<amp-img[^>]*src="(https://static-tw\.baozimh\.com/cover/[^"]+)"""")) }
        )
        val author = cleanText(firstGroup(body, Regex("""(?s)class="comics-detail__author"[^>]*>(.*?)</""")))
        val intro = cleanText(firstGroup(body, Regex("""(?s)<p class="comics-detail__desc[^"]*"[^>]*>(.*?)</p>""")))
        // 章节链接带 section_slot/chapter_slot（比 JS 的纯序号多保留 section），
        // 只取 #chapter-items 之后（含 #chapters_other_list），避开页首最新章节链接
        val segStart = body.indexOf("id=\"chapter-items\"")
        val seg = if (segStart >= 0) body.substring(segStart) else body
        val chapters = LinkedHashMap<String, GdChapter>()
        val chapterRegex = Regex(
            """page_direct\?comic_id=[^&"]+(?:&amp;|&)section_slot=(\d+)(?:&amp;|&)chapter_slot=(\d+)"[^>]*>.*?<span[^>]*>([^<]+)</span>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        for (m in chapterRegex.findAll(seg)) {
            val cid = "${m.groupValues[1]}_${m.groupValues[2]}"
            val name = cleanText(m.groupValues[3])
            if (name.isNotEmpty() && !chapters.containsKey(cid)) chapters[cid] = GdChapter(cid, name)
        }
        if (chapters.isEmpty()) throw IllegalStateException("包子详情无章节（id=$id）")
        return GdComicDetail(
            name = title,
            cover = cover,
            intro = listOf(author.takeIf { it.isNotEmpty() }?.let { "作者：$it" } ?: "", intro)
                .filter { it.isNotEmpty() }.joinToString("\n"),
            chapters = chapters.values.toList(),
        )
    }

    /** JS 图片 CDN 规则：s1/s2 轮换域名换 as.baozimh.com，统一 /w640。 */
    private fun baoziImageUrl(url: String): String {
        val u = if (url.startsWith("//")) "https:$url" else url
        if (u.contains('?') || u.contains('#')) return u
        val m = Regex("""^(https://)([^/]+)(/.*)$""").find(u) ?: return u
        val path = m.groupValues[3].replace(Regex("""^/w\d+(?=/)"""), "")
        val host = m.groupValues[2]
        val domain = if (Regex("""^s[12]\.(baozicdn\.com|bzcdn\.net)$""").matches(host) &&
            path.startsWith("/scomic/")
        ) {
            "as.baozimh.com"
        } else {
            host
        }
        return m.groupValues[1] + domain + "/w640" + path
    }

    private suspend fun baoziImages(comicId: String, chapterId: String): List<String> {
        val m = Regex("""^(?:(\d+)[_:/-])?(\d+)$""").find(chapterId.trim())
            ?: throw IllegalStateException("包子章节标识无效：$chapterId（应为 section_slot，如 0_0）")
        val section = m.groupValues[1].ifEmpty { "0" }
        val chapter = m.groupValues[2]
        // JS loadEp 入口顺序：appcn 阅读页 → page_direct 兜底（appcn 常 403 验证页）
        val entries = listOf(
            "https://appcn.baozimh.com/baozimhapp/comic/chapter/$comicId/${section}_$chapter.html",
            "$BAOZI_BASE/user/page_direct?comic_id=${enc(comicId)}&section_slot=$section&chapter_slot=$chapter",
        )
        var lastErr = ""
        for (entry in entries) {
            try {
                val images = baoziReadPages(entry)
                if (images.isNotEmpty()) return images
                lastErr = "阅读页无图片"
            } catch (e: Exception) {
                lastErr = e.message ?: e.javaClass.simpleName
            }
        }
        throw IllegalStateException("包子章节图片获取失败（comicId=$comicId chapterId=$chapterId）：$lastErr")
    }

    /** 包子阅读页分页：.comic-contain__item 图片 + 「下一页」链接逐页跟（JS baoziStandardReadPages 简化版）。 */
    private suspend fun baoziReadPages(startUrl: String): List<String> {
        val images = ArrayList<String>()
        val seenImages = HashSet<String>()
        val seenPages = HashSet<String>()
        var current: String? = startUrl
        var page = 0
        while (current != null) {
            if (++page > 200 || !seenPages.add(current)) {
                throw IllegalStateException("包子章节分页异常或循环")
            }
            val r = getRaw(current, mapOf("User-Agent" to BAOZI_UA), referer = "$BAOZI_BASE/")
            if (r.code !in 200..299) throw IllegalStateException("包子阅读页 HTTP ${r.code}")
            if (Regex("""(?i)<title[^>]*>\s*(Just a moment|Attention Required)""").containsMatchIn(r.body)) {
                throw IllegalStateException("包子阅读页是验证页（Just a moment）")
            }
            var added = 0
            for (tag in Regex("""<[^>]*class="[^"]*comic-contain__item[^"]*"[^>]*>""").findAll(r.body)) {
                val src = firstGroup(tag.value, Regex("""data-src="([^"]+)""""))
                    .ifEmpty { firstGroup(tag.value, Regex("""src="([^"]+)"""")) }
                if (src.isEmpty()) continue
                val url = baoziImageUrl(unescapeHtml(src))
                if (seenImages.add(url)) {
                    images.add(url)
                    added++
                }
            }
            if (added == 0) throw IllegalStateException("包子阅读页第 $page 页无图片")
            // 下一页链接：文本为（点击进入）下一页/下一頁/下页/下頁
            var next: String? = null
            for (a in Regex("""(?s)<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""").findAll(r.body)) {
                val text = cleanText(a.groupValues[2])
                if (Regex("""^(点击进入|點擊進入)?(下一页|下一頁|下页|下頁)$""").matches(text)) {
                    next = absUrl(r.finalUrl.substringBeforeLast('/'), unescapeHtml(a.groupValues[1]))
                        .let { if (a.groupValues[1].startsWith("/")) absUrl("https://" + URL(r.finalUrl).host, a.groupValues[1]) else it }
                    break
                }
            }
            current = next
        }
        return images
    }

    // ---------- 绅士（wnacg.js：wnacg.com，aid 图集/系列） ----------

    private const val WNACG_BASE = "https://www.wnacg.com"

    private suspend fun wnacgList(url: String, allowEmpty: Boolean = false): List<GdComic> {
        val body = stripStyleScript(getText(GdComicSource.WNACG, url).body)
        val out = LinkedHashMap<String, GdComic>()
        // 卡片 li.gallary_item：pic_box a href=-aid-{id}、title a、info_col（JS parseComic）
        for (rawSeg in body.split(Regex("""<li class="li gallary_item">""")).drop(1)) {
            val seg = rawSeg.take(3000)
            val id = firstGroup(seg, Regex("""-aid-(\d+)"""))
            if (id.isEmpty() || out.containsKey(id)) continue
            val title = unescapeHtml(firstGroup(seg, Regex("""pic_box.*?<a[^>]*title="([^"]*)"""", RegexOption.DOT_MATCHES_ALL)))
                .ifEmpty { cleanText(firstGroup(seg, Regex("""(?s)class="title">\s*<a[^>]*>(.*?)</a>"""))) }
            if (title.isEmpty()) continue
            val cover = absUrl(WNACG_BASE, firstGroup(seg, Regex("""pic_box.*?<img[^>]*src="([^"]+)"""", RegexOption.DOT_MATCHES_ALL)))
            val info = cleanText(firstGroup(seg, Regex("""(?s)class="info_col"[^>]*>(.*?)</div>""")))
            out[id] = GdComic(id, title, cover, latest = info)
        }
        if (out.isEmpty() && !allowEmpty) throw IllegalStateException("绅士列表解析为空（$url，页面结构可能已变）")
        return out.values.toList()
    }

    private suspend fun wnacgDetail(id: String): GdComicDetail {
        val first = stripStyleScript(
            getText(
                GdComicSource.WNACG,
                "$WNACG_BASE/photos-index-page-1-aid-$id.html?order=asc&mode=list",
            ).body
        )
        val title = cleanText(firstGroup(first, Regex("""(?s)class="userwrap">\s*<h2>(.*?)</h2>""")))
        if (title.isEmpty()) throw IllegalStateException("绅士详情解析失败：无标题（id=$id）")
        val cover = absUrl(WNACG_BASE, firstGroup(first, Regex("""uwthumb.*?<img[^>]*src="([^"]+)"""", RegexOption.DOT_MATCHES_ALL)))
        val labels = Regex("""(?s)<label>(.*?)</label>""").findAll(first)
            .map { cleanText(it.groupValues[1]) }.toList()
        val intro = cleanText(firstGroup(first, Regex("""(?s)uwconn.*?<p>(.*?)</p>""")))
        val isSeries = first.contains("id=\"sr_pub\"") || first.contains("#sr_pub")
        val chapters: List<GdChapter>
        if (isSeries) {
            // 系列：a[data-chid] 章节，分页逐页拉（JS loadInfo）
            val seen = LinkedHashMap<String, GdChapter>()
            var page = 1
            var maxPage = 1
            var body = first
            while (true) {
                for (m in Regex("""data-chid="(\d+)"[^>]*>([^<]*)""").findAll(body)) {
                    val cid = m.groupValues[1]
                    val name = cleanText(m.groupValues[2]).ifEmpty { cid }
                    if (!seen.containsKey(cid)) seen[cid] = GdChapter(cid, name)
                }
                for (m in Regex("""-page-(\d+)-aid-""").findAll(body)) {
                    maxPage = maxOf(maxPage, m.groupValues[1].toIntOrNull() ?: 1)
                }
                if (page >= maxPage) break
                page++
                body = stripStyleScript(
                    getText(
                        GdComicSource.WNACG,
                        "$WNACG_BASE/photos-index-page-$page-aid-$id.html?order=asc&mode=list",
                    ).body
                )
            }
            if (seen.isEmpty()) throw IllegalStateException("绅士系列详情无章节（id=$id）")
            chapters = seen.values.toList()
        } else {
            // 单图集：整本一章，chapterId = comicId（JS loadEp 用 epId||comicId）
            val pages = labels.getOrNull(1)?.substringAfter("：")?.trim() ?: ""
            chapters = listOf(GdChapter(id, if (pages.isNotEmpty()) "全本（$pages）" else "全本"))
        }
        return GdComicDetail(
            name = title,
            cover = cover,
            intro = listOf(labels.joinToString(" · "), intro)
                .filter { it.isNotEmpty() }.joinToString("\n"),
            chapters = chapters,
        )
    }

    private suspend fun wnacgImages(aid: String): List<String> {
        val html = getText(GdComicSource.WNACG, "$WNACG_BASE/photos-gallery-aid-$aid.html").body
        // JS loadEp：抓 //host/path.ext?verify=签名 形式的图链（签名不能丢，丢了 403）
        val images = Regex("""//[^\s"'\\]+""").findAll(html)
            .map { it.value }
            .filter { Regex("""\.(webp|jpg|jpeg|png)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            .map { "https:$it" }
            .distinct()
            .toList()
        if (images.isEmpty()) throw IllegalStateException("绅士章节无图片（aid=$aid）")
        return images
    }

    // ---------- 神漫画（sqmh.net：Next.js SSR，/comic/{id} /read/{comic}/{chapter}） ----------

    private const val SQMH_BASE = "https://sqmh.net"

    private suspend fun sqmhList(url: String, allowEmpty: Boolean = false): List<GdComic> {
        val html = getText(GdComicSource.SQMH, url).body
        val out = LinkedHashMap<String, GdComic>()
        // 卡片：<a href="/comic/{id}"> 内 img alt="《名》封面" src=封面，span.truncate 题材
        for (m in Regex("""(?s)<a[^>]*href="/comic/([A-Za-z0-9]+)"[^>]*>(.*?)</a>""").findAll(html)) {
            val id = m.groupValues[1]
            if (out.containsKey(id)) continue
            val seg = m.groupValues[2]
            val title = unescapeHtml(firstGroup(seg, Regex("""alt="《([^》]+)》封面"""")))
                .ifEmpty { cleanText(firstGroup(seg, Regex("""(?s)line-clamp-1[^>]*>(.*?)</div>"""))) }
            if (title.isEmpty()) continue
            val cover = absUrl(SQMH_BASE, firstGroup(seg, Regex("""<img[^>]*src="([^"]+)"""")))
            val genre = cleanText(firstGroup(seg, Regex("""(?s)class="truncate[^"]*"[^>]*>(.*?)</span>""")))
            out[id] = GdComic(id, title, cover, latest = genre)
        }
        if (out.isEmpty() && !allowEmpty) throw IllegalStateException("神漫画列表解析为空（$url，页面结构可能已变）")
        return out.values.toList()
    }

    private suspend fun sqmhDetail(id: String): GdComicDetail {
        val html = getText(GdComicSource.SQMH, "$SQMH_BASE/comic/$id").body
        val ogTitle = unescapeHtml(firstGroup(html, Regex("""property="og:title" content="([^"]*)"""")))
        val title = Regex("""《([^》]+)》""").find(ogTitle)?.groupValues?.get(1)
            ?: cleanText(firstGroup(stripStyleScript(html), Regex("""(?s)<h1[^>]*>(.*?)</h1>""")))
        if (title.isEmpty()) throw IllegalStateException("神漫画详情解析失败：无标题（id=$id）")
        val cover = absUrl(
            SQMH_BASE,
            unescapeHtml(firstGroup(html, Regex("""property="og:image" content="([^"]*)""""))),
        )
        var intro = unescapeHtml(firstGroup(html, Regex("""<meta name="description" content="([^"]*)"""")))
        intro = intro.substringAfter("漫画剧情简介：", intro).trim()
        val author = firstGroup(html, Regex(""""author":\{"@type":"Person","name":"([^"]+)""""))
        // 章节全表在 flight payload：chapters\":[{\"id\":\"..\",\"title\":\"..\",\"number\":N,...}]
        val unescaped = html.replace("\\\"", "\"")
        val chapters = LinkedHashMap<String, GdChapter>()
        val chapterRegex = Regex("""\{"id":"([A-Za-z0-9]+)","title":"((?:[^"\\]|\\.)*)","number":(\d+)""")
        val parsed = chapterRegex.findAll(unescaped).map { m ->
            Triple(
                m.groupValues[3].toIntOrNull() ?: 0,
                m.groupValues[1],
                unescapeJsonString(m.groupValues[2]),
            )
        }.toList().sortedBy { it.first }
        for ((_, cid, name) in parsed) {
            if (!chapters.containsKey(cid)) chapters[cid] = GdChapter(cid, name.ifEmpty { cid })
        }
        if (chapters.isEmpty()) {
            // 兜底：可见的 /read/{comic}/{chapter} 链接（最新 20 章）
            for (m in Regex("""href="/read/${Regex.escape(id)}/([A-Za-z0-9]+)"[^>]*>([^<]+)</a>""").findAll(html)) {
                val cid = m.groupValues[1]
                val name = cleanText(m.groupValues[2])
                if (name.isNotEmpty() && !chapters.containsKey(cid)) chapters[cid] = GdChapter(cid, name)
            }
        }
        if (chapters.isEmpty()) throw IllegalStateException("神漫画详情无章节（id=$id）")
        return GdComicDetail(
            name = title,
            cover = cover,
            intro = listOf(author.takeIf { it.isNotEmpty() }?.let { "作者：$it" } ?: "", intro)
                .filter { it.isNotEmpty() }.joinToString("\n"),
            chapters = chapters.values.toList(),
        )
    }

    private fun unescapeJsonString(s: String): String {
        var out = s.replace("\\/", "/").replace("\\n", "\n").replace("\\t", "\t")
            .replace("\\\"", "\"").replace("\\\\", "\\")
        out = Regex("""\\u([0-9a-fA-F]{4})""").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { it.toChar().toString() } ?: m.value
        }
        return out.trim()
    }

    private suspend fun sqmhImages(comicId: String, chapterId: String): List<String> {
        val html = getText(GdComicSource.SQMH, "$SQMH_BASE/read/$comicId/$chapterId").body
        val images = Regex("""<img[^>]*src="([^"]+)"""").findAll(html)
            .map { unescapeHtml(it.groupValues[1]) }
            .filter { it.contains("/img/") && Regex("""\.(webp|jpg|jpeg|png)$""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            .map { absUrl(SQMH_BASE, it) }
            .distinct()
            .toList()
        if (images.isEmpty()) throw IllegalStateException("神漫画章节无图片（comicId=$comicId chapterId=$chapterId）")
        return images
    }

    // ---------- 鸭鸭漫画（猫包 gn-gy 路由：光鸭「漫画」文件夹，需猫源运行+光鸭已登录） ----------

    private val YAYA_ORIGINS = listOf("http://127.0.0.1:8888", "http://127.0.0.1:36987")

    /** 调猫包 gn-gy JSON 接口：信封 {code,data}，code!=0 抛明确错误。8888 不通退 36987。 */
    private suspend fun yayaGet(path: String): Pair<String, JSONObject> {
        var lastErr = ""
        for (origin in YAYA_ORIGINS) {
            try {
                val r = getRaw("$origin/spider/mymovie/3/gn-gy$path")
                if (r.code !in 200..299) { lastErr = "HTTP ${r.code}"; continue }
                val json = JSONObject(r.body)
                val code = json.optInt("code", -1)
                if (code != 0) {
                    val msg = json.optString("msg").ifEmpty { "code=$code" }
                    throw IllegalStateException(
                        if (code == 401) "鸭鸭漫画：光鸭未登录，请先在猫源里扫码登录光鸭"
                        else "鸭鸭漫画请求失败：$msg"
                    )
                }
                return origin to (json.optJSONObject("data") ?: JSONObject())
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                lastErr = e.message ?: e.javaClass.simpleName
            }
        }
        throw IllegalStateException("鸭鸭漫画不可用：猫源包未运行或未加载（$lastErr）")
    }

    private suspend fun yayaList(keyword: String): List<GdComic> {
        val path = if (keyword.isEmpty()) "/list" else "/list?q=${enc(keyword)}"
        val (origin, data) = yayaGet(path)
        val arr = data.optJSONArray("comics") ?: JSONArray()
        val out = ArrayList<GdComic>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val title = item.optString("title")
            if (id.isEmpty() || title.isEmpty()) continue
            out.add(GdComic(id, title, absUrl(origin, item.optString("cover")),
                latest = item.optString("cat")))
        }
        if (out.isEmpty() && keyword.isEmpty()) {
            throw IllegalStateException("鸭鸭漫画列表为空（光鸭「漫画」文件夹里没有漫画）")
        }
        return out
    }

    private suspend fun yayaDetail(id: String): GdComicDetail {
        val (origin, data) = yayaGet("/info?id=${enc(id)}")
        val title = data.optString("title")
        if (title.isEmpty()) throw IllegalStateException("鸭鸭漫画详情解析失败（id=$id）")
        val arr = data.optJSONArray("chapters") ?: JSONArray()
        val chapters = ArrayList<GdChapter>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val cid = item.optString("id")
            val name = item.optString("name")
            if (cid.isNotEmpty() && name.isNotEmpty()) chapters.add(GdChapter(cid, name))
        }
        if (chapters.isEmpty()) throw IllegalStateException("鸭鸭漫画详情无章节（id=$id）")
        return GdComicDetail(title, absUrl(origin, data.optString("cover")),
            data.optString("description"), chapters)
    }

    private suspend fun yayaImages(comicId: String, chapterId: String): List<String> {
        val (origin, data) = yayaGet("/ep?id=${enc(comicId)}&ep=${enc(chapterId)}")
        val arr = data.optJSONArray("images") ?: JSONArray()
        val images = (0 until arr.length()).map { absUrl(origin, arr.optString(it)) }
            .filter { it.isNotEmpty() }
        if (images.isEmpty()) throw IllegalStateException("鸭鸭漫画章节无图片（chapterId=$chapterId）")
        return images
    }
}
