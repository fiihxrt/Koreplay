package com.github.tvbox.osc.mobile.ui.badges

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.mobile.ui.player.TrackKind
import kotlinx.coroutines.delay

/**
 * 播放器徽章排：控件在时左上返回箭头正下方；控件藏时 S07 那行消失，
 * 规格徽章顶替 S07 位置在剧名 Logo 下面跟着 Logo 走（见 BadgeSpecsUnderLogo，
 * 由 PlayerHost 水印列渲染）；没有 Logo 水印时退左下 S07 位置。
 * 随控件开关开 = 控件藏规格顶替 S07 常显；关 = 控件藏规格也藏。
 * 平台 Logo 右上角标不动（控件在胶囊下、藏右上角常显）。
 */
@Composable
fun BadgePlayerOverlay(
    session: PlayerSession,
    fileText: String,
    controlsVisible: Boolean,
    fullscreen: Boolean,
    statusTop: Dp,
    studioName: String = "",
    tmdbId: Int = 0,
    tmdbIsMovie: Boolean = false,
    specsUnderLogo: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (!BadgeStore.enabled || !BadgeStore.inPlayer) return
    val context = LocalContext.current
    val pack = remember(BadgeStore.packId, BadgeStore.revision) {
        BadgeStore.loadCurrent(context)
    } ?: return

    var stream by remember(session) { mutableStateOf(BadgeStreamInfo()) }
    LaunchedEffect(session, fileText) {
        while (true) {
            val next = streamInfo(session)
            if (next != stream) stream = next
            delay(2000)
        }
    }
    // 刻字两套：平台走右上官方角标，左上排不含平台；自定义保持原样平台在排内
    val cornerPlatform = pack.info.id == "engraved-color" || pack.info.id == "engraved-white"
    val clusters = remember(pack, fileText, stream, cornerPlatform, BadgeStore.showPlatform) {
        BadgeStore.match(
            pack, fileText, stream,
            includeProvider = !cornerPlatform && BadgeStore.showPlatform,
        )
    }
    // 徽章层兜底：上层没传厂牌时按 tmdbId 自拉 networks，两条详情路径都覆盖
    var fetchedStudio by remember(tmdbId, tmdbIsMovie) { mutableStateOf("") }
    LaunchedEffect(tmdbId, tmdbIsMovie, studioName) {
        if (studioName.isBlank() && tmdbId > 0) {
            fetchedStudio = runCatching {
                val endpoint = if (tmdbIsMovie) "/movie/$tmdbId" else "/tv/$tmdbId"
                val media = com.github.tvbox.osc.mobile.tmdb.TmdbApi.detailSupplement(
                    endpoint, mapOf("language" to "zh-CN"),
                )
                media.optJSONArray("networks")?.optJSONObject(0)?.optString("name")
                    ?.takeIf { it.isNotBlank() }
                    ?: media.optJSONArray("production_companies")?.optJSONObject(0)
                        ?.optString("name")?.takeIf { it.isNotBlank() }
                    ?: ""
            }.getOrDefault("")
        }
    }
    val platform = remember(pack, fileText, studioName, fetchedStudio) {
        BadgeStore.platformForStudio(studioName.ifBlank { fetchedStudio }).ifBlank {
            BadgeStore.platformForFileText(pack, fileText)
        }
    }
    val showCorner = cornerPlatform && BadgeStore.showPlatform && platform.isNotEmpty()
    if (clusters.isEmpty() && !showCorner) return
    if (!BadgeStore.showSpecs && !showCorner && cornerPlatform) return

    // 控件在左上；控件藏且随控件开：有 Logo 水印时规格在 Logo 下（水印列渲染，
    // 这里不出），没 Logo 时退左下顶替 S07 位置；随控件关控件藏规格藏
    val visible = controlsVisible || (BadgeStore.followControls && !specsUnderLogo)
    val underTitle = !controlsVisible
    // 安全区边距照影院顶栏 sideInset：避挖孔/系统栏，横屏至少 32、竖屏 20；箭头圆圈左缘 = side-6
    val portrait = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_PORTRAIT
    val bars = WindowInsets.systemBars.asPaddingValues()
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    val edge = maxOf(
        maxOf(bars.calculateLeftPadding(LayoutDirection.Ltr), bars.calculateRightPadding(LayoutDirection.Ltr)),
        maxOf(cutout.calculateLeftPadding(LayoutDirection.Ltr), cutout.calculateRightPadding(LayoutDirection.Ltr)),
    )
    val side = if (fullscreen) {
        maxOf(if (edge > 0.dp) edge + 12.dp else 0.dp, if (portrait) 20.dp else 32.dp)
    } else 20.dp
    Box(modifier.fillMaxSize()) {
        // 左上规格徽章排（双开关之一；随控件开关只管这一排）
        if (BadgeStore.showSpecs && clusters.isNotEmpty()) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(if (underTitle) Alignment.BottomStart else Alignment.TopStart)
                    .padding(
                        start = if (underTitle) side else side - 6.dp,
                        top = if (underTitle) 0.dp else statusTop + if (fullscreen) 60.dp else 54.dp,
                        end = 16.dp,
                        bottom = if (underTitle) (if (fullscreen) 30.dp else 24.dp) else 0.dp,
                    ),
            ) {
                BadgeClusterRow(
                    pack = pack,
                    clusters = clusters,
                    height = if (cornerPlatform) {
                        if (fullscreen) 19.dp else 17.dp
                    } else if (fullscreen) 22.dp else 19.dp,
                    shadow = !cornerPlatform,
                )
            }
        }
        // 右上平台官方角标：原色半透明无框常显；控件在时在图标胶囊下面右缘对齐，
        // 控件藏时回右上角官方位置。随控件开关不管它，平台开关和总开关管。
        if (showCorner) {
            val bmp = remember(platform, BadgeStore.revision) {
                BadgeStore.cornerBitmap(context, platform, white = pack.info.id == "engraved-white")
            }
            if (bmp != null) {
                // 照官方角标按宽度定尺寸（约画面宽 9%），高封顶防方图过大
                val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                val targetWidth = if (fullscreen) 88.dp else 64.dp
                val logoHeight = minOf(targetWidth / ratio, if (fullscreen) 30.dp else 24.dp)
                Image(
                    bitmap = bmp,
                    contentDescription = platform,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(
                            end = side - 6.dp,
                            top = statusTop + if (controlsVisible) {
                                if (fullscreen) 60.dp else 54.dp
                            } else {
                                if (fullscreen) 14.dp else 10.dp
                            },
                        )
                        .height(logoHeight)
                        .width(logoHeight * ratio)
                        .alpha(0.88f),
                )
            }
        }
    }
}

