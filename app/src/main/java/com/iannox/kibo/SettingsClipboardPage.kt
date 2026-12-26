package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createClipboardCard(): View = lockableCard(
    title = R.string.page_clipboard,
    icon = R.drawable.ic_tb_clipboard,
    summary = R.string.page_clipboard_summary,
    body = column {
        addGroup(switchRow(R.string.clipboard_suggestion, R.string.clipboard_suggestion_desc, KiboPrefs.CLIPBOARD_SUGGESTION))
        addGroup(switchRow(R.string.clipboard_pieces, R.string.clipboard_pieces_desc, KiboPrefs.CLIPBOARD_PIECES))
        addGroup(sliderRow(
            R.string.clipboard_history_limit, R.string.clipboard_history_limit_desc,
            KiboPrefs.CLIPBOARD_MAX_ITEMS, getString(R.string.items)
        ))
        addGroup(sliderRow(R.string.auto_delete_timer, R.string.auto_delete_timer_desc, KiboPrefs.CLIPBOARD_TTL_MINUTES, "min"))
        addGroup(sliderRow(
            R.string.pinned_items_auto_delete, R.string.pinned_items_auto_delete_desc,
            KiboPrefs.CLIPBOARD_PINNED_TTL_MINUTES, "min", step = 15, display = ::durationLabel
        ))
    },
    group = KiboPrefs.SettingsGroup.CLIPBOARD
)

private fun durationLabel(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}
