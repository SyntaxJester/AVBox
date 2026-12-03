package com.github.tvbox.osc.player.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.github.tvbox.osc.player.PlaybackMarks
import com.github.tvbox.osc.player.PlaybackMarksStore
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.KV

/**
 * 播放中的「片头片尾」设置：照 Yumilo 那一套，边看边把时间点记下来。
 *  - 片头开始 / 结束：点「记当前时间」直接把播放位置填进去
 *  - 片尾时长：结尾往前倒数多少秒算片尾
 *  - 自动跳过 打开 = 到点直接跳；关掉 = 显示跳过按钮
 */
object IntroMarksDialog {

    fun show(
        context: Context,
        key: String?,
        marks: PlaybackMarks?,
        currentPositionMs: Long,
        durationMs: Long,
        headerPad: List<String> = emptyList(),
        onSeekTo: (Long) -> Unit,
        onSaved: (PlaybackMarks) -> Unit,
    ) {
        if (key.isNullOrEmpty()) {
            Toast.makeText(context, "还没开始播放，先播一会儿再设", Toast.LENGTH_SHORT).show()
            return
        }
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val base = marks ?: PlaybackMarks.default(durationMs)
        var introOn = base.introEnabled
        var outroOn = base.outroEnabled
        var start = if (base.introStart > 0) base.introStart else 0L
        var end = base.introEnd
        var outro = base.outroLength

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        fun label(text: String): TextView = TextView(context).apply {
            this.text = text
            setTextColor(Color.parseColor("#CCFFFFFF"))
            textSize = 13f
            setPadding(0, dp(10), 0, dp(4))
        }

        fun timeText(ms: Long): String {
            val total = ms / 1000
            return "%d:%02d".format(total / 60, total % 60)
        }

        fun row(title: String, valueProvider: () -> Long, apply: (Long) -> Unit) {
            root.addView(label(title))
            val rowView = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val value = TextView(context).apply {
                text = timeText(valueProvider())
                setTextColor(Color.WHITE)
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
            }
            rowView.addView(value, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fun refresh() {
                value.text = timeText(valueProvider())
            }
            fun chip(text: String, onClick: () -> Unit) {
                val tv = TextView(context).apply {
                    this.text = text
                    setTextColor(Color.parseColor("#FFA8DDB5"))
                    textSize = 13f
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    setOnClickListener { onClick(); refresh() }
                }
                rowView.addView(tv)
            }
            chip("记当前") { apply(currentPositionMs) }
            chip("-10s") { apply((valueProvider() - 10000).coerceAtLeast(0)) }
            chip("+10s") { apply(valueProvider() + 10000) }
            root.addView(rowView)
        }

        row("片头开始　", { start }, { start = it })
        row("片头结束　", { end }, { end = it })
        row("片尾时长　", { outro }, { outro = it })

        fun switchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            val sw = Switch(context).apply {
                this.text = text
                setTextColor(Color.WHITE)
                textSize = 14f
                isChecked = checked
                setPadding(0, dp(8), 0, dp(8))
                setOnCheckedChangeListener { _, value -> onChange(value) }
            }
            root.addView(sw)
        }
        switchRow("片头跳转", introOn) { introOn = it }
        switchRow("片尾跳转", outroOn) { outroOn = it }

        val hint = TextView(context).apply {
            text = "自动跳过：设置 → 播放设置 →「跳过片头/片尾」里切换"
            setTextColor(Color.parseColor("#99FFFFFF"))
            textSize = 11f
            setPadding(0, dp(8), 0, dp(2))
        }
        root.addView(hint)

        val dialog = AlertDialog.Builder(context)
            .setTitle("片头 / 片尾")
            .setView(ScrollView(context).apply { addView(root) })
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null)
            .setNeutralButton("清除", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (end <= start) {
                    Toast.makeText(context, "片头结束要晚于开始", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val result = PlaybackMarks(
                    introStart = start,
                    introEnd = end,
                    outroLength = outro,
                    automatic = KV.get(HawkConfig.PLAY_SKIP_MODE, HawkConfig.PLAY_SKIP_MODE_DEFAULT) ==
                        HawkConfig.PLAY_SKIP_MODE_AUTO,
                    introEnabled = introOn,
                    outroEnabled = outroOn,
                )
                PlaybackMarksStore.save(context, key, result, KV.get(HawkConfig.PLAY_SKIP_MODE, HawkConfig.PLAY_SKIP_MODE_DEFAULT))
                onSaved(result)
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                PlaybackMarksStore.clear(context, key)
                onSaved(PlaybackMarks())
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /** 播放页菜单里直接来一句「跳到片头结束」。 */
    fun jumpTo(target: Long, onSeekTo: (Long) -> Unit) {
        onSeekTo(target)
    }

    /** 剧集 key：线路 + 剧集，跟播放进度用同一套维度，换集不会串。 */
    fun keyOf(playbackKey: String?): String = playbackKey ?: ""
}
