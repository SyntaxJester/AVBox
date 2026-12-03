package com.github.tvbox.osc.player.danmu

import android.content.Context
import android.content.SharedPreferences
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.util.DanmuHelper

/**
 * 弹幕配置。[SP_NAME] 与 Yumilo 的 danmaku 偏好同名同键，
 * 默认值、取值范围全部照原版抄，方便以后和原版对齐。
 */
object DanmakuPrefs {

    const val SP_NAME = "danmaku"

    /** 类型与屏蔽 */
    data class Filter(
        val rolling: Boolean = true,
        val top: Boolean = true,
        val bottom: Boolean = true,
        val color: Boolean = true,
        val deduplicate: Boolean = true,
        val avoidSubtitles: Boolean = true,
        val density: Int = 100,
        val blockedWords: List<String> = emptyList(),
    )

    /** 观感 */
    data class Look(
        val size: Float = 18f,
        val opacity: Float = 0.85f,
        val area: Float = 0.5f,
        val speed: Float = 1f,
        val whiteColorPercent: Int = 0,
        val fontWeight: Int = 50,
        val gradient: Boolean = false,
        val gradientPercent: Int = 35,
        val fancy: Boolean = false,
        val fancyPercent: Int = 20,
    )

    private val sp: SharedPreferences?
        get() = App.getInstance()?.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    // ---- 总开关：与旧的 KV 开关保持同一份值 ----

    fun isEnabled(): Boolean = DanmuHelper.isOpen()

    fun setEnabled(enabled: Boolean) {
        DanmuHelper.setOpen(enabled)
        sp?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
    }

    // ---- 类型与屏蔽 ----

    fun filter(): Filter = Filter(
        rolling = getBoolean(KEY_ROLLING, true),
        top = getBoolean(KEY_TOP, true),
        bottom = getBoolean(KEY_BOTTOM, true),
        color = getBoolean(KEY_COLOR, true),
        deduplicate = getBoolean(KEY_DEDUPLICATE, true),
        avoidSubtitles = getBoolean(KEY_AVOID_SUBTITLES, true),
        density = coerce(getInt(KEY_DENSITY, 100), 0, 100),
        blockedWords = blockedWords(),
    )

    fun setType(key: String, value: Boolean) {
        sp?.edit()?.putBoolean(key, value)?.apply()
    }

    fun blockedWords(): List<String> {
        val raw = sp?.getString(KEY_BLOCKED_WORDS, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_BLOCKED_WORDS)
    }

    fun setBlockedWords(text: String) {
        sp?.edit()?.putString(KEY_BLOCKED_WORDS, text.take(MAX_BLOCKED_WORDS_CHARS))?.apply()
    }

    fun blocksWord(word: String, blocked: List<String>): Boolean {
        if (blocked.isEmpty()) return false
        val lower = word.lowercase()
        for (item in blocked) {
            if (lower.contains(item.lowercase())) return true
        }
        return false
    }

    // ---- 观感 ----

    fun look(): Look = Look(
        size = coerceFloat(getFloat(KEY_SIZE, 18f), 0f, 36f),
        opacity = coerceFloat(getFloat(KEY_OPACITY, 0.85f), 0f, 1f),
        area = coerceFloat(getFloat(KEY_AREA, 0.5f), 0f, 1f),
        speed = coerceFloat(getFloat(KEY_SPEED, 1f), 0f, 1.5f),
        whiteColorPercent = coerce(getInt(KEY_WHITE_COLOR_PERCENT, 0), 0, 100),
        fontWeight = coerce(getInt(KEY_FONT_WEIGHT, 50), 0, 100),
        gradient = getBoolean(KEY_GRADIENT, false),
        gradientPercent = coerce(getInt(KEY_GRADIENT_PERCENT, 35), 0, 100),
        fancy = getBoolean(KEY_FANCY, false),
        fancyPercent = coerce(getInt(KEY_FANCY_PERCENT, 20), 0, 60),
    )

    fun setSize(value: Float) = putFloat(KEY_SIZE, coerceFloat(value, 0f, 36f))

    fun setOpacity(value: Float) = putFloat(KEY_OPACITY, coerceFloat(value, 0f, 1f))

    fun setArea(value: Float) = putFloat(KEY_AREA, coerceFloat(value, 0f, 1f))

    fun setSpeed(value: Float) = putFloat(KEY_SPEED, coerceFloat(value, 0f, 1.5f))

    fun setWhiteColorPercent(value: Int) = putInt(KEY_WHITE_COLOR_PERCENT, coerce(value, 0, 100))

