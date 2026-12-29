package com.iannox.kibo.settings

import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.BoolSetting
import com.iannox.kibo.ui.HEADING_TAG
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.divider
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.sectionHeading
import com.iannox.kibo.ui.stretched

// The rows of the settings pages: each follows a setting, and is read again whenever one changes.

/** Starts a part of a page, with its name. */
internal fun LinearLayout.addHeading(title: Int) = addView(context.sectionHeading(context.getString(title), isFirst = childCount == 0))

/** Adds [rows] to a page as one group, with a line between it and the one above. */
internal fun LinearLayout.addGroup(vararg rows: View) {
    if (childCount > 0 && getChildAt(childCount - 1).tag != HEADING_TAG) addView(context.divider())
    rows.forEach(::addView)
}

/** Adds what [fill] adds, behind a [MoreRow] unless the user wants all in sight. */
internal fun LinearLayout.addMore(fill: LinearLayout.() -> Unit) {
    val filled = context.column(fill)
    val rows = (0 until filled.childCount).map(filled::getChildAt)
    filled.removeAllViews()
    if (!ScreenSettings.BRIEF_PAGES.get(context)) return addGroup(*rows.toTypedArray())
    addGroup(MoreRow(context, rows))
    rows.forEach(::addView)
}

internal fun SettingsActivity.onOrOff(on: Boolean): String = getString(if (on) R.string.setting_on else R.string.setting_off)

/** A switch bound to [setting]; [onToggle] runs once the new value is stored. */
internal fun SettingsActivity.switchRow(
    title: Int,
    subtitle: String,
    setting: BoolSetting,
    store: (Boolean) -> Unit = { setting.set(this, it) },
    onToggle: (Boolean) -> Unit = {}
): LinearLayout {
    val toggle = materialSwitch(setting.get(this)) { checked ->
        if (checked != setting.get(this)) store(checked)
        onToggle(checked)
    }
    settingRowRefreshers += { toggle.isChecked = setting.get(this) }
    changeables.add(setting, getString(title), ::onOrOff) { toggle.isChecked = it }
    return row {
        background = rippleBackground(14)
        setPadding(0, dp(6), 0, dp(6))
        addView(column {
            layoutParams = stretched().apply { marginEnd = dp(12) }
            addView(rowTitle(getString(title)))
            addView(rowSubtitle(subtitle))
        })
        addView(toggle)
        setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
    }
}

internal fun SettingsActivity.switchRow(
    title: Int,
    subtitle: Int,
    setting: BoolSetting,
    onToggle: (Boolean) -> Unit = {}
) = switchRow(title, getString(subtitle), setting, onToggle = onToggle)

/** A row that opens a dialog; [subtitle] is read again whenever a setting changes. */
internal fun SettingsActivity.tapRow(title: Int, subtitle: () -> String, onClick: () -> Unit): LinearLayout {
    val summary = rowSubtitle(subtitle())
    settingRowRefreshers += { summary.text = subtitle() }
    return column {
        background = rippleBackground(14)
        setPadding(0, dp(6), 0, dp(6))
        addView(rowTitle(getString(title)))
        addView(summary)
        setOnClickListener { onClick() }
    }
}
