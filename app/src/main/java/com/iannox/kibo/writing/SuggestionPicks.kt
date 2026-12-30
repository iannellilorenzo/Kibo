package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.emoji.EmojiWords
import com.iannox.kibo.learning.WritingStats.Stat

/** Writes what is picked from the suggestion bar: a word, an answer, an emoji, the same word in another case. */
internal class SuggestionPicks(private val state: WritingState) {
    private val context = state.context
    private val engine = state.engine
    private val corrections = state.corrections
    private val glidedWord = state.glidedWord
    private val softSpaces = state.softSpaces
    private val learning = state.learning
    private val suggestions = state.suggestions

    /** Writes [chosenWord], tapped on the bar, where the bar offered it. */
    fun write(chosenWord: String) {
        if (suggestions.isCaseOffer(chosenWord)) {
            recaseWord(chosenWord)
            return
        }
        val before = state.textBefore()
        val workedOut = suggestions.workedOut(before)
        when (chosenWord) {
            workedOut?.result?.trim() -> return writeOver(workedOut.written, workedOut.result)
            workedOut?.equation?.trim() -> return writeOver("", workedOut.equation.orEmpty())
        }
        // To Unicode the sign of ℹ️ is a letter.
        if (chosenWord.none { it.isLetter() && it != 'ℹ' }) {
            commitEmoji(chosenWord)
            return
        }
        val ic = state.connection() ?: return
        if (glidedWord.isAtCursor(ic)) {
            state.glideReview.clear()
            glidedWord.swap(ic, chosenWord)?.let { learning.onGlideSwapped(it, chosenWord) }
            suggestions.offerGlidedEmoji()
            return
        }
        writePicked(ic, before, chosenWord)
    }

    /** [chosenWord], picked from the bar, takes the place of what it was offered for at the end of [before]. */
    private fun writePicked(ic: InputConnection, before: String, chosenWord: String) {
        val (typed, token) = state.wordAndToken(before)
        // The bar may offer to correct the word before too.
        val ofBoth = suggestions.correctionOf(before)?.takeIf { ' ' in it.original }
        if (chosenWord == ofBoth?.text?.substringAfterLast(' ')) learning.keepBare(ofBoth.original.substringBefore(' '))
        val replaced = when (chosenWord) {
            state.shortcutFor(token)?.word -> token.length
            ofBoth?.text -> ofBoth.original.length
            else -> typed.length
        }
        val prevWord = state.previousWord(replaced)
        val after = state.textAfter(ic)
        // Inside a word it stands for all of it, unless picked to part what is before the cursor from the rest.
        val rest = if (typed.isEmpty() || chosenWord.equals(typed, ignoreCase = true)) 0 else TextScan.restOfWord(after)
        val next = after.getOrNull(rest)
        val takesSpace = bringsSpace && (next == null || next !in TextScan.WORD_END_PUNCTUATION)
        // The space already there becomes the word's own, so the next key finds the text as after any pick.
        val removed = if (takesSpace && next == ' ') rest + 1 else rest

        ic.replaceAround(replaced, removed, if (takesSpace) "$chosenWord " else chosenWord)
        learning.settleUndoneCorrection(chosenWord)
        learning.settleDeletedGlide(prevWord, chosenWord)
        learning.restoreIfRemoved(chosenWord)
        learning.onChosenWritten(prevWord, chosenWord, WordLearning.PICKED)
        if (takesSpace) {
            suggestions.reset()
            softSpaces.inserted(chosenWord)
        } else {
            suggestions.picked = TextScan.wordAtEnd(chosenWord)
            suggestions.refresh()
            softSpaces.clear()
        }
    }

    private val bringsSpace get() = WritingSettings.SPACE_AFTER_PICK.get(context)

    /** Puts the [result] of a sum or a conversion in the place of [written], which ends the text before the cursor. */
    private fun writeOver(written: String, result: String) {
        val ic = state.connection() ?: return
        ic.replaceAround(written.length, 0, result)
        suggestions.reset()
        softSpaces.clear()
    }

