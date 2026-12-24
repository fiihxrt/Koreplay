package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.tmdb.DoubanTmdbBridge
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import androidx.compose.foundation.layout.Box
import com.github.tvbox.osc.mobile.ui.tmdb.Style2HeroRatings
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray

@Composable
internal fun PeekMdbRatings(
    tmdbId: Int, isMovie: Boolean, color: Color, modifier: Modifier = Modifier, alignment: RAlign = RAlign.Center,
    tmdbRating: Double? = null,
) {
    val apiKey = TmdbStore.mdbListKey
    if (tmdbId <= 0 || LocalRfwStatic.current) {
        Spacer(modifier.size(0.dp))
        return
    }
    key(tmdbId, isMovie, apiKey, tmdbRating) {
        var ratings by remember {
            val warmMdb = if (apiKey.isNotBlank()) MdbListRatings.cachedAll(tmdbId, isMovie, apiKey) ?: JSONArray() else JSONArray()
            val warmDb = DoubanTmdbBridge.cachedRatingItem(tmdbId, isMovie)
            mutableStateOf(DoubanTmdbBridge.mergeWithDouban(warmMdb, warmDb, tmdbRating))
        }
        val active = LocalRfwPageActive.current
        // Pager composes adjacent pages ahead of time; read their cache before they become current.
        LaunchedEffect(active) {
            coroutineScope {
                val mdbJob = async { if (apiKey.isNotBlank()) MdbListRatings.loadAll(tmdbId, isMovie, apiKey) else JSONArray() }
                val dbJob = async { DoubanTmdbBridge.ratingItem(tmdbId, isMovie) }
                val merged = DoubanTmdbBridge.mergeWithDouban(mdbJob.await(), dbJob.await(), tmdbRating)
                if (merged.length() > 0) ratings = merged
            }
        }
        // 评分显示抄二级详情（Style2HeroRatings 共用同一组件）：豆瓣/TMDB 图标+粗体分+下方 votes
        Box(modifier) {
            Style2HeroRatings(ratings, tmdbRating, landscape = alignment.x < 0f, compact = false)
        }
    }
}
