package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.EpisodeMeta
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.aggregatePanGroups
import com.github.tvbox.osc.mobile.data.panGroupIndex
import com.github.tvbox.osc.mobile.data.panLineLabel
import com.github.tvbox.osc.mobile.tmdb.ImdbParentalGuide
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import kotlinx.coroutines.launch
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel

/**
 * GDriplay 原生详情新版浅色界面（照 Kimura 截图）：
 * 大图 + 居中标题/评分/更新行、白色大播放按钮、收藏/追更圆钮、简介、
 * 第 N 季 + 选集剧照卡、多服务器资源卡（三排/聚合走 [aggregatePanGroups] 等现成分组）。
 * 所有文字都是真数据：没数据就隐藏，不编评分/大小/画质。
 */

// 详情颜色跟随原生主题：浅色定版为浅蓝底，深色/强调色切换时整页跟随，不写死一套浅色。
private var NdBgTop = Color(0xFFE8EEF2)
private var NdBgBottom = Color(0xFFFFFFFF)
private var NdInk = Color(0xFF16202A)
private var NdSecondary = Color(0xFF5B6B7A)
private var NdTertiary = Color(0xFF8A99A8)
private var NdAccent = Color(0xFF2F6BFF)
private var NdCardBorder = Color(0xFFD9E2EA)
private var NdChipBg = Color(0xFFEFF3F7)
private var NdPlaceholder = Color(0xFFDCE6EE)
private val NdStar = Color(0xFFFF9F0A)
private val NdHeart = Color(0xFFFF3B5C)

@Composable
private fun applyNativeDetailTheme(dark: Boolean) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val isDark = dark || scheme.background.luminance() < 0.5f
    NdBgTop = if (isDark) scheme.surfaceContainer else scheme.primaryContainer.copy(alpha = 0.55f)
    NdBgBottom = scheme.background
    NdInk = scheme.onBackground
    NdSecondary = scheme.onSurfaceVariant
    NdTertiary = scheme.onSurfaceVariant.copy(alpha = 0.72f)
    NdAccent = scheme.primary
    NdCardBorder = scheme.outlineVariant
    NdChipBg = scheme.surfaceVariant
    NdPlaceholder = scheme.surfaceVariant
}

private const val EpisodesPerGroup = 20

/** 多服务器资源的一张站源卡：同站全部线路下标（顺序与 sources 一致） */
private data class NdSite(val name: String, val indices: List<Int>)

/** 三个 sheet 互斥：全部资源 / 某站线路列表 / 某站三排（网盘·线路·画质） */
private sealed interface NdSheet {
    data object All : NdSheet
    data class Lines(val siteName: String) : NdSheet
    data class ThreeRow(val siteName: String) : NdSheet
}

@Composable
internal fun NativeDetailIntro(
    state: DetailUiState,
    showHero: Boolean,
    isFavorite: Boolean,
    hasFollow: Boolean,
    hasReview: Boolean = false,
    onBack: () -> Unit,
    onMore: () -> Unit,
    onToggleFavorite: () -> Unit,
    onFollow: () -> Unit,
    onReview: () -> Unit = {},
    onCompanion: () -> Unit = {},
    onPlayEpisode: (Int) -> Unit,
    onSelectSource: (Int) -> Unit,
    onSelectQuality: (Int) -> Unit,
    onShowAllEpisodes: () -> Unit,
    onDownload: () -> Unit,
    onOpenPerson: (Int, String?) -> Unit,
    onOpenLink: (VodLinkSpan) -> Unit,
    onOpenItem: (VodItem) -> Unit = {},
    onLoadRecommend: () -> Unit = {},
    dark: Boolean = false,
) {
    applyNativeDetailTheme(dark)
    val info = state.effectiveInfo ?: state.info
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(NdBgTop, NdBgBottom))),
    ) {
        if (info == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.phase == LoadPhase.Loading || state.detailLoading) {
                    CircularProgressIndicator(color = NdAccent)
                } else if (state.message.isNotBlank()) {
                    Text(
                        state.message,
                        color = NdSecondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            }
            return@BoxWithConstraints
        }
        val landscape = maxWidth > maxHeight
        // 横屏内容限宽居中，卡片比例不被拉变形；竖屏就是屏宽
        val contentWidth = maxWidth
        val bottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        var sheet by remember { mutableStateOf<NdSheet?>(null) }
        val pageScroll = rememberScrollState()
        val pageScope = rememberCoroutineScope()
        var jumpDialog by remember { mutableStateOf(false) }
        var allEpisodesOpen by remember { mutableStateOf(false) }

        val episodes = state.currentSource?.episodes.orEmpty()
        val isMovie = state.tmdb?.isMovie == true || episodes.size <= 1
        // 按站源分组：聚合搜用 siteName，普通详情全部归当前站源一张卡
        val sites = remember(state.sources, info.sourceName) {
            val grouped = LinkedHashMap<String, MutableList<Int>>()
            state.sources.forEachIndexed { index, source ->
                val name = source.siteName.ifBlank { info.sourceName }.ifBlank { "站源" }
                grouped.getOrPut(name) { mutableListOf() } += index
            }
            grouped.map { (name, indices) -> NdSite(name, indices) }
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.width(contentWidth)) {
                if (showHero) {
                    NdHero(
                        state = state,
                        contentWidth = contentWidth,
                        landscape = landscape,
                        onBack = onBack,
                        onMore = onMore,
                    )
                } else {
                    // 不出大图（上方已有播放器等）时只留标题块，不重复返回/更多钮
                    Spacer(Modifier.height(14.dp))
                    NdTitleBlock(state, centered = true)
                }

                NdPlayButton(state, isMovie, onSelectSource, onPlayEpisode)
                NdActionRow(isFavorite, hasFollow, hasReview, onToggleFavorite, onFollow, onReview, onCompanion, onDownload)
                NdOverview(state, onOpenLink)

                if (!isMovie && episodes.isNotEmpty()) {
                    NdEpisodeSection(
                        state = state,
                        contentWidth = contentWidth,
                        onPlayEpisode = onPlayEpisode,
                        onJump = { jumpDialog = true },
                        onShowAllEpisodes = { allEpisodesOpen = true },
                    )
                }

                if (sites.isNotEmpty()) {
                    NdMultiServerSection(
                        state = state,
                        sites = sites,
                        contentWidth = contentWidth,
                        onSelectSource = onSelectSource,
                        onOpenSheet = { sheet = it },
                    )
                }

                NdTeam(state, onOpenPerson)
                NdParentalGuide(state)
                NdGenres(state)
                NdAlbum(state, onHeroSet = { pageScope.launch { pageScroll.animateScrollTo(0) } })
                NdPlatform(state)
                NdSimilar(state, onOpenItem, onLoadRecommend)
                Spacer(Modifier.height(28.dp + bottomPad))
            }
        }


        // 滚动顶栏：顶部圆返回，上滑展开胶囊只带剧名 Logo；右上只三点，收藏只下方爱心
        if (showHero) {
            NdScrollTopBar(
                state = state,
                expanded = pageScroll.value > 420,
                dark = dark,
                onBack = onBack,
                onMore = onMore,
            )
        }

        if (allEpisodesOpen) {
            NdAllEpisodesPage(
                state = state,
                dark = dark,
                onDismiss = { allEpisodesOpen = false },
                onPlayEpisode = { index -> allEpisodesOpen = false; onPlayEpisode(index) },
            )
        }

        if (jumpDialog) {
            NdJumpDialog(
                total = episodes.size,
                onDismiss = { jumpDialog = false },
                onJump = { index ->
                    jumpDialog = false
                    onPlayEpisode(index)
                },
            )
        }

        when (val current = sheet) {
            null -> Unit
            NdSheet.All -> NdAllSitesSheet(
                state = state,
                sites = sites,
                onDismiss = { sheet = null },
                onSelectSource = { index ->
                    sheet = null
                    if (index != state.sourceIndex) onSelectSource(index)
                },
                onOpenSheet = { sheet = it },
            )
            is NdSheet.Lines -> sites.firstOrNull { it.name == current.siteName }?.let { site ->
                NdLinesSheet(
                    state = state,
                    site = site,
                    onDismiss = { sheet = null },
                    onSelectSource = { index ->
                        sheet = null
                        if (index != state.sourceIndex) onSelectSource(index)
                    },
                )
            } ?: run { sheet = null }
            is NdSheet.ThreeRow -> sites.firstOrNull { it.name == current.siteName }?.let { site ->
                NdThreeRowSheet(
                    state = state,
                    site = site,
                    onDismiss = { sheet = null },
                    onSelectSource = onSelectSource,
                    onSelectQuality = onSelectQuality,
                )
            } ?: run { sheet = null }
        }
    }
}

