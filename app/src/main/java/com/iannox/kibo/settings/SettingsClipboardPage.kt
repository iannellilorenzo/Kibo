package com.iannox.kibo.settings

import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.clipboard.Screenshots
import com.iannox.kibo.clipboard.confirmForever
import com.iannox.kibo.clipboard.editClipFolder
import com.iannox.kibo.pictures.RetouchSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.choiceSection
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.segmentedSelector
import com.iannox.kibo.ui.titledChoice
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor

internal fun SettingsActivity.createClipboardCard(): View {
    val rows = DependentRows()
    val body = column {
        addHeading(R.string.section_copied)
        addClipRows(this, rows)
        addHeading(R.string.section_clip_panel)
        addPanelRows(this)
        addHeading(R.string.section_kept)
        addKeepingRows(this, rows)
    }
    return lockableCard(
        title = R.string.page_clipboard,
        icon = R.drawable.ic_tb_clipboard,
        summary = R.string.page_clipboard_summary,
        body = body,
        group = SettingsGroup.CLIPBOARD,
        refreshRows = rows::refresh
    )
}

/** What is done with what was copied. */
private fun SettingsActivity.addClipRows(page: LinearLayout, rows: DependentRows) = with(page) {
    addGroup(
        switchRow(R.string.clipboard_suggestion, R.string.clipboard_suggestion_desc, ClipboardSettings.CLIPBOARD_SUGGESTION) { rows.refresh() },
        rows.add(switchRow(R.string.clip_keep_from_bar, R.string.clip_keep_from_bar_desc, ClipboardSettings.CLIP_KEEP_FROM_BAR)) {
            ClipboardSettings.CLIPBOARD_SUGGESTION.get(context)
        }
    )
    addGroup(switchRow(R.string.clip_pin_selected, R.string.clip_pin_selected_desc, ClipboardSettings.CLIP_PIN_SELECTED))
    addGroup(
        choiceSection(
            R.string.clip_completion, R.string.clip_completion_desc, ClipboardSettings.CLIP_COMPLETION,
            0 to R.string.clip_completion_never, 2 to R.string.clip_completion_2, 3 to R.string.clip_completion_3, 5 to R.string.clip_completion_5,
            topDp = 0,
            onPick = rows::refresh
        ),
        rows.add(switchRow(R.string.clip_names, R.string.clip_names_desc, ClipboardSettings.CLIP_NAMES)) { ClipboardSettings.CLIP_COMPLETION.get(context) != 0 }
    )
    addGroup(
        switchRow(R.string.clipboard_screenshots, R.string.clipboard_screenshots_desc, ClipboardSettings.CLIPBOARD_SCREENSHOTS) { on ->
            rows.refresh()
            if (on && Screenshots.needAccess(context)) askForPhotos()
        },
        rows.addHidden(choiceButton(getString(R.string.allow_photos), picked = false) { askForPhotos() }.apply {
            layoutParams = fullWidth(dp(44)).apply { topMargin = dp(8) }
        }) { Screenshots.needAccess(context) }
    )
    addMore {
        addGroup(switchRow(R.string.clip_share, R.string.clip_share_desc, ClipboardSettings.CLIP_SHARE))
        addGroup(switchRow(R.string.clipboard_pieces, R.string.clipboard_pieces_desc, ClipboardSettings.CLIPBOARD_PIECES))
        addGroup(switchRow(R.string.clipboard_codes, R.string.clipboard_codes_desc, ClipboardSettings.CLIPBOARD_CODES))
        addGroup(switchRow(R.string.clean_links, R.string.clean_links_desc, ClipboardSettings.CLEAN_LINKS))
        addGroup(switchRow(R.string.clip_actions, R.string.clip_actions_desc, ClipboardSettings.CLIP_ACTIONS))
        addGroup(
            choiceSection(
                R.string.clip_events, R.string.clip_events_desc, ClipboardSettings.CLIP_EVENTS,
                ClipboardSettings.EVENTS_NEVER to R.string.clip_events_off,
                ClipboardSettings.EVENTS_WHEN_HELD to R.string.clip_events_menu,
                ClipboardSettings.EVENTS_IN_BAR to R.string.clip_events_bar,
                topDp = 0,
                onPick = rows::refresh
            ),
            rows.add(titledSection(R.string.clip_event_length, R.string.clip_event_length_desc, segmentedSelector(
                ClipboardSettings.CLIP_EVENT_MINUTES, listOf(30, 60, 120).map { it to durationLabel(it) }
            ), bottomDp = 6)) { ClipboardSettings.CLIP_EVENTS.get(context) != ClipboardSettings.EVENTS_NEVER }
        )
        addGroup(
            switchRow(R.string.clip_edits, R.string.clip_edits_desc, ClipboardSettings.CLIP_EDIT) { rows.refresh() },
            rows.add(switchRow(R.string.clip_edits_keep, R.string.clip_edits_keep_desc, ClipboardSettings.CLIP_EDIT_KEEP)) { ClipboardSettings.CLIP_EDIT.get(context) },
            rows.add(switchRow(R.string.clip_edits_pinned, R.string.clip_edits_pinned_desc, ClipboardSettings.CLIP_EDIT_PINNED)) { ClipboardSettings.CLIP_EDIT.get(context) }
        )
        addGroup(choiceSection(
            R.string.retouch_drafts, R.string.retouch_drafts_desc, RetouchSettings.RETOUCH_DRAFTS,
            RetouchSettings.DRAFTS_NEVER to R.string.retouch_drafts_never,
            RetouchSettings.DRAFTS_WITH_PICTURE to R.string.retouch_drafts_with_picture,
            RetouchSettings.DRAFTS_UNTIL_DONE to R.string.retouch_drafts_until_done,
            topDp = 0
        ))
    }
}

