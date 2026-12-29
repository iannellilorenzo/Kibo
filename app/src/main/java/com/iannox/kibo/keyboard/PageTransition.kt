package com.iannox.kibo.keyboard

import android.view.ViewGroup
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.ui.dp

/** How a page of keys or a panel comes in place of another. What is touched is there at once: only its look takes time. */
internal class PageTransition(private val keyboard: ViewGroup) {
    var enabled = true
    private var shown: Pair<Panel, Int>? = null

    /** The children of the keyboard from [first] on are the page of [panel], or of the keys in [layoutMode]. */
    fun onShown(panel: Panel, layoutMode: Int, first: Int) {
        val page = panel to layoutMode
        val before = shown
        shown = page
        // The same one again, for a new look or size, or the keyboard as it opens.
        if (!enabled || before == null || before == page || !keyboard.isShown) return
        val rises = panel.coversKeys
        for (i in first until keyboard.childCount) with(keyboard.getChildAt(i)) {
            alpha = if (rises) 0f else KEYS_FROM_ALPHA
            if (rises) translationY = context.dp(RISE_DP).toFloat()
            animate().alpha(1f).translationY(0f).setDuration(if (rises) PANEL_MS else KEYS_MS).withLayer()
        }
    }

    private companion object {
        const val RISE_DP = 16
        const val PANEL_MS = 160L
        // Whoever types a number goes back at once: the keys are never out of sight.
        const val KEYS_MS = 90L
        const val KEYS_FROM_ALPHA = 0.4f
    }
}