/** 顶部大图：TMDB backdrop 优先，其次 poster，再其次站源海报；底部渐变融入浅底 */
@Composable
private fun NdHero(
    state: DetailUiState,
    contentWidth: Dp,
    landscape: Boolean,
    onBack: () -> Unit,
    onMore: () -> Unit,
) {
    val info = state.effectiveInfo ?: state.info ?: return
    val lockedHero = TmdbStore.lockedHero(state.tmdb?.tmdbId, state.tmdb?.isMovie == true)
    val heroUrl = remember(lockedHero, state.tmdbAmbientLandscape, state.tmdbAmbient, state.tmdb, info.pic) {
        lockedHero?.takeIf { it.isNotBlank() }
            ?: state.tmdbAmbientLandscape.firstOrNull { it.isNotBlank() }
            ?: state.tmdbAmbient.firstOrNull { it.isNotBlank() }
            ?: state.tmdb?.posterPath?.takeIf { it.isNotBlank() }?.let { TmdbApi.getImageUrl(it, "w780") }
            ?: info.pic.takeIf { it.isNotBlank() }
            ?: ""
    }
    // 竖屏约屏宽 0.95 高；横屏收窄，不占满一屏
    val heroHeight = if (landscape) minOf(contentWidth * 0.5f, 340.dp) else contentWidth * 0.95f
    Box(Modifier.fillMaxWidth().height(heroHeight)) {
        if (heroUrl.isNotBlank()) {
            AsyncImage(
                model = rememberPicModel(heroUrl),
                contentDescription = info.name,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().background(NdPlaceholder))
        }
        // 底部渐变融入浅底，标题压在渐变下沿
        Box(
            Modifier
                .fillMaxWidth()
                .height(heroHeight * 0.45f)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, NdBgTop.copy(alpha = 0.55f), NdBgTop),
                    ),
                ),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        ) {
            NdTitleBlock(state, centered = true)
        }
    }
}


/** 滚动顶栏：未滑圆返回钮；上滑后展开成圆润胶囊，只显剧名 Logo（无 Logo 用剧名文字），右上只三点 */
@Composable
private fun NdScrollTopBar(
    state: DetailUiState,
    expanded: Boolean,
    dark: Boolean,
    onBack: () -> Unit,
    onMore: () -> Unit,
) {
    val info = state.effectiveInfo ?: state.info ?: return
    val tmdb = state.tmdb
    val logo = remember(tmdb?.displayLogoPath, TmdbStore.logoLocks) {
        tmdb?.displayLogoPath?.takeIf { it.isNotBlank() }?.let { TmdbApi.getImageUrl(it, "w500") }.orEmpty()
    }
    val width by animateDpAsState(if (expanded) 132.dp else 44.dp, label = "ndBackCapsule")
    val logoAlpha by animateFloatAsState(if (expanded) 1f else 0f, label = "ndBackLogo")
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bg = if (dark) Color(0xFF26262A).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.92f)
    val fg = if (dark) Color.White else NdInk
    Row(
        Modifier.fillMaxWidth().padding(top = statusTop + 8.dp, start = 16.dp, end = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(width).height(44.dp)
                .shadow(4.dp, RoundedCornerShape(50), ambientColor = Color.Black.copy(alpha = 0.12f), spotColor = Color.Black.copy(alpha = 0.12f))
                .clip(RoundedCornerShape(50))
                .background(bg)
                .clickable(onClick = onBack)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!expanded) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = fg, modifier = Modifier.size(20.dp))
            } else if (logo.isNotBlank()) {
                AsyncImage(
                    model = rememberPicModel(logo),
                    contentDescription = info.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.width(96.dp).height(32.dp).alpha(logoAlpha),
                )
            } else {
                Text(
                    info.name, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(96.dp).alpha(logoAlpha),
                )
            }
        }
        Box(
            Modifier.size(44.dp)
                .shadow(4.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.12f), spotColor = Color.Black.copy(alpha = 0.12f))
                .clip(CircleShape).background(bg).clickable(onClick = onMore),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = fg, modifier = Modifier.size(20.dp))
        }
    }
}


