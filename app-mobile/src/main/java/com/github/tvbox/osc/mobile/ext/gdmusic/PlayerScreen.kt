package com.github.tvbox.osc.mobile.ext.gdmusic

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

enum class PlayerStyle(val label: String) { CLASSIC("经典"), IMMERSIVE("沉浸"), VINYL("唱片") }

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}

@Composable
fun PlayerScreen(style: PlayerStyle, dark: Boolean, onClose: () -> Unit, onQueue: () -> Unit) {
    val song = MusicPlayer.current ?: run { onClose(); return }
    var showLyric by remember { mutableStateOf(false) }
    val bg = if (dark) Color(0xFF14161C) else Color(0xFFF4F2EF)
    val fg = if (dark) Color.White else Color(0xFF1A1C22)
    val sub = if (dark) Color(0xFF9AA0AE) else Color(0xFF7A7F8C)
    Box(Modifier.fillMaxSize().background(bg)) {
        if (style == PlayerStyle.IMMERSIVE && song.cover.isNotEmpty()) {
            AsyncImage(song.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        val onBg = if (style == PlayerStyle.IMMERSIVE) Color.White else fg
        val onBgSub = if (style == PlayerStyle.IMMERSIVE) Color.White.copy(alpha = 0.75f) else sub
        // 横屏适配照 Apple Music：封面/唱盘按高限尺寸，控件不被顶出屏；竖屏原样
        val playConfig = LocalConfiguration.current
        val landscape = playConfig.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val coverDp = (playConfig.screenHeightDp * 0.38f).dp
        Column(Modifier.fillMaxSize().padding(horizontal = if (landscape) 40.dp else 24.dp)) {
            Spacer(Modifier.height(if (landscape) 6.dp else 18.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = onBg, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (dark || style == PlayerStyle.IMMERSIVE) Color.White.copy(alpha = 0.14f) else Color.White)
                        .padding(4.dp)
                ) {
                    listOf(false to "歌曲", true to "歌词").forEach { (v, label) ->
                        Box(
                            Modifier.clip(RoundedCornerShape(50))
                                .background(if (showLyric == v) Color(0xFFE5484D) else Color.Transparent)
                                .clickable { showLyric = v }
                                .padding(horizontal = 22.dp, vertical = 7.dp)
                        ) {
                            Text(label, color = if (showLyric == v) Color.White else onBgSub,
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }
            if (showLyric) {
                LyricView(onBg, onBgSub, Modifier.weight(1f).fillMaxWidth())
            } else {
                Spacer(Modifier.height(if (landscape) 6.dp else 26.dp))
                when (style) {
                    PlayerStyle.VINYL -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        VinylDisc(song, MusicPlayer.playing,
                            if (landscape) Modifier.width(coverDp * 1.35f) else Modifier.fillMaxWidth())
                    }
                    PlayerStyle.CLASSIC -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AsyncImage(
                            song.cover, song.title,
                            (if (landscape) Modifier.size(coverDp) else Modifier.fillMaxWidth(0.72f).aspectRatio(1f))
                                .shadow(24.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF2A2D36)),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    PlayerStyle.IMMERSIVE -> Spacer(Modifier.height(if (landscape) 24.dp else 120.dp))
                }
                Spacer(Modifier.weight(1f))
                Text(song.title, color = onBg, fontSize = if (landscape) 20.sp else 22.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(song.artist, color = onBgSub, fontSize = 16.sp, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.clip(RoundedCornerShape(6.dp))
                        .background(Color.Gray.copy(alpha = 0.22f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("${song.platform.label}音乐", color = onBgSub, fontSize = 12.sp)
                    }
                    if (song.album.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.clip(RoundedCornerShape(6.dp))
                            .background(Color.Gray.copy(alpha = 0.22f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(song.album, color = onBgSub, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
                CurrentLyricLine(onBg, onBgSub)
            }
            MusicPlayer.error?.let {
                Text(it, color = Color(0xFFE5484D), fontSize = 13.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                val fav = MusicStore.isFavorite(song)
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { MusicStore.toggleFavorite(song) }.padding(6.dp)) {
                    Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "收藏",
                        tint = if (fav) Color(0xFFE5484D) else onBg, modifier = Modifier.size(26.dp))
                    Text("收藏", color = onBgSub, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp)) {
                    Icon(Icons.Rounded.Person, "歌手", tint = onBg, modifier = Modifier.size(26.dp))
                    Text("歌手", color = onBgSub, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { onQueue() }.padding(6.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, "队列", tint = onBg, modifier = Modifier.size(26.dp))
                    Text("队列", color = onBgSub, fontSize = 12.sp)
                }
            }
            val dur = MusicPlayer.durationMs.coerceAtLeast(1)
            Slider(
                value = MusicPlayer.positionMs.toFloat().coerceIn(0f, dur.toFloat()),
                onValueChange = { MusicPlayer.seekTo(it.toLong()) },
                valueRange = 0f..dur.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Color(0xFF9AA0AE),
                    inactiveTrackColor = Color.Gray.copy(alpha = 0.3f),
                ),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(fmtTime(MusicPlayer.positionMs), color = onBgSub, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text(fmtTime(MusicPlayer.durationMs), color = onBgSub, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = if (landscape) 10.dp else 30.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { MusicPlayer.cycleMode() }.padding(6.dp)) {
                    Icon(
                        when (MusicPlayer.mode) {
                            PlayMode.ORDER -> Icons.Rounded.Repeat
                            PlayMode.LOOP -> Icons.Rounded.RepeatOne
                            PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                        }, MusicPlayer.mode.label, tint = onBg, modifier = Modifier.size(26.dp),
                    )
                    Text(MusicPlayer.mode.label, color = onBgSub, fontSize = 12.sp)
                }
                IconButton(onClick = { MusicPlayer.prev() }) {
                    Icon(Icons.Rounded.SkipPrevious, "上一首", tint = onBg, modifier = Modifier.size(36.dp))
                }
                Box(
                    Modifier.size(64.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFFE06A72), Color(0xFFC93A44))))
                        .clickable { MusicPlayer.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (MusicPlayer.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (MusicPlayer.playing) "暂停" else "播放",
                        tint = Color.White, modifier = Modifier.size(44.dp),
                    )
                }
                IconButton(onClick = { MusicPlayer.next() }) {
                    Icon(Icons.Rounded.SkipNext, "下一首", tint = onBg, modifier = Modifier.size(36.dp))
                }
                // 队列：三横图标（照 Apple Music），右上角小徽标显示首数，点开队列
                Box(Modifier.width(52.dp).clickable { onQueue() }.padding(6.dp),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.List, "队列", tint = onBg,
                        modifier = Modifier.size(30.dp))
                    if (MusicPlayer.queue.isNotEmpty()) {
                        Text("${MusicPlayer.queue.size}", color = Color.White, fontSize = 10.sp,
                            modifier = Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50))
                                .background(Color(0xFF2FBF9B)).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentLyricLine(fg: Color, sub: Color) {
    val lines = MusicPlayer.lyrics
    if (lines.isEmpty()) { Spacer(Modifier.height(44.dp)); return }
    val idx = lines.indexOfLast { it.timeMs <= MusicPlayer.positionMs }.coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(lines[idx].text, color = fg, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val next = lines[idx].trans.ifEmpty { lines.getOrNull(idx + 1)?.text ?: "" }
        if (next.isNotEmpty()) Text(next, color = sub, fontSize = 14.sp,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LyricView(fg: Color, sub: Color, modifier: Modifier) {
    val lines = MusicPlayer.lyrics
    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(if (MusicPlayer.loading) "加载中…" else "暂无歌词", color = sub, fontSize = 15.sp)
        }
        return
    }
    val idx = lines.indexOfLast { it.timeMs <= MusicPlayer.positionMs }.coerceAtLeast(0)
    val state = rememberLazyListState()
    LaunchedEffect(idx) { runCatching { state.animateScrollToItem((idx - 3).coerceAtLeast(0)) } }
    LazyColumn(state = state, modifier = modifier.padding(vertical = 20.dp)) {
        itemsIndexed(lines) { i, line ->
            Column(Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(line.text, color = if (i == idx) fg else sub,
                    fontSize = if (i == idx) 19.sp else 16.sp,
                    fontWeight = if (i == idx) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center)
                if (line.trans.isNotEmpty()) Text(line.trans, color = sub, fontSize = 13.sp,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

/** 唱片样式：黑胶唱盘（旋转）+ 中间海报 + 右上唱臂，照 MusicK 播放页 */
@Composable
fun VinylDisc(song: Song, playing: Boolean, modifier: Modifier = Modifier) {
    // 唱盘只在播放时转，暂停停在当前角度不跳回
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            angle = (angle + (now - last) * 360f / 14000f) % 360f
            last = now
        }
    }
    val armAngle by animateFloatAsState(if (playing) 6f else 24f, tween(700), label = "arm") // 播放落盘、暂停抬起
    Box(modifier.aspectRatio(1.08f), contentAlignment = Alignment.Center) {
        // 唱盘
        Box(
            Modifier.fillMaxWidth(0.78f).aspectRatio(1f).align(Alignment.CenterStart)
                .shadow(20.dp, CircleShape).clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF3A3D46), Color(0xFF17181D), Color(0xFF26282F), Color(0xFF101116))
                    )
                )
                .rotate(angle),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                listOf(0.92f, 0.82f, 0.72f, 0.62f, 0.52f).forEach { f ->
                    drawCircle(Color.White.copy(alpha = 0.07f), radius = r * f,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f))
                }
            }
            // 中间海报
            AsyncImage(
                song.cover, song.title,
                Modifier.fillMaxWidth(0.44f).aspectRatio(1f).clip(CircleShape)
                    .background(Color(0xFF2A2D36)),
                contentScale = ContentScale.Crop,
            )
            Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)))
        }
        // 唱臂
        Canvas(Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * 0.88f, size.height * 0.10f)
            val rad = Math.toRadians((108f - armAngle).toDouble())
            val len = size.minDimension * 0.52f
            val end = Offset(
                pivot.x + (Math.cos(rad) * len).toFloat(),
                pivot.y + (Math.sin(rad) * len).toFloat(),
            )
            drawLine(Color(0xFFD8DAE0), pivot, end, strokeWidth = 7f, cap = StrokeCap.Round)
            drawLine(Color(0xFFB9BDC7), end, Offset(end.x - 16f, end.y + 34f),
                strokeWidth = 20f, cap = StrokeCap.Round)
            drawCircle(Color.White, radius = 30f, center = pivot)
            drawCircle(Color(0xFFC9CDD6), radius = 17f, center = pivot)
            drawCircle(Color.White, radius = 8f, center = pivot)
        }
    }
}
