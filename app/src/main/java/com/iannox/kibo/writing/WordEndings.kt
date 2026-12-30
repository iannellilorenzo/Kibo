package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection
import com.iannox.kibo.learning.WritingStats.Stat
import com.iannox.kibo.words.LanguageSettings

/**
 * Ends the word before the cursor, with what comes of it: a shortcut opened up, a slip corrected, a
 * new word learned. [styleCorrection] marks a corrected word (first) with what was typed (second).
 */
internal class WordEndings(private val state: WritingState, private val styleCorrection: (String, String) -> CharSequence) {
    private val context = state.context
    private val corrections = state.corrections
    private val glidedWord = state.glidedWord
    private val softSpaces = state.softSpaces
    private val learning = state.learning
    private val suggestions = state.suggestions

    /**
     * Ends the word before the cursor with [separator] (a space, punctuation, or "" where Enter
     * follows), replacing it with a shortcut or, if [correct], a clear correction first. False when
     * nothing was committed: the caller then types the separator itself.
     */
    fun end(separator: String, correct: Boolean = true): Boolean {
        val ic = state.connection() ?: return false
        val before = state.textBefore()
        val (typed, token) = state.wordAndToken(before)
        val prevWord = if (state.field.learningAllowed) state.previousWord(token.length) else ""
        state.shortcutFor(token)?.let {
            expandShortcut(ic, token, it.word, separator, prevWord)
            return true
        }

        val insisted = typed == learning.insistedWord
        // Decided before an undone correction is settled, as the bar did. On a correction made already
        // the bar offers its original instead: the word stays.
        val correction = if (correct && corrections.active == null) suggestions.correctionOf(before, separator) else null
        val insideToken = TextScan.isInsideToken(typed, token)
        if (insideToken) learning.dropUndoneCorrection() else learning.settleUndoneCorrection(typed)
        if (correction != null) {
            val wordBefore = if (correction.original == typed) prevWord else state.previousWord(correction.original.length)
            writeCorrection(ic, correction, separator, wordBefore)
            return true
        }

        if (!insideToken && typed != suggestions.picked) learnTyped(typed, prevWord, insisted)
        suggestions.reset()
        return false
    }

    private fun expandShortcut(ic: InputConnection, token: String, word: String, separator: String, prevWord: String) {
        learning.dropUndoneCorrection()
        ic.replaceAround(token.length, 0, word + separator)
        learning.onWritten(prevWord, word, WordLearning.PICKED)
        learning.count(Stat.WORDS)
        suggestions.reset()
    }

    private fun writeCorrection(ic: InputConnection, correction: WordSuggestions.Correction, separator: String, wordBefore: String) {
        val original = correction.original
        val cursorBefore = state.cursorIn(ic) ?: -1
        val styled = styleCorrection(correction.text, original)
        ic.inBatch {
            ic.deleteSurroundingText(original.length, 0)
            ic.commitText(styled, 1)
            ic.commitText(separator, 1)
        }
        if (cursorBefore >= original.length) {
            corrections.add(original, correction.text, wordBefore, separator, start = cursorBefore - original.length)
            state.undoArmed = true
        }
        learning.onTapped(original, correction.text, tapsOf(original))
        learning.settleDeletedGlide(wordBefore, correction.text)
        learning.onChosenWritten(wordBefore, correction.text, WordLearning.CORRECTED)
        suggestions.reset()
    }

    private fun tapsOf(word: String) = state.keys()?.getTapCoordsForWordLength(word.length)

    /** [insisted]: kept after undoing its correction. It is no slip, so one use is enough to know it by. */
    private fun learnTyped(typed: String, prevWord: String, insisted: Boolean) {
        if (typed.isNotEmpty()) learning.count(Stat.WORDS)
        learning.onTapped(typed, typed, tapsOf(typed))
        if (typed.length < 2) return
        learning.settleDeletedGlide(prevWord, typed)
        learning.onWritten(prevWord, typed, if (insisted) WordLearning.INSISTED else WordLearning.TYPED)
    }

    /**
     * Enter ends a word as Space does where it starts a [newLine]. Where it sends, the text goes as
     * the user sees it: the word is only learned, unless it may be a user name or an address, or
     * Space would have written another.
     */
    fun endAtEnter(newLine: Boolean) {
        if (newLine) {
            end("")
            // Backspace takes the new line back, not the correction before it.
            state.undoArmed = false
            return
        }
        val before = state.textBefore()
        val (typed, token) = state.wordAndToken(before)
        if (!state.field.autoCorrectAllowed || TextScan.isInsideToken(typed, token)) {
            learning.dropUndoneCorrection()
            return
        }
        val insisted = typed == learning.insistedWord
        val spaceKeepsIt = suggestions.correctionOf(before) == null
        learning.settleUndoneCorrection(typed)
        val isShortcut = state.shortcutFor(token) != null
        if (insisted || !isShortcut && spaceKeepsIt) {
            learnTyped(typed, state.previousWord(token.length), insisted)
        } else if (typed.isNotEmpty()) {
            learning.count(Stat.WORDS)
        }
    }

    /**
     * A word typed right before a swipe ends there, corrected as Space would (as on Gboard) unless
     * the user turned that off.
     */
    fun endBeforeGlide() {
        val ic = state.connection() ?: return
        softSpaces.clear()
        val kept = glidedWord.take(ic)
        // The word goes on with the swiped one.
        if (!WritingSettings.SPACE_AROUND_GLIDE.get(context)) return
        val before = state.textBefore(3)
        val cutShort = TextScan.endsCutShort(before) && "IT" in LanguageSettings.getWritingLanguages(context)
        var ended = false
        if (kept != null) {
            learning.settleDeletedGlide(kept.prevWord, kept.word)
        } else if (cutShort || before.lastOrNull()?.isLetter() == true) {
            ended = end(" ", correct = WritingSettings.CORRECT_BEFORE_GLIDE.get(context))
        }
        // After a letter the swiped word brings its own space; after an apostrophe it would not.
        if (cutShort && !ended) ic.commitText(" ", 1)
        state.undoArmed = false
    }
}
