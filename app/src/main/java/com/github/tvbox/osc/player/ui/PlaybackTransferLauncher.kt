package com.github.tvbox.osc.player.ui

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.util.LOG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放过渡动画的挂载器（海报碎片 / 唱片）。
 *
 * 之前这一层是挂在详情页最外层的 Compose 叠层上，只在「详情页点播放」那一下触发；
 * 换集、播完自动续下一集、切线路这些路径都不会触发，用户在主界面里就完全看不到动画。
 *
 * 现在改成挂在播放容器自己的视图树里（surfaceSlot 之上），三个好处：
 *  - 只要起播就会走，换集 / 自动续播都有；
 *  - 和视频渲染层同一个窗口，不存在被 SurfaceView 盖住的问题；
 *  - 动画结束自己从容器里摘掉，不挡播放、不挡手势。
 *
 * 同一集不重复播（切线路、同集重播都不会再撕一次）。
 */
class PlaybackTransferLauncher(
    private val container: ViewGroup,
    private val posterProvider: () -> String?,
) {

    private var scope: CoroutineScope? = null

    private var attached: PlaybackTransferView? = null

    private var lastKey: String? = null

    private var loadToken = 0

    /** 兜底：动画层最迟这么久必须摘掉，绝不能因为布局没走到把画面盖死。 */
    private val safetyDismiss = Runnable { dismiss() }

    fun attachScope(value: CoroutineScope) {
        scope = value
    }

    /**
     * @param key 这一次播放的内容标识（同一集切线路时不变，用来去重）
     */
    fun show(key: String?) {
        val style = PlaybackTransferStyle.current()
        if (style == PlaybackTransferView.Style.NONE) return
        if (key != null && key == lastKey) {
            LOG.i("echo-transfer-skip: same content")
            return
        }
        val posterUrl = posterProvider()
        if (posterUrl.isNullOrEmpty()) {
            LOG.i("echo-transfer-skip: no poster")
            return
        }
        val scope = scope ?: return
        lastKey = key
        val token = ++loadToken
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { loadPoster(container.context, posterUrl) }
            if (token != loadToken) return@launch
            if (bitmap == null) {
                LOG.i("echo-transfer-skip: poster load failed")
                return@launch
            }
            attach(bitmap, style)
        }
    }

    fun dismiss() {
        loadToken++
        container.removeCallbacks(safetyDismiss)
        val view = attached ?: return
        attached = null
        runCatching { container.removeView(view) }
    }

    private fun attach(bitmap: android.graphics.Bitmap, style: PlaybackTransferView.Style) {
        dismiss()
        val view = PlaybackTransferView(container.context, bitmap, style)
        view.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        view.onFinished = {
            attached = null
            runCatching { container.removeView(view) }
        }
        attached = view
        container.removeCallbacks(safetyDismiss)
        container.postDelayed(safetyDismiss, SAFETY_DISMISS_MS)
        container.addView(view)
        ViewCompat.setImportantForAccessibility(view, ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO)
        view.start()
        LOG.i("echo-transfer-show: style=" + style)
    }

    private companion object {
        /** 碎片 1200ms / 唱片 780ms，留足余量，超时一律强拆。 */
        private const val SAFETY_DISMISS_MS = 2_600L
    }

    private suspend fun loadPoster(context: Context, url: String): android.graphics.Bitmap? {
        return runCatching {
            // 优先吃内存缓存：详情页海报刚显示过，这里基本是同步命中，不会拖慢起播
            val request = ImageRequest.Builder(context).data(url).build()
            val result = SingletonImageLoader.get(context).execute(request)
            (result as? SuccessResult)?.image?.toBitmap()
        }.onFailure { LOG.i("echo-transfer poster error: " + it.message) }
            .getOrNull()
    }
}