/** 居中标题（有 TMDB logo 用 logo）+ ★评分 + 更新·站源·类型一行；无数据不显不编 */
@Composable
private fun NdTitleBlock(state: DetailUiState, centered: Boolean) {
    val info = state.effectiveInfo ?: state.info ?: return
    val tmdb = state.tmdb
    val logo = remember(tmdb?.displayLogoPath, TmdbStore.logoLocks) {
        tmdb?.displayLogoPath?.takeIf { it.isNotBlank() }?.let { TmdbApi.getImageUrl(it, "w500") }.orEmpty()
    }
    val rating = tmdb?.rating?.takeIf { it > 0 }
    val currentSite = state.currentSource?.siteName?.takeIf { it.isNotBlank() }
        ?: info.sourceName.takeIf { it.isNotBlank() }
    val metaLine = listOfNotNull(
        stripHtml(info.remarks).takeIf { it.isNotBlank() },
        currentSite,
        (tmdb?.genres?.takeIf { it.isNotBlank() } ?: info.type.takeIf { it.isNotBlank() })
            ?.split('/', ',', '，', '·')?.map { it.trim() }?.firstOrNull { it.isNotEmpty() },
    ).joinToString(" · ")
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (logo.isNotBlank()) {
            AsyncImage(
                model = rememberPicModel(logo),
                contentDescription = info.name,
                contentScale = ContentScale.Fit,
                alignment = if (centered) Alignment.Center else Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            )
        } else {
            Text(
                info.name,
                color = NdInk,
                fontSize = 26.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            )
        }
        if (rating != null) {
            Row(
                Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Star, contentDescription = null, tint = NdStar, modifier = Modifier.size(16.dp))
                Text(
                    " %.1f".format(rating),
                    color = NdInk,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (metaLine.isNotBlank()) {
            Text(
                metaLine,
                color = NdSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}

private fun ndSeasonOf(state: DetailUiState, episodeIndex: Int): Int =
    state.episodeMeta.getOrNull(episodeIndex)?.seasonNumber?.takeIf { it > 0 } ?: 1

private fun ndFormatPosition(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** 白色大播放按钮：没播过「播放 S1:E1」/电影「播放」，有续播/正在播「继续播放 …」 */
@Composable
private fun NdPlayButton(
    state: DetailUiState,
    isMovie: Boolean,
    onSelectSource: (Int) -> Unit,
    onPlayEpisode: (Int) -> Unit,
) {
    val episodes = state.currentSource?.episodes.orEmpty()
    val playing = state.playingEpisodeIndex
    // 进页面时历史续播集已写入 episodeIndex（自动播放关时选中、开时直接播），按钮据此显继续播放
    val resume = when {
        playing >= 0 -> -1
        state.resumeEpisodeIndex >= 0 -> state.resumeEpisodeIndex
        state.episodeIndex > 0 -> state.episodeIndex
        else -> -1
    }
    val resumeTime = if (resume >= 0 && state.resumePositionMs > 0) {
        " · " + ndFormatPosition(state.resumePositionMs)
    } else ""
    val label = when {
        state.resolving -> "加载中…"
        playing >= 0 && isMovie -> "继续播放"
        playing >= 0 -> "继续播放 S${ndSeasonOf(state, playing)}:E${playing + 1}"
        resume >= 0 && isMovie -> "继续播放$resumeTime"
        resume >= 0 -> "继续播放 S${ndSeasonOf(state, resume)}:E${resume + 1}$resumeTime"
        isMovie -> "播放"
        state.episodeIndex > 0 -> "播放 S${ndSeasonOf(state, state.episodeIndex)}:E${state.episodeIndex + 1}"
        else -> "播放 S1:E1"
    }
    val enabled = !state.resolving && episodes.isNotEmpty()
    Row(
        Modifier
            .padding(start = 20.dp, end = 20.dp, top = 18.dp)
            .fillMaxWidth()
            .height(54.dp)
            .shadow(6.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.10f))
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .clickable(enabled = enabled) {
                when {
                    resume >= 0 && playing != resume -> onPlayEpisode(resume)
                    else -> onPlayEpisode(if (state.episodeIndex >= 0) state.episodeIndex else 0)
                }
            }
            .testTag("nativeDetailPlay"),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.resolving) {
            CircularProgressIndicator(color = NdInk, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        } else {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = if (enabled) NdInk else NdTertiary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            label,
            color = if (enabled) NdInk else NdTertiary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** 收藏 / 追更 / 剧评 / 伴看 / 下载：白圆钮 + 文字，居中一排；无追更/剧评入口时不显对应钮 */
@Composable
private fun NdActionRow(
    isFavorite: Boolean,
    hasFollow: Boolean,
    hasReview: Boolean,
    onToggleFavorite: () -> Unit,
    onFollow: () -> Unit,
    onReview: () -> Unit,
    onCompanion: () -> Unit,
    onDownload: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        NdRoundAction(
            icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            tint = if (isFavorite) NdHeart else NdInk,
            label = "收藏",
            onClick = onToggleFavorite,
        )
        if (hasFollow) {
            Spacer(Modifier.width(28.dp))
            NdRoundAction(Icons.Rounded.Tv, NdInk, "追更", onFollow)
        }
        if (hasReview) {
            Spacer(Modifier.width(28.dp))
            NdRoundAction(Icons.Rounded.ChatBubbleOutline, NdInk, "剧评", onReview)
        }
        Spacer(Modifier.width(28.dp))
        NdRoundAction(Icons.Rounded.AutoAwesome, NdInk, "伴看", onCompanion)
        Spacer(Modifier.width(28.dp))
        NdRoundAction(Icons.Rounded.Download, NdInk, "下载", onDownload)
    }
}

@Composable
private fun NdRoundAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    label: String,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(52.dp)
                .shadow(4.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.10f))
                .clip(CircleShape)
                .background(Color.White)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        }
        Text(label, color = NdSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** 简介 2-3 行，点「展开/收起」；TMDB overview 优先，否则站源 content 去 html（链接仍可点） */
@Composable
private fun NdOverview(state: DetailUiState, onOpenLink: (VodLinkSpan) -> Unit) {
    val info = state.effectiveInfo ?: state.info ?: return
    val text = remember(state.tmdb?.overview, info.content) {
        state.tmdb?.overview?.takeIf { it.isNotBlank() }?.trim()
            ?: stripHtml(info.content).takeIf { it.isNotBlank() }
            ?: ""
    }
    if (text.isBlank()) return
    var expanded by remember(info.id, info.sourceKey) { mutableStateOf(false) }
    val canExpand = text.length > 90
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
        VodLinkText(
            text = text,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = NdSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            linkColor = NdAccent,
            onOpenLink = onOpenLink,
        )
        if (canExpand) {
            Text(
                if (expanded) "收起" else "展开",
                color = NdAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
            )
        }
    }
}

/** 第 N 季行 + 分组 chips（每 20 集）+ 选集剧照卡横滑 */
@Composable
private fun NdEpisodeSection(
    state: DetailUiState,
    contentWidth: Dp,
    onPlayEpisode: (Int) -> Unit,
    onJump: () -> Unit,
    onShowAllEpisodes: () -> Unit,
) {
    val episodes = state.currentSource?.episodes.orEmpty()
    if (episodes.isEmpty()) return
    val seasons = remember(state.episodeMeta) {
        state.episodeMeta.mapNotNull { it?.seasonNumber }.filter { it > 0 }.distinct().sorted()
    }
    val focusIndex = when {
        state.playingEpisodeIndex >= 0 -> state.playingEpisodeIndex
        state.episodeIndex >= 0 -> state.episodeIndex
        else -> 0
    }
    val currentSeason = state.episodeMeta.getOrNull(focusIndex)?.seasonNumber?.takeIf { it > 0 }
        ?: seasons.firstOrNull() ?: 1
    val groupCount = (episodes.size + EpisodesPerGroup - 1) / EpisodesPerGroup
    val currentGroup = (focusIndex / EpisodesPerGroup).coerceIn(0, groupCount - 1)
    // 手动点分组后停在该组；集数变化（点播/续播）后回到当前集所在组
    var manualGroup by remember(state.sourceIndex, state.currentSource?.flag) { mutableStateOf<Int?>(null) }
    LaunchedEffect(state.episodeIndex, state.playingEpisodeIndex) { manualGroup = null }
    val selectedGroup = (manualGroup ?: currentGroup).coerceIn(0, groupCount - 1)

    val rowState = remember(state.sourceIndex, state.currentSource?.flag) {
        androidx.compose.foundation.lazy.LazyListState(
            firstVisibleItemIndex = (focusIndex).coerceIn(0, episodes.lastIndex),
        )
    }
    var scrollTarget by remember { mutableIntStateOf(-1) }
    LaunchedEffect(scrollTarget) {
        if (scrollTarget in episodes.indices) rowState.animateScrollToItem(scrollTarget)
    }

    var seasonMenu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(top = 24.dp).testTag("nativeDetailEpisodes")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { seasonMenu = true }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "第 ${currentSeason} 季",
                        color = NdAccent,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "选季",
                        tint = NdAccent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = seasonMenu,
                    onDismissRequest = { seasonMenu = false },
                    modifier = Modifier.width(280.dp).background(Color.White, RoundedCornerShape(18.dp)),
                ) {
                    seasons.ifEmpty { listOf(currentSeason) }.forEach { season ->
                        DropdownMenuItem(
                            text = { Text("第 ${season} 季", color = if (season == currentSeason) NdAccent else NdInk) },
                            trailingIcon = if (season == currentSeason) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, tint = NdAccent, modifier = Modifier.size(18.dp)) }
                            } else null,
                            onClick = {
                                seasonMenu = false
                                val first = state.episodeMeta.indexOfFirst { it?.seasonNumber == season }
                                if (first >= 0) {
                                    manualGroup = first / EpisodesPerGroup
                                    scrollTarget = first
                                    onPlayEpisode(first)
                                }
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "跳转",
                color = NdAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(onClick = onJump).padding(horizontal = 6.dp, vertical = 4.dp),
            )
            Text(
                "全部",
                color = NdAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(onClick = onShowAllEpisodes).padding(start = 6.dp, top = 4.dp, bottom = 4.dp),
            )
        }

        if (groupCount > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                itemsIndexed(List(groupCount) { it }) { _, group ->
                    val start = group * EpisodesPerGroup + 1
                    val end = minOf(episodes.size, (group + 1) * EpisodesPerGroup)
                    NdChip(
                        label = "$start-$end",
                        selected = group == selectedGroup,
                        onClick = {
                            manualGroup = group
                            scrollTarget = group * EpisodesPerGroup
                        },
                    )
                }
            }
        }

        val cardWidth = minOf(contentWidth * 0.42f, 280.dp)
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 14.dp),
        ) {
            itemsIndexed(episodes) { index, episode ->
                NdEpisodeCard(
                    index = index,
                    episode = episode,
                    meta = state.episodeMeta.getOrNull(index),
                    selected = index == state.episodeIndex ||
                        (state.episodeIndex < 0 && index == state.playingEpisodeIndex),
                    playing = index == state.playingEpisodeIndex,
                    cardWidth = cardWidth,
                    onClick = { onPlayEpisode(index) },
                )
            }
        }
    }
}

