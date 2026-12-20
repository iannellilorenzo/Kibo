package com.iannox.kibo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.iannox.kibo.SettingsActivity.Companion.DIVIDER_TAG
import com.iannox.kibo.SettingsActivity.Companion.PRESET_SWATCH_COLORS

internal fun SettingsActivity.verticalBody() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

internal fun Context.iconButton(icon: Int, label: String, onClick: () -> Unit) = ImageView(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
    scaleType = ImageView.ScaleType.CENTER
    background = rippleBackground(22)
    contentDescription = label
    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
    setOnClickListener { onClick() }
}

/** A row of a list drawn as one rounded group: round outer corners, nearly square inner ones. */
internal fun Context.pillButton(label: String, bg: Int, fg: Int, onClick: () -> Unit) = Button(this).apply {
    text = label
    isAllCaps = false
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    typeface = Typeface.DEFAULT_BOLD
    setTextColor(fg)
    background = rippleBackground(18, bg)
    stateListAnimator = null
    minimumWidth = 0
    minimumHeight = 0
    setPadding(dp(14), dp(8), dp(14), dp(8))
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )
    setOnClickListener { onClick() }
}

internal fun SettingsActivity.groupedRow(position: Int, count: Int) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    background = roundedBox(
        uiColor(R.color.kb_background),
        if (position == 0) 18 else 4,
        if (position == count - 1) 18 else 4
    )
    setPadding(dp(16), dp(6), dp(4), dp(6))
    minimumHeight = dp(56)
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(2) }
}

internal fun SettingsActivity.emptyListLabel(label: String) = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    setTextColor(uiColor(R.color.key_text))
    alpha = 0.6f
    setPadding(0, dp(4), 0, dp(8))
}

internal fun SettingsActivity.cardTitle(label: String) = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    setTextColor(uiColor(R.color.key_text))
    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
}

internal fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

internal fun Context.rippleBackground(
    radiusDp: Int,
    fill: Int = Color.TRANSPARENT,
    bottomRadiusDp: Int = radiusDp
): RippleDrawable = RippleDrawable(
    ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x1F)),
    roundedBox(fill, radiusDp, bottomRadiusDp),
    roundedBox(Color.WHITE, radiusDp, bottomRadiusDp)
)

internal fun SettingsActivity.setViewTreeEnabled(view: View, enabled: Boolean) {
    view.isEnabled = enabled
    if (view is ViewGroup) {
        view.alpha = if (enabled) 1f else 0.45f
        for (i in 0 until view.childCount) {
            setViewTreeEnabled(view.getChildAt(i), enabled)
        }
    }
}

internal fun View.findSwitch(): CompoundButton? = when (this) {
    is CompoundButton -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findSwitch() }
    else -> null
}

internal fun SettingsActivity.subsectionTitle(label: String): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    typeface = mediumFont
    setTextColor(uiColor(R.color.key_text))
}

internal fun SettingsActivity.subsectionSubtitle(label: String): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
    setTextColor(uiColor(R.color.key_text))
    alpha = 0.7f
    setPadding(0, dp(2), 0, dp(8))
}

internal fun SettingsActivity.createSegmentedSelector(
    options: List<Pair<Int, String>>,
    current: () -> Int,
    onSelect: (Int) -> Unit
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = roundedBox(uiColor(R.color.key_action_bg), 22)
        setPadding(dp(3), dp(3), dp(3), dp(3))
    }
    val buttons = ArrayList<TextView>(options.size)

    fun refresh() {
        val selected = current()
        for (i in options.indices) {
            val active = options[i].first == selected
            buttons[i].setTextColor(uiColor(if (active) R.color.key_enter_text else R.color.key_text))
            buttons[i].background = if (active) roundedBox(uiColor(R.color.key_enter_bg), 20) else null
        }
    }

    for ((value, label) in options) {
        val btn = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                onSelect(value)
                refresh()
            }
        }
        buttons.add(btn)
        row.addView(btn)
    }
    refresh()
    return row
}

