package com.iannox.kibo.keyboard

import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.answers.Reminders
import com.iannox.kibo.bar.CorrectionMenu
import com.iannox.kibo.bar.SuggestionBar
import com.iannox.kibo.bar.SuggestionBarHost
import com.iannox.kibo.bar.SuggestionMenu
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.clipboard.ClipCompletion
import com.iannox.kibo.clipboard.ClipOffer
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.writing.CorrectionActions
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.SuggestionActions
import com.iannox.kibo.writing.TextLines
import com.iannox.kibo.writing.WritingBar

/** The row above the keys: the words to pick and what else is offered there, or the tools where they share it. */
internal class KeyboardBar(
    private val host: PanelHost,
    private val toolbar: KeyboardToolbar,
    private val panels: KeyboardPanels,
    private val finishKeys: () -> Unit
) : WritingBar {
    private val context = host.view.context
    private var animationsEnabled = true
    private var followsTheme = false

    var onPicked: ((String) -> Unit)? = null

    /** The text selected in the field. */
    var selectedText: () -> String? = { null }

    var suggestions: SuggestionActions? = null
    var corrections: CorrectionActions? = null

    private val words = SuggestionBar(context, object : SuggestionBarHost {
        override val palette get() = host.palette
        override val keyFont get() = host.keyFont
        override val boldFont get() = host.labelFont
        override val accentColor get() = this@KeyboardBar.accentColor
        override val animationsEnabled get() = this@KeyboardBar.animationsEnabled
        override fun haptic(constant: Int) = host.haptic(constant)
        override fun pick(word: String) {
            finishKeys()
            onPicked?.invoke(word)
        }
        override fun run(command: EditorCommand) {
            host.perform(command)
        }
        override fun selectedText() = this@KeyboardBar.selectedText()
        override fun showMore(held: String) = this@KeyboardBar.showMore(held)
        override fun showMenu(held: String, slot: View) = this@KeyboardBar.showMenu(held, slot)
        override fun showEmojiMenu(held: String, slot: View) = this@KeyboardBar.showEmojiMenu(held, slot)
        override fun remove(word: String) { suggestions?.removeSuggestion(word) }
        override fun undoRemove(word: String) { suggestions?.undoRemoving(word) }
        override fun add(word: String) = suggestions?.addToDictionary(word)
        override fun undoAdd(word: String) { suggestions?.undoAdding(word) }
        override fun revertAutoCorrect() { corrections?.revertCorrection() }
        override fun undoLastCorrection() { corrections?.undoLastCorrection() }
        override fun dismissAutoCorrect() { corrections?.dismissCorrection() }
        override fun refresh() = this@KeyboardBar.refresh()
    })

    private val accentColor
        get() = if (followsTheme) host.palette.keyEnterBg else SuggestionSettings.SUGGESTION_ACCENT_COLOR.get(context)

    val correctionMenu = CorrectionMenu(host, ::accentColor, ::corrections)

    private val suggestionMenu = SuggestionMenu(host, ::accentColor)

    fun closeMenus() {
        correctionMenu.close()
        suggestionMenu.close()
    }

    private fun showMenu(held: String, slot: View) {
        finishKeys()
        val add = { words.notice.add(held) }.takeIf { suggestions?.canAddToDictionary(held) == true }
        suggestionMenu.open(held, slot, onRemove = { words.notice.remove(held) }, onAdd = add, onMore = { showMore(held) })
    }

    private fun showEmojiMenu(held: String, slot: View): Boolean {
        if (!EmojiData.isEmoji(held)) return false
        val forms = EmojiData.formsOf(context, held)
        val shown = suggestionMenu.openEmoji(forms, slot, onPick = { form ->
            EmojiSettings.setEmojiTone(context, forms[0], form)
            onPicked?.invoke(form)
        }, onMore = { showMore(held) })
        if (shown) finishKeys()
        return shown
    }

    private fun showMore(held: String) {
        finishKeys()
        val all = (words.shownWords + suggestions?.moreSuggestions().orEmpty()).distinct()
        panels.moreWords.open(all, held, onPick = { onPicked?.invoke(it) }, onRemove = words.notice::remove)
    }

    private val sharedRow =
        SharedRow(host, toolbar, ::refresh, openSettings = { SettingsActivity.open(context, R.string.page_toolbar) })

    private val isEnabled get() = SuggestionSettings.SUGGESTIONS_ENABLED.get(context) && !panels.open.coversKeys

    /** The finger on the bar landed on a word. */
    val isWordTouched get() = !words.touchedWord.isNullOrEmpty()

    fun forgetTouchedWord() {
        words.touchedWord = null
    }

    fun reloadPreferences(theme: ThemePick) {
        followsTheme = theme.setsAccent
        animationsEnabled = KeyboardSettings.ANIMATIONS.get(context)
        sharedRow.reloadPreferences()
    }

    /** With [tools] to share the row with, if any. */
    fun build(tools: View?): View {
        val bar = words.build(visible = isEnabled)
        return if (tools == null) bar else sharedRow.build(bar, tools)
    }

    fun detach() = sharedRow.detach()

    /** Whether [y] is over the row, down to its end. */
    fun covers(y: Float) = words.view?.let { it.isVisible && y <= it.bottom } == true

    fun onKeyDown(time: Long) = sharedRow.onKeyDown(time)

    /**
     * Decides whether the row shows the words or, sharing it, the tools, then fills the bar. Runs
     * whenever either side's state changes.
     */
    fun refresh() {
        val bar = words.view ?: return
        val enabled = isEnabled
        val showWords = if (sharedRow.isBuilt) {
            sharedRow.show(bar, hasWords = enabled && words.hasContent)
        } else {
            bar.isVisible = enabled
            enabled
        }
        if (showWords) words.render()
    }

    /** A word is now worth more than an offer for a field already written in. */
    fun preferWords() = words.offers.preferWords()

    /** Another field than the last is being written in. */
    fun startField() {
        words.offers.startField()
        refresh()
    }

    /** Puts what other apps offer for the field in the bar; none gives it back to the words. */
    fun showInlineOffers(offers: List<View>) {
        words.offers.setInline(offers)
        refresh()
    }

    fun offerCopiedText(copied: ClipOffer.Copied?) {
        words.offers.offerCopied(copied)
        refresh()
    }

    /** What this field had in it when its app closed. */
    fun offerLostText(text: String?) {
        if (words.offers.offerLost(text)) refresh()
    }

    /** What there is for selected text: the [marks] for bold and the like if the app reads them, the [letters] of [FancyText], what to do with its [lines], and whether it [pins] it. */
    fun offerFormatting(marks: Boolean, letters: Boolean, lines: List<TextLines.Action>, pins: Boolean) {
        if (words.offers.offerFormatting(marks, letters, lines, pins)) refresh()
    }

    /** Says once that Kibo stopped writing [held] by itself; [onUndo] puts things back. */
    override fun announceHeld(held: LearnedVocabulary.Held, onUndo: () -> Unit) {
        if (held.swipedAs == null) {
            words.notice.announce(R.string.held_notice, held.word, onUndo = onUndo)
        } else {
            words.notice.announce(R.string.swapped_notice, held.swipedAs, held.word, onUndo = onUndo)
        }
    }

    override fun removeSuggestion(word: String) =
        updateSuggestions(words.candidates.filterNot { it.equals(word, ignoreCase = true) })

    /** Shows the pill that restores [originalWord], beside other readings of it to pick instead. */
    override fun setAutoCorrectRevertCandidate(originalWord: String?, alternatives: List<String>) {
        correctionMenu.close()
        words.revert.set(originalWord, alternatives)
        refresh()
    }

    override fun offerUndo(original: String?, written: String?) {
        if (words.offerUndo(original, written)) refresh()
    }

    /** The cursor landed on a correction, if any: it gets its menu in place of the pill, or [withPill] too. */
    fun onTextTapped(dragged: Boolean, withPill: Boolean) {
        val original = words.revert.original ?: return
        val others = words.revert.alternatives
        if (withPill) return correctionMenu.open(original, others, dragged, onLeft = {}, onRefused = {})
        fun showPill(word: String?) {
            words.revert.set(word, others)
            refresh()
        }
        // Those on show were for where the cursor was before.
        words.setCandidates(emptyList(), autoReplace = false)
        showPill(null)
        correctionMenu.open(original, others, dragged, onLeft = { corrections?.leaveCorrection() }, onRefused = { showPill(original) })
    }

    override fun updateSuggestions(candidates: List<String>, willAutoReplace: Boolean) {
        // The words listed, and the one held, were for the text as it was.
        if (candidates != words.candidates) {
            suggestionMenu.close()
            if (panels.open == Panel.MORE_WORDS) host.switchTo(Panel.NONE)
        }
        // They come after every change of the text.
        panels.undoHistory.refresh()
        toolbar.refreshUndo()
        words.setCandidates(candidates, willAutoReplace)
        refresh()
    }

    override fun offerStickers(names: List<String>) {
        if (words.extras.offerStickers(names)) refresh()
    }

    override fun offerEmoji(emoji: List<String>) {
        if (words.extras.offerEmoji(emoji)) refresh()
    }

    override fun offerClips(clips: List<ClipCompletion>) {
        if (words.extras.offerClips(clips)) refresh()
    }

    override fun offerReminder(reminder: Reminders.Reminder?) {
        if (words.extras.offerReminder(reminder)) refresh()
    }
}
