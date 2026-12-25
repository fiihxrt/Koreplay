package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpOrCanceled
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Slider（壳子扩展）：可拖动的滑杆。以前主题只能拿一排透明分段格拼假滑杆，
 * 只有点按跳档、拖不动；这个是宿主原生手势，拖动跟手、点轨道跳到手指处。
 *
 *   Slider(
 *     value: state.heroPct,                       // 当前值（受控：靠 onChanged 回写 state 才会动）
 *     min: 35.0, max: 70.0,
 *     steps: 14,                                  // 分段数（档位数 - 1）；不写或 0 = 连续
 *     activeColor: 0xFFF2B33D,                    // 已走过轨道 / 圆点颜色（thumbColor 可单独给）
 *     inactiveColor: 0x33FFFFFF,                  // 未走过轨道颜色
 *     onChanged: set state.heroPct = state.heroPct,
 *   )
 *
 * onChanged 沿用 PeekDrawer.onDismiss 的写法（事件参数上写 set state），
 * 区别只在右边的值：拖动时壳子把新值填进这个 set state 再派发，
 * 所以右边写当前 state 本身即可（写别的数字也会被新值替换；
 * 右边不是数字的 set state 不动，事件数组里逐个这样处理）。
 * 拖动中每跨一档就派发一次（主题里绑定的高度之类实时跟着变），
 * 松手再派发一次最终值。也可以写 event "xxx" {}，新值会以 value 参数带上。
 *
 * 占满父给的宽度，高度默认 36（height 参数可改）；轨道 3dp、圆点直径 22dp，
 * 和主题原来手拼的假滑杆同尺寸，换上后版式不变。
 */
@Composable
internal fun RfwSlider(e: RfwElement, modifier: Modifier) {
    val min = e.number("min") ?: 0.0
    val max = (e.number("max") ?: 1.0).let { if (it > min) it else min + 1.0 }
    val steps = (e.int("steps") ?: 0).coerceAtLeast(0)
    val value = rfwSliderSnap(e.number("value") ?: min, min, max, steps)
    val active = RfwArgs.color(e.args["activeColor"]) ?: Color.White
    val inactive = RfwArgs.color(e.args["inactiveColor"]) ?: Color(0x33FFFFFF)
    val thumb = RfwArgs.color(e.args["thumbColor"]) ?: active
    val heightDp = (e.double("height") ?: 36.0).toFloat().coerceAtLeast(1f)
    val ignore = LocalRfwIgnorePointer.current || LocalRfwInspector.current != null || LocalRfwStatic.current
    val dispatch by rememberUpdatedState(LocalRfwEvents.current)
    val onChanged by rememberUpdatedState(e.event("onChanged"))
    val currentValue by rememberUpdatedState(value)

    val gesture = if (ignore || onChanged == null) Modifier else Modifier.pointerInput(min, max, steps) {
        val thumbRadiusPx = 11f * density
        awaitPointerEventScope {
            while (true) {
                val down = awaitFirstDown(requireUnconsumed = false)
                var last = currentValue
                fun apply(x: Float, force: Boolean = false) {
                    val next = rfwSliderValueAt(x, size.width.toFloat(), thumbRadiusPx, min, max, steps)
                    if (force || next != last) {
                        last = next
                        onChanged?.let { dispatch(rfwSliderEvent(it, next)) }
                    }
                }
                // 按下就跳到手指处（点轨道跳档），之后拖动跟手，松手派发最终值保存
                apply(down.position.x)
                down.consume()
                var done = false
                while (!done) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.changedToUpOrCanceled()) {
                        apply(change.position.x, force = true)
                        done = true
                    } else {
                        apply(change.position.x)
                    }
                    change.consume()
                }
            }
        }
    }

    val fraction = rfwSliderFraction(value, min, max).toFloat()
    Layout(
        content = {},
        modifier = modifier.then(gesture).drawBehind {
            val thumbRadius = 11f * density
            val trackHeight = 3f * density
            val cy = size.height / 2f
            val trackY = cy - trackHeight / 2f
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            drawRoundRect(inactive, Offset(0f, trackY), Size(size.width, trackHeight), corner)
            val cx = thumbRadius + fraction * (size.width - 2f * thumbRadius).coerceAtLeast(0f)
            if (cx > 0f) drawRoundRect(active, Offset(0f, trackY), Size(cx, trackHeight), corner)
            // 圆点阴影（原来假滑杆的 boxShadow: 0x66000000 blur 8 offset y 2）
            drawCircle(Color(0x66000000), thumbRadius, Offset(cx, cy + 2f * density))
            drawCircle(thumb, thumbRadius, Offset(cx, cy))
        },
    ) { _, c ->
        val w = if (c.hasBoundedWidth) c.maxWidth else px(200f)
        layout(c.constrainW(w), c.constrainH(px(heightDp))) {}
    }
}

/** 数值参数：value/min/max 常绑 state，整数状态也认（不像尺寸那样严格只认小数） */
private fun RfwElement.number(key: String): Double? = (args[key] as? Number)?.toDouble()

/** 值在 [min, max] 里的比例 0..1 */
internal fun rfwSliderFraction(value: Double, min: Double, max: Double): Double =
    if (max <= min) 0.0 else ((value - min) / (max - min)).coerceIn(0.0, 1.0)

/** 夹到 [min, max] 并吸附到档位：steps 是分段数（档位数 - 1），<=0 不吸附 */
internal fun rfwSliderSnap(raw: Double, min: Double, max: Double, steps: Int): Double {
    val clamped = raw.coerceIn(min, max)
    if (steps <= 0 || max <= min) return clamped
    val index = ((clamped - min) / (max - min) * steps).roundToInt().coerceIn(0, steps)
    // 收到 6 位小数，避免 55.00000000000001 之类让主题 switch 对不上档位
    return round((min + (max - min) * index / steps) * 1e6) / 1e6
}

/** 手指 x（像素）→ 值：圆点中心在 [thumbRadius, width - thumbRadius] 之间跟手 */
internal fun rfwSliderValueAt(x: Float, width: Float, thumbRadius: Float, min: Double, max: Double, steps: Int): Double {
    val travel = (width - 2f * thumbRadius).coerceAtLeast(1f)
    val fraction = ((x - thumbRadius) / travel).coerceIn(0f, 1f)
    return rfwSliderSnap(min + fraction * (max - min), min, max, steps)
}

/** 把拖动新值填进 onChanged：set state 换值、事件数组逐个换、普通事件带 value 参数 */
internal fun rfwSliderEvent(event: RfwEvent, value: Double): RfwEvent = when (event.name) {
    RfwRuntime.SET_STATE ->
        if (event.arguments["value"] is Number) event.copy(arguments = event.arguments + ("value" to value)) else event
    RfwRuntime.BATCH -> {
        val list = event.arguments["events"] as? List<*> ?: return event
        event.copy(arguments = event.arguments + ("events" to list.map { (it as? RfwEvent)?.let { ev -> rfwSliderEvent(ev, value) } ?: it }))
    }
    else -> event.copy(arguments = event.arguments + ("value" to value))
}
