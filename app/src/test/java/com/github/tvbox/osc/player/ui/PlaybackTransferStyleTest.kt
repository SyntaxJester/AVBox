package com.github.tvbox.osc.player.ui

import com.github.tvbox.osc.util.HawkConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 播放过渡动画的三个选项：文案、配置值、默认值必须一一对上。 */
class PlaybackTransferStyleTest {

    @Test
    fun labelsMatchValues() {
        assertEquals(3, PlaybackTransferStyle.labels.size)
        assertEquals(3, PlaybackTransferStyle.values().size)
        assertEquals("海报碎片", PlaybackTransferStyle.labels[0])
        assertEquals("唱片", PlaybackTransferStyle.labels[1])
        assertEquals("无", PlaybackTransferStyle.labels[2])
    }

    @Test
    fun valuesMapToConfigKeys() {
        assertEquals(HawkConfig.PLAYBACK_ANIMATION_POSTER, PlaybackTransferStyle.values()[0])
        assertEquals(HawkConfig.PLAYBACK_ANIMATION_DISC, PlaybackTransferStyle.values()[1])
        assertEquals(HawkConfig.PLAYBACK_ANIMATION_NONE, PlaybackTransferStyle.values()[2])
    }

    @Test
    fun defaultIsPoster() {
        assertEquals(HawkConfig.PLAYBACK_ANIMATION_POSTER, HawkConfig.PLAYBACK_ANIMATION_DEFAULT)
        assertEquals(0, PlaybackTransferStyle.indexOf(null))
        assertEquals(0, PlaybackTransferStyle.indexOf(HawkConfig.PLAYBACK_ANIMATION_DEFAULT))
    }

    @Test
    fun unknownValueFallsBackToFirst() {
        assertEquals(0, PlaybackTransferStyle.indexOf("whatever"))
    }

    @Test
    fun styleEnumAndLabelsAlign() {
        assertTrue(PlaybackTransferView.Style.entries.size == 3)
        assertEquals(PlaybackTransferView.Style.POSTER, PlaybackTransferView.Style.entries[0])
        assertEquals(PlaybackTransferView.Style.DISC, PlaybackTransferView.Style.entries[1])
        assertEquals(PlaybackTransferView.Style.NONE, PlaybackTransferView.Style.entries[2])
    }
}
