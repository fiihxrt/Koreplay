package com.github.tvbox.osc.mobile.ui.badges

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

/**
 * 一排徽章：组内小间距、组间大间距，高度统一，宽度按图比例。
 * 内置包走 assets 位图；自定义包走 Coil（本体已注册 SvgDecoder，SVG/PNG/WebP 都能渲染），
 * 本地预下载到的读文件，没预下载的按远程地址按需加载并进 Coil 磁盘缓存。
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
    val context = LocalContext.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(groupGap)) {
        for (cluster in clusters) {
            Row(horizontalArrangement = Arrangement.spacedBy(itemGap)) {
                for (filter in cluster) {
                    val shadowMod = if (shadow) {
                        Modifier.shadow(
                            elevation = 3.dp,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(height * 0.22f),
                            ambientColor = Color.Black.copy(alpha = 0.45f),
                            spotColor = Color.Black.copy(alpha = 0.45f),
                        )
                    } else Modifier
                    if (pack.info.builtin) {
                        val bmp = rememberBadgeBitmap(pack, filter) ?: continue
                        val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                        Image(
                            bitmap = bmp,
                            contentDescription = filter.name,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier
                                .height(height)
                                .width(height * ratio)
                                .then(shadowMod),
                        )
                    } else {
                        val model = remember(pack.info.id, filter.id, BadgeStore.revision) {
                            val local = BadgeStore.imageFile(context, pack, filter)
                            val data: Any? = local ?: filter.remoteImage.takeIf {
                                it.startsWith("http://") || it.startsWith("https://")
                            }
                            data?.let {
                                ImageRequest.Builder(context)
                                    .data(it)
                                    .memoryCacheKey(pack.info.id + "/" + filter.id)
                                    .diskCacheKey(pack.info.id + "/" + filter.id)
                                    .build()
                            }
                        } ?: continue
                        AsyncImage(
                            model = model,
                            contentDescription = filter.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .height(height)
                                .wrapContentWidth()
                                .then(shadowMod),
                        )
                    }
                }
            }
        }
    }
}
