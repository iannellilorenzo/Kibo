package com.iannox.kibo.panels

import android.graphics.Paint
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.CommitText
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.panels.Symbols.Section
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView

/** [Symbols] in place of the keys: a tap writes one, holding one keeps it among the favorites, on top. */
internal class SymbolsPanel(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    fun build(totalHeightPx: Int): View {
        val favorites = context.column()
        fun showFavorites() {
            favorites.removeAllViews()
            val (faces, signs) = Symbols.favorites(context).partition { it.length > MAX_SIGN_CHARS }
            favorites.addView(title(R.string.symbols_favorites))
            if (faces.isEmpty() && signs.isEmpty()) favorites.addView(hint())
            addRows(favorites, signs, wide = false, ::showFavorites)
            addRows(favorites, faces, wide = true, ::showFavorites)
        }
        showFavorites()

        val parts = listOf(favorites) + Symbols.SECTIONS.map { section ->
            context.column {
                addView(title(section.name))
                addRows(this, signsToShow(section), section.wide, ::showFavorites)
            }
        }
        val content = context.column { parts.forEach(::addView) }
        val scroller = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }
        // A row of favorites that comes or goes above what is on show must not move it.
        content.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, oldBottom ->
            val grown = bottom - oldBottom
            if (oldBottom > 0 && scroller.scrollY >= favorites.bottom - grown) scroller.scrollBy(0, grown)
        }
        val icons = listOf(R.string.symbols_favorites to "★") + Symbols.SECTIONS.map { it.name to it.icon }
        val tabs = SectionTabs(host, icons.map { (name, icon) -> tab(icon, name) }, palette.barText) { section ->
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            scroller.scrollTo(0, parts[section].top)
        }
        scroller.setOnScrollChangeListener { _, _, y, _, _ -> tabs.highlight(parts.indexOfLast { it.top <= y + 1 }) }
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(scroller, LayoutParams(MATCH, 0, 1f))
            addView(host.panelBar(tabs.view), fullWidth(dp(44)))
        }
    }

    /** Android draws an empty box for a sign none of its fonts has. */
    private fun signsToShow(section: Section): List<String> =
        // Only asked of single signs: a face is never one glyph.
        if (section.wide) section.signs else section.signs.filter(Paint()::hasGlyph)

    private fun tab(icon: String, name: Int) = context.textView(icon, 15f) {
        setFittingTextSize(15f)
        gravity = Gravity.CENTER
        contentDescription = context.getString(name)
    }

    private fun title(name: Int) = context.textView(context.getString(name), 12f, host.labelFont, palette.barText) {
        setFittingTextSize(12f)
        alpha = 0.7f
        setPadding(dp(8), dp(8), dp(8), dp(4))
    }

    private fun hint() = context.textView(context.getString(R.string.symbols_favorites_empty), 13f, host.keyFont, palette.barText) {
        setFittingTextSize(13f)
        alpha = 0.7f
        setPadding(dp(8), dp(4), dp(8), dp(8))
    }

    private fun addRows(into: LinearLayout, signs: List<String>, wide: Boolean, onFavoritesChanged: () -> Unit) {
        val perRow = if (wide) FACES_PER_ROW else SIGNS_PER_ROW
        for (some in signs.chunked(perRow)) into.addView(context.row {
            // Lining up baselines would measure every one of hundreds of signs twice.
            isBaselineAligned = false
            for (sign in some) addView(button(sign, wide, onFavoritesChanged), cell())
            repeat(perRow - some.size) { addView(View(context), cell()) }
        }, fullWidth(dp(ROW_DP)))
    }

    private fun cell() = stretched(MATCH).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }

    private fun button(sign: String, wide: Boolean, onFavoritesChanged: () -> Unit) =
        context.textView(sign, 18f, host.keyFont, palette.keyText) {
            gravity = Gravity.CENTER
            if (wide) {
                shrinkToFit(maxSp = 15)
                setPadding(dp(4), 0, dp(4), 0)
            } else {
                setFittingTextSize(18f)
            }
            background = host.keyBackground(KeySpec.STYLE_NORMAL)
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.perform(CommitText(sign))
            }
            setOnLongClickListener {
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                val added = Symbols.toggleFavorite(context, sign)
                host.tooltip.flash(this, context.getString(if (added) R.string.symbol_kept else R.string.symbol_not_kept), 1500L)
                // Later: the one held may be among those replaced, and is still handling its touch.
                post(onFavoritesChanged)
                true
            }
        }

    private companion object {
        const val SIGNS_PER_ROW = 8
        const val FACES_PER_ROW = 3
        const val MAX_SIGN_CHARS = 2
        const val ROW_DP = 44
    }
}
