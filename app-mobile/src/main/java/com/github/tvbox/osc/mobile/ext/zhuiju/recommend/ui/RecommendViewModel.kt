package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.EntryDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendCatalog
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

class RecommendViewModel : ViewModel() {

    var bannerItems by mutableStateOf<List<RecommendItem>>(emptyList())
        private set
    var bannerLoading by mutableStateOf(true)
        private set
    var bannerIndex by mutableIntStateOf(0)
        private set
    var hotError by mutableStateOf("")
        private set

    var mainModules by mutableStateOf<List<ShelfDef>>(emptyList())
        private set
    var collectorDecks by mutableStateOf<List<ShelfDef>>(emptyList())
        private set
    var theaterDecks by mutableStateOf<List<ShelfDef>>(emptyList())
        private set
    var companies by mutableStateOf<List<EntryDef>>(emptyList())
        private set
    var studios by mutableStateOf<List<EntryDef>>(emptyList())
        private set

    var sectionItems by mutableStateOf<Map<String, List<RecommendItem>>>(emptyMap())
        private set

    var studioBackdrops by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** 盲盒池：(分类标签, 电影) 真数据 */
    var blindPool by mutableStateOf<List<Pair<String, RecommendItem>>>(emptyList())
        private set
    var newDramaDecks by mutableStateOf<List<ShelfDef>>(emptyList())
        private set
    var moodItems by mutableStateOf<Map<String, List<RecommendItem>>>(emptyMap())
        private set

    /** 时光机年份卡代表海报（该年第一部真海报，逐批出不空等） */
    var yearReps by mutableStateOf<Map<Int, String>>(emptyMap())
        private set
    private var extrasJob: Job? = null

    private fun loadYearReps() {
        if (yearReps.isNotEmpty()) return
        viewModelScope.launch {
            for (batch in RecommendCatalog.timeMachineYears.chunked(7)) {
                val results = batch.map { year ->
                    async {
                        val page = RecommendCatalog.load(
                            RecommendCatalog.yearShelf(year), page = 0, pageSize = 3,
                        )
                        year to page?.items?.firstOrNull()
                            ?.let { it.fullPosterPath.ifEmpty { it.fullBackdropPath } }
                            .orEmpty()
                    }
                }.awaitAll()
                val next = yearReps.toMutableMap()
                results.forEach { (y, url) -> if (url.isNotEmpty()) next[y] = url }
                yearReps = next
            }
        }
    }

    fun loadMood(name: String) {
        if (moodItems.containsKey(name)) return
        val def = RecommendCatalog.moods.firstOrNull { it.name == name } ?: return
        viewModelScope.launch {
            val page = RecommendCatalog.load(def.shelf, pageSize = 12)
            moodItems = moodItems + (name to page?.items.orEmpty().filter { it.isMovie })
        }
    }

    private fun loadExtras() {
        extrasJob?.cancel()
        extrasJob = viewModelScope.launch {
            val decks = RecommendCatalog.newDramaDecks()
            newDramaDecks = decks
            // 盲盒池与新剧速递并发加载, 盲盒逐批出池 (不等八组全完, 扇形不空等)
            val blindJob = async {
                val poolDefs = RecommendCatalog.blindPool()
                val seen = HashSet<String>()
                var acc = emptyList<Pair<String, RecommendItem>>()
                for (batch in poolDefs.chunked(5)) {
                    val pages = batch.map { def ->
                        async { def.label to RecommendCatalog.load(def.shelf, page = kotlin.random.Random.nextInt(0, 3), pageSize = 18) }
                    }.awaitAll()
                    acc = acc + pages.flatMap { (label, page) ->
                        page?.items.orEmpty().filter {
                            // 盲盒只抽能直达 TMDB 详情的条目: 豆瓣未匹配条目走合成详情会白屏转圈
                            it.isMovie && (it.tmdbId ?: 0) > 0 &&
                                it.fullPosterPath.isNotEmpty() && seen.add(it.title)
                        }.map { label to it }
                    }
                    if (acc.isNotEmpty()) blindPool = acc
                }
            }
            // 新剧速递八组海报（招牌剧场卡叠三张 + 点开网格复用分区数据）
            loadBatch(decks, emptySet())
            loadYearReps()
            blindJob.await()
        }
    }

    val tmdbReady: Boolean get() = RecommendCatalog.tmdbReady

    private var loadJob: Job? = null
    private var studioJob: Job? = null

