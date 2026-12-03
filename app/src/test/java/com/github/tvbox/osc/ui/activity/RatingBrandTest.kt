package com.github.tvbox.osc.ui.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 评分圆标的字号规则，对齐 Yumilo 的实现：
 * 起点是直径的一半，宽度超出直径 78% 就等比收窄。
 */
class RatingBrandTest {

    @Test
    fun `宽字按圆内可用宽度收窄`() {
        val diameter = 54f // 18dp @ 3x
        // 以 27px 字号量出来 100px，远超 42.12 的可容纳宽度
        val size = brandCircleTextSize(diameter, 100f)
        val expected = 27f * (diameter * 0.78f) / 100f
        assertEquals(expected, size, 0.01f)
        // 收窄后按同一字号量的宽度应当等于可用宽度
        val scaledWidth = 100f * (size / 27f)
        assertEquals(diameter * 0.78f, scaledWidth, 0.01f)
    }

    @Test
    fun `窄字保持直径一半`() {
        val diameter = 54f
        val size = brandCircleTextSize(diameter, 10f)
        assertEquals(27f, size, 0.01f)
    }

    @Test
    fun `零度量不除零也不出负数`() {
        val size = brandCircleTextSize(54f, 0f)
        assertTrue(size > 0f)
        assertTrue(size <= 27f)
    }

    @Test
    fun `非法直径直接返回零`() {
        assertEquals(0f, brandCircleTextSize(0f, 100f), 0f)
        assertEquals(0f, brandCircleTextSize(-8f, 100f), 0f)
    }
}
