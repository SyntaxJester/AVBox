package com.github.tvbox.osc.player.danmu

import com.github.tvbox.osc.bean.Danmu

/**
 * 弹幕过滤与样式判定，照 Yumilo 的渲染前处理：
 *  - 类型开关：滚动 / 顶部 / 底部 / 彩色
 *  - 过滤重复：同一秒内文字相同的只留一条
 *  - 屏蔽词：转小写做包含匹配
 *  - 密度：每秒最多 density% × 24 条（100 = 24 条/秒）
 *  - 白色弹幕上色比例、渐变比例、花式比例：按百分比 + 文本散列确定性抽取，
 *    同一批弹幕每次进来结果一致，不会每帧变样
 */
class DanmakuFilter(
    private val filter: DanmakuPrefs.Filter,
    private val look: DanmakuPrefs.Look,
) {

    class Item(
        val data: Danmu.Data,
        val timeMs: Long,
        val type: Int,
        val color: Int,
        /** 取值见 [DanmakuTextStuffer]，0 = 普通 */
        val style: Int,
    )

    private val blocked = filter.blockedWords

    fun apply(input: List<Danmu.Data>): List<Item> {
        if (input.isEmpty()) return emptyList()
        val perSecondLimit = (filter.density * PER_SECOND_FULL / 100f).toInt()
        if (perSecondLimit <= 0) return emptyList()

        val out = ArrayList<Item>(input.size)
        val seenText = HashSet<String>()
        val perSecond = HashMap<Long, Int>()

        for (data in input) {
            val values = data.getParam().split(',')
            if (values.size < 4) continue
            val timeMs = runCatching { (values[0].toFloat() * 1000f).toLong() }.getOrNull() ?: continue
            val type = runCatching { values[1].toInt() }.getOrNull() ?: continue
            val color = parseColor(values[3])
            val text = data.getText()
            if (text.isBlank()) continue

            // 类型开关
            when (type) {
                TYPE_SCROLL -> if (!filter.rolling) continue
                TYPE_TOP -> if (!filter.top) continue
                TYPE_BOTTOM -> if (!filter.bottom) continue
            }
            // 彩色弹幕开关：关掉时只留纯白
            if (!filter.color && (color and 0xFFFFFF) != 0xFFFFFF) continue
            // 屏蔽词
            if (DanmakuPrefs.blocksWord(text, blocked)) continue

            val second = timeMs / 1000L
            // 过滤重复
            if (filter.deduplicate) {
                val key = "$second|$text"
                if (!seenText.add(key)) continue
            }
            // 密度
            val count = perSecond[second] ?: 0
            if (count >= perSecondLimit) continue
            perSecond[second] = count + 1

            val normalizedColor = if ((color and RGB_MASK) == RGB_MASK) WHITE else color
            out.add(
                Item(
                    data = data,
                    timeMs = timeMs,
                    type = type,
                    color = paintColor(normalizedColor, text),
                    style = styleFor(text),
                )
            )
        }
        return out
    }

    /** 弹幕源给的颜色是十进制 ARGB/RGB，也兼容 #RRGGBB 写法。 */
    private fun parseColor(raw: String): Int {
        val text = raw.trim().removePrefix("#")
        if (text.isEmpty()) return WHITE
        val value = runCatching { java.lang.Long.parseLong(text) }.getOrNull() ?: return WHITE
        return if (text.length > 6) value.toInt() else (0xFF000000L or value).toInt()
    }

    /** 白色弹幕按比例上色，颜色取自同一套调色板，散列决定，稳定不闪。 */
    private fun paintColor(color: Int, text: String): Int {
        val isWhite = (color and RGB_MASK) == RGB_MASK
        if (!isWhite) return color
        if (look.whiteColorPercent <= 0) return color
        if (hash(text) % 100 >= look.whiteColorPercent) return color
        return PALETTE[(hash(text) / 7) % PALETTE.size]
    }

    private fun styleFor(text: String): Int {
        val h = hash(text)
        if (look.fancy && look.fancyPercent > 0 && h % 100 < look.fancyPercent) {
            return when (h % 3) {
                0 -> DanmakuTextStuffer.STYLE_FANCY_GLOW
                1 -> DanmakuTextStuffer.STYLE_FANCY_GRADIENT
                else -> DanmakuTextStuffer.STYLE_FANCY_ITALIC
            }
        }
        if (look.gradient && look.gradientPercent > 0 && (h / 3) % 100 < look.gradientPercent) {
            return DanmakuTextStuffer.STYLE_GRADIENT
        }
        return DanmakuTextStuffer.STYLE_NORMAL
    }

    private fun hash(text: String): Int {
        var h = 0
        for (ch in text) {
            h = h * 31 + ch.code
        }
        return if (h == Int.MIN_VALUE) 0 else Math.abs(h)
    }

    companion object {
        private const val WHITE = -0x1
        private const val RGB_MASK = 0xFFFFFF

        /** 每秒满密度条数 */
        const val PER_SECOND_FULL = 24
        const val TYPE_SCROLL = 1
        const val TYPE_TOP = 5
        const val TYPE_BOTTOM = 4

        /** 上色用的调色板，和旧弹幕颜色表同一组色。 */
        private val PALETTE = intArrayOf(
            0xFF70F3FF.toInt(), 0xFF44CEF6.toInt(), 0xFF00E079.toInt(), 0xFF2EDFA3.toInt(),
            0xFFBCE672.toInt(), 0xFFFFF143.toInt(), 0xFFFFA631.toInt(), 0xFFFF7500.toInt(),
            0xFFFF4E20.toInt(), 0xFFFF2D51.toInt(), 0xFFEF7A82.toInt(), 0xFFFF0097.toInt(),
            0xFFB0A4E3.toInt(), 0xFF4B5CC4.toInt(),
        )
    }
}
