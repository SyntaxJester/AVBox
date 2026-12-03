package com.github.tvbox.osc.player.danmu

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.text.TextPaint
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.android.SimpleTextCacheStuffer

/**
 * 渐变弹幕 / 花式弹幕的绘制。
 *
 * 普通弹幕仍然走库自带的绘制，只有被标记的那几条换成：
 *  - 渐变：整条文字从左到右走一段线性渐变
 *  - 花式：按文本散列再分三种 —— 描边高光、双色渐变、斜体发光
 * 标记放在 [BaseDanmaku.obj] 里，避免每条弹幕多带一个字段。
 */
class DanmakuTextStuffer : SimpleTextCacheStuffer() {

    override fun drawText(
        danmaku: BaseDanmaku?,
        text: String?,
        canvas: Canvas?,
        left: Float,
        top: Float,
        paint: TextPaint?,
        fromPlayer: Boolean,
    ) {
        if (danmaku == null || text == null || canvas == null || paint == null) {
            super.drawText(danmaku, text, canvas, left, top, paint, fromPlayer)
            return
        }
        val style = danmaku.obj
        if (style !is Int || style == STYLE_NORMAL) {
            super.drawText(danmaku, text, canvas, left, top, paint, fromPlayer)
            return
        }
        val width = paint.measureText(text)
        val oldShader = paint.shader
        val oldSkew = paint.textSkewX
        try {
            when (style) {
                STYLE_GRADIENT -> paint.shader = gradient(danmaku, left, top, width, paint.textSize, 2)
                STYLE_FANCY_GLOW -> {
                    paint.shader = gradient(danmaku, left, top, width, paint.textSize, 3)
                    paint.setShadowLayer(paint.textSize * 0.22f, 0f, 0f, withAlpha(paint.color, 200))
                }
                STYLE_FANCY_GRADIENT -> {
                    paint.shader = gradient(danmaku, left, top, width, paint.textSize, 3)
                    paint.isFakeBoldText = true
                }
                STYLE_FANCY_ITALIC -> {
                    paint.shader = gradient(danmaku, left, top, width, paint.textSize, 2)
                    paint.textSkewX = -0.22f
                }
            }
            super.drawText(danmaku, text, canvas, left, top, paint, fromPlayer)
        } finally {
            paint.shader = oldShader
            paint.textSkewX = oldSkew
            paint.clearShadowLayer()
        }
    }

    private fun gradient(
        danmaku: BaseDanmaku,
        left: Float,
        top: Float,
        width: Float,
        textSize: Float,
        stops: Int,
    ): Shader {
        val base = danmaku.textColor
        val colors = when (stops) {
            3 -> intArrayOf(base, blend(base, Color.WHITE, 0.55f), shift(base, 150f))
            else -> intArrayOf(shift(base, 60f), base, shift(base, 200f))
        }
        return LinearGradient(
            left,
            top - textSize,
            left + width.coerceAtLeast(1f),
            top,
            colors,
            null,
            Shader.TileMode.CLAMP,
        )
    }

    private fun shift(color: Int, degrees: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = (hsv[0] + degrees) % 360f
        hsv[1] = (hsv[1] * 1.15f).coerceAtMost(1f)
        hsv[2] = (hsv[2] * 1.05f).coerceAtMost(1f)
        return Color.HSVToColor(hsv)
    }

    private fun blend(color: Int, other: Int, ratio: Float): Int {
        val r = (Color.red(color) * (1 - ratio) + Color.red(other) * ratio).toInt()
        val g = (Color.green(color) * (1 - ratio) + Color.green(other) * ratio).toInt()
        val b = (Color.blue(color) * (1 - ratio) + Color.blue(other) * ratio).toInt()
        return Color.rgb(r, g, b)
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    companion object {
        const val STYLE_NORMAL = 0
        const val STYLE_GRADIENT = 1
        const val STYLE_FANCY_GLOW = 2
        const val STYLE_FANCY_GRADIENT = 3
        const val STYLE_FANCY_ITALIC = 4
    }
}