    fun selectBanner(index: Int) {
        if (bannerItems.isNotEmpty()) bannerIndex = index.coerceIn(0, bannerItems.size - 1)
    }

    fun loadAll(force: Boolean = false) {
        if (!force && (loadJob?.isActive == true || bannerItems.isNotEmpty())) return
        loadJob?.cancel()
        studioJob?.cancel()
        loadJob = viewModelScope.launch {
            bannerLoading = true
            hotError = ""
            if (force) {
                sectionItems = emptyMap()
                studioBackdrops = emptyMap()
            }
            val mods = RecommendCatalog.mainModules()
            val decks = RecommendCatalog.collectorDecks
            val theaters = RecommendCatalog.theaterDecks
            val compList = RecommendCatalog.visibleCompanies()
            val studioList = RecommendCatalog.studios
            mainModules = mods
            collectorDecks = decks
            theaterDecks = theaters
            companies = compList
            studios = studioList

            // 主视觉优先挑有宽幅剧照的高热条目，并并发拉满 TMDB 官方透明 Logo + 无字 16:9 剧照
            val heroPage = RecommendCatalog.load(RecommendCatalog.hero, pageSize = 10, withLogo = true, logoLimit = 8)
            val heroPool = heroPage?.items.orEmpty()
            val cleanHero = heroPool.filter { it.hasCleanBackdrop() }
            val heroCandidates = (cleanHero + heroPool.filterNot { it.hasCleanBackdrop() }).distinctBy { it.id }
            val heroCount = heroCandidates.size.coerceAtMost(10).let { it - (it % 2) }
            bannerItems = heroCandidates.take(heroCount)
            bannerIndex = 0
            bannerLoading = false

            preloadEntryBackdrops(compList + studioList)
            loadExtras()

            val heroKeys = bannerKeysOf(bannerItems)
            var okCount = if (bannerItems.isNotEmpty()) 1 else 0
            okCount += loadBatch(mods, heroKeys)
            okCount += loadBatch(decks, emptySet())
            okCount += loadBatch(theaters, emptySet())

            if (okCount == 0) hotError = "暂时无法连接豆瓣与 TMDB，请检查网络后重试"
        }
    }

    private suspend fun loadBatch(targets: List<ShelfDef>, heroKeys: Set<String>): Int {
        var loaded = 0
        targets.chunked(3).forEach { batch ->
            val pages = batch.map { def ->
                viewModelScope.async {
                    val needLogos = def.style == ShelfStyle.LOGO_BACKDROP
                    val size = if (def.style == ShelfStyle.FAN_DECK) 5 else 14
                    def to RecommendCatalog.load(def, pageSize = size, withLogo = needLogos, logoLimit = 8)
                }
            }.awaitAll()
            val next = sectionItems.toMutableMap()
            pages.forEach { (def, page) ->
                if (page != null) {
                    loaded++
                    next[def.key] = when (def.style) {
                        ShelfStyle.FAN_DECK -> page.items
                        else -> excludeItems(page.items, heroKeys).ifEmpty { page.items }
                    }
                }
            }
            sectionItems = next
        }
        return loaded
    }

    private fun preloadEntryBackdrops(entries: List<EntryDef>) {
        if (entries.isEmpty()) return
        studioJob = viewModelScope.launch {
            entries.chunked(4).forEach { batch ->
                val results = batch.map { entry ->
                    async {
                        val page = RecommendCatalog.load(entry.shelf, page = 0, pageSize = 3)
                        val art = page?.items?.firstOrNull { it.hasCleanBackdrop() }?.fullBackdropPath
                            ?: page?.items?.firstOrNull()?.let { it.fullBackdropPath.ifEmpty { it.fullPosterPath } }.orEmpty()
                        entry.key to art
                    }
                }.awaitAll()
                val next = studioBackdrops.toMutableMap()
                results.forEach { (k, url) -> if (url.isNotEmpty()) next[k] = url }
                studioBackdrops = next
            }
        }
    }
}

fun bannerKeysOf(banner: List<RecommendItem>): Set<String> =
    banner.flatMap { listOf(it.id, "${it.title}|${it.year.orEmpty()}") }.toSet()

fun excludeItems(items: List<RecommendItem>, keys: Set<String>): List<RecommendItem> =
    items.filter { !keys.contains(it.id) && !keys.contains("${it.title}|${it.year.orEmpty()}") }
