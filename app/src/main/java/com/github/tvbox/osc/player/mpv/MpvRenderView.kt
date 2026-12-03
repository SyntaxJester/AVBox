package com.github.tvbox.osc.player.mpv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import com.github.tvbox.osc.player.KernelPlayer
import com.github.tvbox.osc.player.host.PlayerRenderView
import com.github.tvbox.osc.player.host.PlayerRenderViewFactory
import com.github.tvbox.osc.util.LOG

/**
 * MPV 渲染视图：把 SurfaceView 的 Surface 交给 libmpv，画面由 libmpv 自己出。
 *
 * 和 Exo 那套的区别（也是之前画面错位/只出一条的原因）：
 *  - 这里**不按视频比例收缩视图**。libmpv 的 android 渲染上下文按
 *    `android-surface-size` 里的尺寸开 viewport，视图和 Surface 尺寸一旦不一致，
 *    画面就会被裁/错位。所以视图永远铺满容器，黑边交给 mpv 自己加。
 *  - 视图尺寸、Surface 尺寸每变一次都同步给 mpv（onLayout / onSizeChanged / surfaceChanged 三处都推）。
 *  - 真实画面区域由 [videoDisplayRect] 单独算出来交给控制器（弹幕/字幕避让用），
 *    不再依赖视图尺寸。
 */
class MpvRenderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : SurfaceView(context, attrs, defStyleAttr), PlayerRenderView, SurfaceHolder.Callback {

    private var mediaPlayer: KernelPlayer? = null

    private var released = false

    private var videoWidth = 0

    private var videoHeight = 0

    private var lastPushedWidth = 0

    private var lastPushedHeight = 0

    private var lastRotation = 0

    init {
        val surfaceHolder = holder
        surfaceHolder.addCallback(this)
        surfaceHolder.setFormat(PixelFormat.RGBA_8888)
        LOG.i("echo-render: create Mpv SurfaceView")
    }

    override fun attachToPlayer(player: KernelPlayer) {
        if (released) return
        mediaPlayer = player
        val surface = holder.surface
        if (surface != null && surface.isValid) {
            player.setDisplay(holder)
        }
        pushSurfaceSize(width, height, force = true)
        if (lastRotation != 0) (player as? MpvPlayer)?.setVideoRotation(lastRotation)
        LOG.i("echo-render: mpv attach player view=${width}x$height")
    }

    override fun setVideoSize(videoWidth: Int, videoHeight: Int) {
        if (videoWidth > 0 && videoHeight > 0) {
            if (this.videoWidth == videoWidth && this.videoHeight == videoHeight) return
            this.videoWidth = videoWidth
            this.videoHeight = videoHeight
            LOG.i("echo-render: mpv video size ${videoWidth}x$videoHeight view=${width}x$height")
        }
    }

    override fun setVideoRotation(degree: Int) {
        // 旋转交给 mpv 自己做（video-rotate），不去转视图：
        // 转视图会让 Surface 尺寸和 mpv 的 viewport 打架，画面又会错位。
        lastRotation = degree
        (mediaPlayer as? MpvPlayer)?.setVideoRotation(degree)
    }

    override fun setScaleType(scaleType: Int) {
        // 画面比例由 mpv 自己控制（keepaspect），这里不做缩放策略。
    }

    override fun getView(): View = this

    override fun doScreenShot(): Bitmap? = null

    override fun videoDisplayRect(): IntArray? =
        MpvVideoGeometry.letterboxRect(videoWidth, videoHeight, width, height)

    override fun release() {
        released = true
        mediaPlayer?.detachVideoSurface()
        mediaPlayer = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 永远铺满父容器：Surface 尺寸 == 容器尺寸，mpv 的 viewport 才不会和 Surface 打架。
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(
            if (width > 0) width else suggestedMinimumWidth,
            if (height > 0) height else suggestedMinimumHeight,
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        pushSurfaceSize(right - left, bottom - top)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        pushSurfaceSize(w, h)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (released) return
        val frame = holder.surfaceFrame
        val w = if (frame.width() > 0) frame.width() else width
        val h = if (frame.height() > 0) frame.height() else height
        // 先把尺寸告诉 mpv，再挂 Surface：反了的话 mpv 会先按旧尺寸开 viewport。
        pushSurfaceSize(w, h, force = true)
        mediaPlayer?.setDisplay(holder)
        LOG.i("echo-render: mpv surface created size=${w}x$h")
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (released) return
        pushSurfaceSize(width, height, force = true)
        mediaPlayer?.setDisplay(holder)
        LOG.i("echo-render: mpv surface changed ${width}x$height")
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (released) return
        mediaPlayer?.detachVideoSurface()
    }

    private fun pushSurfaceSize(w: Int, h: Int, force: Boolean = false) {
        if (w <= 0 || h <= 0) return
        if (!force && w == lastPushedWidth && h == lastPushedHeight) return
        lastPushedWidth = w
        lastPushedHeight = h
        (mediaPlayer as? MpvPlayer)?.setSurfaceSize(w, h)
    }
}

class MpvRenderViewFactory : PlayerRenderViewFactory() {

    companion object {
        @JvmStatic
        fun create(): MpvRenderViewFactory = MpvRenderViewFactory()
    }

    override fun createRenderView(context: Context): PlayerRenderView = MpvRenderView(context)
}
