package com.iannox.kibo

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.SettingsActivity.Companion.PRESET_SWATCH_COLORS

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

    fun pickCustomColor() {
        val picker = ColorPickerView(this, current(), KiboPrefs.getRecentColors(this))
        AlertDialog.Builder(this)
            .setTitle(dialogTitle)
            .setView(ScrollView(this).apply { addView(picker) })
            .setPositiveButton(getString(R.string.apply)) { _, _ ->
                onPick(picker.color)
                KiboPrefs.addRecentColor(this, picker.color)
                refresh()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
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
            colors = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 0.85f, 1f)) }
            setSize(dp(16), dp(16))
        }, null, null, null)
        compoundDrawablePadding = dp(6)
        setOnClickListener { pickCustomColor() }
    })
    refresh()
    return row
}
