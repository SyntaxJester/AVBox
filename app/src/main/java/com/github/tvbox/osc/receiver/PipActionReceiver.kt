package com.github.tvbox.osc.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.tvbox.osc.player.pip.PipActionBus
import com.github.tvbox.osc.util.LOG

/**
 * 画中画小窗按钮的接收器。
 *
 * 必须在清单里声明成真正的 BroadcastReceiver，否则系统在发送广播时会因为
 * 拿不到实例而直接抛异常（原来写成 object，等于小窗按钮点了没反应）。
 * 动作最终转给 [PipActionBus]，由当前播放页处理。
 */
class PipActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val handled = PipActionBus.dispatch(action)
        LOG.i("pip action: $action handled=$handled")
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "pip_action_play_pause"
        const val ACTION_PREVIOUS = "pip_action_previous"
        const val ACTION_NEXT = "pip_action_next"
        const val ACTION_LIVE_PREVIOUS = "pip_action_live_previous"
        const val ACTION_LIVE_NEXT = "pip_action_live_next"
        const val ACTION_BACK_TO_APP = "pip_action_back_to_app"
    }
}
