package com.github.tvbox.osc.mobile.extension.shortdrama

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Native short-drama components, moved verbatim from the ui plugin
 * (ui/shortdrama/ShortDramaPlayer.kt) into the host extension contract so
 * extensions (huijing) and the ui share one implementation. Moving only
 * publishes them: ui call sites and behaviour are unchanged. Video-surface
 * colours are the fixed DramaVideoBase values; theme-accent swapping stays
 * a ui concern and is not applied here.
 */
val NativeDramaAccent = Color(0xFFFF5A45)
val NativeDramaAccentSoft = Color(0xFFFF5A45).copy(alpha = .18f)
val NativeDramaFill = Color.White.copy(alpha = .10f)
val NativeDramaCard = Color.White.copy(alpha = .08f)
val NativeDramaSecondary = Color.White.copy(alpha = .64f)
val NativeDramaVideoText = TextStyle(shadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 1.5f), 6f))

@Composable
fun DramaShadowIcon(icon: ImageVector, description: String?, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    Box(modifier) {
        Icon(icon, null, Modifier.size(size).offset(y = 1.dp), tint = Color.Black.copy(alpha = .28f))
        Icon(icon, description, Modifier.size(size), tint = tint)
    }
}

/** Native right-rail action (icon + label), verbatim from ui ShortDramaPlayer. */
@Composable
fun DramaSideAction(icon: ImageVector, label: String, color: Color = Color.White, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 48.dp, max = 64.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        DramaShadowIcon(icon, label, 31.dp, color)
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White.copy(.92f), fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = NativeDramaVideoText)
    }
}

/** Native right-rail cover action, verbatim; cover model is a plain url here. */
@Composable
fun DramaCoverAction(cover: String, label: String, onClick: () -> Unit) {
    Column(Modifier.width(56.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(40.dp).height(54.dp).clip(RoundedCornerShape(7.dp)).border(1.5.dp, Color.White.copy(.9f), RoundedCornerShape(7.dp))
            .background(Color.White.copy(.1f))) {
            if (cover.isNotBlank()) AsyncImage(model = cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White.copy(.92f), fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, style = NativeDramaVideoText)
    }
}

@Composable
fun DramaPanelAction(icon: ImageVector, label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(.08f))
        .border(.5.dp, Color.White.copy(.1f), RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(19.dp), tint = tint)
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Episode grid with range shortcuts for long series; the current episode shows a playing badge. Verbatim from ui. */
@Composable
fun DramaEpisodeGrid(labels: List<String>, current: Int, onSelect: (Int) -> Unit) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val rangeSize = 30
    val ranges = (labels.size + rangeSize - 1) / rangeSize
    LaunchedEffect(Unit) { if (current > 0) grid.scrollToItem(current) }
    val visibleRange by remember { derivedStateOf { grid.firstVisibleItemIndex / rangeSize } }
    Column {
        if (ranges > 1) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ranges) { range ->
                val selected = range == visibleRange
                val label = "${range * rangeSize + 1}-${minOf((range + 1) * rangeSize, labels.size)}"
                Text(label, Modifier.clip(CircleShape).background(if (selected) Color.White.copy(.16f) else Color.Transparent)
                    .clickable { scope.launch { grid.animateScrollToItem(range * rangeSize) } }.padding(horizontal = 12.dp, vertical = 5.dp),
                    color = if (selected) Color.White else NativeDramaSecondary, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        LazyVerticalGrid(state = grid, columns = GridCells.Adaptive(52.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (ranges > 1) 2.dp else 14.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(labels) { index, name ->
                val selected = index == current
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(if (selected) NativeDramaAccentSoft else NativeDramaFill)
                    .border(1.dp, if (selected) NativeDramaAccent else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { onSelect(index) }, contentAlignment = Alignment.Center) {
                    Text("${index + 1}", color = if (selected) NativeDramaAccent else Color.White, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp)
                    if (selected) Icon(Icons.Rounded.GraphicEq, name, Modifier.align(Alignment.BottomEnd).padding(4.dp).size(11.dp), tint = NativeDramaAccent)
                }
            }
        }
    }
}

@Composable
fun DramaPanelList(title: String, rows: List<Pair<String, Boolean>>, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        rows.forEachIndexed { index, (name, selected) ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) NativeDramaAccentSoft else NativeDramaCard)
                .clickable { onSelect(index) }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), color = if (selected) NativeDramaAccent else Color.White, fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selected) Icon(Icons.Rounded.Check, "当前", Modifier.size(18.dp), tint = NativeDramaAccent)
            }
        }
    }
}

/** Native detail section title, verbatim shape from ui ShortDramaDetails. */
@Composable
fun DramaDetailSectionTitle(title: String, count: String = "") {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (count.isNotEmpty()) Text(count, fontSize = 13.sp, color = NativeDramaSecondary, modifier = Modifier.padding(start = 8.dp))
    }
}