internal fun SettingsActivity.createColorSwatchRow(
    dialogTitle: String,
    current: () -> Int,
    presets: IntArray = PRESET_SWATCH_COLORS,
    onPick: (Int) -> Unit
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val swatchViews = ArrayList<View>(presets.size)

    fun refresh() {
        val selected = current()
        for (i in presets.indices) {
            val c = presets[i]
            swatchViews[i].background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                if (c == selected) {
                    setStroke(dp(3), uiColor(R.color.key_text))
                } else {
                    setStroke(dp(1), uiColor(R.color.key_bg))
                }
            }
        }
    }

    // Swatches share what the Custom button leaves, so large fonts never squeeze the button.
    for (colorVal in presets) {
        val swatch = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(30), dp(30))
            setOnClickListener {
                onPick(colorVal)
                refresh()
            }
        }
        swatchViews.add(swatch)
        row.addView(FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(swatch)
        })
    }

    row.addView(Button(this).apply {
        text = getString(R.string.custom)
        contentDescription = getString(R.string.pick_any_color, dialogTitle)
        isAllCaps = false
        isSingleLine = true
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = mediumFont
        setTextColor(uiColor(R.color.key_text))
        background = rippleBackground(16, uiColor(R.color.key_action_bg))
        stateListAnimator = null
        minWidth = 0
        minHeight = 0
        minimumWidth = 0
        minimumHeight = 0
        setPadding(dp(12), dp(8), dp(14), dp(8))
        // A color wheel dot marks it as the way to any color, beyond the presets.
        setCompoundDrawablesRelativeWithIntrinsicBounds(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.SWEEP_GRADIENT
            colors = IntArray(7) { android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 0.85f, 1f)) }
            setSize(dp(16), dp(16))
        }, null, null, null)
        compoundDrawablePadding = dp(6)
        setOnClickListener {
            val picker = ColorPickerView(this@createColorSwatchRow, current(), KiboPrefs.getRecentColors(this@createColorSwatchRow))
            android.app.AlertDialog.Builder(this@createColorSwatchRow)
                .setTitle(dialogTitle)
                .setView(ScrollView(this@createColorSwatchRow).apply { addView(picker) })
                .setPositiveButton(getString(R.string.apply)) { _, _ ->
                    onPick(picker.color)
                    KiboPrefs.addRecentColor(this@createColorSwatchRow, picker.color)
                    refresh()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .showStyled()
        }
    })
    refresh()
    return row
}

internal fun SettingsActivity.divider(): View = View(this).apply {
    tag = DIVIDER_TAG
    setBackgroundColor(uiColor(R.color.key_text))
    alpha = 0.08f
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        dp(1)
    ).apply {
        topMargin = dp(12)
        bottomMargin = dp(12)
    }
}

internal fun SettingsActivity.createActionButton(label: String, onClick: () -> Unit): Button =
    Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_enter_text))
        background = rippleBackground(24, uiColor(R.color.key_enter_bg))
        stateListAnimator = null
        // Grows for a label that needs a second line, in a longer language or a larger font.
        minimumHeight = dp(48)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(10)
        }
        setOnClickListener { onClick() }
    }

internal fun SettingsActivity.createSwitchRow(
    title: String,
    subtitle: String,
    initialValue: Boolean,
    onToggle: (Boolean) -> Unit
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    val labels = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(12)
        }
    }

    labels.addView(TextView(this).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = mediumFont
        setTextColor(uiColor(R.color.key_text))
    })

    labels.addView(TextView(this).apply {
        text = subtitle
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, 0)
    })

    val toggle = materialSwitch(initialValue, onToggle)

    row.addView(labels)
    row.addView(toggle)
    row.background = rippleBackground(14)
    row.setPadding(0, dp(6), 0, dp(6))
    row.setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
    return row
}

internal fun SettingsActivity.materialSwitch(checked: Boolean, onToggle: (Boolean) -> Unit): MaterialSwitch {
    val onSurface = uiColor(R.color.key_text)
    return MaterialSwitch(
        this,
        accent = uiColor(R.color.key_enter_bg),
        onAccent = uiColor(R.color.key_enter_text),
        outline = withAlpha(onSurface, 0x99),
        offTrack = withAlpha(onSurface, 0x14)
    ).apply {
        isChecked = checked
        setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
    }
}

internal fun SettingsActivity.createPrecisionSliderRow(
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

    val wrapper = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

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
            if (fromUser) {
                val v = (min + progress * step).coerceIn(min, max)
                if (v != current) {
                    current = v
                    valueText.text = display(current)
                    onValueChanged(current)
                }
            }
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

/** A switch bound to [setting]; [onToggle] runs once the new value is stored. */
internal fun SettingsActivity.createBoolSettingSwitch(
    title: String,
    subtitle: String,
    setting: KiboPrefs.BoolSetting,
    onToggle: (Boolean) -> Unit = {}
) = createSwitchRow(title, subtitle, setting.get(this)) { checked ->
    setting.set(this, checked)
    onToggle(checked)
}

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
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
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
        val snapped = (min + Math.round((typed.coerceIn(min, max) - min) / step.toFloat()) * step).coerceIn(min, max)
        if (snapped != typed) {
            showNotice(
                if (step > 1) getString(R.string.value_snapped_steps, snapped, unit, min, max, step)
                else getString(R.string.value_snapped, snapped, unit, min, max)
            )
        }
        onPick(snapped)
        return true
    }

    val builder = android.app.AlertDialog.Builder(this)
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
    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (commit()) dialog.dismiss() }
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

internal fun Context.roundedBox(color: Int, radiusDp: Int, bottomRadiusDp: Int = radiusDp): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        val top = dp(radiusDp).toFloat()
        val bottom = dp(bottomRadiusDp).toFloat()
        cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        setColor(color)
    }