/** 控件藏时顶替 S07：规格徽章在剧名 Logo 正下方左对齐跟着 Logo 走（四角都一样，
 * Logo 右上时也在 Logo 下左对齐，不碰右上平台角标）。随控件关不出。 */
@Composable
fun BadgeSpecsUnderLogo(session: PlayerSession, fileText: String, fullscreen: Boolean, bottomPadding: Dp = 0.dp) {
    if (!BadgeStore.enabled || !BadgeStore.inPlayer || !BadgeStore.showSpecs ||
        !BadgeStore.followControls) return
    val context = LocalContext.current
    val pack = remember(BadgeStore.packId, BadgeStore.revision) {
        BadgeStore.loadCurrent(context)
    } ?: return
    var stream by remember(session) { mutableStateOf(BadgeStreamInfo()) }
    LaunchedEffect(session, fileText) {
        while (true) {
            val next = streamInfo(session)
            if (next != stream) stream = next
            delay(2000)
        }
    }
    val cornerPlatform = pack.info.id == "engraved-color" || pack.info.id == "engraved-white"
    val clusters = remember(pack, fileText, stream, cornerPlatform) {
        BadgeStore.match(pack, fileText, stream, includeProvider = !cornerPlatform && BadgeStore.showPlatform)
    }
    if (clusters.isEmpty()) return
    // 与剧名 Logo 左缘对齐且吃安全区：横屏至少 32、竖屏 20，挖孔边再加，别贴边超出
    val portrait = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_PORTRAIT
    val bars = WindowInsets.systemBars.asPaddingValues()
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    val edge = maxOf(
        maxOf(bars.calculateLeftPadding(LayoutDirection.Ltr), bars.calculateRightPadding(LayoutDirection.Ltr)),
        maxOf(cutout.calculateLeftPadding(LayoutDirection.Ltr), cutout.calculateRightPadding(LayoutDirection.Ltr)),
    )
    val side = maxOf(if (edge > 0.dp) edge + 12.dp else 0.dp, if (portrait) 20.dp else 32.dp)
    Box(Modifier.padding(start = side, top = 6.dp, bottom = bottomPadding)) {
        BadgeClusterRow(
            pack = pack,
            clusters = clusters,
            height = if (cornerPlatform) 19.dp else 22.dp,
            shadow = !cornerPlatform,
        )
    }
}

