package com.github.tvbox.osc.ui.activity

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.util.ratings.RatingsApi
import kotlin.math.min

/**
 * 评分来源图标，照 Yumilo 的样式搬过来。
 *
 * Yumilo 里六家来源的图标不是同一套资源：
 *  - 番茄 / Metacritic / Letterboxd / Trakt 是 drawable 位图（96×96，原样用 18dp）
 *  - IMDb / TMDB 是它自己用 Canvas 画的圆：外圈纯色填充圆，里面用
 *    sans-serif-condensed bold 写字，字宽超过圆直径 78% 就按比例缩小，
 *    横向再压到 0.92；IMDb 黑字，TMDB 是绿→青→蓝的横向渐变字
 *
 * 这里按它那套算法重画，所以颜色、字重、留白都是对齐的。
 */
private val IMDbYellow = Color(0xFFF5C518)
private val TMDBBlue = Color(0xFF0D253F)
private val TMDBGradients = listOf(
    Color(0xFF90CEA1),
    Color(0xFF3CBEC9),
    Color(0xFF01B4E4),
)

/** 详情页评分图标统一尺寸，跟 Yumilo 非紧凑模式一致。 */
internal val RatingIconSize = 18.dp

/**
 * Yumilo 的字号规则，独立成纯函数便于单测：
 * 先取直径的一半，测得宽度超过直径 78% 就等比收，收完正好塞进圆圈里。
 */
internal fun brandCircleTextSize(diameter: Float, textWidthAtFullSize: Float): Float {
    if (diameter <= 0f) return 0f
    var textSize = diameter * 0.5f
    val maxWidth = diameter * 0.78f
    val measured = textWidthAtFullSize.coerceAtLeast(1f)
    if (measured > maxWidth) {
        textSize *= maxWidth / measured
    }
    return textSize
}

@Composable
internal fun RatingBrandIcon(platform: RatingsApi.Platform, modifier: Modifier = Modifier) {
    when (platform) {
        RatingsApi.Platform.IMDB -> CircleWordMark(
            text = "IMDb",
            background = IMDbYellow,
            textColors = listOf(Color.Black),
            modifier = modifier.size(RatingIconSize),
        )

        RatingsApi.Platform.TMDB -> CircleWordMark(
            text = "TMDB",
            background = TMDBBlue,
            textColors = TMDBGradients,
            modifier = modifier.size(RatingIconSize),
        )

        RatingsApi.Platform.TOMATOES -> BrandBitmap(R.drawable.rating_tomatoes, modifier)
        RatingsApi.Platform.METACRITIC -> BrandBitmap(R.drawable.rating_metacritic, modifier)
        RatingsApi.Platform.LETTERBOXD -> BrandBitmap(R.drawable.rating_letterboxd, modifier)
        RatingsApi.Platform.TRAKT -> BrandBitmap(R.drawable.rating_trakt, modifier)
    }
}

@Composable
private fun BrandBitmap(res: Int, modifier: Modifier) {
    Image(
        painter = painterResource(res),
        contentDescription = null,
        modifier = modifier.size(RatingIconSize),
    )
}

/**
 * Yumilo 的圆形字标（FPReHF 的字符串构造那一支）。
 *
 * 字号先取直径的一半，再按「正文宽度不超过直径 78%」等比收，
 * 横向缩放固定 0.92，文字以圆心为中心垂直居中。
 */
@Composable
private fun CircleWordMark(
    text: String,
    background: Color,
    textColors: List<Color>,
    modifier: Modifier = Modifier,
) {
    val backgroundArgb = background.toArgb()
    val textArgb = remember(textColors) { textColors.map { it.toArgb() }.toIntArray() }
    val typeface = remember { Typeface.create("sans-serif-condensed", Typeface.BOLD) }

    Canvas(modifier = modifier) {
        val diameter = min(size.width, size.height)
        if (diameter <= 0f) return@Canvas

        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = backgroundArgb
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            if (textArgb.size == 1) color = textArgb[0]
        }

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            native.drawCircle(centerX, centerY, diameter / 2f, circlePaint)

            textPaint.textScaleX = 1f
            textPaint.textSize = diameter * 0.5f
            val textSize = brandCircleTextSize(diameter, textPaint.measureText(text))
            textPaint.textSize = textSize
            textPaint.textScaleX = 0.92f

            val width = textPaint.measureText(text)
            val left = centerX - width / 2f
            if (textArgb.size > 1) {
                textPaint.shader = LinearGradient(
                    left,
                    0f,
                    left + width,
                    0f,
                    textArgb,
                    null,
                    Shader.TileMode.CLAMP,
                )
            }

            val metrics = textPaint.fontMetrics
            val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
            native.drawText(text, left, baseline, textPaint)
        }
    }
}
