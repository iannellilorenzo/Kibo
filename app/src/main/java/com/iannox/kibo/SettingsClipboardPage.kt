package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createClipboardCard(): View {
    val clipboardBody = verticalBody()
    clipboardBody.addView(createIntSettingSlider(
        title = "Clipboard history limit",
        subtitle = "Maximum number of saved items (oldest unpinned are removed first)",
        setting = KiboPrefs.CLIPBOARD_MAX_ITEMS,
        unit = "items"
    ))
    clipboardBody.addView(divider())
    clipboardBody.addView(createIntSettingSlider(
        title = "Auto-delete timer",
        subtitle = "Unpinned copied items are permanently destroyed after this time",
        setting = KiboPrefs.CLIPBOARD_TTL_MINUTES,
        unit = "min"
    ))
    clipboardBody.addView(divider())
    clipboardBody.addView(createIntSettingSlider(
        title = "Pinned items auto-delete",
        subtitle = "Pinned items are also permanently destroyed after this duration",
        setting = KiboPrefs.CLIPBOARD_PINNED_TTL_MINUTES,
        unit = "min",
        step = 15,
        formatValue = { mins -> formatDurationMinutes(mins) }
    ))

    return createLockableGroupCard(
        groupTitle = "Clipboard",
        icon = R.drawable.ic_tb_clipboard,
        summary = "History size and auto-delete",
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
