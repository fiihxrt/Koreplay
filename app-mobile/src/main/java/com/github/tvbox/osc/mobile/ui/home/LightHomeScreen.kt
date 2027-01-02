@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.github.tvbox.osc.mobile.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.CategoryItem
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.RECOMMEND_TYPE_ID
import com.github.tvbox.osc.mobile.data.SiteItem
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.component.StateHint
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwPalette
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 浅色定版原皮主页。旧经典主页已删除；这里只接真实接口数据：
 * recommend 做大图轮播，classes/sections 做媒体库与分区行，items/filters 做分类页。
 */
@Composable
fun LightHomeScreen(
    state: HomeUiState,
    onRetry: () -> Unit,
    onGoSettings: () -> Unit,
    onOpenApi: () -> Unit,
    onRefreshApi: () -> Unit,
    onOpenFolder: (VodItem) -> Unit,
    onFolderBack: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectFilter: (String, String) -> Unit,
    onToggleFilters: () -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onSwitchSite: (String) -> Unit,
    onReorderSites: (List<String>) -> Unit,
    onPinSite: (String) -> Unit,
    onDeleteSite: (String, () -> Unit) -> Unit,
    onSearch: () -> Unit,
    onPush: () -> Unit,
    onHistory: () -> Unit,
    continueWatching: List<HistoryItem>,
    onOpenHistoryItem: (HistoryItem) -> Unit,
    onFavorite: () -> Unit,
    onEnsureSections: () -> Unit,
    onSubPageChanged: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAiToday: () -> Unit,
    onOpenPage: (String) -> Unit,
    apiLines: List<Pair<String, String>>,
    activeApiUrl: String,
    onSwitchApiLine: (String) -> Unit,
    onProbeSite: suspend (String) -> Long?,
) {
    val scheme = MaterialTheme.colorScheme
    var categoryMode by remember { mutableStateOf(false) }
    var showHub by remember { mutableStateOf(false) }
    var showApiMenu by remember { mutableStateOf(false) }
    var showSites by remember { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE

    LaunchedEffect(categoryMode) { onSubPageChanged(categoryMode) }
    LaunchedEffect(state.phase, state.sourceKey) {
        if (state.phase == LoadPhase.Ready) onEnsureSections()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        scheme.primaryContainer.copy(alpha = if (scheme.background.luminance() > 0.5f) 0.55f else 0.35f),
                        scheme.background,
                        scheme.background,
                    ),
                ),
            )
            .tabContentPadding(ignoreVisibility = true),
    ) {
        when {
            state.phase == LoadPhase.Loading && state.recommend.isEmpty() && state.items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = scheme.primary)
                }
            }
            state.phase == LoadPhase.NeedApi -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    StateHint(
                        title = "还没有配置接口",
                        detail = "去资源库添加 TVBox / CatVod 接口就能开始",
                        action = { FilledTonalButton(onClick = onGoSettings) { Text("去设置") } },
                    )
                }
            }
            state.phase == LoadPhase.Error && state.recommend.isEmpty() && state.items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    StateHint(
                        title = "接口加载失败",
                        detail = state.message.ifBlank { "检查地址或网络后重试" },
                        action = {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton(onClick = onRetry) { Text("重试") }
                                TextButton(onClick = { showSites = true }) { Text("切换站点") }
                            }
                        },
                    )
                }
            }
            categoryMode -> LightCategoryPage(
                state = state,
                landscape = landscape,
                onBack = {
                    if (state.canGoBack) onFolderBack() else categoryMode = false
                },
                onSelectCategory = onSelectCategory,
                onSelectFilter = onSelectFilter,
                onToggleFilters = onToggleFilters,
                onLoadMore = onLoadMore,
                onRefresh = onRefresh,
                onOpenDetail = { item ->
                    if (item.isCategoryEntry) onOpenFolder(item) else onOpenDetail(item)
                },
                onItemLongPress = onItemLongPress,
            )
            else -> LightHomePage(
                state = state,
                landscape = landscape,
                apiName = apiLines.firstOrNull { it.second == activeApiUrl }?.first
                    ?: apiLines.firstOrNull()?.first ?: "彩豆",
                onApiMenu = { showApiMenu = true },
                onSites = { showSites = true },
                onOpenCategory = { typeId ->
                    onSelectCategory(typeId)
                    categoryMode = true
                },
                onOpenDetail = { item ->
                    if (item.isCategoryEntry) {
                        onOpenFolder(item)
                        categoryMode = true
                    } else onOpenDetail(item)
                },
                onItemLongPress = onItemLongPress,
                onRefresh = onRefresh,
            )
        }

        AnimatedVisibility(
            visible = showHub,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(320)) { -it },
            exit = fadeOut(tween(220)) + slideOutHorizontally(tween(320)) { -it },
        ) {
            PersonalHubDrawer(
                state = state,
                landscape = landscape,
                continueWatching = continueWatching,
                onDismiss = { showHub = false },
                onSites = { showHub = false; showSites = true },
                onCategories = {
                    showHub = false
                    state.classes.firstOrNull { it.id != RECOMMEND_TYPE_ID }?.let { onSelectCategory(it.id) }
                    categoryMode = true
                },
                onToday = { showHub = false; onOpenAiToday() },
                onHistory = { showHub = false; onHistory() },
                onFavorite = { showHub = false; onFavorite() },
                onSearch = { showHub = false; onSearch() },
                onPush = { showHub = false; onPush() },
                onOpenHistoryItem = { showHub = false; onOpenHistoryItem(it) },
            )
        }
    }

    if (showApiMenu) {
        ApiMenuSheet(
            apiLines = apiLines,
            activeApiUrl = activeApiUrl,
            onDismiss = { showApiMenu = false },
            onHub = { showApiMenu = false; showHub = true },
            onRecommend = {
                showApiMenu = false
                onOpenPage("page:ext:zhuiju.recommend")
            },
            onSwitchApi = { url ->
                showApiMenu = false
                onSwitchApiLine(url)
            },
            onOpenApi = { showApiMenu = false; onOpenApi() },
            onRefreshApi = { showApiMenu = false; onRefreshApi() },
        )
    }
    if (showSites) {
        SiteSwitchSheet(
            sites = state.sites,
            activeKey = state.sourceKey,
            canManage = state.canManageSites,
            landscape = landscape,
            onProbeSite = onProbeSite,
            onPick = { key -> showSites = false; onSwitchSite(key) },
            onReorder = onReorderSites,
            onPin = onPinSite,
            onDelete = { key -> onDeleteSite(key) { showSites = false } },
            onDismiss = { showSites = false },
        )
    }
}

