package com.iannox.kibo.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.SeekBar
import com.iannox.kibo.R
import com.iannox.kibo.prefs.IntValue

/** The value can not be typed unless [onType] asks for it. [follow] is given what shows it again, for a [setting] that changes elsewhere too. */
internal fun Context.slider(
    title: Int,
    subtitle: Int,
    setting: IntValue,
    step: Int,
    display: (Int) -> String,
    follow: (() -> Unit) -> Unit = {},
    onType: ((current: Int, update: (Int) -> Unit) -> Unit)? = null
): LinearLayout {
    var current = setting.get(this)
    val value = textView(display(current), 14f, Typeface.DEFAULT_BOLD, uiColor(R.color.key_enter_bg)) {
        background = rippleBackground(14, withAlpha(uiColor(R.color.key_enter_bg), 0x1F))
        setPadding(dp(12), dp(6), dp(12), dp(6))
        if (onType != null) contentDescription = getString(R.string.tap_to_type_value, getString(title))
    }
    val seekBar = accentSeekBar().apply {
        max = (setting.max - setting.min) / step
        progress = (current - setting.min) / step
    }

    fun show(changed: Int) {
        current = changed
        value.text = display(current)
        seekBar.progress = (current - setting.min) / step
    }

    fun update(wanted: Int) {
        val clamped = wanted.coerceIn(setting.min, setting.max)
        if (clamped == current) return
        show(clamped)
        setting.set(this, current)
    }

    follow { setting.get(this).let { if (it != current) show(it) } }

    if (onType != null) value.setOnClickListener { onType(current, ::update) }
    seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) update(setting.min + progress * step)
        }
        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) {}
    })

    return column {
        addView(row {
            addView(rowTitle(getString(title), Typeface.DEFAULT_BOLD).apply { layoutParams = stretched().apply { marginEnd = dp(8) } })
            addView(value)
        })
        addView(rowSubtitle(getString(subtitle), bottomDp = 8))
        addView(row {
            addView(stepButton("\u2212") { update(current - step) })
            addView(seekBar)
            addView(stepButton("+") { update(current + step) })
        })
    }
}

/** A number a slider changes that is not a setting. */
internal class HeldValue(override val min: Int, max: Int, override val default: Int, private val onChange: (Int) -> Unit) : IntValue {
    override val max = max.coerceAtLeast(min)
    private var value = default

    override fun get(context: Context) = value
    override fun set(context: Context, value: Int) {
        this.value = value
        onChange(value)
    }
}

private fun Context.accentSeekBar() = SeekBar(this).apply {
    val accent = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
    progressTintList = accent
    thumbTintList = accent
    progressBackgroundTintList = ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x40))
    layoutParams = stretched().apply {
        marginStart = dp(6)
        marginEnd = dp(6)
    }
    // The page would scroll under a finger that drifts up or down.
    setOnTouchListener { v, event ->
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
            v.parent?.requestDisallowInterceptTouchEvent(true)
        }
        false
    }
}

private fun Context.stepButton(symbol: String, onClick: () -> Unit) = textButton(symbol, 16f, onClick = onClick).apply {
    setTextColor(uiColor(R.color.key_text))
    background = rippleBackground(18, uiColor(R.color.key_action_bg))
    stateListAnimator = null
    setPadding(0, 0, 0, 0)
    layoutParams = square(dp(36))
}

/** The nearest value a slider can show: steps count from [min], and [max] is in reach even between two of them. */
internal fun snapToStep(typed: Int, min: Int, max: Int, step: Int): Int =
    (min + Math.round((typed.coerceIn(min, max) - min) / step.toFloat()) * step).coerceIn(min, max)
