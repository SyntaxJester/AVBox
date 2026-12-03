package com.github.tvbox.osc.player.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 守住「一进详情页就崩」这个坑。
 *
 * 之前唱片过渡在算圆盘时，尺寸太小会返回 null，结果被直接塞进 LruCache，
 * LruCache.put 遇到 null value 直接抛 NullPointerException，主线程重启、播放器跟着重建。
 * 这里用 1×1 的海报 + 2×2 的视图把那条路径踩出来。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlaybackTransferViewTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    @Test
    fun discStyleSurvivesTinyLayout() {
        val poster = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val view = PlaybackTransferView(context(), poster, PlaybackTransferView.Style.DISC)
        // 触发 onSizeChanged：半径算出来不足 1px，圆盘构建会返回空
        view.layout(0, 0, 2, 2)
        view.start()
        assertNotNull(view)
    }

    @Test
    fun posterStyleSurvivesZeroSizedPoster() {
        val poster = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        poster.recycle()
        val view = PlaybackTransferView(context(), poster, PlaybackTransferView.Style.POSTER)
        view.layout(0, 0, 100, 100)
        view.start()
        assertNotNull(view)
    }

    @Test
    fun sizeChangeTwiceDoesNotBlowUp() {
        val poster = Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888)
        val view = PlaybackTransferView(context(), poster, PlaybackTransferView.Style.DISC)
        view.layout(0, 0, 3, 3)
        view.layout(0, 0, 1080, 1920)
        view.layout(0, 0, 720, 1280)
        assertEquals(720, view.width)
    }
}