@Composable
private fun NdEpisodeCard(
    index: Int,
    episode: Episode,
    meta: EpisodeMeta?,
    selected: Boolean,
    playing: Boolean,
    cardWidth: Dp,
    onClick: () -> Unit,
) {
    val still = remember(meta?.stillPath, episode.displayImage) {
        meta?.stillPath?.takeIf { it.isNotBlank() }?.let { TmdbApi.getImageUrl(it, "w300") }
            ?: episode.displayImage.takeIf { it.isNotBlank() }
            ?: ""
    }
    val epName = meta?.name?.trim()?.takeIf { it.isNotBlank() }
        ?: episode.name.trim().takeIf {
            it.isNotBlank() && it != "第${index + 1}集" && it != "${index + 1}"
        }
    val title = if (epName != null) "${index + 1}. $epName" else "第${index + 1}集"
    val overview = meta?.overview?.trim()?.takeIf { it.isNotBlank() }
        ?: episode.displaySubtitle.takeIf { it.isNotBlank() }
    Column(Modifier.width(cardWidth).clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(NdPlaceholder)
                .then(
                    if (selected) Modifier.border(2.dp, NdAccent, RoundedCornerShape(12.dp))
                    else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            // 无图/裂图都露浅色占位 + 播放图标，不出裂图
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = NdTertiary,
                modifier = Modifier.size(30.dp),
            )
            if (still.isNotBlank()) {
                AsyncImage(
                    model = rememberPicModel(still),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (playing) {
                Text(
                    "播放中",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            title,
            color = if (selected) NdAccent else NdInk,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        meta?.runtime?.takeIf { it > 0 }?.let { runtime ->
            Text(
                "${runtime}分钟",
                color = NdTertiary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (overview != null) {
            Text(
                overview,
                color = NdSecondary,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** 跳转弹窗（重写）：点输入框键盘升起，弹窗整体往上跳一截；失焦落回。 */
@Composable
private fun NdJumpDialog(total: Int, onDismiss: () -> Unit, onJump: (Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val target = input.toIntOrNull()
    val valid = target != null && target in 1..total
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * if (focused) 0.218f else 0.403f, bottom = 24.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White).padding(22.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("跳转", color = Color(0xFF111111), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Rounded.Close, contentDescription = "关闭", tint = Color(0xFF333333),
                        modifier = Modifier.size(18.dp).clickable(onClick = onDismiss),
                    )
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { c -> c.isDigit() }.take(6) },
                    singleLine = true,
                    placeholder = { Text("集数", fontSize = 17.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 20.dp).height(58.dp)
                        .onFocusChanged { focused = it.isFocused },
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp))
                            .border(1.5.dp, Color(0xFFC9CED6), RoundedCornerShape(16.dp))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) { Text("取消", color = Color(0xFF111111), fontSize = 16.sp) }
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp))
                            .border(1.5.dp, Color(0xFF315FC4), RoundedCornerShape(16.dp))
                            .clickable(enabled = valid) { if (valid) onJump(target!! - 1) },
                        contentAlignment = Alignment.Center,
                    ) { Text("跳转", color = Color(0xFF315FC4), fontSize = 16.sp) }
                }
            }
        }
    }
}

/** 全部：第 N 季整页，列表 / 网格右下切换，当前集蓝 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NdAllEpisodesPage(
    state: DetailUiState,
    dark: Boolean,
    onDismiss: () -> Unit,
    onPlayEpisode: (Int) -> Unit,
) {
    val info = state.effectiveInfo ?: state.info ?: return
    val episodes = state.currentSource?.episodes.orEmpty()
    val focusIndex = when {
        state.playingEpisodeIndex >= 0 -> state.playingEpisodeIndex
        state.episodeIndex >= 0 -> state.episodeIndex
        else -> 0
    }
    val season = ndSeasonOf(state, focusIndex)
    var grid by remember { mutableStateOf(false) }
    val bg = if (dark) Color(0xFF17130F) else Color(0xFFF6EFE3)
    val ink = if (dark) Color.White else NdInk
    val secondary = if (dark) Color.White.copy(alpha = 0.66f) else NdSecondary
    val heroUrl = remember(state.tmdbAmbientLandscape, state.tmdbAmbient, state.tmdb, info.pic) {
        state.tmdbAmbientLandscape.firstOrNull { it.isNotBlank() }
            ?: state.tmdbAmbient.firstOrNull { it.isNotBlank() }
            ?: state.tmdb?.posterPath?.takeIf { it.isNotBlank() }?.let { TmdbApi.getImageUrl(it, "w780") }
            ?: info.pic
    }
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(bg)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                if (heroUrl.isNotBlank()) {
                    AsyncImage(
                        model = rememberPicModel(heroUrl), contentDescription = info.name,
                        contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color.Transparent, bg.copy(alpha = 0.35f), bg)),
                    ),
                )
                Box(
                    Modifier.padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp, start = 18.dp)
                        .size(48.dp).shadow(4.dp, CircleShape).clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.92f)).clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = NdInk, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
                    Text("第 $season 季", color = ink, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text(info.name, color = secondary, fontSize = 16.sp, modifier = Modifier.padding(top = 5.dp))
                    Text("${episodes.size} 集", color = NdAccent, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Text(
                "剧集", color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 14.dp),
            )
            if (grid) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 6,
                ) {
                    episodes.forEachIndexed { index, _ ->
                        val current = index == focusIndex
                        Box(
                            Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(14.dp))
                                .background(if (current) NdAccent else if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFFE9DFCE))
                                .clickable { onPlayEpisode(index) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${index + 1}",
                                color = if (current) Color.White else ink,
                                fontSize = 16.sp,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            } else {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    episodes.forEachIndexed { index, episode ->
                        val meta = state.episodeMeta.getOrNull(index)
                        val current = index == focusIndex
                        val epName = meta?.name?.trim()?.takeIf { it.isNotBlank() }
                            ?: episode.name.trim().takeIf { it.isNotBlank() && it != "第${index + 1}集" && it != "${index + 1}" }
                            ?: "第${index + 1}集"
                        val overview = meta?.overview?.trim()?.takeIf { it.isNotBlank() }
                            ?: episode.displaySubtitle.takeIf { it.isNotBlank() }
                        val still = meta?.stillPath?.takeIf { it.isNotBlank() }?.let { TmdbApi.getImageUrl(it, "w300") }
                            ?: episode.displayImage.takeIf { it.isNotBlank() }.orEmpty()
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(if (current) if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFFE7E2DA) else Color.Transparent)
                                .clickable { onPlayEpisode(index) }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.width(132.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
                                    .background(NdPlaceholder),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = NdTertiary)
                                if (still.isNotBlank()) {
                                    AsyncImage(
                                        model = rememberPicModel(still), contentDescription = epName,
                                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(
                                    buildString {
                                        append("第 ${index + 1} 集")
                                        meta?.runtime?.takeIf { it > 0 }?.let { append(" · $it 分钟") }
                                        if (current) append(" · 当前")
                                    },
                                    color = NdAccent, fontSize = 13.sp,
                                )
                                Text(
                                    epName, color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                                if (overview != null) {
                                    Text(
                                        overview, color = secondary, fontSize = 13.sp, lineHeight = 18.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(110.dp))
        }
        Box(
            Modifier.align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 22.dp)
                .size(64.dp).shadow(8.dp, CircleShape).clip(CircleShape)
                .background(Color.White).clickable { grid = !grid },
            contentAlignment = Alignment.Center,
        ) {
            // 照原图：列表态六点（上中蓝点），网格态方块加横线列表图标，不用自创网格图标
            if (grid) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(2) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2B2F36)))
                            Box(Modifier.width(20.dp).height(3.5.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2B2F36)))
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(2) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            repeat(3) { col ->
                                Box(
                                    Modifier.size(8.5.dp).clip(CircleShape)
                                        .background(if (row == 0 && col == 1) Color(0xFF315FC4) else Color(0xFF7A7F87)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 蓝选中 / 白未选胶囊（分组、网盘、线路、画质共用） */
@Composable
private fun NdChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = when {
            !enabled -> NdTertiary
            selected -> Color.White
            else -> NdInk
        },
        fontSize = 13.5.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected && enabled) NdAccent else Color.White)
            .border(
                1.dp,
                if (selected && enabled) NdAccent else NdCardBorder,
                RoundedCornerShape(999.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** 该站当前展示的线路下标：当前线路在该站就用它，否则用该站第一条 */
private fun ndSiteShownIndex(state: DetailUiState, site: NdSite): Int =
    if (state.sourceIndex in site.indices) state.sourceIndex else site.indices.first()

/** 线路真名：聚合用 origFlag，普通用 flag */
private fun ndLineFullName(source: PlaySource, index: Int): String =
    source.origFlag.ifBlank { source.flag }.ifBlank { "线路${index + 1}" }

/** 多服务器资源：标题行 + 站源卡横滑（两张完整、第三张露边） */
@Composable
private fun NdMultiServerSection(
    state: DetailUiState,
    sites: List<NdSite>,
    contentWidth: Dp,
    onSelectSource: (Int) -> Unit,
    onOpenSheet: (NdSheet) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp).testTag("nativeDetailMulti")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("多服务器资源", color = NdInk, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                "全部",
                color = NdAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable { onOpenSheet(NdSheet.All) }
                    .padding(start = 6.dp, top = 4.dp, bottom = 4.dp),
            )
        }
        val cardWidth = minOf(contentWidth * 0.46f, 320.dp)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 14.dp),
        ) {
            itemsIndexed(sites) { _, site ->
                NdSiteCard(
                    state = state,
                    site = site,
                    modifier = Modifier.width(cardWidth),
                    onSelectSite = {
                        val target = ndSiteShownIndex(state, site)
                        if (target != state.sourceIndex) onSelectSource(target)
                    },
                    onOpenLines = { onOpenSheet(NdSheet.Lines(site.name)) },
                    onOpenThreeRow = { onOpenSheet(NdSheet.ThreeRow(site.name)) },
                )
            }
        }
    }
}

