package com.iannox.kibo.settings

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.prefs.Setting
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.PRESET_SWATCH_COLORS
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.paintChoice
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor

/** One pill split among the values of [setting], which [title] is the name of; [onPick] runs once another one is stored. */
internal fun SettingsActivity.segmentedSelector(
    title: Int,
    setting: IntSetting,
    options: List<Pair<Int, String>>,
    onPick: () -> Unit = {}
): LinearLayout {
    val bar = LinearLayout(this).apply {
        background = roundedBox(uiColor(R.color.key_action_bg), 22, isSunken = true)
        setPadding(dp(3), dp(3), dp(3), dp(3))
    }
    fun repaint() {
        val picked = setting.get(this)
        for ((i, option) in options.withIndex()) {
            (bar.getChildAt(i) as TextView).paintChoice(option.first == picked, radiusDp = 20, idle = null)
        }
    }
    fun pick(value: Int) {
        if (value == setting.get(this)) return
        setting.set(this, value)
        repaint()
        onPick()
    }
    for ((value, label) in options) {
        bar.addView(textView(label, 13f, Typeface.DEFAULT_BOLD) {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(8))
            // As tall as the one whose label takes a second line.
            layoutParams = stretched(MATCH)
            setOnClickListener { pick(value) }
        })
    }
    repaint()
    val names = options.toMap()
    changeables.add(setting, getString(title), show = { names[it] ?: "$it" }, pick = ::pick)
    return bar
}

/** A titled [segmentedSelector], of values and the strings that name them. */
internal fun SettingsActivity.choiceSection(
    title: Int,
    subtitle: Int,
    setting: IntSetting,
    vararg options: Pair<Int, Int>,
    topDp: Int = 8,
    onPick: () -> Unit = {}
) = titledSection(
    title, subtitle,
    segmentedSelector(title, setting, options.map { (value, name) -> value to getString(name) }, onPick),
    topDp = topDp,
    bottomDp = 6
)

/** [choiceButtons] among the values of [setting], which [title] is the name of. */
internal fun <T> SettingsActivity.settingButtons(title: Int, setting: Setting<T>, options: List<Pair<T, String>>): View {
    val names = options.toMap()
    return boundTo(setting, title, { names[it].orEmpty() }) {
        choiceButtons(options, initial = setting.get(this), radiusDp = 10, gapDp = 8) { setting.set(this, it) }
    }
}

/** [colorSwatches] for [setting], which [title] is the name of. */
internal fun SettingsActivity.settingSwatches(
    title: Int, dialogTitle: Int, setting: IntSetting, presets: IntArray = PRESET_SWATCH_COLORS, orAsTheme: Boolean = false
): View {
    fun name(color: Int) = if (orAsTheme && color == 0) getString(R.string.color_as_theme) else "#%06X".format(color and 0xFFFFFF)
    return boundTo(setting, title, ::name) { colorSwatches(dialogTitle, setting, presets, orAsTheme) }
}
