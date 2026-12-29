package com.iannox.kibo.bar

import android.graphics.Rect
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost

/** What can be done with a suggestion, over it once it is held. */
internal class SuggestionMenu(private val host: PanelHost, private val accentColor: () -> Int) {
    private val context = host.view.context
    private val menu = WordMenu(host)

    /** An emoji or a sum has only [onMore], and so do screen readers: it then runs at once. [onAdd] is null where there is nothing to add. */
    fun open(word: String, slot: View, onRemove: () -> Unit, onAdd: (() -> Unit)?, onMore: () -> Unit) {
        if (!SuggestionSlot.isWord(word) || !menu.isOfUse) return onMore()
        val rows = listOfNotNull(
            row(R.string.remove_suggestion, removalColorOn(host.palette.popupBg), onRemove),
            onAdd?.let { row(R.string.add_to_dictionary, accentColor(), it) },
            // Nearest to the finger: it is what is looked for most.
            row(R.string.more_words, accentColor(), onMore)
        )
        val at = IntArray(2).also(slot::getLocationOnScreen)
        menu.open(listOf(rows), Rect(at[0], at[1], at[0] + slot.width, at[1] + slot.height), above = true)
    }

    fun close() = menu.close()

    private fun row(label: Int, color: Int, onPick: () -> Unit) = WordMenu.Row(context.getString(label), color, isAction = true, onPick = onPick)
}
