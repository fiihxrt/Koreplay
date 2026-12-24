package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * DefaultTextStyle。PeekPro 的主题挂在 Scaffold 的 Material 下面，继承的是 Material 3 的
 * `textTheme.bodyMedium`：14 / 行高 1.43 / 字距 0.25 / w400 / leading even，颜色 onSurface。
 * 主题里的 Text 只写了 fontSize 时，行高和字距仍然来自这里 —— 漏掉它整页的行距都会偏。
 */
data class RfwTextDefaults(
    val style: RTextStyle,
    val maxLines: Int? = null,
    val overflow: String? = null,
    val softWrap: Boolean = true,
    val textAlign: String? = null,
)

fun materialBodyMedium(onSurface: Color) = RfwTextDefaults(
    style = RTextStyle(
        color = onSurface,
        fontSize = 14f,
        fontWeight = 400,
        letterSpacing = 0.25f,
        height = 1.43f,
        leadingEven = true,
    ),
)

val LocalRfwText = compositionLocalOf { materialBodyMedium(Color(0xFF1D1B20)) }

/** IconTheme：size 默认 24，颜色跟 Material 3 的 iconTheme 一致 */
data class RfwIconTheme(val color: Color, val size: Float = 24f, val opacity: Float? = null)

val LocalRfwIconTheme = compositionLocalOf { RfwIconTheme(Color(0xDD000000)) }

private fun family(name: String?): FontFamily? = when (name?.lowercase()) {
    null -> null
    "monospace", "mono", "roboto mono", "robotomono", "courier" -> FontFamily.Monospace
    "serif" -> FontFamily.Serif
    "sans-serif", "sans", "roboto" -> FontFamily.SansSerif
    "cursive" -> FontFamily.Cursive
    else -> null
}

