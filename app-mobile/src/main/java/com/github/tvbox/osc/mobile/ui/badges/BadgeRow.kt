package com.github.tvbox.osc.mobile.ui.badges

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 一排徽章：组内小间距、组间大间距，高度统一，宽度按图比例。
 * 图加载不到的徽章直接不画（不留空位、不画假徽章）。
 */
@Composable
fun BadgeClusterRow(
    pack: LoadedBadgePack,
    clusters: List<List<BadgeFilter>>,
    modifier: Modifier = Modifier,
    height: Dp = 22.dp,
    groupGap: Dp = 14.dp,
    itemGap: Dp = 5.dp,
    shadow: Boolean = true,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(groupGap)) {
        for (cluster in clusters) {
            Row(horizontalArrangement = Arrangement.spacedBy(itemGap)) {
                for (filter in cluster) {
                    val bmp = rememberBadgeBitmap(pack, filter) ?: continue
                    val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                    Image(
                        bitmap = bmp,
                        contentDescription = filter.name,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .height(height)
                            .width(height * ratio)
                            .then(
                                if (shadow) Modifier.shadow(
                                    elevation = 3.dp,
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(height * 0.22f),
                                    ambientColor = Color.Black.copy(alpha = 0.45f),
                                    spotColor = Color.Black.copy(alpha = 0.45f),
                                ) else Modifier,
                            ),
                    )
                }
            }
        }
    }
}
