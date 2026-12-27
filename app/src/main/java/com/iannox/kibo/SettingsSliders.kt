package com.iannox.kibo

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputType
import android.view.MotionEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import com.iannox.kibo.KiboPrefs.IntValue

/** A slider bound to [setting], with a button on each side for one [step] and its value to tap and type. */
internal fun SettingsActivity.sliderRow(
    title: Int,
    subtitle: Int,
    setting: IntValue,
    unit: String,
    step: Int = 1,
    display: (Int) -> String = { "$it $unit" }
): LinearLayout = slider(title, subtitle, setting, step, display) { current, update ->
    promptNumber(getString(title), setting, step, unit, current, update)
}

/** The same, whose value can not be typed unless [onType] asks for it. */
internal fun Context.slider(
    title: Int,
    subtitle: Int,
    setting: IntValue,
    step: Int,
    display: (Int) -> String,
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

    fun update(wanted: Int) {
        val clamped = wanted.coerceIn(setting.min, setting.max)
        if (clamped == current) return
        current = clamped
        value.text = display(current)
        seekBar.progress = (current - setting.min) / step
        setting.set(this, current)
    }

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

/** Typed entry for a slider: out-of-range values are clamped and snapped to [step], never rejected. */
private fun SettingsActivity.promptNumber(
    title: String,
    setting: IntValue,
    step: Int,
    unit: String,
    current: Int,
    onPick: (Int) -> Unit
) {
    val min = setting.min
    val max = setting.max
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or (if (min < 0) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setText(current.toString())
        selectAll()
        hint = "$min\u2013$max"
    }

    // False keeps the dialog open, with the problem shown on the field itself.
    fun commit(): Boolean {
        val typed = input.text?.toString()?.trim()?.toIntOrNull()
        if (typed == null) {
            input.error = getString(R.string.enter_a_whole_number)
            return false
        }
        val snapped = snapToStep(typed, min, max, step)
        if (snapped != typed) {
            showNotice(
                if (step > 1) getString(R.string.value_snapped_steps, snapped, unit, min, max, step)
                else getString(R.string.value_snapped, snapped, unit, min, max)
            )
        }
        onPick(snapped)
        return true
    }

    val dialog = AlertDialog.Builder(this)
        .setTitle(title)
        .setView(column {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(input)
            addView(subsectionSubtitle(
                if (step > 1) getString(R.string.value_range_steps, min, max, unit, step)
                else getString(R.string.value_range, min, max, unit)
            ))
        })
        .setPositiveButton(getString(R.string.set), null)
        .setNegativeButton(getString(R.string.cancel), null)
        .setNeutralButton(getString(R.string.default_value, setting.default)) { _, _ -> onPick(setting.default) }
        .create()
    input.setOnEditorActionListener { _, actionId, _ ->
        val done = actionId == EditorInfo.IME_ACTION_DONE
        if (done && commit()) dialog.dismiss()
        done
    }
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    SettingsTheme.styleDialog(dialog)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (commit()) dialog.dismiss() }
    input.requestFocus()
}

/** The nearest value a slider can show: steps count from [min], and [max] is in reach even between two of them. */
internal fun snapToStep(typed: Int, min: Int, max: Int, step: Int): Int =
    (min + Math.round((typed.coerceIn(min, max) - min) / step.toFloat()) * step).coerceIn(min, max)
