package com.github.tvbox.osc.player.pip

import com.github.tvbox.osc.util.LOG

/**
 * 画中画小窗上的操作（播放/暂停、上一集、下一集）派发口。
 *
 * 系统小窗会把 RemoteAction 走成广播（[com.github.tvbox.osc.receiver.PipActionReceiver]），
 * 广播本身拿不到播放器实例，所以由播放页在创建时登记一个处理器，
 * 广播收到动作后从这里回到播放逻辑上。
 */
object PipActionBus {

    @Volatile
    private var handler: ((String) -> Boolean)? = null

    fun setHandler(handler: ((String) -> Boolean)?) {
        this.handler = handler
    }

    fun dispatch(action: String?): Boolean {
        if (action.isNullOrEmpty()) return false
        val current = handler
        if (current == null) {
            LOG.i("pip action ignored, no handler: $action")
            return false
        }
        return try {
            current(action)
        } catch (th: Throwable) {
            LOG.e("pip action failed: $action ${th.message}")
            false
        }
    }
}
