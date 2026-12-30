package com.iannox.kibo.keyboard

import android.content.Context
import android.graphics.Rect
import android.view.WindowManager
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.ui.dp

/** How large the user wants the keyboard and which rows above its keys, fitted to the window. */
internal class KeyboardShape(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    var floating = false
        private set
    private var floatingWidthPct = KeyboardSettings.FLOATING_WIDTH_PCT.default
    private var keyHeightDp = KeyboardSettings.KEY_HEIGHT_DP.default
    private var splitLandscape = true
    private var toolbar = true

    /** The toolbar shows all its tools, on as many rows as they take. */
    var toolbarInRows = false
        private set
    private var toolbarInWordsRow = false

    private var toolbarOverPanels = false

    // From the space row up.
    private var rowScales = FloatArray(KeyboardSettings.ROW_HEIGHT_PCT.size) { 1f }

    /** 0 while the keyboard is as wide as the screen. */
    val floatingWidthPx: Int
        get() = if (floating) windowBounds().run { minOf(width(), height()) } * floatingWidthPct / 100 else 0

    /** What goes above the keys: the row of the [words], [shared] with the tools or not, and the [toolRows] of their own. */
    class RowsAbove(val words: Boolean, val shared: Boolean, val toolRows: Int)

    /** The height of an unscaled row of keys, and of each row from the top. */
    class KeyHeights(val unscaledDp: Int, val rowsPx: IntArray)

    fun reloadPreferences() {
        floating = KeyboardSettings.FLOATING.get(context)
        floatingWidthPct = KeyboardSettings.FLOATING_WIDTH_PCT.get(context)
        keyHeightDp = KeyboardSettings.KEY_HEIGHT_DP.get(context)
        splitLandscape = KeyboardSettings.SPLIT_LANDSCAPE.get(context)
        toolbar = KeyboardSettings.TOOLBAR_ENABLED.get(context)
        toolbarInRows = KeyboardSettings.TOOLBAR_MULTI_ROW.get(context)
        toolbarInWordsRow = KeyboardSettings.TOOLBAR_SHARED_ROW.get(context)
        toolbarOverPanels = KeyboardSettings.TOOLBAR_OVER_PANELS.get(context)
        rowScales = FloatArray(rowScales.size) { KeyboardSettings.ROW_HEIGHT_PCT[it].get(context) / 100f }
    }

    private fun windowBounds(): Rect {
        val bounds = windowManager?.currentWindowMetrics?.bounds
        if (bounds != null && !bounds.isEmpty) return bounds
        val screen = context.resources.displayMetrics
        return Rect(0, 0, screen.widthPixels, screen.heightPixels)
    }

    fun sizes(): KeyboardSizes {
        val window = windowBounds()
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val widthPx = if (floating) floatingWidthPx else window.width()
        return KeyboardSizes(widthPx / density, window.height() / density, splitLandscape && !floating)
    }

    /** For as many [tools], in a row [widthDp] wide. */
    fun rowsAbove(sizes: KeyboardSizes, tools: Int, widthDp: Float): RowsAbove {
        val words = SuggestionSettings.SUGGESTIONS_ENABLED.get(context)
        val hasTools = toolbar && tools > 0
        // A search takes the shared row whole, so the keyboard keeps its height while searching.
        val shared = hasTools && toolbarInWordsRow && words
        val toolRows = when {
            !hasTools || shared -> 0
            toolbarInRows -> sizes.toolbarRows(tools, widthDp)
            else -> 1
        }
        return RowsAbove(words, shared, toolRows)
    }

    /** Whether [panel] takes the place of the tools too. */
    fun hidesTools(panel: Panel) = panel.isForPicking && !toolbarOverPanels

    /** What the tools take of the keyboard's height, on the row of the words or on theirs. */
    fun toolsHeightPx(sizes: KeyboardSizes, above: RowsAbove): Int = when {
        above.shared -> context.dp(KeyboardView.SUGGESTION_STRIP_DP)
        above.toolRows == 0 -> 0
        else -> context.dp(sizes.toolbarRowDp) * above.toolRows + context.dp(KeyboardToolbar.BOTTOM_MARGIN_DP)
    }

    fun keyHeights(sizes: KeyboardSizes, rows: Int, above: RowsAbove): KeyHeights {
        // Rows are scaled bottom-up, so the space row keeps its setting on every layout page.
        val scales = FloatArray(rows) { rowScales.getOrElse(rows - 1 - it) { 1f } }
        // Narrower keys as tall as ever would look stretched.
        val wantedDp = if (floating) keyHeightDp * (100 + floatingWidthPct) / 200 else keyHeightDp
        val unscaledDp = sizes.keyHeightDp(wantedDp, scales, above.toolRows, if (above.words) KeyboardView.SUGGESTION_STRIP_DP else 0)
        return KeyHeights(unscaledDp, IntArray(rows) { context.dp(Math.round(unscaledDp * scales[it])) })
    }
}
