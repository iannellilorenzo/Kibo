package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.prefs.IntValue
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.slider
import com.iannox.kibo.ui.snapToStep
import com.iannox.kibo.ui.subsectionSubtitle

/** A slider bound to [setting], with a button on each side for one [step] and its value to tap and type. */
internal fun SettingsActivity.sliderRow(
    title: Int,
    subtitle: Int,
    setting: IntValue,
    unit: String,
    step: Int = 1,
    display: (Int) -> String = { "$it $unit" }
): LinearLayout {
    // A number of a theme's own is part of what the theme is, not a setting.
    if (setting is IntSetting) changeables.add(setting, getString(title), display) { setting.set(this, it) }
    return slider(title, subtitle, setting, step, display, follow = { settingRowRefreshers += it }) { current, update ->
        NumberPrompt(this, setting, step, unit, update).show(getString(title), current)
    }
}

/** Typed entry for a slider: out-of-range values are clamped and snapped to [step], never rejected. */
private class NumberPrompt(
    private val page: SettingsActivity,
    private val setting: IntValue,
    private val step: Int,
    private val unit: String,
    private val onPick: (Int) -> Unit
) {
    private val min = setting.min
    private val max = setting.max
    private val input = EditText(page).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or (if (min < 0) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        hint = "$min\u2013$max"
    }

    @SuppressLint("SetTextI18n") // To be read back as a number.
    fun show(title: String, current: Int) {
        input.setText(current.toString())
        input.selectAll()
        val dialog = AlertDialog.Builder(page)
            .setTitle(title)
            .setView(createContent())
            .setPositiveButton(page.getString(R.string.set), null)
            .setNegativeButton(page.getString(R.string.cancel), null)
            .setNeutralButton(page.getString(R.string.default_value, setting.default)) { _, _ -> onPick(setting.default) }
            .create()
        input.setOnEditorActionListener { _, actionId, _ ->
            val done = actionId == EditorInfo.IME_ACTION_DONE
            if (done && commit()) dialog.dismiss()
            done
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        ScreenTheme.styleDialog(dialog)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (commit()) dialog.dismiss() }
        input.requestFocus()
    }

    private fun createContent() = page.column {
        setPadding(page.dp(22), page.dp(8), page.dp(22), 0)
        addView(input)
        addView(page.subsectionSubtitle(
            if (step > 1) page.getString(R.string.value_range_steps, min, max, unit, step)
            else page.getString(R.string.value_range, min, max, unit)
        ))
    }

    /** False keeps the dialog open, with the problem shown on the field itself. */
    private fun commit(): Boolean {
        val typed = input.text?.toString()?.trim()?.toIntOrNull()
        if (typed == null) {
            input.error = page.getString(R.string.enter_a_whole_number)
            return false
        }
        val snapped = snapToStep(typed, min, max, step)
        if (snapped != typed) {
            page.showNotice(
                if (step > 1) page.getString(R.string.value_snapped_steps, snapped, unit, min, max, step)
                else page.getString(R.string.value_snapped, snapped, unit, min, max)
            )
        }
        onPick(snapped)
        return true
    }
}
