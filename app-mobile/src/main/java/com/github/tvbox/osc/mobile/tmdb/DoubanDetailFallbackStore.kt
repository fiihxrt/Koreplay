package com.github.tvbox.osc.mobile.tmdb

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * 豆瓣未匹配到 TMDB 时的原生详情页数据桥：
 * 通过负数合成 ID（绝对值取豆瓣 subjectId）直接走 Koreplay 原生 TmdbDetailScreen，
 * 界面样式、播放按钮、追更与剧评面板 100% 统一，仅内部数据改由本地 DoubanLocal 填充。
 */
data class DoubanFallbackSeed(
    val doubanId: String,
    val type: String,
    val title: String,
    val year: String,
    val poster: String,
    val rating: Double?,
    val intro: String,
    val genres: List<String>,
    val episodesInfo: String,
)

object DoubanDetailFallbackStore {

    private val map = ConcurrentHashMap<Int, DoubanFallbackSeed>()

    fun register(seed: DoubanFallbackSeed): Int {
        val numeric = seed.doubanId.toLongOrNull() ?: seed.doubanId.hashCode().toLong()
        var positive = (abs(numeric) % 2_000_000_000L).toInt().coerceAtLeast(1)
        while (SourceDetailFallbackStore.contains(-positive)) positive = if (positive >= 2_000_000_000) 1 else positive + 1
        val syntheticId = -positive
        map[syntheticId] = seed
        return syntheticId
    }

    fun get(syntheticId: Int): DoubanFallbackSeed? = if (syntheticId < 0) map[syntheticId] else null

    internal fun contains(syntheticId: Int): Boolean = map.containsKey(syntheticId)
}

/**
 * TMDB 匹配失败时的站源兜底种子（Kimura 2027-01-01 确认）：
 * 用站源海报/片名/简介合成负 ID 进沉浸式详情，评分与团队无数据就隐藏、不编假数。
 * 播放仍走 vodRef 关联的原站源线路/选集。
 */
data class SourceFallbackSeed(
    val title: String,
    val poster: String,
    val intro: String,
    val year: String,
    val genres: List<String>,
    val note: String,
)

object SourceDetailFallbackStore {

    private val map = ConcurrentHashMap<Int, SourceFallbackSeed>()

    fun register(sourceKey: String, vodId: String, seed: SourceFallbackSeed): Int {
        var positive = (abs("$sourceKey|$vodId".hashCode().toLong()) % 2_000_000_000L).toInt().coerceAtLeast(1)
        while (DoubanDetailFallbackStore.contains(-positive)) positive = if (positive >= 2_000_000_000) 1 else positive + 1
        val syntheticId = -positive
        map[syntheticId] = seed
        return syntheticId
    }

    fun get(syntheticId: Int): SourceFallbackSeed? = if (syntheticId < 0) map[syntheticId] else null

    internal fun contains(syntheticId: Int): Boolean = map.containsKey(syntheticId)
}
