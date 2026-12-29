package com.iannox.kibo.clipboard

import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.tapTo
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.wrapped

/** What is over the list of the clipboard panel: its tools, or what was picked so far, and the folders. */
internal class ClipPanelTop(private val host: PanelHost, private val look: ClipLook, private val actions: Actions) {
    interface Actions {
        fun search()
        /** To paste several clips together; or not any more. */
        fun pick(several: Boolean)
        /** Deletes all that is not pinned; [asked] once the user was, and said yes. */
        fun clear(asked: Boolean)
        fun keepAll()
        fun undoDelete()
        fun open(folder: Int)
        fun askFolder(folder: Int, clip: Long? = null)
        fun pasteTogether(clips: List<Long>)
        fun join(clips: List<Long>)
    }

    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    val view = context.column()

    /** For the [folder] on show, of the [folders] there are, with [deleted] clips that can still come back, or [clearing] them all once the user says so. */
    fun show(folder: Int, folders: List<ClipFolder>, picking: ClipPicking?, deleted: Int, clearing: Boolean) {
        view.removeAllViews()
        val bar = when {
            picking != null -> createPickingBar(picking)
            clearing -> createClearing()
            else -> createTools(folder, deleted)
        }
        view.addView(bar, fullWidth(dp(36)).apply { bottomMargin = dp(6) })
        if (folders.isNotEmpty()) view.addView(createFolderTabs(folder, folders), fullWidth(dp(32)).apply { bottomMargin = dp(6) })
    }

    private fun title(text: String) = look.boldText(text, 11f).apply {
        gravity = Gravity.CENTER_VERTICAL
        shrinkToFit(maxSp = 11, lines = 2)
        setTextColor(palette.barText)
        letterSpacing = 0.05f
        alpha = 0.7f
    }

    private fun createTools(folder: Int, deleted: Int) = context.row {
        addView(if (deleted > 0) createUndo(deleted) else title(context.getString(R.string.clipboard_header)), stretched(MATCH).apply { marginEnd = dp(6) })
        addView(look.icon(R.drawable.ic_key_enter_search, R.string.search_clipboard, actions::search), square(dp(32)).apply { marginEnd = dp(2) })
        addView(look.icon(R.drawable.ic_clip_several, R.string.clip_paste_several) {
            actions.pick(several = true)
        }, square(dp(32)).apply { marginEnd = dp(6) })
        // What it clears is not on show in a folder.
        val change = if (folder == ClipFolders.NONE) look.button(context.getString(R.string.clear), STYLE_ACTION, 12f, 10) { actions.clear(asked = false) }
        else look.button(context.getString(R.string.clip_folder_change), STYLE_ACTION, 12f, 10) { actions.askFolder(folder) }
        addView(change, wrapped(dp(32)).apply { marginEnd = dp(6) })
        addView(look.button("ABC", STYLE_ENTER, 12f, 12) {
            host.tapTo(Panel.NONE)
        }.apply { contentDescription = context.getString(R.string.letters) }, wrapped(dp(32)))
    }

    private fun createUndo(deleted: Int) = look.cardButton(
        context.getString(R.string.undo_count, deleted), STYLE_ENTER, actions::undoDelete
    ).apply { contentDescription = context.resources.getQuantityString(R.plurals.clips_undo_delete, deleted, deleted) }

    private fun createClearing() = context.row {
        addView(look.icon(R.drawable.ic_set_close, R.string.cancel, actions::keepAll), square(dp(32)).apply { marginEnd = dp(6) })
        addView(title(context.getString(R.string.clip_clear_question)).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }, stretched(MATCH).apply { marginEnd = dp(6) })
        addView(look.button(context.getString(R.string.clear), STYLE_ENTER, 12f, 14) { actions.clear(asked = true) }, wrapped(dp(32)))
    }

    private fun createPickingBar(picking: ClipPicking) = context.row {
        addView(look.icon(R.drawable.ic_set_close, R.string.cancel) { actions.pick(several = false) }, square(dp(32)).apply { marginEnd = dp(6) })
        val clips = picking.ids
        val count = clips.size
        addView(title(
            if (count == 0) context.getString(R.string.clip_paste_several_desc)
            else context.resources.getQuantityString(R.plurals.clips_picked, count, count)
        ), stretched(MATCH).apply { marginEnd = dp(6) })
        if (count > 1 && picking.isOfPictures) {
            addView(look.button(context.getString(R.string.join), STYLE_ENTER, 12f, 14) { actions.join(clips) }, wrapped(dp(32)))
        } else if (count > 0 && !picking.isOfPictures) {
            addView(look.button(context.getString(R.string.tool_paste), STYLE_ENTER, 12f, 14) { actions.pasteTogether(clips) }, wrapped(dp(32)))
        }
    }

    private fun createFolderTabs(shown: Int, folders: List<ClipFolder>) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(context.row {
            fun add(tab: View) = addView(tab, wrapped(MATCH).apply { marginEnd = dp(6) })
            add(createTab(ClipFolders.NONE, context.getString(R.string.recent), dot = null, shown))
            for (one in folders) add(createTab(one.id, one.name, one.color, shown).apply {
                setOnLongClickListener {
                    host.haptic(HapticFeedbackConstants.LONG_PRESS)
                    actions.askFolder(one.id)
                    true
                }
            })
            addView(look.icon(R.drawable.ic_folder_add, R.string.clip_folder_new) {
                actions.askFolder(ClipFolders.NONE)
            }, LinearLayout.LayoutParams(dp(40), MATCH))
        })
    }

    private fun createTab(id: Int, name: String, dot: Int?, shown: Int) = look.folderName(name, dot).apply {
        isSelected = id == shown
        background = context.roundedBox(if (isSelected) palette.keyActionBg else palette.keyBg, 16).apply {
            if (isSelected) setStroke(dp(2), dot ?: palette.keyEnterBg)
        }
        onTap(host) { actions.open(id) }
    }
}
