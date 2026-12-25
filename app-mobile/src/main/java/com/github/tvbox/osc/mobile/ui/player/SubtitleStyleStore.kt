package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.orhanobut.hawk.Hawk

/**
 * 字幕样式唯一数据源：设置页与播放器字幕面板/调校层共用同一份 Compose 状态，
 * 任一处改动另一处即时一致，并同步持久化到 Hawk。
 */
object SubtitleStyleStore {
    private var sizeState by mutableIntStateOf(Hawk.get<Int>("mobile_sub_text_size", 24).coerceIn(12, 72))
    var size: Int
        get() = sizeState
        set(value) { sizeState = value.coerceIn(12, 72); Hawk.put("mobile_sub_text_size", sizeState) }

    private var colorState by mutableIntStateOf(Hawk.get<Int>("mobile_sub_color", 0).coerceIn(0, 2))
    var color: Int
        get() = colorState
        set(value) { colorState = value.coerceIn(0, 2); Hawk.put("mobile_sub_color", colorState) }

    private var strokeState by mutableStateOf(Hawk.get<Boolean>("mobile_sub_stroke", false))
    var stroke: Boolean
        get() = strokeState
        set(value) { strokeState = value; Hawk.put("mobile_sub_stroke", value) }

    private var weightState by mutableIntStateOf(Hawk.get<Int>("mobile_sub_weight", 50).coerceIn(0, 100))
    var weight: Int
        get() = weightState
        set(value) { weightState = value.coerceIn(0, 100); Hawk.put("mobile_sub_weight", weightState) }

    private var bottomDpState by mutableIntStateOf(Hawk.get<Int>("mobile_sub_bottom_dp", 24).coerceIn(0, 300))
    var bottomDp: Int
        get() = bottomDpState
        set(value) { bottomDpState = value.coerceIn(0, 300); Hawk.put("mobile_sub_bottom_dp", bottomDpState) }

    private var offsetXDpState by mutableIntStateOf(Hawk.get<Int>("mobile_sub_offset_x", 0).coerceIn(-200, 200))
    var offsetXDp: Int
        get() = offsetXDpState
        set(value) { offsetXDpState = value.coerceIn(-200, 200); Hawk.put("mobile_sub_offset_x", offsetXDpState) }

    private var offsetPercentState by mutableIntStateOf(
        Hawk.get<Int>("mobile_sub_offset_percent", when (Hawk.get<Int>("mobile_sub_pos", 0)) {
            1 -> 10; 2 -> 20; else -> 0
        }).coerceIn(0, 60)
    )
    var offsetPercent: Int
        get() = offsetPercentState
        set(value) { offsetPercentState = value.coerceIn(0, 60); Hawk.put("mobile_sub_offset_percent", offsetPercentState) }

    private var delayMsState by mutableLongStateOf(Hawk.get<Long>("mobile_sub_delay_ms", 0L).coerceIn(-10_000L, 10_000L))
    var delayMs: Long
        get() = delayMsState
        set(value) { delayMsState = value.coerceIn(-10_000L, 10_000L); Hawk.put("mobile_sub_delay_ms", delayMsState) }

    fun reset() {
        size = 24; weight = 50; bottomDp = 24; offsetXDp = 0; color = 0; stroke = true
    }
}
