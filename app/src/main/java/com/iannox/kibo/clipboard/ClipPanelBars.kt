package com.iannox.kibo.clipboard

import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelBar
import com.iannox.kibo.ui.CardDrag
import com.iannox.kibo.ui.CardGestures
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched

/** What is around the list of the clipboard panel: the folders under it, as in the other panels, or what to do with the clips picked so far over it. */
internal class ClipPanelBars(private val host: PanelHost, private val look: ClipLook, private val actions: Actions) {
    interface Actions {
        fun search()
        /** To do something with several clips together; or not any more. */
        fun pick(several: Boolean)
        fun open(folder: Int)
        fun arrangeFolders(folders: List<Int>)
        /** Asks what [folder] is like, or a new one that [clips] go in. */
        fun askFolder(folder: Int, clips: List<Long> = emptyList())
        fun pastePicked()
        fun joinPicked()
        fun pinPicked()
        /** Whether to show the folders they can go to. */
        fun chooseFolder(on: Boolean)
        fun movePicked(folder: Int)
        fun deletePicked()
    }

    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    val top = context.column()
    val bottom = FrameLayout(context)

    /** For the [folder] on show, of the [folders] there are. */
    fun showFolders(folder: Int, folders: List<ClipFolder>) {
        top.removeAllViews()
        bottom.removeAllViews()
        bottom.addView(host.panelBar(createTabs(folder, folders), R.string.search_clipboard, actions::search, deletes = false), FrameLayout.LayoutParams(MATCH, dp(44)))
    }

    /** For those picked; [choosesFolder] while it is asked which of the [folders] they go to. */
    fun showPicking(picking: ClipPicking, folders: List<ClipFolder>, choosesFolder: Boolean) {
        bottom.removeAllViews()
        top.removeAllViews()
        val count = picking.ids.size
        top.addView(context.row {
            addView(look.icon(R.drawable.ic_set_close, R.string.cancel) { actions.pick(several = false) }, square(dp(34)).apply { marginEnd = dp(4) })
            addView(look.boldText(
                if (count == 0) context.getString(R.string.clip_pick_several_desc) else context.resources.getQuantityString(R.plurals.clips_picked, count, count), 13f
            ).apply {
                gravity = Gravity.CENTER_VERTICAL
                shrinkToFit(maxSp = 13, lines = 2)
                setTextColor(palette.barText)
            }, stretched(MATCH))
        }, fullWidth(dp(34)).apply { bottomMargin = dp(4) })
        top.addView(if (choosesFolder) createPlaces(picking, folders) else createPickedTools(picking), fullWidth(dp(if (choosesFolder) 34 else 44)).apply { bottomMargin = dp(4) })
    }

    private fun createPickedTools(picking: ClipPicking) = context.row {
        val any = picking.ids.isNotEmpty()
        fun add(tool: View) = addView(tool, stretched(MATCH).apply { setMargins(dp(2), 0, dp(2), 0) })
        if (any && picking.clips.all { it.isImage }) add(look.tool(R.drawable.ic_clip_several, R.string.join, picking.canJoin, actions::joinPicked))
        else add(look.tool(R.drawable.ic_tb_paste, R.string.tool_paste, picking.canPaste, actions::pastePicked))
        add(look.tool(R.drawable.ic_clip_pin, R.string.pin, picking.clips.any { !it.pinned }, actions::pinPicked))
        add(look.tool(R.drawable.ic_clip_folder, R.string.clip_folder, any) { actions.chooseFolder(true) })
        add(look.tool(R.drawable.ic_clip_delete, R.string.del, any, actions::deletePicked))
    }

    private fun createPlaces(picking: ClipPicking, folders: List<ClipFolder>) = look.strip(buildList {
        add(look.icon(R.drawable.ic_tb_left, R.string.back) { actions.chooseFolder(false) }.apply { minimumWidth = dp(34) })
        for (one in folders) add(look.folderName(one.name, one.color).apply {
            background = context.roundedBox(palette.keyBg, 17)
            onTap(host) { actions.movePicked(one.id) }
        })
        if (picking.clips.any { clip -> folders.any { it.id == clip.folder } }) add(look.folderName(context.getString(R.string.clip_folder_leave), dot = null).apply {
            background = context.roundedBox(palette.keyActionBg, 17)
            onTap(host) { actions.movePicked(ClipFolders.NONE) }
        })
        add(look.folderName(context.getString(R.string.clip_folder_new), dot = null).apply {
            background = context.roundedBox(palette.keyActionBg, 17)
            onTap(host) { actions.askFolder(ClipFolders.NONE, picking.ids) }
        })
    })

    private fun createTabs(shown: Int, folders: List<ClipFolder>): View {
        val names = folders.map { createTab(it.id, it.name, it.color, shown) }
        val add = look.icon(R.drawable.ic_folder_add, R.string.clip_folder_new) { actions.askFolder(ClipFolders.NONE) }.apply { minimumWidth = dp(36) }
        val strip = look.strip(listOf(createTab(ClipFolders.NONE, context.getString(R.string.recent), dot = null, shown)) + names + add)
        val drag = CardDrag(strip.getChildAt(0) as LinearLayout, across = true) { order ->
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            // Posted: the tab let go still has to see its finger leave.
            top.post { actions.arrangeFolders(order) }
        }
        for ((folder, tab) in folders.zip(names)) {
            if (folders.size > 1) drag.add(folder.id, tab)
            tab.setOnLongClickListener {
                actions.askFolder(folder.id)
                true
            }
            tab.setOnTouchListener(CardGestures(tab, object : CardGestures.Listener {
                override fun onTap() {
                    tab.performClick()
                }
                override fun onHeld() = host.haptic(HapticFeedbackConstants.LONG_PRESS)
                override fun onAsked() = actions.askFolder(folder.id)
            }, drag.takeIf { folders.size > 1 }))
        }
        // The one on show may be past the edge.
        val at = folders.indexOfFirst { it.id == shown }
        if (at != -1) strip.post { strip.scrollTo((names[at].right + dp(24) - strip.width).coerceAtLeast(0), 0) }
        return strip
    }

    private fun createTab(id: Int, name: String, dot: Int?, shown: Int) = look.folderName(name, dot).apply {
        isSelected = id == shown
        background = context.roundedBox(if (isSelected) palette.keyActionBg else palette.keyBg, 17).apply {
            if (isSelected) setStroke(dp(2), dot ?: palette.keyEnterBg)
        }
        onTap(host) { actions.open(id) }
    }
}
