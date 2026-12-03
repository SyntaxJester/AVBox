package com.github.tvbox.osc.player

import android.content.Context
import android.content.SharedPreferences

/**
 * 片头 / 片尾标记。移植自 Yumilo 的同名结构：
 * - introStart / introEnd：片头区间（毫秒），落在 [introStart, introEnd) 里就跳走
 * - outroLength：片尾时长，从结尾往前倒数
 * - automatic：true = 到点自动跳，false = 只显示「跳过」按钮
 * - introEnabled / outroEnabled：片头、片尾各自的开关
 */
data class PlaybackMarks(
    val introStart: Long = 0L,
    val introEnd: Long = 0L,
    val outroLength: Long = 0L,
    val automatic: Boolean = false,
    val introEnabled: Boolean = false,
    val outroEnabled: Boolean = false,
) {

    /** 当前播放位置是否需要跳过。命中返回跳到哪（毫秒）和按钮文案，否则 null。 */
    fun skipTarget(position: Long, duration: Long): SkipTarget? {
        if (duration <= 0L || position < 0L) return null
        if (introEnabled && introStart >= 0L) {
            if (introEnd > introStart && introEnd < duration && position < introEnd && introStart <= position) {
                return SkipTarget(introEnd, "跳过片头")
            }
        }
        if (outroEnabled) {
            val len = outroLength
            if (len >= 1L && len < duration && position >= duration - len && position < duration - 1000L) {
                return SkipTarget(duration - 1L, "跳过片尾")
            }
        }
        return null
    }

    /** 片头是否配好了（设置页用来显示状态）。 */
    val introReady: Boolean get() = introEnabled && introEnd > introStart

    val outroReady: Boolean get() = outroEnabled && outroLength > 0L

    val configured: Boolean get() = introReady || outroReady

    companion object {
        fun default(durationMs: Long): PlaybackMarks {
            // 时长未知时给一个不会立刻生效的初值，免得一上来就乱跳
            val guess = if (durationMs > 0) (durationMs / 4).coerceIn(1000L, 90000L) else 0L
            return PlaybackMarks(
                introStart = 0L,
                introEnd = guess,
                outroLength = guess,
                automatic = false,
                introEnabled = false,
                outroEnabled = false,
            )
        }
    }

    data class SkipTarget(val position: Long, val label: String)
}

/**
 * 片头片尾按「内容 + 线路」分别存，同一部剧不同线路互不串。
 * 键格式和 Yumilo 一致：<contentKey>:start / :end / :outro / :auto / :introOn / :outroOn
 */
object PlaybackMarksStore {

    private const val PREF = "playback-marks"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun load(context: Context, key: String, durationMs: Long = 0L): PlaybackMarks {
        val p = prefs(context)
        val fallback = PlaybackMarks.default(durationMs)
        val start = p.getLong("$key:start", -1L)
        val end = p.getLong("$key:end", -1L)
        val outro = p.getLong("$key:outro", 0L)
        val auto = p.getBoolean("$key:auto", false)
        val introOn = p.getBoolean("$key:introOn", start >= 0L && end > start)
        val outroOn = p.getBoolean("$key:outroOn", outro > 0L)
        return PlaybackMarks(
            introStart = if (start < 0L) 0L else start,
            introEnd = if (end > 0L) end else fallback.introEnd,
            outroLength = if (outro > 0L) outro else fallback.outroLength,
            automatic = auto,
            introEnabled = introOn,
            outroEnabled = outroOn,
        )
    }

    fun save(context: Context, key: String, marks: PlaybackMarks, skipMode: String) {
        prefs(context).edit()
            .putLong("$key:start", marks.introStart)
            .putLong("$key:end", marks.introEnd)
            .putLong("$key:outro", marks.outroLength)
            .putBoolean("$key:auto", skipMode == com.github.tvbox.osc.util.HawkConfig.PLAY_SKIP_MODE_AUTO)
            .putBoolean("$key:introOn", marks.introEnabled)
            .putBoolean("$key:outroOn", marks.outroEnabled)
            .apply()
    }

    fun clear(context: Context, key: String) {
        val p = prefs(context)
        val edit = p.edit()
        listOf("start", "end", "outro", "auto", "introOn", "outroOn").forEach {
            edit.remove("$key:$it")
        }
        edit.apply()
    }
}
