package com.github.tvbox.osc.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 无缝续播的提示闸门：只拦「加载中」，错误提示必须放行。
 */
class SeamlessPlaybackGateTest {

    @Test
    fun loadingTipDroppedWhileMuted() {
        SeamlessPlaybackGate.mute()
        try {
            assertTrue(SeamlessPlaybackGate.shouldDropLoadingTip(loading = true, error = false))
        } finally {
            SeamlessPlaybackGate.release()
        }
    }

    @Test
    fun errorTipAlwaysPasses() {
        SeamlessPlaybackGate.mute()
        try {
            assertFalse(SeamlessPlaybackGate.shouldDropLoadingTip(loading = false, error = true))
            assertFalse(SeamlessPlaybackGate.shouldDropLoadingTip(loading = true, error = true))
        } finally {
            SeamlessPlaybackGate.release()
        }
    }

    @Test
    fun nothingDroppedWhenReleased() {
        SeamlessPlaybackGate.release()
        assertFalse(SeamlessPlaybackGate.shouldDropLoadingTip(loading = true, error = false))
    }
}
