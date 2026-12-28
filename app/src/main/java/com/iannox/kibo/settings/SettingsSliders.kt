package com.iannox.kibo.settings

import android.app.AlertDialog
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import com.iannox.kibo.KiboPrefs.IntValue
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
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
): LinearLayout = slider(title, subtitle, setting, step, display) { current, update ->
    promptNumber(getString(title), setting, step, unit, current, update)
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
    ScreenTheme.styleDialog(dialog)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (commit()) dialog.dismiss() }
    input.requestFocus()
}
