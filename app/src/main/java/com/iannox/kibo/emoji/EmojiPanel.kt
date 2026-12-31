package com.iannox.kibo.emoji

import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.CommitText
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.PanelSearch
import com.iannox.kibo.panels.SectionTabs
import com.iannox.kibo.panels.acrossButton
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelBar
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.panels.tapTo
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.floatOver
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.wrapped
import com.iannox.kibo.words.LanguageSettings

/**
 * The emoji grid in place of the keys ([Panel.EMOJI]), and the search that borrows the letter keys
 * ([Panel.EMOJI_SEARCH]).
 */
internal class EmojiPanel(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)
    private var variantPopup: PopupWindow? = null
    private val mixer = EmojiMixer(host) { switchTo(mixing = false) }
    private val favorites = EmojiFavoritesRow(host)
    private var content: FrameLayout? = null

    val search = PanelSearch(host, Panel.EMOJI, R.string.search_emoji, R.string.back_to_emoji, ::addResults)

    private fun commit(emoji: String) {
        if (favorites.takes(emoji)) return
        if (host.perform(CommitText(emoji))) EmojiSettings.recordRecentEmoji(context, emoji)
    }

    private fun commitForm(forms: List<String>, form: String) {
        commit(form)
        if (forms.size > 1) EmojiSettings.setEmojiTone(context, forms[0], form)
    }

    fun build(totalHeightPx: Int): View = FrameLayout(context).apply {
        layoutParams = fullWidth(totalHeightPx)
        addView(createPanel())
    }.also { content = it }

    /** Later: what asks is among what is replaced, and is still handling its touch. */
    private fun switchTo(mixing: Boolean) {
        content?.post {
            val content = content ?: return@post
            dismissVariants()
            content.removeAllViews()
            if (mixing) mixer.clear()
            content.addView(if (mixing) createMixer() else createPanel())
        }
    }

    private fun createMixer(): View {
        val sections = sections()
        val grid = createGrid(sections)
        val (scroller, tabs) = scrolled(grid, sections)
        return mixer.build(grid, scroller, tabs)
    }

    private fun sections(): List<EmojiData.Category> {
        // Recent emoji follow the tone picked for them, or the default one, like the rest of the grid.
        val recent = EmojiSettings.getRecentEmoji(context).map { EmojiData.formsOf(context, it) }.distinctBy { it[0] }
        return listOf(EmojiData.Category(R.string.recent, "\uD83D\uDD58", recent)) + EmojiData.categories(context)
    }

    private fun createPanel(): View {
        val sections = sections()
        val grid = createGrid(sections).apply {
            onPick = { commit(it) }
            onPickForm = { forms, form ->
                commitForm(forms, form)
                tones = EmojiSettings.getEmojiTones(context)
            }
            onLongPress = { forms, cell -> showForms(this, forms, cell) { onPickForm?.invoke(forms, it) } }
        }
        val (scroller, tabs) = scrolled(grid, sections)
        val hasFavorites = EmojiSettings.EMOJI_FAVORITES_ROW.get(context)
        scroller.addToHeader(context.row {
            if (hasFavorites) addView(createHeaderIcon(R.drawable.ic_emoji_favorite, R.string.emoji_favorites_add).apply {
                favorites.addButton = this
                onTap(host, favorites::startWriting)
            }, LayoutParams(dp(44), MATCH).apply { marginEnd = dp(6) })
            host.acrossButton(Panel.STICKERS, R.string.stickers, R.drawable.ic_tb_stickers)?.let {
                it.background = context.roundedBox(palette.keyBg, 14)
                addView(it, LayoutParams(dp(44), MATCH))
            }
            if (EmojiSettings.EMOJI_MIX.get(context)) {
                // Beside one hand its name would cover the title.
                val named = host.panelWidth >= dp(NAMED_MIX_FROM_DP)
                addView(createMixButton(named), (if (named) wrapped(MATCH) else LayoutParams(dp(44), MATCH)).apply { marginStart = dp(6) })
            }
        })
        return context.column {
            if (hasFavorites) addView(favorites.build(), fullWidth(dp(EmojiFavoritesRow.HEIGHT_DP)))
            addView(scroller, LayoutParams(MATCH, 0, 1f))
            addView(host.panelBar(tabs, R.string.search_emoji, ::openSearch), fullWidth(dp(44)))
        }
    }

    /** What [grid] scrolls in, and the tabs that go along with it. */
    private fun scrolled(grid: EmojiGridView, sections: List<EmojiData.Category>): Pair<ScrollView, View> {
        val wide = EmojiSettings.EMOJI_TABS.get(context) == EmojiSettings.TABS_WIDE
        val scroller = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(FrameLayout(context).apply { addView(grid) })
        }
        val tabs = SectionTabs(host, sections.map { tab(it, if (wide) 20 else 16) }, scroll = wide) { section ->
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            scroller.scrollTo(0, grid.sectionTop(section))
        }
        scroller.setOnScrollChangeListener { _, _, y, _, _ ->
            dismissVariants()
            tabs.highlight(grid.sectionAt(y + 1))
        }
        return scroller to tabs.view
    }

    /** On the line of the first title, which is short, and away with it: the tabs under the grid have no room to spare. */
    private fun ScrollView.addToHeader(buttons: View) {
        (getChildAt(0) as FrameLayout).addView(buttons, FrameLayout.LayoutParams(WRAP, dp(28), Gravity.TOP or Gravity.END).apply { marginEnd = dp(8) })
    }

    private fun createHeaderIcon(icon: Int, name: Int) = context.panelIcon(icon, name, palette.barText).apply {
        background = context.roundedBox(palette.keyBg, 14)
    }

    private fun createMixButton(named: Boolean) = if (named) createNamedMixButton() else {
        createHeaderIcon(R.drawable.ic_emoji_mix, R.string.emoji_mix).apply { onTap(host) { switchTo(mixing = true) } }
    }

    private fun createNamedMixButton() = context.row {
        setPadding(dp(8), 0, dp(12), 0)
        background = context.roundedBox(palette.keyBg, 14)
        val name = context.getString(R.string.emoji_mix)
        contentDescription = name
        addView(context.panelIcon(R.drawable.ic_emoji_mix, R.string.emoji_mix, palette.keyText), LayoutParams(dp(24), MATCH).apply { marginEnd = dp(4) })
        addView(context.textView(name, 12f, color = palette.keyText) { setFittingTextSize(12f) })
        onTap(host) { switchTo(mixing = true) }
    }

    private fun createGrid(sections: List<EmojiData.Category>) = EmojiGridView(context).apply {
        setContent(sections, palette.barText, palette.keyBg, context.getString(R.string.recent_emoji_empty))
        recentRows = EmojiSettings.EMOJI_RECENT_ROWS.get(context)
        tones = EmojiSettings.getEmojiTones(context)
        defaultTone = EmojiSettings.EMOJI_DEFAULT_TONE.get(context)
    }

    private fun tab(section: EmojiData.Category, sizeDp: Int) =
        emojiView(section.icon, dp(sizeDp)).apply { contentDescription = context.getString(section.name) }

    /** Emoji bring their own colors, and fill a cell of a fixed size whatever the system's font size. */
    private fun emojiView(emoji: String, sizePx: Int) = TextView(context).apply {
        text = emoji
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx.toFloat())
        gravity = Gravity.CENTER
    }

    /** The forms of an emoji held at [cell] of [anchor], one per row with its name, for [onPick], and the words the user gave it. */
    private fun showForms(anchor: View, forms: List<String>, cell: Rect, onPick: (String) -> Unit) {
        dismissVariants()
        val rowHeight = cell.height().coerceAtMost(dp(44))
        val list = context.column {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = palette.popupBox(context, rowHeight / 2f + dp(4))
            elevation = dp(4).toFloat()
            for (form in forms) {
                val name = EmojiData.nameOf(context, LanguageSettings.getActiveLanguage(context), form).orEmpty()
                addView(createFormRow(emojiView(form, (rowHeight * 0.55f).toInt()), name, rowHeight) { onPick(form) }, fullWidth(rowHeight))
            }
            val icon = context.panelIcon(R.drawable.ic_sticker_words, R.string.emoji_words, palette.barText)
            val words = EmojiWords.of(context, forms[0]).joinToString(", ").ifEmpty { context.getString(R.string.emoji_words_add) }
            addView(createFormRow(icon, words, rowHeight) { EmojiWordsActivity.open(context, forms[0], backToPanel = true) }, fullWidth(rowHeight))
        }
        list.measure(
            View.MeasureSpec.makeMeasureSpec(host.view.width - dp(8), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val at = placeAbove(anchor, cell, list.measuredWidth, list.measuredHeight)
        val keyboard = IntArray(2).also(host.view::getLocationInWindow)
        list.background.floatOver(host.view, at.x - keyboard[0], at.y - keyboard[1])
        variantPopup = PopupWindow(list, list.measuredWidth, list.measuredHeight, false).apply {
            isTouchable = true
            isOutsideTouchable = true
            isClippingEnabled = false
            showAtLocation(host.view, Gravity.NO_GRAVITY, at.x, at.y)
        }
    }

    private fun createFormRow(icon: View, name: String, height: Int, onTap: () -> Unit) = context.row {
        setPadding(0, 0, dp(12), 0)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                cornerRadius = height / 2f
                setColor(palette.keyBg)
            })
        }
        // Several emoji in a row are wider.
        icon.minimumWidth = height
        addView(icon, wrapped(height))
        addView(context.textView(name, 13f, color = palette.keyText) {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            onTap()
            dismissVariants()
        }
    }

    /** Where a popup of this size goes in the window: over the middle of [cell], within the keyboard's sides. */
    private fun placeAbove(anchor: View, cell: Rect, width: Int, height: Int): Point {
        val keyboard = IntArray(2).also(host.view::getLocationInWindow)
        val origin = IntArray(2).also(anchor::getLocationInWindow)
        val minX = keyboard[0] + dp(4)
        val maxX = (keyboard[0] + host.view.width - width - dp(4)).coerceAtLeast(minX)
        return Point(
            (origin[0] + cell.centerX() - width / 2).coerceIn(minX, maxX),
            // Six rows are taller than the space above most cells: they cover the grid, not leave the keyboard.
            (origin[1] + cell.top - height).coerceAtLeast(keyboard[1])
        )
    }

    fun dismissVariants() {
        variantPopup?.dismiss()
        variantPopup = null
    }

    private fun openSearch() {
        dismissVariants()
        favorites.stopWriting()
        search.start()
        // Parsed while the first letters are typed, not on the first keystroke.
        EmojiData.preload(context, LanguageSettings.getActiveLanguage(context))
        EmojiData.preload(context, "EN")
        host.tapTo(Panel.EMOJI_SEARCH)
    }

    private fun addResults(results: LinearLayout, query: String) {
        val found = if (query.isBlank()) EmojiSettings.getRecentEmoji(context)
        else EmojiData.search(context, LanguageSettings.getActiveLanguage(context), query)
        val toned = found.map { EmojiData.toned(context, it) }
        // Two recent emoji can come out as one in the tone they now take.
        for (emoji in if (query.isBlank()) toned.distinct() else toned) {
            results.addView(createResult(emoji).apply { minimumWidth = dp(42) }, wrapped(MATCH))
        }
    }

    private fun createResult(emoji: String) = emojiView(emoji, dp(22)).apply {
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            commit(emoji)
        }
        setOnLongClickListener {
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            val forms = EmojiData.formsOf(context, emoji)
            showForms(it, forms, Rect(0, 0, it.width, it.height)) { form -> commitForm(forms, form) }
            true
        }
    }

    private companion object {
        const val NAMED_MIX_FROM_DP = 330
    }
}
