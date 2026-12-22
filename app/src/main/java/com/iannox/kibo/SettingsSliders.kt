package com.iannox.kibo

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

private fun SettingsActivity.createPrecisionSliderRow(
    title: String,
    subtitle: String,
    min: Int,
    max: Int,
    initial: Int,
    unit: String,
    step: Int = 1,
    formatValue: ((Int) -> String)? = null,
    defaultValue: Int? = null,
    onValueChanged: (Int) -> Unit
): LinearLayout {
    var current = initial.coerceIn(min, max)
    fun display(v: Int): String = formatValue?.invoke(v) ?: "$v $unit"

    val wrapper = verticalBody()

    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    header.addView(TextView(this).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    })

    val valueText = TextView(this).apply {
        text = display(current)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_enter_bg))
        background = rippleBackground(14, withAlpha(uiColor(R.color.key_enter_bg), 0x1F))
        setPadding(dp(12), dp(6), dp(12), dp(6))
        contentDescription = getString(R.string.tap_to_type_value, title)
    }
    header.addView(valueText)
    wrapper.addView(header)

    wrapper.addView(TextView(this).apply {
        text = subtitle
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, dp(8))
    })

    val controls = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    val seekBar = SeekBar(this).apply {
        val accent = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
        progressTintList = accent
        thumbTintList = accent
        progressBackgroundTintList = ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x40))
        this.max = (max - min) / step
        progress = (current - min) / step
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(6)
            marginEnd = dp(6)
        }
        setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
            }
            false
        }
    }

    fun updateValue(newVal: Int) {
        val clamped = newVal.coerceIn(min, max)
        if (clamped != current) {
            current = clamped
            valueText.text = display(current)
            seekBar.progress = (current - min) / step
            onValueChanged(current)
        }
    }

    val decBtn = createStepButton("\u2212") { updateValue(current - step) }
    val incBtn = createStepButton("+") { updateValue(current + step) }
    valueText.setOnClickListener {
        promptNumber(title, min, max, step, unit, current, defaultValue) { updateValue(it) }
    }

    seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) updateValue(min + progress * step)
        }
        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) {}
    })

    controls.addView(decBtn)
    controls.addView(seekBar)
    controls.addView(incBtn)
    wrapper.addView(controls)

    return wrapper
}

internal fun SettingsActivity.createIntSettingSlider(
    title: String,
    subtitle: String,
    setting: KiboPrefs.IntSetting,
    unit: String,
    step: Int = 1,
    formatValue: ((Int) -> String)? = null
) = createPrecisionSliderRow(
    title = title,
    subtitle = subtitle,
    min = setting.min,
    max = setting.max,
    initial = setting.get(this),
    unit = unit,
    step = step,
    formatValue = formatValue,
    defaultValue = setting.default
) { setting.set(this, it) }

/** Typed entry for a slider: out-of-range values are clamped and snapped to [step], never rejected. */
private fun SettingsActivity.promptNumber(
    title: String,
    min: Int,
    max: Int,
    step: Int,
    unit: String,
    current: Int,
    defaultValue: Int?,
    onPick: (Int) -> Unit
) {
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or (if (min < 0) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setText(current.toString())
        selectAll()
        hint = "$min\u2013$max"
    }
    val box = verticalBody().apply {
        setPadding(dp(22), dp(8), dp(22), 0)
        addView(input)
        addView(subsectionSubtitle(
            if (step > 1) getString(R.string.value_range_steps, min, max, unit, step)
            else getString(R.string.value_range, min, max, unit)
        ))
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

    val builder = AlertDialog.Builder(this)
        .setTitle(title)
        .setView(box)
        .setPositiveButton(getString(R.string.set), null)
        .setNegativeButton(getString(R.string.cancel), null)
    if (defaultValue != null) {
        builder.setNeutralButton(getString(R.string.default_value, defaultValue)) { _, _ -> onPick(defaultValue) }
    }
    val dialog = builder.create()
    input.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_DONE) {
            if (commit()) dialog.dismiss()
            true
        } else {
            false
        }
    }
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    SettingsTheme.styleDialog(dialog)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (commit()) dialog.dismiss() }
    input.requestFocus()
}

private fun SettingsActivity.createStepButton(symbol: String, onClick: () -> Unit): Button =
    Button(this).apply {
        text = symbol
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        background = rippleBackground(18, uiColor(R.color.key_action_bg))
        stateListAnimator = null
        setPadding(0, 0, 0, 0)
        minimumWidth = 0
        minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        setOnClickListener { onClick() }
    }

/** The nearest value a slider can show: steps count from [min], and [max] is in reach even between two of them. */
internal fun snapToStep(typed: Int, min: Int, max: Int, step: Int): Int =
    (min + Math.round((typed.coerceIn(min, max) - min) / step.toFloat()) * step).coerceIn(min, max)
