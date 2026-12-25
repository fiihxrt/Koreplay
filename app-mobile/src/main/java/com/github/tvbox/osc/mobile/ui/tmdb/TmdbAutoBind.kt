package com.github.tvbox.osc.mobile.ui.tmdb

import com.github.tvbox.osc.mobile.data.VodItem

/**
 * 推荐页（无站源关联）详情自动绑定站源的候选选择。
 *
 * 只在能确定是同一部时才绑定：名称归一化后完全一致（多个同名时用年份消歧）、
 * 或唯一的「剧名 + 第一季」条目、或搜索只有一个且名称互相包含的结果。
 * 拿不准就返回 null，页面保持无站源形态（图标排照常出，选集滚到分集区），
 * 绝不把别的剧的线路/正片挂到当前详情上。
 */
internal fun selectAutoBindCandidate(results: List<VodItem>, title: String, year: Int?): VodItem? {
    val wanted = normalizeAutoBindName(title)
    if (wanted.isEmpty() || results.isEmpty()) return null
    val exact = results.filter { normalizeAutoBindName(it.name) == wanted }
    if (exact.size == 1) return exact.first()
    if (exact.size > 1) {
        val byYear = if (year != null) exact.filter { it.year == year } else emptyList()
        return byYear.singleOrNull()
    }
    val seasonOne = results.filter { item ->
        val name = normalizeAutoBindName(item.name)
        name.startsWith(wanted) && name.removePrefix(wanted) in AUTO_BIND_SEASON_ONE_SUFFIXES
    }
    if (seasonOne.size == 1) return seasonOne.first()
    if (results.size == 1) {
        val only = results.first()
        val name = normalizeAutoBindName(only.name)
        if (name.isNotEmpty() && (name.contains(wanted) || wanted.contains(name))) return only
    }
    return null
}

private val AUTO_BIND_SEASON_ONE_SUFFIXES = setOf("第一季", "第1季", "s01", "s1", "season1")

/** 去掉空白与标点、统一小写：站源剧名常带空格/符号差异，如「12 12 12」。 */
internal fun normalizeAutoBindName(name: String): String =
    name.lowercase().filter { it.isLetterOrDigit() }
