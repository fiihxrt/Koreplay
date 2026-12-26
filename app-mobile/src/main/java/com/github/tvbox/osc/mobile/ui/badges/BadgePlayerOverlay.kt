package com.github.tvbox.osc.mobile.ui.badges

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.mobile.ui.player.TrackKind
import kotlinx.coroutines.delay

/**
 * 播放器徽章排：左上返回箭头正下方，左起始与剧名同边距。
 * 随控件开关关 = 只有控件显示时出；开 = 控件藏了也一直显示。
 * 剧名 Logo 水印（TMDB 配置）设左上且控件藏了徽章常显时，徽章改放左下躲开 Logo；
 * Logo 在其他角徽章仍左上。控件在时徽章一直左上。
 */
@Composable
fun BadgePlayerOverlay(
    session: PlayerSession,
    fileText: String,
    controlsVisible: Boolean,
    fullscreen: Boolean,
    statusTop: Dp,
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
    val clusters = remember(pack, fileText, stream) {
        BadgeStore.match(pack, fileText, stream)
    }
    if (clusters.isEmpty()) return

    val visible = controlsVisible || BadgeStore.followControls
    // Logo 水印位置读 TMDB 配置现成存储：0 左下，1 左上，2 右下，3 右上
    val dodgeLogo = !controlsVisible && BadgeStore.followControls &&
        TmdbStore.playerWatermarkEnabled && TmdbStore.playerWatermarkCorner == 1
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (dodgeLogo) Alignment.BottomStart else Alignment.TopStart)
                .padding(
                    start = if (fullscreen) 16.dp else 14.dp,
                    top = if (dodgeLogo) 0.dp else statusTop + if (fullscreen) 58.dp else 54.dp,
                    end = 16.dp,
                    bottom = if (dodgeLogo) (if (fullscreen) 30.dp else 24.dp) else 0.dp,
                ),
        ) {
            BadgeClusterRow(
                pack = pack,
                clusters = clusters,
                height = if (fullscreen) 22.dp else 19.dp,
            )
        }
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