@Composable
private fun LightHomePage(
    state: HomeUiState,
    landscape: Boolean,
    apiName: String,
    onApiMenu: () -> Unit,
    onSites: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
    onRefresh: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val heroItems = remember(state.recommend, state.items) {
        (state.recommend.ifEmpty { state.items }).filter { it.pic.isNotBlank() }.take(5)
            .ifEmpty { state.recommend.ifEmpty { state.items }.take(5) }
    }
    val categories = remember(state.classes) {
        state.classes.filter { it.id != RECOMMEND_TYPE_ID }
    }
    val listState = rememberLazyListState()

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 118.dp),
        ) {
            item(key = "hero") {
                Box {
                    if (heroItems.isNotEmpty()) {
                        HeroCarousel(
                            items = heroItems,
                            landscape = landscape,
                            onOpenDetail = onOpenDetail,
                            onItemLongPress = onItemLongPress,
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(if (landscape) 348.dp else 430.dp)
                                .background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                state.sourceName.ifBlank { "正在加载" },
                                color = scheme.onPrimaryContainer,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(horizontal = 21.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TopCapsule(
                            text = apiName,
                            leading = { ColorDots() },
                            onClick = onApiMenu,
                        )
                        TopCapsule(
                            text = state.sourceName.ifBlank { "切换站点" },
                            onClick = onSites,
                        )
                    }
                }
            }

            if (categories.isNotEmpty()) {
                item(key = "library") {
                    Column(Modifier.padding(top = 18.dp)) {
                        SectionTitle(
                            title = "媒体库",
                            trailing = "${categories.size} >",
                            onTrailing = { categories.firstOrNull()?.let { onOpenCategory(it.id) } },
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 21.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(categories, key = { it.id }) { category ->
                                val sectionItems = state.sections[category.id]?.items.orEmpty()
                                LibraryCategoryCard(
                                    category = category,
                                    items = sectionItems,
                                    onClick = { onOpenCategory(category.id) },
                                )
                            }
                        }
                    }
                }
            }

            items(categories, key = { "section-" + it.id }) { category ->
                val section = state.sections[category.id]
                val sectionItems = section?.items.orEmpty()
                if (sectionItems.isNotEmpty() || section?.phase == LoadPhase.Loading) {
                    Column(Modifier.padding(top = 24.dp)) {
                        SectionTitle(
                            title = category.name,
                            trailing = ">",
                            onTrailing = { onOpenCategory(category.id) },
                        )
                        if (sectionItems.isEmpty()) {
                            Box(
                                Modifier.fillMaxWidth().height(150.dp),
                                contentAlignment = Alignment.Center,
                            ) { CircularProgressIndicator(color = scheme.primary) }
                        } else {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 21.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(sectionItems, key = { _, item -> item.id + item.name }) { index, item ->
                                    FlipIn(index = index, columns = 4) {
                                        LightPosterCard(
                                            item = item,
                                            width = if (landscape) 132.dp else 116.dp,
                                            onClick = { onOpenDetail(item) },
                                            onLongClick = { onItemLongPress(item) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (categories.isEmpty() && state.items.isNotEmpty()) {
                item(key = "fallback-title") {
                    SectionTitle(title = "推荐", trailing = "", onTrailing = {})
                }
                item(key = "fallback-row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 21.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(state.items, key = { _, item -> item.id + item.name }) { index, item ->
                            FlipIn(index = index, columns = 4) {
                                LightPosterCard(
                                    item = item,
                                    width = 116.dp,
                                    onClick = { onOpenDetail(item) },
                                    onLongClick = { onItemLongPress(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopCapsule(
    text: String,
    leading: @Composable (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surface.copy(alpha = 0.92f),
        contentColor = scheme.onSurface,
        shape = RoundedCornerShape(50),
        shadowElevation = 3.dp,
        modifier = Modifier.height(45.dp).clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            leading?.invoke()
            Text(
                text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(19.dp), tint = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ColorDots() {
    Row(horizontalArrangement = Arrangement.spacedBy((-3).dp)) {
        listOf(Color(0xFF2F6BFF), Color(0xFF22C55E), Color(0xFFF59E0B), Color(0xFFEC4899)).forEach { color ->
            Box(
                Modifier.size(13.dp).clip(CircleShape).background(color)
                    .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
            )
        }
    }
}

@Composable
private fun HeroCarousel(
    items: List<VodItem>,
    landscape: Boolean,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { items.size })
    var heroColor by remember { mutableStateOf(scheme.primaryContainer) }
    val animatedHeroColor by androidx.compose.animation.animateColorAsState(
        heroColor, tween(600), label = "heroColor",
    )
    val current = items.getOrNull(pagerState.currentPage)

    LaunchedEffect(current?.pic) {
        val pic = current?.pic.orEmpty()
        if (pic.isNotBlank()) {
            val colors = RfwPalette.extract(context, pic)
            colors.getOrNull(3)?.let { heroColor = Color(it) }
        }
    }
    LaunchedEffect(pagerState.currentPage, items.size) {
        if (items.size > 1) {
            delay(3_500)
            pagerState.animateScrollToPage((pagerState.currentPage + 1) % items.size)
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(if (landscape) 348.dp else 500.dp)
            .background(
                Brush.verticalGradient(
                    listOf(animatedHeroColor.copy(alpha = 0.35f), scheme.background),
                ),
            ),
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val item = items[page]
            Box(
                Modifier
                    .fillMaxSize()
                    .combinedClickable(
                        onClick = { onOpenDetail(item) },
                        onLongClick = { onItemLongPress(item) },
                    ),
            ) {
                VodImage(item, Modifier.fillMaxSize(), ContentScale.Crop)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.18f),
                                Color.Transparent,
                                Color.Transparent,
                                scheme.background.copy(alpha = 0.72f),
                                scheme.background,
                            ),
                        ),
                    ),
                )
                Column(
                    Modifier.align(Alignment.BottomStart)
                        .padding(start = 21.dp, end = 21.dp, bottom = 34.dp),
                ) {
                    Text(
                        item.name,
                        color = if (scheme.background.luminance() > 0.5f) scheme.onBackground else Color.White,
                        fontSize = if (landscape) 30.sp else 34.sp,
                        lineHeight = 38.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val score = item.score.toFloatOrNull()
                    Row(
                        Modifier.padding(top = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (score != null && score > 0f) {
                            Row {
                                repeat(5) { index ->
                                    Icon(
                                        Icons.Rounded.Star,
                                        null,
                                        Modifier.size(17.dp),
                                        tint = if (index < (score / 2f).toInt().coerceIn(1, 5)) {
                                            Color(0xFFE5484D)
                                        } else Color(0xFFE5484D).copy(alpha = 0.28f),
                                    )
                                }
                            }
                            Text(
                                item.score,
                                color = Color(0xFFE5484D),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        val meta = listOf(
                            item.year.takeIf { it > 0 }?.toString().orEmpty(),
                            item.type,
                            item.area,
                            item.note,
                        ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                meta,
                                color = scheme.onSurfaceVariant,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items.indices.forEach { index ->
                val selected = index == pagerState.currentPage
                val width by animateFloatAsState(if (selected) 22f else 7f, tween(280), label = "heroDot")
                Box(
                    Modifier.width(width.dp).height(7.dp).clip(RoundedCornerShape(50))
                        .background(if (selected) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.35f)),
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, trailing: String, onTrailing: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = scheme.onBackground,
            fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing.isNotBlank()) {
            Text(
                trailing,
                color = scheme.onSurfaceVariant,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onTrailing)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun LibraryCategoryCard(category: CategoryItem, items: List<VodItem>, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surface,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 2.dp,
        modifier = Modifier.width(168.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(14.dp)),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val posters = items.filter { it.pic.isNotBlank() }.take(3)
                if (posters.isEmpty()) {
                    Box(
                        Modifier.fillMaxSize().background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Movie, null, tint = scheme.primary, modifier = Modifier.size(34.dp))
                    }
                } else {
                    posters.forEach { item ->
                        VodImage(item, Modifier.weight(1f).fillMaxHeight(), ContentScale.Crop)
                    }
                    repeat(3 - posters.size) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(scheme.surfaceVariant))
                    }
                }
            }
            Row(
                Modifier.padding(top = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    category.name,
                    color = scheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun LightPosterCard(
    item: VodItem,
    width: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.width(width).combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceVariant),
        ) {
            VodImage(item, Modifier.fillMaxSize(), ContentScale.Crop)
            if (item.note.isNotBlank()) {
                Text(
                    item.note,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
        Text(
            item.name,
            color = scheme.onBackground,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        val meta = listOf(item.year.takeIf { it > 0 }?.toString().orEmpty(), item.type, item.area)
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(
                meta,
                color = scheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** 上滑海报翻页入场：压扁倾斜后翻平回弹，同排错开。 */
@Composable
private fun FlipIn(index: Int, columns: Int, content: @Composable () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(index) {
        delay((index % columns.coerceAtLeast(1)) * 70L)
        progress.animateTo(1f, tween(480, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.9f, 0.25f, 1.15f)))
    }
    Box(
        Modifier.graphicsLayer {
            val p = progress.value
            rotationX = (1f - p) * 58f
            scaleX = 0.92f + p * 0.08f
            scaleY = 0.86f + p * 0.14f
            translationY = (1f - p) * 42f
            alpha = 0.25f + p * 0.75f
            cameraDistance = 18f * density
        },
    ) { content() }
}

@Composable
private fun LightCategoryPage(
    state: HomeUiState,
    landscape: Boolean,
    onBack: () -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectFilter: (String, String) -> Unit,
    onToggleFilters: () -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val categories = state.classes.filter { it.id != RECOMMEND_TYPE_ID }
    val gridState = rememberLazyGridState()
    val columns = if (landscape) 6 else 3

    LaunchedEffect(gridState, state.items.size, state.hasMore, state.loadingMore) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                if (state.hasMore && !state.loadingMore && last >= state.items.lastIndex - columns * 2) {
                    onLoadMore()
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    "返回",
                    tint = scheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                categories.forEach { category ->
                    val selected = category.id == state.selectedTypeId
                    Surface(
                        color = if (selected) scheme.primary else scheme.surface,
                        contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
                        shape = RoundedCornerShape(50),
                        shadowElevation = if (selected) 2.dp else 0.dp,
                        modifier = Modifier.clickable { onSelectCategory(category.id) },
                    ) {
                        Text(
                            category.name,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            maxLines = 1,
                        )
                    }
                }
            }
            IconButton(onClick = onToggleFilters) {
                Icon(
                    Icons.Outlined.Tune,
                    if (state.showFilters) "收起筛选" else "展开筛选",
                    tint = if (state.showFilters && state.filters.isNotEmpty()) scheme.primary
                    else scheme.onSurfaceVariant,
                )
            }
        }

        AnimatedVisibility(visible = state.showFilters && state.filters.isNotEmpty()) {
            Surface(
                color = scheme.surface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        "筛选 · 共${state.items.size}部" + if (state.hasMore) "+" else "",
                        color = scheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    state.filters.forEach { group ->
                        Row(
                            Modifier.fillMaxWidth().padding(top = 10.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                group.name,
                                color = scheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(42.dp),
                                maxLines = 1,
                            )
                            group.options.forEach { option ->
                                val selected = state.selectedFilters[group.key].orEmpty() == option.value
                                Surface(
                                    color = if (selected) scheme.primary else scheme.surfaceVariant,
                                    contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clickable {
                                        onSelectFilter(group.key, option.value)
                                    },
                                ) {
                                    Text(
                                        option.name.ifBlank { "全部" },
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                state.listPhase == LoadPhase.Loading && state.items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = scheme.primary)
                    }
                }
                state.listPhase == LoadPhase.Error && state.items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        StateHint(
                            title = "加载失败",
                            detail = state.listMessage.ifBlank { "下拉重试" },
                            action = { FilledTonalButton(onClick = onRefresh) { Text("重试") } },
                        )
                    }
                }
                state.items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无数据", color = scheme.onSurfaceVariant)
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 14.dp, bottom = 118.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(
                            state.items,
                            key = { index, item -> index.toString() + "-" + item.id + item.name },
                        ) { index, item ->
                            FlipIn(index = index, columns = columns) {
                                LightPosterCard(
                                    item = item,
                                    width = 140.dp,
                                    onClick = { onOpenDetail(item) },
                                    onLongClick = { onItemLongPress(item) },
                                )
                            }
                        }
                        if (state.loadingMore) {
                            item(span = { GridItemSpan(columns) }) {
                                Box(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    contentAlignment = Alignment.Center,
                                ) { CircularProgressIndicator(color = scheme.primary) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiMenuSheet(
    apiLines: List<Pair<String, String>>,
    activeApiUrl: String,
    onDismiss: () -> Unit,
    onHub: () -> Unit,
    onRecommend: () -> Unit,
    onSwitchApi: (String) -> Unit,
    onOpenApi: () -> Unit,
    onRefreshApi: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        contentColor = scheme.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 18.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            MenuRow(
                icon = { Icon(Icons.Rounded.Person, null, tint = scheme.primary) },
                title = "个人中枢",
                subtitle = "继续观看与快捷入口",
                onClick = onHub,
            )
            MenuRow(
                icon = { Icon(Icons.Rounded.Star, null, tint = Color(0xFF8B5CF6)) },
                title = "推荐",
                subtitle = "盲盒电影 · 心情选影 · 新剧速递",
                onClick = onRecommend,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = scheme.outlineVariant)
            if (apiLines.isEmpty()) {
                MenuRow(
                    icon = { ColorDots() },
                    title = "还没有接口",
                    subtitle = "去资源库添加 TVBox / CatVod",
                    onClick = onOpenApi,
                )
            } else {
                apiLines.forEach { (name, url) ->
                    val active = url == activeApiUrl
                    MenuRow(
                        icon = { ColorDots() },
                        title = name.ifBlank { "未命名接口" },
                        subtitle = url,
                        trailing = if (active) {
                            { Icon(Icons.Rounded.Check, "当前接口", tint = scheme.primary) }
                        } else null,
                        onClick = { onSwitchApi(url) },
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(onClick = onOpenApi, modifier = Modifier.weight(1f)) {
                    Text("接口配置")
                }
                TextButton(onClick = onRefreshApi, modifier = Modifier.weight(1f)) {
                    Text("刷新接口")
                }
            }
        }
    }
}

@Composable
private fun MenuRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) { icon() }
        Column(Modifier.weight(1f)) {
            Text(title, color = scheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun PersonalHubDrawer(
    state: HomeUiState,
    landscape: Boolean,
    continueWatching: List<HistoryItem>,
    onDismiss: () -> Unit,
    onSites: () -> Unit,
    onCategories: () -> Unit,
    onToday: () -> Unit,
    onHistory: () -> Unit,
    onFavorite: () -> Unit,
    onSearch: () -> Unit,
    onPush: () -> Unit,
    onOpenHistoryItem: (HistoryItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)).clickable(onClick = onDismiss)) {
        Surface(
            color = scheme.surface,
            contentColor = scheme.onSurface,
            shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxHeight()
                .width(if (landscape) 360.dp else 330.dp)
                .clickable(enabled = false) {},
        ) {
            Column(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("个人中枢", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "你的私人影院",
                            color = scheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant)
                    }
                }

                Surface(
                    color = scheme.primaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp).clickable(onClick = onSites),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            state.sourceName.ifBlank { "切换站点" },
                            color = scheme.onPrimaryContainer,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${state.classes.count { it.id != RECOMMEND_TYPE_ID }} 个分类 · 轻点切换站源",
                            color = scheme.onPrimaryContainer.copy(alpha = 0.75f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                if (continueWatching.isNotEmpty()) {
                    Text(
                        "继续观看",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp),
                    )
                    continueWatching.forEach { item ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .clickable { onOpenHistoryItem(item) }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.size(width = 54.dp, height = 72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(scheme.surfaceVariant),
                            ) {
                                VodImage(item.vodItem, Modifier.fillMaxSize(), ContentScale.Crop)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.vodItem.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                item.watchedText?.let {
                                    Text(
                                        it,
                                        color = scheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                                if (item.hasProgress) {
                                    Box(
                                        Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(scheme.surfaceVariant),
                                    ) {
                                        Box(
                                            Modifier.fillMaxWidth(item.progressRatio).fillMaxHeight()
                                                .background(scheme.primary),
                                        )
                                    }
                                }
                            }
                            Icon(Icons.Rounded.PlayArrow, null, tint = scheme.primary)
                        }
                    }
                }

                Surface(
                    color = scheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 20.dp).clickable(onClick = onCategories),
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("全部分类", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "含筛选的完整分类页",
                                color = scheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            null,
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    "快捷入口",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
                )
                val entries = listOf(
                    Triple("今天看什么", Icons.Rounded.Star, onToday),
                    Triple("历史", Icons.Outlined.History, onHistory),
                    Triple("收藏", Icons.Outlined.StarBorder, onFavorite),
                    Triple("搜索", Icons.Outlined.Search, onSearch),
                    Triple("推送播放", Icons.Outlined.PushPin, onPush),
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { (label, icon, action) ->
                                Surface(
                                    color = scheme.surfaceVariant.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.weight(1f).clickable(onClick = action),
                                ) {
                                    Column(
                                        Modifier.padding(vertical = 14.dp, horizontal = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Icon(icon, null, tint = scheme.primary, modifier = Modifier.size(25.dp))
                                        Text(
                                            label,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            modifier = Modifier.padding(top = 7.dp),
                                        )
                                    }
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun SiteSwitchSheet(
    sites: List<SiteItem>,
    activeKey: String,
    canManage: Boolean,
    landscape: Boolean,
    onProbeSite: suspend (String) -> Long?,
    onPick: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
    onPin: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var onlyAvailable by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var probedCount by remember { mutableStateOf(0) }
    val latencies = remember { mutableStateMapOf<String, Long>() }
    val failed = remember { mutableStateMapOf<String, Boolean>() }
    var probeJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    var manageMode by remember { mutableStateOf(false) }
    var orderedKeys by remember(sites) { mutableStateOf(sites.map { it.key }) }
    var deleteKey by remember { mutableStateOf<String?>(null) }

    val orderedSites = remember(sites, orderedKeys) {
        val byKey = sites.associateBy { it.key }
        orderedKeys.mapNotNull(byKey::get) + sites.filter { it.key !in orderedKeys }
    }
    val visibleSites = orderedSites.filter { site ->
        (query.isBlank() || site.name.contains(query, ignoreCase = true) ||
            site.key.contains(query, ignoreCase = true)) &&
            (!onlyAvailable || latencies.containsKey(site.key))
    }

    fun stopProbe() {
        probeJob?.cancel()
        probeJob = null
        probing = false
    }
    fun startProbe() {
        if (probing) {
            stopProbe()
            return
        }
        probing = true
        probedCount = 0
        latencies.clear()
        failed.clear()
        probeJob = scope.launch {
            try {
                for (site in orderedSites) {
                    val latency = onProbeSite(site.key)
                    if (latency != null) latencies[site.key] = latency else failed[site.key] = true
                    probedCount += 1
                }
            } finally {
                probing = false
                probeJob = null
            }
        }
    }

    Dialog(
        onDismissRequest = { stopProbe(); onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = scheme.surface,
            contentColor = scheme.onSurface,
            shape = RoundedCornerShape(28.dp),
            shadowElevation = 10.dp,
            modifier = Modifier
                .fillMaxWidth(if (landscape) 0.72f else 0.94f)
                .fillMaxHeight(if (landscape) 0.92f else 0.86f),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("切换站点", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "${sites.size} 项" + if (probing || probedCount > 0) {
                                " · 已检测 $probedCount/${sites.size}"
                            } else "",
                            color = scheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    if (canManage) {
                        TextButton(onClick = {
                            manageMode = !manageMode
                            if (!manageMode) onReorder(orderedKeys)
                        }) { Text(if (manageMode) "完成" else "管理") }
                    }
                    IconButton(onClick = { stopProbe(); onDismiss() }) {
                        Icon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant)
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索名称") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, "清空")
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                )

                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = if (onlyAvailable) scheme.primary else scheme.surfaceVariant,
                        contentColor = if (onlyAvailable) scheme.onPrimary else scheme.onSurfaceVariant,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable { onlyAvailable = !onlyAvailable },
                    ) {
                        Text(
                            if (onlyAvailable) "只看可用" else "全部站点",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                        )
                    }
                    Button(
                        onClick = { startProbe() },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).height(42.dp),
                    ) {
                        if (probing) {
                            CircularProgressIndicator(
                                color = scheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("停止检测")
                        } else {
                            Text("检测站点")
                        }
                    }
                }

                if (visibleSites.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (onlyAvailable && latencies.isEmpty()) "还没有检测出可用站点" else "没有匹配的站点",
                            color = scheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp),
                    ) {
                        items(visibleSites, key = { it.key }) { site ->
                            val active = site.key == activeKey
                            val latency = latencies[site.key]
                            Surface(
                                color = if (active) scheme.primaryContainer
                                else scheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (!manageMode) {
                                        stopProbe()
                                        onPick(site.key)
                                    }
                                },
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            site.name,
                                            color = scheme.onSurface,
                                            fontSize = 16.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            when {
                                                latency != null -> "可用 · ${latency} ms"
                                                failed[site.key] == true -> "不可用"
                                                site.searchable -> "可搜索"
                                                else -> site.key
                                            },
                                            color = if (latency != null) Color(0xFF16A34A)
                                            else scheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(top = 3.dp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (manageMode) {
                                        val index = orderedKeys.indexOf(site.key)
                                        IconButton(
                                            onClick = {
                                                if (index > 0) {
                                                    orderedKeys = orderedKeys.toMutableList().apply {
                                                        val item = removeAt(index)
                                                        add(index - 1, item)
                                                    }
                                                }
                                            },
                                            enabled = index > 0,
                                        ) { Icon(Icons.Rounded.KeyboardArrowUp, "上移") }
                                        IconButton(
                                            onClick = {
                                                if (index in 0 until orderedKeys.lastIndex) {
                                                    orderedKeys = orderedKeys.toMutableList().apply {
                                                        val item = removeAt(index)
                                                        add(index + 1, item)
                                                    }
                                                }
                                            },
                                            enabled = index in 0 until orderedKeys.lastIndex,
                                        ) { Icon(Icons.Rounded.KeyboardArrowDown, "下移") }
                                        IconButton(onClick = { onPin(site.key) }) {
                                            Icon(Icons.Outlined.PushPin, "置顶", tint = scheme.primary)
                                        }
                                        IconButton(onClick = { deleteKey = site.key }) {
                                            Icon(Icons.Rounded.Delete, "删除", tint = scheme.error)
                                        }
                                    } else if (active) {
                                        Icon(Icons.Rounded.Check, "当前站点", tint = scheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleteKey?.let { key ->
        val site = sites.firstOrNull { it.key == key }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleteKey = null },
            title = { Text("删除站源") },
            text = { Text("删除「${site?.name ?: key}」后，本地脚本也会一起删除。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteKey = null
                    onDelete(key)
                }) { Text("删除", color = scheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteKey = null }) { Text("取消") }
            },
        )
    }
}
