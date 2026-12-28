package com.iannox.kibo.settings

import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.divider
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.stretched

// The rows of the settings pages: each follows a setting, and is read again whenever one changes.

/** Adds [rows] to a page as one group, with a line between it and what is above. */
internal fun LinearLayout.addGroup(vararg rows: View) {
    if (childCount > 0) addView(context.divider())
    rows.forEach(::addView)
}

/** A switch bound to [setting]; [onToggle] runs once the new value is stored. */
internal fun SettingsActivity.switchRow(
    title: Int,
    subtitle: String,
    setting: KiboPrefs.BoolSetting,
    onToggle: (Boolean) -> Unit = {}
): LinearLayout {
    val toggle = materialSwitch(setting.get(this)) { checked ->
        if (checked != setting.get(this)) setting.set(this, checked)
        onToggle(checked)
    }
    settingRowRefreshers += { toggle.isChecked = setting.get(this) }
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
    setting: KiboPrefs.BoolSetting,
    onToggle: (Boolean) -> Unit = {}
) = switchRow(title, getString(subtitle), setting, onToggle)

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
