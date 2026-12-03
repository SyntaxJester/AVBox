package com.github.tvbox.osc.player

import com.github.tvbox.osc.player.mpv.MpvVideoGeometry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * MPV 画面区域回归测试。
 *
 * 背景：MPV 视图改成永远铺满容器（Surface 尺寸必须等于容器，否则 libmpv 的
 * android 渲染上下文会按错的尺寸开 viewport，画面被裁成一条）。
 * 因此"画面到底在视图里的哪儿"必须单独算出来，别再拿视图尺寸当画面区域。
 */
class MpvVideoGeometryTest {

    @Test
    fun wideVideo_isLetterboxedVerticallyAndCentered() {
        // 16:9 视频放进 585x582 的容器：宽铺满 585，高 585*9/16≈329，上下黑边
        val rect = MpvVideoGeometry.letterboxRect(1920, 1080, 585, 582)
        assertArrayEquals(intArrayOf(0, 126, 585, 329), rect)
    }

    @Test
    fun ultrawideVideo_stillFullWidth() {
        val rect = MpvVideoGeometry.letterboxRect(1639, 588, 585, 582)
        assertArrayEquals(intArrayOf(0, 186, 585, 209), rect)
    }

    @Test
    fun portraitVideo_isPillarboxedHorizontally() {
        // 竖拍视频（宽 < 高）在横向容器里两侧留黑边
        val rect = MpvVideoGeometry.letterboxRect(1080, 1920, 585, 582)
        assertArrayEquals(intArrayOf(129, 0, 327, 582), rect)
    }

    @Test
    fun sameAspect_usesWholeView() {
        val rect = MpvVideoGeometry.letterboxRect(1920, 1080, 1280, 720)
        assertArrayEquals(intArrayOf(0, 0, 1280, 720), rect)
    }

    @Test
    fun invalidValues_returnNull() {
        assertNull(MpvVideoGeometry.letterboxRect(0, 1080, 585, 582))
        assertNull(MpvVideoGeometry.letterboxRect(1920, 0, 585, 582))
        assertNull(MpvVideoGeometry.letterboxRect(1920, 1080, 0, 582))
        assertNull(MpvVideoGeometry.letterboxRect(1920, 1080, 585, 0))
    }
}