/**
 * 站源白卡：蓝播放方块 + 站源名，右上 +N（其余线路数），
 * 当前线路名 ▾（点开三排），底行「纯名 · N集」真数据。
 */
@Composable
private fun NdSiteCard(
    state: DetailUiState,
    site: NdSite,
    modifier: Modifier = Modifier,
    onSelectSite: () -> Unit,
    onOpenLines: () -> Unit,
    onOpenThreeRow: () -> Unit,
) {
    val shownIndex = ndSiteShownIndex(state, site)
    val shown = state.sources[shownIndex]
    val siteSelected = state.sourceIndex in site.indices
    val extra = site.indices.size - 1
    Column(
        modifier
            .shadow(4.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(alpha = 0.08f), spotColor = Color.Black.copy(alpha = 0.08f))
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(
                if (siteSelected) 2.dp else 1.dp,
                if (siteSelected) NdAccent else NdCardBorder,
                RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onSelectSite)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(NdAccent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                site.name,
                color = NdInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (extra > 0) {
                Text(
                    "+$extra",
                    color = NdSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(NdChipBg)
                        .clickable(onClick = onOpenLines)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
        Row(
            Modifier
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenThreeRow)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                ndLineFullName(shown, shownIndex),
                color = NdInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = "选线路",
                tint = NdSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            "${panLineLabel(shown).ifBlank { ndLineFullName(shown, shownIndex) }} · ${shown.episodes.size}集",
            color = NdTertiary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}


/** 家长指导：IMDb 真数据（性与裸露/暴力与血腥等），无匹配/无数据整块隐藏，不编 */
@Composable
private fun NdParentalGuide(state: DetailUiState) {
    val tmdb = state.tmdb ?: return
    var items by remember(tmdb.tmdbId, tmdb.isMovie) {
        mutableStateOf<List<Triple<String, String, String>>>(emptyList())
    }
    LaunchedEffect(tmdb.tmdbId, tmdb.isMovie) {
        items = try {
            val ids = if (tmdb.isMovie) TmdbApi.getMovieExternalIds(tmdb.tmdbId)
            else TmdbApi.getTvExternalIds(tmdb.tmdbId)
            val imdbId = ids.imdbId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
            val arr = ImdbParentalGuide.load(imdbId)
            val cats = mapOf(
                "nudity" to "性与裸露", "violence" to "暴力与血腥", "profanity" to "粗俗语言",
                "alcohol" to "烟酒与药物", "frightening" to "惊悚与紧张",
            )
            val sevs = mapOf("none" to "无", "mild" to "轻度", "moderate" to "中度", "severe" to "严重")
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val cat = cats[o.optString("category")] ?: continue
                    val sev = o.optString("severity")
                    val label = sevs[sev] ?: continue
                    val votes = o.optLong("votes", -1)
                    val total = o.optLong("totalVotes", -1)
                    val summary = label + if (votes >= 0 && total > 0) " · $votes/$total" else ""
                    add(Triple(cat, summary, sev))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        NdSectionTitle("家长指导")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 14.dp),
        ) {
            itemsIndexed(items) { _, (cat, summary, sev) ->
                val tone = when (sev) {
                    "severe" -> Color(0xFFEF4148)
                    "moderate" -> Color(0xFFE0A316)
                    "mild" -> Color(0xFF43B85A)
                    else -> Color(0xFF9AA7B1)
                }
                Row(
                    Modifier.width(168.dp)
                        .clip(RoundedCornerShape(16.dp)).background(Color.White)
                        .border(1.dp, NdCardBorder, RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.width(4.dp).height(38.dp)
                            .clip(RoundedCornerShape(3.dp)).background(tone),
                    )
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(cat, color = NdInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(summary, color = NdTertiary, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
    }
}

/** 类型 chips：genres/type 拆分换行（Sci-Fi & Fantasy 不拆），无不显 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NdGenres(state: DetailUiState) {
    val info = state.effectiveInfo ?: state.info ?: return
    val genres = remember(state.tmdb?.genres, info.type) {
        (state.tmdb?.genres?.takeIf { it.isNotBlank() } ?: info.type.takeIf { it.isNotBlank() })
            ?.split('/', ',', '，', '·', '、')
            ?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
            .orEmpty()
    }
    if (genres.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Text(
            "类型",
            color = NdInk,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        FlowRow(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            genres.forEach { genre -> NdChip(label = genre, selected = false, onClick = {}) }
        }
    }
}

/** 演员阵容：圆形头像+名+角色居中（浅色照截图），无 TMDB 退站源 actor 名，都无隐藏 */
@Composable
private fun NdTeam(state: DetailUiState, onOpenPerson: (Int, String?) -> Unit) {
    val info = state.effectiveInfo ?: state.info ?: return
    val cast = state.tmdbCast
    val actorNames = remember(info.actor) {
        info.actor.split(',', '，', '/', '、')
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    if (cast.isEmpty() && actorNames.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        NdSectionTitle("演员阵容")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(top = 14.dp),
        ) {
            if (cast.isNotEmpty()) {
                itemsIndexed(cast) { _, person ->
                    Column(
                        Modifier.width(92.dp).clickable { onOpenPerson(person.id, person.name) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(84.dp)
                                .clip(CircleShape).background(NdPlaceholder),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Person, contentDescription = null,
                                tint = NdTertiary, modifier = Modifier.size(36.dp),
                            )
                            val avatar = TmdbApi.getImageUrl(person.profilePath, "w342")
                            if (avatar.isNotBlank()) {
                                AsyncImage(
                                    model = rememberPicModel(avatar),
                                    contentDescription = person.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Text(
                            person.name, color = NdInk, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        if (person.character.isNotBlank()) {
                            Text(
                                person.character, color = NdSecondary, fontSize = 12.5.sp,
                                maxLines = 2, textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(actorNames) { _, name ->
                    Column(
                        Modifier.width(92.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(84.dp)
                                .clip(CircleShape).background(NdPlaceholder),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                name.take(2), color = NdSecondary, fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            name, color = NdInk, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NdSectionTitle(title: String) {
    Text(
        title, color = NdInk, fontSize = 17.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

/** 相册：背景/海报/Logo 三页签 + 当前页签计数，图横滑；无图整块隐藏，空页签显暂无 */
@Composable
private fun NdAlbum(state: DetailUiState, onHeroSet: () -> Unit = {}) {
    val album = state.tmdbAlbum
    if (album.isEmpty) return
    val tabs = listOf("背景" to album.backdrops, "海报" to album.posters, "Logo" to album.logos)
    var tab by remember(album) {
        mutableIntStateOf(tabs.indexOfFirst { it.second.isNotEmpty() }.coerceAtLeast(0))
    }
    val images = tabs[tab].second
    var viewerIndex by remember(album, tab) { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("相册", color = NdInk, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                "  ${images.size}", color = NdTertiary, fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(NdChipBg).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                tabs.forEachIndexed { index, (label, _) ->
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (index == tab) Color.White else Color.Transparent)
                            .clickable { tab = index }
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                    ) {
                        Text(
                            label,
                            color = if (index == tab) NdInk else NdSecondary,
                            fontSize = 13.5.sp,
                            fontWeight = if (index == tab) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
        if (images.isEmpty()) {
            Text(
                "暂无此类相册资源", color = NdTertiary, fontSize = 13.5.sp,
                modifier = Modifier.padding(start = 20.dp, top = 16.dp),
            )
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(top = 14.dp),
            ) {
                itemsIndexed(images) { index, url ->
                    val ratio = when (tab) { 0 -> 1.78f; 1 -> 0.67f; else -> 1.6f }
                    Box(
                        Modifier.height(150.dp).aspectRatio(ratio)
                            .clip(RoundedCornerShape(14.dp)).background(NdPlaceholder)
                            .clickable { viewerIndex = index },
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = rememberPicModel(url),
                            contentDescription = null,
                            contentScale = if (tab == 2) ContentScale.Fit else ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                                .then(if (tab == 2) Modifier.padding(18.dp) else Modifier),
                        )
                    }
                }
            }
        }
    }
        viewerIndex?.let { start ->
            NdAlbumViewer(
                state = state,
                tab = tab,
                images = images,
                startIndex = start,
                onDismiss = { viewerIndex = null },
                onHeroSet = onHeroSet,
            )
        }
}

/** 相册大图查看器：全屏黑底、右上关闭、上一张 1/N 下一张；
 * 背景/海报底部「设为头图」，Logo「锁定此 Logo/解除 Logo 锁定」，都真换并持久保存 */
@Composable
private fun NdAlbumViewer(
    state: DetailUiState,
    tab: Int,
    images: List<String>,
    startIndex: Int,
    onDismiss: () -> Unit,
    onHeroSet: () -> Unit,
) {
    if (images.isEmpty()) return
    val context = LocalContext.current
    var index by remember(images, startIndex) { mutableIntStateOf(startIndex.coerceIn(images.indices)) }
    val url = images[index.coerceIn(images.indices)]
    val isLogo = tab == 2
    val tmdb = state.tmdb
    val logoLocked = isLogo && tmdb != null &&
        TmdbStore.lockedLogo(tmdb.tmdbId, tmdb.isMovie) == url
    BackHandler { onDismiss() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.93f)),
        ) {
            val landscape = maxWidth > maxHeight
            val boxMaxHeight = maxHeight
            val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val bottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            Column(
                Modifier.fillMaxSize()
                    .padding(start = 16.dp, end = 16.dp, top = statusTop + 56.dp, bottom = bottomPad + 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        .heightIn(max = boxMaxHeight * if (landscape) 0.58f else 0.68f)
                        .aspectRatio(when (tab) { 0 -> 1.78f; 1 -> 0.67f; else -> 1.6f })
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isLogo) Color(0xFF707579) else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = rememberPicModel(url),
                        contentDescription = "相册大图",
                        contentScale = if (isLogo) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                            .then(if (isLogo) Modifier.padding(20.dp) else Modifier),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    NdViewerPill("上一张") { index = (index - 1 + images.size) % images.size }
                    Text(
                        "${index + 1} / ${images.size}",
                        color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.width(56.dp),
                    )
                    NdViewerPill("下一张") { index = (index + 1) % images.size }
                }
                Spacer(Modifier.height(16.dp))
                NdViewerPill(
                    when {
                        !isLogo -> "设为头图"
                        logoLocked -> "解除 Logo 锁定"
                        else -> "锁定此 Logo"
                    },
                    strong = true,
                ) {
                    if (tmdb == null) {
                        Toast.makeText(context, "未匹配 TMDB，无法保存", Toast.LENGTH_SHORT).show()
                        return@NdViewerPill
                    }
                    if (isLogo) {
                        val ok = TmdbStore.setLockedLogo(tmdb.tmdbId, tmdb.isMovie, if (logoLocked) null else url)
                        Toast.makeText(
                            context,
                            if (ok) (if (logoLocked) "已解除 Logo 锁定" else "已锁定此 Logo") else "Logo 保存失败，请重试",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        val ok = TmdbStore.setLockedHero(tmdb.tmdbId, tmdb.isMovie, url)
                        Toast.makeText(context, if (ok) "已设为头图" else "头图保存失败，请重试", Toast.LENGTH_SHORT).show()
                        if (ok) {
                            onDismiss()
                            onHeroSet()
                        }
                    }
                }
            }
            Box(
                Modifier.align(Alignment.TopEnd)
                    .padding(top = statusTop + 14.dp, end = 18.dp)
                    .size(42.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun NdViewerPill(label: String, strong: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clip(CircleShape)
            .background(Color.White.copy(alpha = if (strong) 0.18f else 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 9.dp),
    )
}

/** 平台 logo 胶囊：TMDB networks/production 厂牌真名，无则隐藏，不编平台 */
@Composable
private fun NdPlatform(state: DetailUiState) {
    val name = state.tmdb?.studioName?.trim().orEmpty()
    if (name.isEmpty()) return
    Box(Modifier.fillMaxWidth().padding(top = 28.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.clip(RoundedCornerShape(18.dp)).background(NdChipBg)
                .border(1.dp, NdCardBorder, RoundedCornerShape(18.dp))
                .padding(horizontal = 34.dp, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.PlayArrow, contentDescription = null,
                    tint = NdInk, modifier = Modifier.size(26.dp),
                )
                Text(
                    name, color = NdInk, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

/** 相似作品：同分类推荐真数据横滑大卡（海报+名+年份+星级评分+简介），进详情自动拉一次 */
@Composable
private fun NdSimilar(
    state: DetailUiState,
    onOpenItem: (VodItem) -> Unit,
    onLoadRecommend: () -> Unit,
) {
    LaunchedEffect(state.info?.id) { onLoadRecommend() }
    val items = state.recommend
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        NdSectionTitle("相似作品")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(top = 14.dp),
        ) {
            itemsIndexed(items) { _, item ->
                Row(
                    Modifier.width(300.dp).clickable { onOpenItem(item) },
                ) {
                    Box(
                        Modifier.width(104.dp).aspectRatio(0.67f)
                            .clip(RoundedCornerShape(12.dp)).background(NdPlaceholder),
                    ) {
                        if (item.pic.isNotBlank()) {
                            AsyncImage(
                                model = rememberPicModel(item.pic),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column(Modifier.padding(start = 14.dp).weight(1f)) {
                        Text(
                            item.name, color = NdInk, fontSize = 16.sp,
                            fontWeight = FontWeight.Bold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val year = item.yearText.ifBlank {
                            item.year.takeIf { it > 0 }?.toString().orEmpty()
                        }
                        if (year.isNotBlank()) {
                            Text(
                                year, color = NdSecondary, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 5.dp),
                            )
                        }
                        val score = item.score.toDoubleOrNull()
                        if (score != null && score > 0) {
                            Row(
                                Modifier.padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                repeat(5) { i ->
                                    Icon(
                                        Icons.Rounded.Star, contentDescription = null,
                                        tint = if (score / 2 > i) NdStar else NdCardBorder,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Text(
                                    " %.1f".format(score), color = NdStar,
                                    fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        if (item.des.isNotBlank()) {
                            Text(
                                item.des, color = NdSecondary, fontSize = 13.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 浅色 ModalBottomSheet 外壳：标题 + 关闭，内容可纵滚 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NdSheetScaffold(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    color = NdInk,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = NdSecondary, modifier = Modifier.size(20.dp))
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 10.dp),
            ) {
                content()
            }
        }
    }
}

/** 全部资源：纵向大卡列表每站一张，点卡选站关 sheet，卡内 +N/▾ 仍开对应 sheet */
@Composable
private fun NdAllSitesSheet(
    state: DetailUiState,
    sites: List<NdSite>,
    onDismiss: () -> Unit,
    onSelectSource: (Int) -> Unit,
    onOpenSheet: (NdSheet) -> Unit,
) {
    NdSheetScaffold(title = "多服务器资源", onDismiss = onDismiss) {
        Column(
            Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            sites.forEach { site ->
                NdSiteCard(
                    state = state,
                    site = site,
                    modifier = Modifier.fillMaxWidth(),
                    onSelectSite = { onSelectSource(ndSiteShownIndex(state, site)) },
                    onOpenLines = { onOpenSheet(NdSheet.Lines(site.name)) },
                    onOpenThreeRow = { onOpenSheet(NdSheet.ThreeRow(site.name)) },
                )
            }
        }
    }
}

/** 某站线路列表：线路名、集数、当前勾选，点选关 sheet */
@Composable
private fun NdLinesSheet(
    state: DetailUiState,
    site: NdSite,
    onDismiss: () -> Unit,
    onSelectSource: (Int) -> Unit,
) {
    NdSheetScaffold(title = site.name, onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            site.indices.forEach { index ->
                val source = state.sources[index]
                val current = index == state.sourceIndex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (current) NdChipBg else Color.Transparent)
                        .clickable { onSelectSource(index) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            ndLineFullName(source, index),
                            color = if (current) NdAccent else NdInk,
                            fontSize = 15.sp,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${source.episodes.size}集",
                            color = NdTertiary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (current) {
                        Icon(Icons.Rounded.Check, contentDescription = "当前线路", tint = NdAccent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/**
 * 三排 sheet：网盘排（站内 [aggregatePanGroups] 分组）→ 线路排（组内纯名）→ 画质排。
 * 选网盘/线路不关 sheet，可接着选画质；画质为空显禁用「自动」并注明播放后可选，不编档位。
 */
@Composable
private fun NdThreeRowSheet(
    state: DetailUiState,
    site: NdSite,
    onDismiss: () -> Unit,
    onSelectSource: (Int) -> Unit,
    onSelectQuality: (Int) -> Unit,
) {
    val panGroups = remember(state.sources, site.indices) {
        aggregatePanGroups(state.sources, site.indices)
    }
    // 当前线路在该站时网盘组跟随当前线路；不在该站时本地记住点过的组
    var pickedGroup by remember(site.name) { mutableIntStateOf(-1) }
    val groupIndex = if (state.sourceIndex in site.indices) {
        panGroupIndex(panGroups, state.sourceIndex)
    } else {
        pickedGroup.takeIf { it in panGroups.indices } ?: 0
    }
    val lineIndices = panGroups.getOrNull(groupIndex)?.sourceIndices.orEmpty()

    NdSheetScaffold(title = site.name, onDismiss = onDismiss) {
        NdSheetRowTitle("网盘")
        NdChipRow {
            panGroups.forEachIndexed { index, group ->
                NdChip(
                    label = group.name,
                    selected = index == groupIndex,
                    onClick = {
                        pickedGroup = index
                        val target = group.sourceIndices.first()
                        if (state.sourceIndex !in group.sourceIndices) onSelectSource(target)
                    },
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        NdSheetRowTitle("线路")
        NdChipRow {
            lineIndices.forEach { index ->
                val source = state.sources[index]
                NdChip(
                    label = panLineLabel(source).ifBlank { ndLineFullName(source, index) },
                    selected = index == state.sourceIndex,
                    onClick = { if (index != state.sourceIndex) onSelectSource(index) },
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        NdSheetRowTitle("画质")
        if (state.qualities.isEmpty()) {
            NdChipRow {
                NdChip(label = "自动", selected = true, enabled = false, onClick = {})
            }
            Text(
                "播放后可选画质",
                color = NdTertiary,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 20.dp, top = 8.dp),
            )
        } else {
            NdChipRow {
                state.qualities.forEachIndexed { index, quality ->
                    NdChip(
                        label = quality.name,
                        selected = index == state.qualityIndex,
                        onClick = { onSelectQuality(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NdSheetRowTitle(title: String) {
    Text(
        title,
        color = NdInk,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

@Composable
private fun NdChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .padding(top = 10.dp)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}
