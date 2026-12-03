package com.github.tvbox.osc.player.mpv

/**
 * MPV 渲染视图的画面区域计算。
 *
 * MPV 视图永远铺满容器（Surface 尺寸必须和容器一致，libmpv 的 android 渲染上下文
 * 按 `android-surface-size` 开 viewport，尺寸不一致画面就会被裁/错位），
 * 黑边由 mpv 自己加。所以"真实画面在哪儿"要单独算出来给控制器用
 * （弹幕避让、字幕位置、徽章都吃这块区域）。
 */
object MpvVideoGeometry {

    /**
     * 按 keepaspect + 居中算出画面在视图里的区域。
     *
     * @return intArrayOf(left, top, width, height)；参数不合法时返回 null。
     */
    @JvmStatic
    fun letterboxRect(videoWidth: Int, videoHeight: Int, viewWidth: Int, viewHeight: Int): IntArray? {
        if (videoWidth <= 0 || videoHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return null
        var drawWidth = viewWidth
        var drawHeight = (viewWidth.toLong() * videoHeight / videoWidth).toInt()
        if (drawHeight > viewHeight) {
            drawHeight = viewHeight
            drawWidth = (viewHeight.toLong() * videoWidth / videoHeight).toInt()
        }
        if (drawWidth <= 0 || drawHeight <= 0) return null
        val left = (viewWidth - drawWidth) / 2
        val top = (viewHeight - drawHeight) / 2
        return intArrayOf(left, top, drawWidth, drawHeight)
    }
}