    fun setFontWeight(value: Int) = putInt(KEY_FONT_WEIGHT, coerce(value, 0, 100))

    fun setGradient(value: Boolean) = putBoolean(KEY_GRADIENT, value)

    fun setGradientPercent(value: Int) = putInt(KEY_GRADIENT_PERCENT, coerce(value, 0, 100))

    fun setFancy(value: Boolean) = putBoolean(KEY_FANCY, value)

    fun setFancyPercent(value: Int) = putInt(KEY_FANCY_PERCENT, coerce(value, 0, 60))

    fun setDensity(value: Int) = putInt(KEY_DENSITY, coerce(value, 0, 100))

    /** 恢复默认：观感与类型屏蔽全部回到原版默认值，总开关不动。 */
    fun reset() {
        val editor = sp?.edit() ?: return
        editor.remove(KEY_ROLLING)
        editor.remove(KEY_TOP)
        editor.remove(KEY_BOTTOM)
        editor.remove(KEY_COLOR)
        editor.remove(KEY_DEDUPLICATE)
        editor.remove(KEY_AVOID_SUBTITLES)
        editor.remove(KEY_DENSITY)
        editor.remove(KEY_BLOCKED_WORDS)
        editor.remove(KEY_SIZE)
        editor.remove(KEY_OPACITY)
        editor.remove(KEY_AREA)
        editor.remove(KEY_SPEED)
        editor.remove(KEY_WHITE_COLOR_PERCENT)
        editor.remove(KEY_FONT_WEIGHT)
        editor.remove(KEY_GRADIENT)
        editor.remove(KEY_GRADIENT_PERCENT)
        editor.remove(KEY_FANCY)
        editor.remove(KEY_FANCY_PERCENT)
        editor.apply()
        DanmuHelper.reset()
    }

    // ---- 时间校准（毫秒，正数延后） ----

    fun offsetMs(): Long = getLong(KEY_OFFSET, 0L).coerceIn(-60_000L, 60_000L)

    fun setOffsetMs(value: Long) {
        sp?.edit()?.putLong(KEY_OFFSET, value.coerceIn(-60_000L, 60_000L))?.apply()
    }

    // ---- 基础读写 ----

    private fun getBoolean(key: String, def: Boolean): Boolean = sp?.getBoolean(key, def) ?: def

    private fun putBoolean(key: String, value: Boolean) {
        sp?.edit()?.putBoolean(key, value)?.apply()
    }

    private fun getInt(key: String, def: Int): Int = sp?.getInt(key, def) ?: def

    private fun putInt(key: String, value: Int) {
        sp?.edit()?.putInt(key, value)?.apply()
    }

    private fun getFloat(key: String, def: Float): Float = sp?.getFloat(key, def) ?: def

    private fun putFloat(key: String, value: Float) {
        sp?.edit()?.putFloat(key, value)?.apply()
    }

    private fun getLong(key: String, def: Long): Long = sp?.getLong(key, def) ?: def

    private fun coerce(value: Int, min: Int, max: Int): Int = Math.max(min, Math.min(value, max))

    private fun coerceFloat(value: Float, min: Float, max: Float): Float =
        Math.max(min, Math.min(value, max))

    const val KEY_ROLLING = "rolling"
    const val KEY_TOP = "top"
    const val KEY_BOTTOM = "bottom"
    const val KEY_COLOR = "color"
    const val KEY_DEDUPLICATE = "deduplicate"
    const val KEY_AVOID_SUBTITLES = "avoidSubtitles"

    private const val KEY_ENABLED = "enabled"
    private const val KEY_DENSITY = "density"
    private const val KEY_BLOCKED_WORDS = "blockedWords"
    private const val KEY_SIZE = "size"
    private const val KEY_OPACITY = "opacity"
    private const val KEY_AREA = "area"
    private const val KEY_SPEED = "speed"
    private const val KEY_WHITE_COLOR_PERCENT = "whiteColorPercent"
    private const val KEY_FONT_WEIGHT = "fontWeight"
    private const val KEY_GRADIENT = "gradient"
    private const val KEY_GRADIENT_PERCENT = "gradientPercent"
    private const val KEY_FANCY = "fancy"
    private const val KEY_FANCY_PERCENT = "fancyPercent"
    private const val KEY_OFFSET = "offsetMs"

    private const val MAX_BLOCKED_WORDS = 100
    private const val MAX_BLOCKED_WORDS_CHARS = 8192
}
