package com.iannox.kibo.settings

import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.editClipFolder
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.choiceSection
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.segmentedSelector
import com.iannox.kibo.ui.titledChoice
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor

internal fun SettingsActivity.createClipboardCard(): View {
    val rows = DependentRows()
    val body = column {
        addGroup(switchRow(R.string.clipboard_suggestion, R.string.clipboard_suggestion_desc, KiboPrefs.CLIPBOARD_SUGGESTION))
        addGroup(switchRow(R.string.clipboard_pieces, R.string.clipboard_pieces_desc, KiboPrefs.CLIPBOARD_PIECES))
        addGroup(switchRow(R.string.clipboard_codes, R.string.clipboard_codes_desc, KiboPrefs.CLIPBOARD_CODES))
        addGroup(switchRow(R.string.clean_links, R.string.clean_links_desc, KiboPrefs.CLEAN_LINKS))
        addGroup(switchRow(R.string.clip_actions, R.string.clip_actions_desc, KiboPrefs.CLIP_ACTIONS))
        addGroup(
            choiceSection(
                R.string.clip_events, R.string.clip_events_desc, KiboPrefs.CLIP_EVENTS,
                KiboPrefs.EVENTS_NEVER to R.string.clip_events_off,
                KiboPrefs.EVENTS_WHEN_HELD to R.string.clip_events_menu,
                KiboPrefs.EVENTS_IN_BAR to R.string.clip_events_bar,
                topDp = 0,
                onPick = rows::refresh
            ),
            rows.add(titledSection(R.string.clip_event_length, R.string.clip_event_length_desc, segmentedSelector(
                KiboPrefs.CLIP_EVENT_MINUTES, listOf(30, 60, 120).map { it to durationLabel(it) }
            ), bottomDp = 6)) { KiboPrefs.CLIP_EVENTS.get(context) != KiboPrefs.EVENTS_NEVER }
        )
        addGroup(
            switchRow(R.string.clip_edits, R.string.clip_edits_desc, KiboPrefs.CLIP_EDIT) { rows.refresh() },
            rows.add(switchRow(R.string.clip_edits_keep, R.string.clip_edits_keep_desc, KiboPrefs.CLIP_EDIT_KEEP)) { KiboPrefs.CLIP_EDIT.get(context) }
        )
        addGroup(titledSection(R.string.clip_folders, R.string.clip_folders_desc, createClipFolders(), topDp = 0))
        addGroup(titledChoice(R.string.clip_joint, R.string.clip_joint_desc, choiceButtons(
            listOf(0 to getString(R.string.clip_joint_line), 1 to getString(R.string.clip_joint_space), 2 to getString(R.string.clip_joint_comma)),
            initial = KiboPrefs.CLIPBOARD_JOINT.get(this@createClipboardCard),
            radiusDp = 10,
            gapDp = 8
        ) { KiboPrefs.CLIPBOARD_JOINT.set(this@createClipboardCard, it) }))
        addGroup(sliderRow(
            R.string.clipboard_history_limit, R.string.clipboard_history_limit_desc,
            KiboPrefs.CLIPBOARD_MAX_ITEMS, getString(R.string.items)
        ))
        addGroup(sliderRow(R.string.auto_delete_timer, R.string.auto_delete_timer_desc, KiboPrefs.CLIPBOARD_TTL_MINUTES, "min"))
        addGroup(sliderRow(
            R.string.pinned_items_auto_delete, R.string.pinned_items_auto_delete_desc,
            KiboPrefs.CLIPBOARD_PINNED_TTL_MINUTES, "min", step = 15, display = ::durationLabel
        ))
    }
    return lockableCard(
        title = R.string.page_clipboard,
        icon = R.drawable.ic_tb_clipboard,
        summary = R.string.page_clipboard_summary,
        body = body,
        group = KiboPrefs.SettingsGroup.CLIPBOARD,
        refreshRows = rows::refresh
    )
}

/** The clipboard panel changes them too, while this page is out of sight. */
private fun SettingsActivity.createClipFolders(): LinearLayout {
    val rows = column()
    fun fill() {
        rows.removeAllViews()
        val folders = ClipFolders.all(this).map { folder ->
            val name = if (folder.keepsForever) "${folder.name} ∞" else folder.name
            choiceButton(name, picked = false, font = Typeface.DEFAULT_BOLD) { editClipFolder(folder, onClose = ::fill) }.apply {
                background = roundedBox(uiColor(R.color.key_action_bg), 14).apply { setStroke(dp(2), folder.color) }
            }
        }
        evenRows(folders + choiceButton(getString(R.string.clip_folder_new), picked = false) { editClipFolder(null, onClose = ::fill) }, perRow = 2)
            .forEach(rows::addView)
    }
    fill()
    settingRowRefreshers += ::fill
    return rows
}

private fun durationLabel(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}
