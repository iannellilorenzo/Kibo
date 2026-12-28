package com.iannox.kibo.bar

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.keyboard.EditorCommand
import com.iannox.kibo.keyboard.KeyboardView
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.wrapped

/** What the suggestion bar needs from the keyboard around it. */
internal interface SuggestionBarHost {
    val palette: KeyboardPalette
    val keyFont: Typeface
    val boldFont: Typeface
    val accentColor: Int
    val animationsEnabled: Boolean
    val canRemoveWords: Boolean
    fun haptic(constant: Int)
    fun pick(word: String)
    fun run(command: EditorCommand)
    fun remove(word: String)
    fun undoRemove(word: String)
    fun revertAutoCorrect(word: String)
    fun dismissAutoCorrect()
    /** The bar's own state changed, which may decide whether its row shows it at all. */
    fun refresh()
}

/**
 * The row of three suggestions, top match in the middle, with its [extras] beside them. In their
 * place it shows its [notice], the [revert] pill or the [offers], in this order.
 */
internal class SuggestionBar(private val context: Context, private val host: SuggestionBarHost) {
    private val pieces = BarPieces(context, host)
    private val slots = ArrayList<SuggestionSlot>(3)
    private val dividers = ArrayList<View>(2)

    val offers = BarOffers(pieces)
    val extras = BarExtras(pieces)
    val revert = RevertPill(pieces)
    val notice = BarNotice(pieces)

    var view: LinearLayout? = null
        private set
    var candidates: List<String> = emptyList()
        private set
    private var willAutoReplace = false

    /**
     * The word under the finger as it landed: the letter another finger still held may be written,
     * and change the slot, before this one lifts.
     */
    var touchedWord: String? = null

    /** Whether there is anything to show: words, offers, the undo pill or a notice. */
    val hasContent: Boolean
        get() = notice.isShowing || revert.isShowing || offers.hasAny || hasWords || extras.hasAny

    private val hasWords: Boolean
        get() = candidates.any { it.isNotBlank() }

    fun setCandidates(words: List<String>, autoReplace: Boolean) {
        if (words != candidates) notice.passOn()
        candidates = words
        willAutoReplace = autoReplace
    }

    fun build(visible: Boolean): LinearLayout {
        slots.clear()
        dividers.clear()
        val strip = offers.build()
        val bar = object : LinearLayout(context) {
            // Lets the row it shares with the toolbar tell a scroll of the offers from its own swipe.
            override fun canScrollHorizontally(direction: Int) =
                strip.isVisible && strip.canScrollHorizontally(direction)
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(host.palette.strip)
            setPadding(context.dp(6), context.dp(3), context.dp(6), context.dp(3))
            layoutParams = fullWidth(context.dp(KeyboardView.SUGGESTION_STRIP_DP))
            isVisible = visible
        }
        bar.addView(revert.build())
        bar.addView(notice.build())
        bar.addView(strip)
        for (i in 0 until 3) {
            if (i > 0) bar.addView(buildDivider().also(dividers::add))
            val slot = SuggestionSlot(pieces, isPrimary = i == 1, notice, onTouched = { touchedWord = it }, onPick = ::pick)
            slots.add(slot)
            bar.addView(slot, stretched(MATCH).apply { if (i > 0) marginStart = context.dp(4) })
        }
        bar.addView(extras.build(), wrapped(MATCH))
        view = bar
        return bar
    }

    private fun buildDivider() = View(context).apply {
        setBackgroundColor(host.palette.barText)
        alpha = 0.14f
        layoutParams = LinearLayout.LayoutParams(context.dp(1), context.dp(18))
    }

    private fun pick(shown: String) {
        val chosen = touchedWord ?: shown
        if (chosen.isEmpty()) return
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        host.pick(chosen)
    }

    /** Fills the bar from its state; the row decides beforehand whether the bar shows at all. */
    fun render() {
        val bar = view ?: return
        val accentColor = host.accentColor
        val showsOffers = !notice.isShowing && !revert.isShowing && offers.replaceWords(hasWords)
        offers.setVisible(showsOffers)
        extras.setVisible(extras.hasAny && !notice.isShowing && !revert.isShowing && !showsOffers)
        notice.render(accentColor)
        when {
            notice.isShowing -> {
                bar.gravity = Gravity.CENTER
                revert.hide()
                hideWords()
            }
            revert.isShowing -> {
                bar.gravity = if (revert.alternatives.isEmpty()) Gravity.CENTER else Gravity.CENTER_VERTICAL
                revert.render(accentColor)
                renderAlternatives()
            }
            else -> {
                bar.gravity = Gravity.CENTER_VERTICAL
                revert.hide()
                if (showsOffers) hideWords() else renderWords(accentColor)
            }
        }
    }

    private fun hideWords() {
        for (slot in slots) slot.isVisible = false
        for (divider in dividers) divider.isVisible = false
    }

    // The pill leads; the two slots after it hold the alternatives, when there are any.
    private fun renderAlternatives() {
        val alternatives = revert.alternatives
        for ((i, slot) in slots.withIndex()) {
            val alternative = if (i == 0) null else alternatives.getOrNull(i - 1)
            slot.isVisible = alternative != null
            slot.fill(alternative.orEmpty())
            slot.showPlain()
        }
        for ((i, divider) in dividers.withIndex()) divider.isVisible = alternatives.size > 1 && i == 1
    }

    private fun renderWords(accentColor: Int) {
        for (divider in dividers) divider.isVisible = true
        // Top match in the middle, the second on the left and the third on the right.
        val words = listOf(1, 0, 2).map { candidates.getOrNull(it).orEmpty() }
        // A date is of several words, whose end tells the most. Single words keep to their places as they are written.
        val isUneven = words.any { ' ' in it && it.length > EVEN_CHARS }
        val isSmaller = isUneven && words.sumOf { it.length } > SMALLER_FROM_CHARS
        for ((slot, word) in slots.zip(words)) {
            slot.isVisible = true
            val weight = if (isUneven) word.length + PADDING_CHARS else 1f
            if (isSmaller) slot.fill(word, SMALLER_SP, weight) else slot.fill(word, weight = weight)
            slot.showPlain()
        }
        if (willAutoReplace && words[1].isNotEmpty()) {
            val isAccent = KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.get(context) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT
            slots[1].showReplacing(if (isAccent) accentColor else host.palette.keyText)
        }
    }

    private companion object {
        const val SMALLER_SP = 12.5f
        /** The room around a text takes about as much as these. */
        const val PADDING_CHARS = 4f
        /** What fits in a third of the bar. */
        const val EVEN_CHARS = 13
        /** Three texts longer than this together are written smaller, to fit whole. */
        const val SMALLER_FROM_CHARS = 40
    }
}
