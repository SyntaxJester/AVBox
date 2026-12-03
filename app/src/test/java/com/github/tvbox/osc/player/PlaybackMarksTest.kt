package com.github.tvbox.osc.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 片头片尾判定：区间内跳、区间外不跳、开关关掉不跳。
 * 判定逻辑照 Yumilo：片头 [start, end) 跳到 end；片尾最后 N 毫秒跳到结尾前 1 秒。
 */
class PlaybackMarksTest {

    private val duration = 30 * 60 * 1000L // 30 分钟

    @Test
    fun introSkipsInsideWindow() {
        val marks = PlaybackMarks(
            introStart = 5_000,
            introEnd = 90_000,
            outroLength = 60_000,
            automatic = true,
            introEnabled = true,
            outroEnabled = false,
        )
        val target = marks.skipTarget(6_000, duration)
        assertEquals(90_000L, target?.position)
        assertEquals("跳过片头", target?.label)
    }

    @Test
    fun introDoesNotSkipBeforeStart() {
        val marks = PlaybackMarks(introStart = 5_000, introEnd = 90_000, introEnabled = true)
        assertNull(marks.skipTarget(1_000, duration))
    }

    @Test
    fun introDoesNotSkipAfterEnd() {
        val marks = PlaybackMarks(introStart = 5_000, introEnd = 90_000, introEnabled = true)
        assertNull(marks.skipTarget(120_000, duration))
    }

    @Test
    fun introDisabledDoesNothing() {
        val marks = PlaybackMarks(introStart = 5_000, introEnd = 90_000, introEnabled = false)
        assertNull(marks.skipTarget(6_000, duration))
    }

    @Test
    fun outroSkipsInsideTail() {
        val marks = PlaybackMarks(outroLength = 60_000, outroEnabled = true)
        val target = marks.skipTarget(duration - 30_000, duration)
        assertEquals(duration - 1, target?.position)
        assertEquals("跳过片尾", target?.label)
    }

    @Test
    fun outroDoesNotSkipEarly() {
        val marks = PlaybackMarks(outroLength = 60_000, outroEnabled = true)
        assertNull(marks.skipTarget(10_000, duration))
    }

    @Test
    fun unknownDurationNeverSkips() {
        val marks = PlaybackMarks(introStart = 0, introEnd = 60_000, introEnabled = true, outroEnabled = true)
        assertNull(marks.skipTarget(1_000, 0))
    }

    @Test
    fun brokenWindowIsIgnored() {
        // 片头结束早于开始：脏数据，不许跳
        val marks = PlaybackMarks(introStart = 90_000, introEnd = 5_000, introEnabled = true)
        assertNull(marks.skipTarget(10_000, duration))
    }

    @Test
    fun defaultMarksAreInactive() {
        val marks = PlaybackMarks.default(duration)
        assertTrue(marks.introEnd > 0)
        assertTrue(!marks.introEnabled)
        assertTrue(!marks.outroEnabled)
        assertNull(marks.skipTarget(10_000, duration))
    }

    @Test
    fun configuredFlagFollowsSwitches() {
        val none = PlaybackMarks(introStart = 0, introEnd = 60_000, outroLength = 60_000)
        assertTrue(!none.configured)
        val some = none.copy(introEnabled = true)
        assertTrue(some.configured)
    }
}
