package com.github.tvbox.osc.mobile.ext.zhuiju.data

import com.orhanobut.hawk.Hawk
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 盲盒电影次数：每天最多 5 次，00 点后重置；观影一部加一次，同部每天只奖一次。
 * 观影判定看真实播放内容时长累计满 20 分钟：进度回调两次位置差计入，
 * 差值超过墙钟时间×3.2（快进跳过/切集）不计，2 倍速位置差为墙钟 2 倍自然计入。
 */
object BlindQuota {
    const val MAX_PER_DAY = 5
    private const val KEY = "blind_quota_v1"
    private const val WATCH_THRESHOLD_MS = 20 * 60 * 1000L

    data class State(
        val date: String,
        val used: Int,
        val rewarded: List<String>,
        val accumTitle: String,
        val accumMs: Long,
    ) {
        val left: Int get() = MAX_PER_DAY - used
    }

    private fun today(): String = SimpleDateFormat("yyyy-M-d", Locale.US).format(Date())

    @Synchronized
    fun load(): State {
        val raw = runCatching { Hawk.get(KEY, "") }.getOrNull()
        val state = raw?.let {
            runCatching {
                val o = JSONObject(it)
                State(
                    date = o.optString("date"),
                    used = o.optInt("used", 0),
                    rewarded = o.optJSONArray("rewarded")?.let { a ->
                        (0 until a.length()).map { i -> a.optString(i) }
                    }.orEmpty(),
                    accumTitle = o.optString("accumTitle"),
                    accumMs = o.optLong("accumMs", 0L),
                )
            }.getOrNull()
        }
        if (state == null || state.date != today()) {
            return State(today(), 0, emptyList(), "", 0L).also { save(it) }
        }
        return state
    }

    @Synchronized
    private fun save(state: State) {
        val o = JSONObject()
            .put("date", state.date)
            .put("used", state.used)
            .put("rewarded", JSONArray(state.rewarded))
            .put("accumTitle", state.accumTitle)
            .put("accumMs", state.accumMs)
        runCatching { Hawk.put(KEY, o.toString()) }
    }

    /** 演示重置（2026-12-31 Kimura 令测骰子转动）：今日次数恢复满额并持久化 */
    @Synchronized
    fun reset(): State {
        val state = load()
        return state.copy(used = 0).also { save(it) }
    }

    /** 开一次盲盒，成功扣一次返回新状态，次数用完返回 null */
    @Synchronized
    fun consume(): State? {
        val state = load()
        if (state.left <= 0) return null
        return state.copy(used = state.used + 1).also { save(it) }
    }

    // 上一次进度回调（进程内）：标题 + 位置 + 墙钟
    private var lastTitle: String = ""
    private var lastPosition: Long = -1L
    private var lastWallMs: Long = 0L

    /**
     * 播放进度回调喂入。累计真实内容时长满 20 分钟且该部今天未奖过时，
     * 剩余次数 +1（used 减 1，可累积超过 5）并返回 true。
     */
    @Synchronized
    fun onPlaybackProgress(title: String, positionMs: Long): Boolean {
        val now = System.currentTimeMillis()
        val prevTitle = lastTitle
        val prevPosition = lastPosition
        val prevWall = lastWallMs
        lastTitle = title
        lastPosition = positionMs
        lastWallMs = now
        if (title.isBlank() || prevTitle != title || prevPosition < 0) return false
        val delta = positionMs - prevPosition
        val wall = now - prevWall
        if (delta <= 0 || wall <= 0) return false
        // 快进跳过：位置差远超墙钟×3.2（最高倍速留余量）不计
        if (delta > wall * 3.2 + 2_000) return false

        var state = load()
        if (title in state.rewarded) return false
        val accum = if (state.accumTitle == title) state.accumMs + delta else delta
        state = if (accum >= WATCH_THRESHOLD_MS) {
            state.copy(
                used = state.used - 1,
                rewarded = state.rewarded + title,
                accumTitle = "",
                accumMs = 0L,
            )
        } else {
            state.copy(accumTitle = title, accumMs = accum)
        }
        save(state)
        return accum >= WATCH_THRESHOLD_MS
    }
}
