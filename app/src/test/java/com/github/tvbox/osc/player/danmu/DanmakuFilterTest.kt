package com.github.tvbox.osc.player.danmu

import com.github.tvbox.osc.bean.Danmu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuFilterTest {

    /** 弹幕格式：时间,类型,字号,颜色,... —— 颜色在第 4 个字段 */
    private fun data(time: Float, type: Int, color: Int, text: String): Danmu.Data =
        Danmu.Data("$time,$type,25,$color,0", text)

    private fun filter(
        filter: DanmakuPrefs.Filter = DanmakuPrefs.Filter(),
        look: DanmakuPrefs.Look = DanmakuPrefs.Look(),
    ) = DanmakuFilter(filter, look)

    @Test
    fun densityCapsPerSecond() {
        val list = (0 until 60).map { data(10f, 1, 16777215, "弹幕$it") }
        val result = filter(DanmakuPrefs.Filter(density = 100)).apply(list)
        assertEquals(24, result.size)
    }

    @Test
    fun densityHalfMeansHalfCount() {
        val list = (0 until 60).map { data(10f, 1, 16777215, "弹幕$it") }
        val result = filter(DanmakuPrefs.Filter(density = 50)).apply(list)
        assertEquals(12, result.size)
    }

    @Test
    fun densityZeroDropsEverything() {
        val list = listOf(data(1f, 1, 16777215, "一"))
        assertTrue(filter(DanmakuPrefs.Filter(density = 0)).apply(list).isEmpty())
    }

    @Test
    fun typeSwitchesFilterTypes() {
        val list = listOf(
            data(1f, 1, 16777215, "滚动"),
            data(2f, 5, 16777215, "顶部"),
            data(3f, 4, 16777215, "底部"),
        )
        val onlyScroll = filter(DanmakuPrefs.Filter(top = false, bottom = false)).apply(list)
        assertEquals(listOf("滚动"), onlyScroll.map { it.data.getText() })

        val onlyTop = filter(DanmakuPrefs.Filter(rolling = false, bottom = false)).apply(list)
        assertEquals(listOf("顶部"), onlyTop.map { it.data.getText() })

        val onlyBottom = filter(DanmakuPrefs.Filter(rolling = false, top = false)).apply(list)
        assertEquals(listOf("底部"), onlyBottom.map { it.data.getText() })
    }

    @Test
    fun coloredDanmakuDroppedWhenColorOff() {
        val list = listOf(
            data(1f, 1, 16777215, "白色"),
            data(1f, 1, 16711680, "红色"),
        )
        val result = filter(DanmakuPrefs.Filter(color = false)).apply(list)
        assertEquals(listOf("白色"), result.map { it.data.getText() })
    }

    @Test
    fun duplicateTextSameSecondDropped() {
        val list = listOf(
            data(1.1f, 1, 16777215, "哈哈哈"),
            data(1.6f, 1, 16777215, "哈哈哈"),
            data(2.2f, 1, 16777215, "哈哈哈"),
        )
        val result = filter(DanmakuPrefs.Filter()).apply(list)
        assertEquals(2, result.size)
    }

    @Test
    fun deduplicateOffKeepsAll() {
        val list = listOf(
            data(1.1f, 1, 16777215, "哈哈哈"),
            data(1.6f, 1, 16777215, "哈哈哈"),
        )
        val result = filter(DanmakuPrefs.Filter(deduplicate = false)).apply(list)
        assertEquals(2, result.size)
    }

    @Test
    fun blockedWordsAreCaseInsensitiveContains() {
        val list = listOf(
            data(1f, 1, 16777215, "这剧真好看"),
            data(2f, 1, 16777215, "前方高能，屏蔽我"),
        )
        val result = filter(DanmakuPrefs.Filter(blockedWords = listOf("屏蔽"))).apply(list)
        assertEquals(listOf("这剧真好看"), result.map { it.data.getText() })
    }

    @Test
    fun blankTextDropped() {
        val list = listOf(data(1f, 1, 16777215, "   "))
        assertTrue(filter().apply(list).isEmpty())
    }

    @Test
    fun whiteTextStaysWhiteWhenNoRecolor() {
        val list = listOf(data(1f, 1, 16777215, "白"))
        val result = filter(DanmakuPrefs.Filter(), DanmakuPrefs.Look(whiteColorPercent = 0)).apply(list)
        assertEquals(0xFFFFFF, result[0].color and 0xFFFFFF)
    }

    @Test
    fun fullWhiteColorPercentRecolorsWhiteText() {
        val list = listOf(data(1f, 1, 16777215, "白"))
        val result = filter(DanmakuPrefs.Filter(), DanmakuPrefs.Look(whiteColorPercent = 100)).apply(list)
        assertTrue((result[0].color and 0xFFFFFF) != 0xFFFFFF)
    }

    @Test
    fun gradientStyleAppliedWithinPercent() {
        val list = (0 until 40).map { data(it.toFloat(), 1, 16777215, "弹幕$it") }
        val none = filter(DanmakuPrefs.Filter(), DanmakuPrefs.Look(gradient = false)).apply(list)
        assertTrue(none.all { it.style == DanmakuTextStuffer.STYLE_NORMAL })

        val some = filter(
            DanmakuPrefs.Filter(deduplicate = false),
            DanmakuPrefs.Look(gradient = true, gradientPercent = 100),
        ).apply(list)
        assertTrue(some.all { it.style == DanmakuTextStuffer.STYLE_GRADIENT })
    }

    @Test
    fun fancyStyleWinsOverGradient() {
        val list = (0 until 30).map { data(it.toFloat(), 1, 16777215, "弹幕$it") }
        val result = filter(
            DanmakuPrefs.Filter(deduplicate = false),
            DanmakuPrefs.Look(gradient = true, gradientPercent = 100, fancy = true, fancyPercent = 60),
        ).apply(list)
        val fancy = result.count { it.style >= DanmakuTextStuffer.STYLE_FANCY_GLOW }
        assertTrue(fancy > 0)
        assertTrue(fancy <= result.size)
    }

    @Test
    fun styleIsDeterministic() {
        val list = (0 until 30).map { data(it.toFloat(), 1, 16777215, "弹幕$it") }
        val look = DanmakuPrefs.Look(gradient = true, gradientPercent = 50, fancy = true, fancyPercent = 30)
        val first = filter(DanmakuPrefs.Filter(deduplicate = false), look).apply(list).map { it.style }
        val second = filter(DanmakuPrefs.Filter(deduplicate = false), look).apply(list).map { it.style }
        assertEquals(first, second)
    }

    @Test
    fun badParamsSkipped() {
        val list = listOf(Danmu.Data("坏数据", "文本"), Danmu.Data("1,1,16777215,0", "好的"))
        val result = filter().apply(list)
        assertEquals(listOf("好的"), result.map { it.data.getText() })
    }
}