internal fun RTextStyle.toCompose(density: Density, align: TextAlign? = null): TextStyle {
    val fs = fontSize ?: 14f
    val decorations = decoration?.mapNotNull {
        when (it) {
            "underline" -> TextDecoration.Underline
            "lineThrough" -> TextDecoration.LineThrough
            else -> null
        }
    }
    val shadow = shadows?.firstOrNull()?.let {
        Shadow(
            color = it.color,
            offset = Offset(it.dx * density.density, it.dy * density.density),
            blurRadius = androidBlurRadius(it.blurRadius, density.density),
        )
    }
    return TextStyle(
        color = color ?: Color.Black,
        fontSize = fs.sp,
        fontWeight = FontWeight((fontWeight ?: 400).coerceIn(1, 1000)),
        fontStyle = if (italic == true) FontStyle.Italic else FontStyle.Normal,
        letterSpacing = (letterSpacing ?: 0f).sp,
        lineHeight = height?.let { (it * fs).sp } ?: TextUnit.Unspecified,
        lineHeightStyle = LineHeightStyle(
            alignment = if (leadingEven == true) LineHeightStyle.Alignment.Center else LineHeightStyle.Alignment.Proportional,
            trim = LineHeightStyle.Trim.None,
        ),
        fontFamily = family(fontFamily) ?: RfwSystemFonts.family((fontWeight ?: 400).coerceIn(100, 900), italic == true),
        background = backgroundColor ?: Color.Unspecified,
        shadow = shadow,
        textDecoration = decorations?.takeIf { it.isNotEmpty() }?.let { TextDecoration.combine(it) },
        textAlign = align ?: TextAlign.Unspecified,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
}

internal fun textAlignOf(name: String?): TextAlign? = when (name) {
    "left" -> TextAlign.Left
    "right" -> TextAlign.Right
    "center" -> TextAlign.Center
    "justify" -> TextAlign.Justify
    "start" -> TextAlign.Start
    "end" -> TextAlign.End
    else -> null
}

internal fun textOverflowOf(name: String?): TextOverflow = when (name) {
    "ellipsis" -> TextOverflow.Ellipsis
    "visible" -> TextOverflow.Visible
    else -> TextOverflow.Clip
}

/** rfw Text：text 可以是字符串或字符串数组；其它参数与 Text 构造对齐 */
@Composable
internal fun RfwText(e: RfwElement, modifier: Modifier) {
    val defaults = LocalRfwText.current
    val density = LocalDensity.current
    val raw = e.args["text"]
    val text = when (raw) {
        is String -> raw
        // 壳子放宽：数组里的数字也拼进去（PeekPro 只认字符串，数字会变成空）
        is List<*> -> RfwValues.joinText(raw)
        is Number -> RfwValues.asString(raw).orEmpty()
        else -> ""
    }
    val style = defaults.style.merge(RfwArgs.textStyle(e.args["style"]))
    val align = textAlignOf(e.string("textAlign") ?: defaults.textAlign)
    val maxLines = e.int("maxLines") ?: defaults.maxLines
    val overflow = textOverflowOf(e.string("overflow") ?: defaults.overflow)
    val softWrap = e.bool("softWrap") ?: defaults.softWrap
    val scale = e.double("textScaleFactor")?.toFloat()
    val compose = remember(style, align, density, scale) {
        val s = if (scale != null && style.fontSize != null) style.copy(fontSize = style.fontSize * scale) else style
        s.toCompose(density, align)
    }
    val skeletonPulse = RfwSkeleton.LocalPulse.current
    if (skeletonPulse != null && RfwSkeleton.isPlaceholderText(text)) {
        // 骨架：文字照常排版（宽度、行数、对齐都和真内容一致），字本身透明，按每行的实际宽度画一条圆角灰条
        var layout by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
        val ink = if (compose.color.isSpecified) compose.color else Color(0xFF808080)
        BasicText(
            text = text,
            modifier = modifier.drawBehind {
                val l = layout ?: return@drawBehind
                val a = 0.10f + 0.08f * skeletonPulse.value
                for (i in 0 until l.lineCount) {
                    val left = l.getLineLeft(i)
                    val right = l.getLineRight(i)
                    if (right - left < 1f) continue
                    val top = l.getLineTop(i)
                    val h = l.getLineBottom(i) - top
                    val inset = h * 0.2f
                    drawRoundRect(
                        color = ink.copy(alpha = ink.alpha * a),
                        topLeft = androidx.compose.ui.geometry.Offset(left, top + inset),
                        size = androidx.compose.ui.geometry.Size(right - left, h - inset * 2),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius((h - inset * 2) / 2.5f),
                    )
                }
            },
            style = compose.copy(color = Color.Transparent),
            overflow = overflow,
            softWrap = softWrap,
            maxLines = (maxLines ?: Int.MAX_VALUE).coerceAtLeast(1),
            onTextLayout = { layout = it },
        )
        return
    }
    BasicText(
        text = text,
        modifier = modifier,
        style = compose,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = (maxLines ?: Int.MAX_VALUE).coerceAtLeast(1),
    )
}

/** Material Icons 字体：直接用 Flutter SDK 里的 MaterialIcons-Regular.otf，码位与 PeekPro 完全一致 */
@Composable
internal fun rememberMaterialIconsFamily(): FontFamily {
    // fonts 打进本体 APK（mobile-protection.gradle 把 assets/fonts/ 归 host），
    // 不再只靠 UI 插件的动态挂载 assets：插件更新后挂载/字体解析缓存失效时
    // 字形会整片空白（分区箭头、分类页返回/筛选图标），布局还在、图标没了。
    val assets = LocalContext.current.applicationContext.assets
    return remember(assets) { FontFamily(Font("fonts/MaterialIcons-Regular.otf", assets)) }
}

private var cachedMaterialTypeface: android.graphics.Typeface? = null

/** 照 DmFontIcon 的写法直接拿 Typeface 画字形，不走 Compose 字体解析缓存 */
private fun materialTypeface(context: android.content.Context): android.graphics.Typeface? {
    cachedMaterialTypeface?.let { return it }
    val candidates = listOfNotNull(
        context.applicationContext.assets,
        com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap.assets(),
    )
    for (assets in candidates) {
        val tf = runCatching {
            android.graphics.Typeface.createFromAsset(assets, "fonts/MaterialIcons-Regular.otf")
        }.getOrNull()
        if (tf != null) {
            cachedMaterialTypeface = tf
            return tf
        }
    }
    return null
}

/** Icon：SizedBox(size,size) + Center + 字形；不受系统字体缩放影响 */
@Composable
internal fun RfwIconGlyph(
    codePoint: Long?,
    fontFamily: String?,
    size: Float?,
    color: Color?,
    modifier: Modifier = Modifier,
) {
    val theme = LocalRfwIconTheme.current
    val s = size ?: theme.size
    val baseColor = color ?: theme.color
    val c = theme.opacity?.let { baseColor.copy(alpha = baseColor.alpha * it) } ?: baseColor
    val glyph = codePoint?.let { runCatching { String(Character.toChars(it.toInt())) }.getOrNull() }
    val context = LocalContext.current
    val typeface = remember(context) { materialTypeface(context) }
    FConstrained(RBoxConstraints.tightFor(s, s), modifier) {
        FAlign(RAlign.Center) {
            if (glyph != null && typeface != null) {
                androidx.compose.foundation.Canvas(Modifier.size(s.dp)) {
                    val px = s.dp.toPx()
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = px
                        this.color = android.graphics.Color.argb(
                            (c.alpha * 255).toInt(),
                            (c.red * 255).toInt(),
                            (c.green * 255).toInt(),
                            (c.blue * 255).toInt(),
                        )
                        this.typeface = typeface
                        textAlign = android.graphics.Paint.Align.CENTER
                    }
                    val metrics = paint.fontMetrics
                    val baseline = this.size.height / 2f - (metrics.ascent + metrics.descent) / 2f
                    with(drawContext.canvas.nativeCanvas) {
                        drawText(glyph, this@Canvas.size.width / 2f, baseline, paint)
                    }
                }
            }
        }
    }
}