/** How the panel shows them. */
private fun SettingsActivity.addPanelRows(page: LinearLayout) = with(page) {
    addGroup(choiceSection(
        R.string.clip_view, R.string.clip_view_desc, ClipboardSettings.CLIP_VIEW,
        ClipboardSettings.VIEW_GRID to R.string.clip_view_grid,
        ClipboardSettings.VIEW_LIST to R.string.clip_view_list,
        topDp = 0
    ))
    addGroup(choiceSection(
        R.string.clip_opens, R.string.clip_opens_desc, ClipboardSettings.CLIP_OPENS,
        ClipboardSettings.OPENS_RECENT to R.string.clip_opens_recent,
        ClipboardSettings.OPENS_LAST to R.string.clip_opens_last,
        ClipboardSettings.OPENS_FIRST_FOLDER to R.string.clip_opens_first,
        topDp = 0
    ))
    addMore {
        addGroup(switchRow(R.string.clip_copied_first, R.string.clip_copied_first_desc, ClipboardSettings.CLIP_COPIED_FIRST))
        addGroup(switchRow(R.string.clip_drag, R.string.clip_drag_desc, ClipboardSettings.CLIP_DRAG))
    }
}

/** How clips are kept, and for how long. */
private fun SettingsActivity.addKeepingRows(page: LinearLayout, rows: DependentRows) = with(page) {
    addGroup(titledSection(R.string.clip_folders, R.string.clip_folders_desc, createClipFolders(), topDp = 0))
    addGroup(sliderRow(
        R.string.clipboard_history_limit, R.string.clipboard_history_limit_desc,
        ClipboardSettings.CLIPBOARD_MAX_ITEMS, getString(R.string.items)
    ))
    addGroup(sliderRow(R.string.auto_delete_timer, R.string.auto_delete_timer_desc, ClipboardSettings.CLIPBOARD_TTL_MINUTES, "min"))
    addGroup(
        createForeverRow(rows),
        rows.add(sliderRow(
            R.string.pinned_items_auto_delete, R.string.pinned_items_auto_delete_desc,
            ClipboardSettings.CLIPBOARD_PINNED_TTL_MINUTES, "min", step = 15, display = ::durationLabel
        )) { !ClipboardSettings.CLIP_PINNED_FOREVER.get(context) },
        switchRow(R.string.clip_durations, R.string.clip_durations_desc, ClipboardSettings.CLIP_DURATIONS)
    )
    addMore {
        addGroup(choiceSection(
            R.string.clip_undo, R.string.clip_undo_desc, ClipboardSettings.CLIP_UNDO_SECONDS,
            0 to R.string.clip_undo_never, 5 to R.string.clip_undo_5, 10 to R.string.clip_undo_10,
            topDp = 0
        ))
        addGroup(switchRow(R.string.clip_clear_confirm, R.string.clip_clear_confirm_desc, ClipboardSettings.CLIP_CLEAR_CONFIRM))
        addGroup(titledChoice(R.string.clip_joint, R.string.clip_joint_desc, choiceButtons(
            listOf(0 to getString(R.string.clip_joint_line), 1 to getString(R.string.clip_joint_space), 2 to getString(R.string.clip_joint_comma)),
            initial = ClipboardSettings.CLIPBOARD_JOINT.get(this@addKeepingRows),
            radiusDp = 10,
            gapDp = 8
        ) { ClipboardSettings.CLIPBOARD_JOINT.set(this@addKeepingRows, it) }))
    }
}

private fun SettingsActivity.createForeverRow(rows: DependentRows): View {
    fun keep(on: Boolean) {
        ClipboardHistory.keepPinnedForever(this, on)
        rows.refresh()
    }
    return switchRow(R.string.clip_pinned_forever, getString(R.string.clip_pinned_forever_desc), ClipboardSettings.CLIP_PINNED_FOREVER, store = { on ->
        if (!on) keep(false)
        else confirmForever(R.string.clip_pinned_forever_message, onRefused = { settingRowRefreshers.forEach { it() } }, onAccepted = { keep(true) })
    })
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
