package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.VodInfo

/**
* 换线/换源续播匹配：直接用历史播放记录（Room vodRecord）里的数据，
* 不另建存储。历史按 api+sourceKey+vodId+线路 存，换线路/换站源键就变了；
* 这里按「规范化剧名+季+集」跨记录匹配同一剧同一集的 playPosition。
* 集号解析不出且不是电影时不匹配（宁可从头，不乱跳）；年份都有的
* 时候年份不同不匹配（防同名不同年串话）。清历史后记录没了，自然不跳。
*/
internal object CrossResume {
private const val MIN_RESUME_MS = 5_000L
private const val FINISH_TAIL_MS = 15_000L

/** 规范化剧名：去季标记/空格/标点/大小写。 */
internal fun normalizeShow(raw: String): String {
var text = raw.trim()
text = text.replace(Regex("""第\s*[0-9零〇一二三四五六七八九十百两]+\s*季"""), " ")
text = text.replace(Regex("""(?i)(?<![A-Za-z0-9])S(?:eason)?\s*\d{1,3}(?!\d)"""), " ")
text = text.lowercase()
text = text.replace(Regex("""[\s·・:：,，.。!！?？\-—_~～'’"“”()（）\[\]/\\|]+"""), "")
return text
}

/**
* 与站源无关的集定位键；无法可靠定位返回 null。
* [index]/[count] 集下标与本线总集数，集名没集号时下标兜底且键里带总数，
* 跨源总集数不同自然不命中。
*/
internal fun keyOf(show: String, episode: String, index: Int, count: Int, isMovie: Boolean = false): String? {
val name = normalizeShow(show)
if (name.isBlank()) return null
val season = EpisodeNumber.season(show)?: EpisodeNumber.season(episode)?: 1
val epNum = EpisodeNumber.parse(episode)
val epPart = when {
isMovie || (count == 1 && epNum == null) -> "movie"
epNum!= null -> "s${season}e$epNum"
index >= 0 && count > 1 -> "s${season}i${index}of$count"
else -> return null
}
return "$name:$epPart"
}

internal fun keyOf(request: PlayRequest): String? {
if (request.isLive || request.audioOnly) return null
val entry = request.historyEntry
val show = entry?.name?.takeIf { it.isNotBlank()}
?: request.title.substringBefore(" · ").trim()
val episode = entry?.watchedEpisodeName?.takeIf { it.isNotBlank()}
?: request.title.substringAfter(" · ", "").trim()
val seg = request.segmentMedia
return keyOf(
show = show,
episode = episode,
index = entry?.playIndex?: seg?.index?: -1,
count = entry?.watchedEpisodeCount?: seg?.line?.episodes?.size?: 0,
isMovie = seg?.movie == true,
)
}

private fun keyOfRecord(record: VodInfo): String? = keyOf(
show = record.name.orEmpty(),
episode = record.watchedEpisodeName.orEmpty().ifBlank { record.playNote.orEmpty()},
index = record.playIndex,
count = record.watchedEpisodeCount,
)

/**
* 在历史记录里找同一剧同一集的续播位置；没看过/已看完/对不上返回 0。
* [records] 按最近观看倒序，取第一条命中的。
*/
internal fun matchPosition(request: PlayRequest, records: List<VodInfo>): Long {
val target = keyOf(request)?: return 0L
val targetYear = request.historyEntry?.year?: 0
for (record in records) {
if (keyOfRecord(record)!= target) continue
if (targetYear > 0 && record.year > 0 && record.year!= targetYear) continue
val pos = record.playPosition
if (pos < MIN_RESUME_MS) continue
if (record.totalDuration > 0 && pos >= record.totalDuration - FINISH_TAIL_MS) continue
return pos
}
return 0L
}
}
