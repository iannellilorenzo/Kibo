package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createClipboardCard(): View {
    val clipboardBody = verticalBody()
    clipboardBody.addView(createBoolSettingSwitch(
        title = getString(R.string.clipboard_suggestion),
        subtitle = getString(R.string.clipboard_suggestion_desc),
        setting = KiboPrefs.CLIPBOARD_SUGGESTION
    ))
    clipboardBody.addView(divider())
    clipboardBody.addView(createIntSettingSlider(
        title = getString(R.string.clipboard_history_limit),
        subtitle = getString(R.string.clipboard_history_limit_desc),
        setting = KiboPrefs.CLIPBOARD_MAX_ITEMS,
        unit = getString(R.string.items)
    ))
    clipboardBody.addView(divider())
    clipboardBody.addView(createIntSettingSlider(
        title = getString(R.string.auto_delete_timer),
        subtitle = getString(R.string.auto_delete_timer_desc),
        setting = KiboPrefs.CLIPBOARD_TTL_MINUTES,
        unit = "min"
    ))
    clipboardBody.addView(divider())
    clipboardBody.addView(createIntSettingSlider(
        title = getString(R.string.pinned_items_auto_delete),
        subtitle = getString(R.string.pinned_items_auto_delete_desc),
        setting = KiboPrefs.CLIPBOARD_PINNED_TTL_MINUTES,
        unit = "min",
        step = 15,
        formatValue = { mins -> formatDurationMinutes(mins) }
    ))

    return createLockableGroupCard(
        title = R.string.page_clipboard,
        icon = R.drawable.ic_tb_clipboard,
        summary = R.string.page_clipboard_summary,
        body = clipboardBody,
        group = KiboPrefs.SettingsGroup.CLIPBOARD
    )
}

private fun SettingsActivity.formatDurationMinutes(minutes: Int): String =
    when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
