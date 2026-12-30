package com.iannox.kibo.bar

import android.graphics.Rect
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.ui.dp
import com.iannox.kibo.writing.CorrectionActions

/**
 * What can be done with a corrected word, listed by the word itself once it is tapped: what was typed first, then what
 * else it may have been.
 */
internal class CorrectionMenu(private val host: PanelHost, private val accentColor: () -> Int, private val actions: () -> CorrectionActions?) {
    private val context = host.view.context
    private val menu = WordMenu(host)
    private var opening: Runnable? = null

    /** Tells where the cursor is on the screen, or null. */
    var findCursor: (onFound: (Rect?) -> Unit) -> Unit = { it(null) }

    /**
     * At once after a tap: a second one, which selects the word, closes it. A cursor being [dragged] has to stop first.
     * [onLeft] runs if nothing is picked, [onRefused] if it can not open: the app does not say where the word is.
     */
    fun open(original: String, others: List<String>, dragged: Boolean, onLeft: () -> Unit, onRefused: () -> Unit) {
        close()
        if (!menu.isOfUse) return onRefused()
        val attempt = object : Runnable {
            override fun run() = findCursor { cursor ->
                if (opening !== this) return@findCursor
                opening = null
                if (cursor != null && host.view.isShown) show(original, others, cursor, onLeft) else onRefused()
            }
        }
        opening = attempt
        if (dragged) host.view.postDelayed(attempt, DRAG_END_MS) else attempt.run()
    }

    fun close() {
        opening?.let(host.view::removeCallbacks)
        opening = null
        menu.close()
    }

    private fun show(original: String, others: List<String>, cursor: Rect, onLeft: () -> Unit) {
        // Android draws the handle of the cursor over it, right below the line.
        val word = Rect(cursor).apply { bottom += context.dp(HANDLE_DP) }
        menu.open(listOf(readings(original, others), whatElse(original)), word, above = false, onLeft)
    }

    private fun readings(original: String, others: List<String>) = buildList {
        val restore = context.getString(R.string.restore_word, original)
        add(WordMenu.Row(original, accentColor(), icon = R.drawable.ic_tb_undo, description = restore) { actions()?.revertCorrection() })
        for (word in others) add(WordMenu.Row(word) { actions()?.onSuggestionPicked(word) })
    }

    private fun whatElse(original: String) = buildList {
        // Corrected together with the word before it, it is no single word.
        if (' ' !in original) add(WordMenu.Row(context.getString(R.string.add_to_dictionary), accentColor(), isAction = true) { actions()?.keepOriginal() })
        add(WordMenu.Row(context.getString(R.string.del), accentColor(), isAction = true) { actions()?.deleteCorrection() })
    }

    companion object {
        /** A cursor that moves again within this long is being dragged. */
        const val DRAG_END_MS = 300L

        private const val HANDLE_DP = 24
    }
}
