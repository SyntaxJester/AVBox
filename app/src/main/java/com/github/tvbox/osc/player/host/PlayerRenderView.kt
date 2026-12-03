package com.github.tvbox.osc.player.host

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import com.github.tvbox.osc.player.KernelPlayer

interface PlayerRenderView {

    fun attachToPlayer(player: KernelPlayer)

    fun setVideoSize(videoWidth: Int, videoHeight: Int)

    fun setVideoRotation(degree: Int)

    fun setScaleType(scaleType: Int)

    fun getView(): View

    /**
     * 画面在视图内的真实显示区域（相对视图左上角：left, top, width, height）。
     * 返回 null 表示视图尺寸就是画面尺寸（Exo 那套按比例收缩视图，用不到这个）。
     */
    fun videoDisplayRect(): IntArray? = null

    fun doScreenShot(): Bitmap?

    fun release()
}

abstract class PlayerRenderViewFactory {

    abstract fun createRenderView(context: Context): PlayerRenderView
}