    /** An emoji picked from the bar follows the word, which stays as typed. One asked for by name takes the name's place. */
    private fun commitEmoji(emoji: String) {
        val ic = state.connection() ?: return
        val before = state.textBefore()
        val asked = suggestions.askedEmoji(before)
        val glided = glidedWord.take(ic)
        val typed = TextScan.wordAtEnd(before)
        val after = state.textAfter(ic)
        // After a space, what follows the cursor is another word.
        val rest = if (typed.isEmpty()) "" else after.take(TextScan.restOfWord(after))
        val removed = if (bringsSpace && after.getOrNull(rest.length) == ' ') rest.length + 1 else rest.length
        val space = if (bringsSpace) " " else ""
        if (asked != null) {
            replaceName(ic, asked, glided, emoji, space, removed)
        } else {
            val word = typed + rest
            when {
                // Counted and learned as it was swiped.
                glided != null -> learning.settleDeletedGlide(glided.prevWord, glided.word)
                word.isNotEmpty() -> {
                    learning.count(Stat.WORDS)
                    if (word.length >= 2) learning.onWritten(state.previousWord(typed.length), word, WordLearning.TYPED)
                }
            }
            val followsWord = rest.isNotEmpty() || before.isNotEmpty() && !before.last().isWhitespace()
            val parting = if (followsWord) " " else ""
            ic.replaceAround(0, removed, "$rest$parting$emoji$space")
            if (learning.allowed) EmojiWords.onPicked(context, before, emoji)
        }
        EmojiSettings.recordRecentEmoji(context, emoji)
        suggestions.reset()
        if (bringsSpace) softSpaces.inserted(emoji) else softSpaces.clear()
    }

    /**
     * A second colon, as in ":cuore:", takes the emoji in the middle of the bar. False if none was asked for.
     * [glided] is the name, if it was swiped.
     */
    fun closeName(ic: InputConnection, glided: GlidedWord.Glide?): Boolean {
        if (!SuggestionSettings.EMOJI_CLOSING_COLON.get(context)) return false
        val asked = suggestions.askedEmoji(state.textBefore()) ?: return false
        val emoji = suggestions.emojiNamed(asked) ?: return false
        replaceName(ic, asked, glided, emoji)
        EmojiSettings.recordRecentEmoji(context, emoji)
        suggestions.reset()
        softSpaces.clear()
        return true
    }

    /** Writes [emoji] over the name [asked] with and its colon, and [removed] chars after the cursor. */
    private fun replaceName(ic: InputConnection, asked: String, glided: GlidedWord.Glide?, emoji: String, space: String = "", removed: Int = 0) {
        glided?.let(learning::onGlideDropped)
        ic.replaceAround(asked.length + 1, removed, emoji + space)
        if (learning.allowed) EmojiSettings.recordNamedEmoji(context, asked, emoji)
    }

    /**
     * Shift was pressed: with the cursor in a word or beside it, the bar offers that word in the
     * case the key now shows. False when there is nothing to offer.
     */
    fun offerCase(): Boolean {
        val ic = state.connection() ?: return false
        if (state.field.literal || !SuggestionSettings.SUGGESTIONS_ENABLED.get(context) || !WritingSettings.SHIFT_WORD_CASE.get(context)) return false
        if (!ic.getSelectedText(0).isNullOrEmpty()) return false
        val (start, rest) = wordAround(ic)
        val word = start + rest
        // Shift may have come on by itself at the start of a sentence: the first press then turns it
        // off, but a capital is what the word lacks.
        val recased = TextCase.forShift(word, engine.getShiftState())
            ?: TextCase.forShift(word, KrustBridge.SHIFT_ONCE).takeUnless { suggestions.offersCase }
        if (recased != null) {
            corrections.leave()
            suggestions.offerCase(recased)
            return true
        }
        if (suggestions.offersCase) {
            suggestions.endCaseOffer()
            corrections.land(ic, state.cursorIn(ic) ?: -1)
        }
        return false
    }

    /** The word the cursor is in or beside, in its parts before and after it. */
    private fun wordAround(ic: InputConnection): Pair<String, String> {
        val after = state.textAfter(ic)
        return TextScan.wordAtEnd(state.textBefore()) to after.take(TextScan.restOfWord(after))
    }

    /** Puts the word at the cursor in the case of [recased]. The cursor stays where it was in it. */
    private fun recaseWord(recased: String) {
        val ic = state.connection() ?: return
        val (start, rest) = wordAround(ic)
        if (!(start + rest).equals(recased, ignoreCase = true)) return suggestions.refresh()
        val cursor = state.cursorIn(ic)
        val glided = rest.isEmpty() && glidedWord.isAtCursor(ic)
        ic.inBatch {
            ic.deleteSurroundingText(start.length, rest.length)
            ic.commitText(recased, 1)
            if (rest.isNotEmpty() && cursor != null) ic.setSelection(cursor, cursor)
        }
        if (glided) {
            glidedWord.onRecased(recased)
            suggestions.recaseGlided(like = recased)
        }
        // Shift was for this word, not for the next letter. Caps lock stays.
        if (engine.setAutoShift(false)) state.keys()?.updateShiftVisuals()
        suggestions.endCaseOffer()
    }
}
