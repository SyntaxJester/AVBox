package com.github.tvbox.osc.player.controller

import com.github.tvbox.osc.player.PlaybackMarks
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.KV
import com.github.tvbox.osc.util.LOG

/**
 * 片头片尾的运行时判定。原作 Yumilo 的逻辑：
 *  - 自动模式：播放位置落进片头/片尾区间，直接跳到区间末尾
 *  - 按钮模式：落进区间就把「跳过片头/片尾」摆出来，用户点了才跳
 *
 * 两种模式都只在命中区间时动作，跳过一次后同一目标不会再跳，避免死循环。
 */
internal class IntroSkipDelegate(private val host: VideoPlayerController) {

    private var marks: PlaybackMarks? = null
    private var key: String? = null
    private var lastAutoTarget: Long = -1L
    private var lastAutoAt: Long = 0L

    val currentKey: String? get() = key

    val currentMarks: PlaybackMarks? get() = marks

    fun bind(key: String?, marks: PlaybackMarks?) {
        this.key = key
        this.marks = marks
        lastAutoTarget = -1L
        host.state.marksConfigured = marks?.configured == true
        if (marks?.configured != true) {
            host.state.skipChipVisible = false
        }
    }

    fun clear() {
        key = null
        marks = null
        lastAutoTarget = -1L
        host.state.skipChipVisible = false
        host.state.marksConfigured = false
    }

    fun onTick(positionMs: Long, durationMs: Long) {
        val m = marks
        if (m == null || !m.configured) {
            if (host.state.skipChipVisible) host.state.skipChipVisible = false
            return
        }
        val target = m.skipTarget(positionMs, durationMs)
        val auto = KV.get(HawkConfig.PLAY_SKIP_MODE, HawkConfig.PLAY_SKIP_MODE_DEFAULT) ==
            HawkConfig.PLAY_SKIP_MODE_AUTO
        if (target == null) {
            if (host.state.skipChipVisible) host.state.skipChipVisible = false
            return
        }
        if (auto) {
            val now = android.os.SystemClock.elapsedRealtime()
            // 2 秒内不对同一个点连跳，播放器回跳时也不会来回弹
            if (target.position == lastAutoTarget && now - lastAutoAt < 2000L) return
            lastAutoTarget = target.position
            lastAutoAt = now
            LOG.i("echo-marks: auto skip to " + target.position + " (" + target.label + ")")
            host.videoView?.seekTo(target.position)
            host.state.skipChipVisible = false
        } else {
            host.state.skipChipLabel = target.label
            host.state.skipChipTargetMs = target.position
            host.state.skipChipVisible = true
        }
    }

    fun skipNow() {
        val target = host.state.skipChipTargetMs
        host.state.skipChipVisible = false
        if (target <= 0L) return
        lastAutoTarget = target
        lastAutoAt = android.os.SystemClock.elapsedRealtime()
        host.videoView?.seekTo(target)
    }
}
