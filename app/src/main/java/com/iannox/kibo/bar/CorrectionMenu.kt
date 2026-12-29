package com.iannox.kibo.bar

import android.graphics.Rect
import android.view.ViewConfiguration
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

    /** [onRefused] runs if it can not open: the app does not say where the word is. */
    fun openSoon(original: String, others: List<String>, onRefused: () -> Unit) {
        close()
        if (!menu.isOfUse) return onRefused()
        // A second tap selects the word instead.
        opening = object : Runnable {
            override fun run() = findCursor { cursor ->
                if (opening !== this) return@findCursor
                opening = null
                if (cursor != null && host.view.isShown) show(original, others, cursor) else onRefused()
            }
        }.also { host.view.postDelayed(it, ViewConfiguration.getDoubleTapTimeout().toLong()) }
    }

    fun close() {
        opening?.let(host.view::removeCallbacks)
        opening = null
        menu.close()
    }

    private fun show(original: String, others: List<String>, cursor: Rect) {
        // Android draws the handle of the cursor over it, right below the line.
        val word = Rect(cursor).apply { bottom += context.dp(HANDLE_DP) }
        menu.open(listOf(readings(original, others), whatElse(original)), word, above = false) { actions()?.leaveCorrection() }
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

    private companion object {
        const val HANDLE_DP = 24
    }
}
