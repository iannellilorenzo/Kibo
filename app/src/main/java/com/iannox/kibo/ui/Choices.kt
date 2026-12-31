package com.iannox.kibo.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.prefs.IntValue

/** Paints one choice among several: the accent on the picked one, [idle] or nothing on the others. */
internal fun TextView.paintChoice(picked: Boolean, radiusDp: Int, idle: Int? = R.color.key_action_bg) {
    val fill = if (picked) R.color.key_enter_bg else idle
    isSelected = picked
    setTextColor(context.uiColor(if (picked) R.color.key_enter_text else R.color.key_text))
    background = fill?.let { context.roundedBox(context.uiColor(it), radiusDp) }
}

/** Separate buttons of equal width, one of them picked; [onPick] only hears of a change. */
internal fun <T> Context.choiceButtons(
    options: List<Pair<T, String>>,
    initial: T,
    radiusDp: Int,
    gapDp: Int = 6,
    heightDp: Int = 38,
    onPick: (T) -> Unit
): LinearLayout {
    var picked = initial
    // Labels shrunk to different sizes would push their buttons up and down.
    val bar = LinearLayout(this).apply { isBaselineAligned = false }
    fun repaint() {
        for ((i, option) in options.withIndex()) (bar.getChildAt(i) as TextView).paintChoice(option.first == picked, radiusDp)
    }
    for ((i, option) in options.withIndex()) {
        val (value, label) = option
        bar.addView(textButton(label, 13f) {
            if (picked != value) {
                picked = value
                repaint()
                onPick(value)
            }
        }.apply {
            shrinkToFit()
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = stretched(dp(heightDp)).apply { if (i > 0) marginStart = dp(gapDp) }
        })
    }
    repaint()
    return bar
}

/** One of many choices, for [evenRows]. */
internal fun Context.choiceButton(name: String, picked: Boolean, font: Typeface? = MEDIUM_FONT, onClick: () -> Unit) =
    textView(name, 13f, font) {
        gravity = Gravity.CENTER
        shrinkToFit(lines = if (' ' in name) 2 else 1)
        setPadding(dp(6), 0, dp(6), 0)
        paintChoice(picked, radiusDp = 20)
        setOnClickListener { onClick() }
    }

internal val PRESET_SWATCH_COLORS = intArrayOf(
    0xFF4F8EF7.toInt(), // Cobalt Blue
    0xFF10B981.toInt(), // Emerald
    0xFFF59E0B.toInt(), // Amber
    0xFFEF4444.toInt(), // Coral Red
    0xFFA855F7.toInt(), // Violet
    0xFFEC4899.toInt(), // Rose
    0xFF06B6D4.toInt()  // Cyan
)

/** The [presets] for a color [setting], after 0 if the theme may choose, and a button that opens the full picker. */
internal fun Context.colorSwatches(
    dialogTitle: Int,
    setting: IntValue,
    presets: IntArray = PRESET_SWATCH_COLORS,
    orAsTheme: Boolean = false
): LinearLayout {
    val colors = if (orAsTheme) intArrayOf(0) + presets else presets
    val swatches = colors.map { View(this) }
    if (orAsTheme) with(swatches[0]) {
        contentDescription = getString(R.string.color_as_theme)
        foreground = InsetDrawable(getDrawable(R.drawable.ic_set_palette)?.mutate()?.apply { setTint(uiColor(R.color.key_text)) }, dp(6))
    }

    fun repaint() {
        val picked = setting.get(this)
        for ((swatch, color) in swatches.zip(colors.asIterable())) {
            swatch.background = oval(if (color == 0) uiColor(R.color.key_action_bg) else color).apply {
                if (color == picked) setStroke(dp(3), uiColor(R.color.key_text))
                else setStroke(dp(1), uiColor(R.color.key_bg))
            }
        }
    }

    fun pick(color: Int) {
        setting.set(this, color)
        repaint()
    }

    repaint()
    return row {
        // Swatches share what the Custom button leaves, so large fonts never squeeze the button.
        for ((swatch, color) in swatches.zip(colors.asIterable())) {
            swatch.setOnClickListener { pick(color) }
            addView(FrameLayout(context).apply {
                layoutParams = stretched()
                addView(swatch, FrameLayout.LayoutParams(dp(26), dp(26)))
            })
        }
        addView(smallButton(getString(R.string.custom)) { pickColor(dialogTitle, setting.get(context), ::pick) }.apply {
            contentDescription = getString(R.string.pick_any_color, getString(dialogTitle))
            setPadding(dp(12), dp(8), dp(14), dp(8))
            setCompoundDrawablesRelativeWithIntrinsicBounds(colorWheel(dp(16)), null, null, null)
            compoundDrawablePadding = dp(6)
        })
    }
}

internal fun Context.pickColor(title: Int, current: Int, onPick: (Int) -> Unit) {
    val picker = ColorPickerView(this, current, ScreenSettings.getRecentColors(this))
    AlertDialog.Builder(this)
        .setTitle(getString(title))
        .setView(ScrollView(this).apply { addView(picker) })
        .setPositiveButton(getString(R.string.apply)) { _, _ ->
            onPick(picker.color)
            ScreenSettings.addRecentColor(this, picker.color)
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

/** Marks the button that leads to any color, beyond the presets. */
private fun colorWheel(size: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    gradientType = GradientDrawable.SWEEP_GRADIENT
    colors = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 0.85f, 1f)) }
    setSize(size, size)
}

/** A choice that is on or off by itself. */
internal class ToggleChip(
    context: Context,
    label: String,
    description: String,
    private val isOn: () -> Boolean,
    toggle: () -> Unit
) : TextView(context) {
    init {
        text = label
        gravity = Gravity.CENTER
        textSize = 17f
        typeface = MEDIUM_FONT
        contentDescription = description
        setPadding(0, dp(10), 0, dp(10))
        render()
        setOnClickListener {
            toggle()
            render()
        }
    }

    private fun render() {
        val on = isOn()
        isSelected = on
        setTextColor(context.uiColor(if (on) R.color.key_enter_text else R.color.key_text))
        background = context.rippleBackground(16, context.uiColor(if (on) R.color.key_enter_bg else R.color.kb_background))
    }
}

/** Up to [perRow] chips side by side; a shorter row shares its width among the ones it has. */
internal fun Context.chipRow(chips: List<ToggleChip>, perRow: Int) = LinearLayout(this).apply {
    layoutParams = fullWidth().apply { topMargin = dp(6) }
    for ((i, chip) in chips.withIndex()) {
        addView(chip, stretched().apply { if (i < perRow - 1) marginEnd = dp(6) })
    }
}
