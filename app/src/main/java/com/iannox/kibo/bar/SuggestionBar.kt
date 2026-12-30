package com.iannox.kibo.bar

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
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
    fun haptic(constant: Int)
    fun pick(word: String)
    fun run(command: EditorCommand)
    fun selectedText(): String?
    /** Opens the words there was no room for, with the one [held]. */
    fun showMore(held: String)
    /** What can be done with the word [held], by its [slot]. */
    fun showMenu(held: String, slot: View)
    /** What can be done with the emoji [held]: its skin tones and its words. False if it is no emoji. */
    fun showEmojiMenu(held: String, slot: View): Boolean
    fun remove(word: String)
    fun undoRemove(word: String)
    /** Returns the word as the dictionary has it now, or null if nothing was added. */
    fun add(word: String): String?
    fun undoAdd(word: String)
    fun revertAutoCorrect()
    fun undoLastCorrection()
    fun dismissAutoCorrect()
    /** The bar's own state changed, which may decide whether its row shows it at all. */
    fun refresh()
}

/**
 * The row of three suggestions, top match in the middle, with its [extras] beside them. In their
 * place it shows its [notice], the [revert] pill or the [offers], in this order. The pill also leads the words
 * right after a correction.
 */
internal class SuggestionBar(private val context: Context, private val host: SuggestionBarHost) {
    private val pieces = BarPieces(context, host)
    private val slots = ArrayList<SuggestionSlot>(3)
    private val dividers = ArrayList<View>(2)

    val notice = BarNotice(pieces)
    val offers = BarOffers(pieces, notice)
    val extras = BarExtras(pieces)
    val revert = RevertPill(pieces)

    var view: LinearLayout? = null
        private set
    var candidates: List<String> = emptyList()
        private set
    private var willAutoReplace = false

    /** What the correction just made took away. */
    private var undoable: String? = null
    private var writtenAlready: String? = null

    /**
     * The word under the finger as it landed: the letter another finger still held may be written,
     * and change the slot, before this one lifts.
     */
    var touchedWord: String? = null

    /** Whether there is anything to show: words, offers, the undo pill or a notice. */
    val hasContent: Boolean
        get() = notice.isShowing || revert.isShowing || undoable != null || offers.hasAny || hasWords || extras.hasAny

    /** The words on show, best first. */
    val shownWords: List<String> get() = if (revert.isShowing) revert.alternatives else candidates.filter { it.isNotBlank() }

    private val hasWords: Boolean
        get() = candidates.any { it.isNotBlank() }

    fun setCandidates(words: List<String>, autoReplace: Boolean) {
        if (words != candidates) notice.passOn()
        candidates = words
        willAutoReplace = autoReplace
    }

    /** Leads the words with a pill that puts [original] back; [written] leaves them its place. True when that changes what the bar shows. */
    fun offerUndo(original: String?, written: String?): Boolean {
        if (original == undoable && written == writtenAlready) return false
        undoable = original
        writtenAlready = written
        return true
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
        val undoable = undoable
        val showsOffers = !notice.isShowing && !revert.isShowing && undoable == null && offers.replaceWords(hasWords)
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
                renderBesidePill(revert.alternatives)
            }
            undoable != null -> {
                bar.gravity = Gravity.CENTER_VERTICAL
                revert.renderUndo(undoable, accentColor)
                renderBesidePill(candidates.filter { it.isNotBlank() && it != writtenAlready }.take(2))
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

    // The pill leads; the two slots after it hold the words, when there are any.
    private fun renderBesidePill(words: List<String>) {
        for ((i, slot) in slots.withIndex()) {
            val word = if (i == 0) null else words.getOrNull(i - 1)
            slot.isVisible = word != null
            slot.fill(word.orEmpty())
            slot.showPlain()
        }
        for ((i, divider) in dividers.withIndex()) divider.isVisible = words.size > 1 && i == 1
    }

    private fun renderWords(accentColor: Int) {
        // Between nothing and nothing they would only look like something missing.
        for (divider in dividers) divider.isVisible = hasWords
        val places = WordPlaces.of(candidates)
        for ((i, slot) in slots.withIndex()) {
            slot.isVisible = true
            val word = places.words[i]
            if (places.isSmaller) slot.fill(word, SMALLER_SP, places.weights[i]) else slot.fill(word, weight = places.weights[i])
            slot.showPlain()
        }
        if (willAutoReplace && places.words[1].isNotEmpty()) {
            val isAccent = SuggestionSettings.SUGGESTION_HIGHLIGHT_MODE.get(context) == SuggestionSettings.SUGGESTION_HIGHLIGHT_ACCENT
            slots[1].showReplacing(if (isAccent) accentColor else host.palette.keyText)
        }
    }

    private companion object {
        const val SMALLER_SP = 12.5f
    }
}