/** 真实流信息：分辨率像素 + 选中音视频轨道名里的编码/声道。 */
private fun streamInfo(session: PlayerSession): BadgeStreamInfo {
    val size = session.videoSizeText
    val numbers = size.split("×", "x", "X").mapNotNull { it.trim().toIntOrNull() }
    val resolution = if (numbers.size >= 2) {
        when {
            numbers.max() >= 3840 -> "4K"
            numbers.max() >= 1920 -> "1080p"
            numbers.max() >= 1280 -> "720p"
            else -> ""
        }
    } else ""
    val video = session.tracks(TrackKind.Video).firstOrNull { it.selected }?.name.orEmpty().uppercase()
    val audio = session.tracks(TrackKind.Audio).firstOrNull { it.selected }?.name.orEmpty().uppercase()
    val videoCodec = when {
        "AV01" in video || "AV1" in video -> "AV1"
        "HVC1" in video || "HEV1" in video || "HEVC" in video || "H265" in video || "H.265" in video -> "x265"
        "AVC1" in video || "AVC" in video || "H264" in video || "H.264" in video -> "x264"
        else -> ""
    }
    val visual = when {
        "DOVI" in video || "DOLBY VISION" in video || Regex("\\bDV\\b").containsMatchIn(video) -> "Dolby Vision"
        "HDR10+" in video || "HDR10PLUS" in video -> "HDR10+"
        "HDR10" in video -> "HDR10"
        "HDR" in video -> "HDR"
        "10BIT" in video || "10-BIT" in video -> "10Bit"
        else -> ""
    }
    val audioCodec = when {
        "ATMOS" in audio || "JOC" in audio -> "Atmos"
        "TRUEHD" in audio || "TRUE HD" in audio || "MLP" in audio -> "TrueHD"
        "DTS:X" in audio || "DTSX" in audio -> "DTS:X"
        "DTS-HD MA" in audio || "DTSHDMA" in audio -> "DTS-HD MA"
        "DTS-HD" in audio || "DTSHD" in audio -> "DTS-HD"
        "DTS" in audio -> "DTS"
        "EC-3" in audio || "EAC3" in audio || "DDP" in audio || "DD+" in audio -> "DD+"
        "AC-3" in audio || "AC3" in audio -> "DD"
        "AAC" in audio || "MP4A" in audio -> "AAC"
        else -> ""
    }
    val channels = when {
        "7.1" in audio || "8 声道" in audio || "8声道" in audio -> "7.1"
        "5.1" in audio || "6 声道" in audio || "6声道" in audio -> "5.1"
        "2.0" in audio || "立体声" in audio || "2 声道" in audio || "2声道" in audio -> "2.0"
        else -> ""
    }
    return BadgeStreamInfo(resolution, videoCodec, audioCodec, channels, visual)
}
