package com.github.tvbox.osc.player

/**
 * 无缝续播期间的提示闸门。
 *
 * 一集播完自动续下一集时，链路里会陆续冒出一堆「正在获取播放信息 / 正在解析网页地址…」
 * 这类加载提示，还有转圈。用户要的是直接出下一集画面，所以这段时间把「加载中」的提示
 * 全部挡掉：只拦 loading，错误提示照常放行——真出问题还得让人看见。
 */
object SeamlessPlaybackGate {

    @Volatile
    private var muted = false

    fun mute() {
        muted = true
    }

    fun release() {
        muted = false
    }

    fun isMuted(): Boolean = muted

    /** 加载类提示是否应该被丢掉。错误提示永不放行过滤。 */
    fun shouldDropLoadingTip(loading: Boolean, error: Boolean): Boolean = muted && loading && !error
}
