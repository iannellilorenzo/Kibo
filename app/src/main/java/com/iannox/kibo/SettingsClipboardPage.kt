package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createClipboardCard(): View {
    val clipboardBody = verticalBody()
    clipboardBody.addView(createPrecisionSliderRow(
        title = "Clipboard history limit",
        subtitle = "Maximum number of saved items (oldest unpinned are removed first)",
        min = KiboPrefs.MIN_CLIPBOARD_ITEMS,
        max = KiboPrefs.MAX_CLIPBOARD_ITEMS,
        initial = KiboPrefs.CLIPBOARD_MAX_ITEMS.get(this),
        unit = "items"
    ) { maxItems ->
        KiboPrefs.CLIPBOARD_MAX_ITEMS.set(this, maxItems)
    })
    clipboardBody.addView(divider())
    clipboardBody.addView(createPrecisionSliderRow(
        title = "Auto-delete timer",
        subtitle = "Unpinned copied items are permanently destroyed after this time",
        min = KiboPrefs.MIN_CLIPBOARD_TTL_MIN,
        max = KiboPrefs.MAX_CLIPBOARD_TTL_MIN,
        initial = KiboPrefs.CLIPBOARD_TTL_MINUTES.get(this),
        unit = "min"
    ) { minutes ->
        KiboPrefs.CLIPBOARD_TTL_MINUTES.set(this, minutes)
    })
    clipboardBody.addView(divider())
    clipboardBody.addView(createPrecisionSliderRow(
        title = "Pinned items auto-delete",
        subtitle = "Pinned items are also permanently destroyed after this duration",
        min = KiboPrefs.MIN_CLIPBOARD_PINNED_TTL_MIN,
        max = KiboPrefs.MAX_CLIPBOARD_PINNED_TTL_MIN,
        initial = KiboPrefs.CLIPBOARD_PINNED_TTL_MINUTES.get(this),
        unit = "min",
        step = 15,
        formatValue = { mins -> formatDurationMinutes(mins) }
    ) { minutes ->
        KiboPrefs.CLIPBOARD_PINNED_TTL_MINUTES.set(this, minutes)
    })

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
