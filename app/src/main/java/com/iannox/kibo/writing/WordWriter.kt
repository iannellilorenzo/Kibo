package com.iannox.kibo.writing

import android.content.Context
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.WritingEngine
import com.iannox.kibo.answers.Sums
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.keyboard.FieldKind
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.SwipeTrust
import com.iannox.kibo.learning.WritingStats.Stat
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.PersonalWords
import kotlin.math.abs

/**
 * Writes what the keys, the swipes and the suggestion bar ask for: it ends words, corrects them,
 * puts the spaces around them and takes back what the user undoes. [styleCorrection] marks a
 * corrected word (first) with what was typed (second).
 */
internal class WordWriter(
    private val context: Context,
    private val engine: WritingEngine,
    private val cursorEditor: CursorEditor,
    private val bar: () -> WritingBar?,
    private val keys: () -> TypedKeys?,
    private val connection: () -> InputConnection?,
    /** The selection as last followed, for fields that do not tell theirs. */
    private val followed: () -> TextSelection? = { null },
    /** Runs an edit once the field can take it: one before may have made the app start it over. */
    private val inTurn: (() -> Unit) -> Unit = { it() },
    private val styleCorrection: (String, String) -> CharSequence
) {
    private val corrections = AutoCorrections(CorrectionSpans::at) { rec ->
        if (rec != null) showRevertOptions(rec) else bar()?.setAutoCorrectRevertCandidate(null)
    }
    private val glidedWord = GlidedWord()
    private val softSpaces = SoftSpaces()
    private val autoPairs = AutoPairs()
    private val lists = ListLines()
    private val learning = WordLearning(context, engine, ::announce)
    private val suggestions = WordSuggestions(
        context, engine, bar, keys, glidedWord,
        isDeclined = learning::isDeclined, keepsBare = learning::keepsBare, textBefore = { textBefore() },
        textAfter = { connection()?.let(::textAfter).orEmpty() }
    )
    private var field = WritingField()

    // Set by a correction and cleared by the next key, so only an immediate Backspace undoes it.
    private var undoArmed = false

    // The next move of the cursor is likely its doing.
    private var keyPressed = false

    /**
     * With the [sameText] as before, as when the keyboard was only closed or turned, a swiped or
     * picked word still gets its space from what follows: both are checked against the text when used.
     */
    fun startField(field: WritingField, sameText: Boolean = false) {
        this.field = field
        suggestions.field = field
        if (!sameText) {
            glidedWord.clear()
            softSpaces.clear()
        }
        autoPairs.clear()
        lists.clear()
        undoArmed = false
        learning.startField(field.learningAllowed)
    }

    /**
     * Once the keyboard is laid out for the field: what the bar and Shift show at its cursor.
     * [sameField] when it was the last one written in too.
     */
    fun showField(sameField: Boolean = false) {
        // Read anew even if the word is the same: the field, the settings or the bar itself may not be.
        suggestions.refresh()
        if (sameField) corrections.leave() else corrections.clear()
        if (!field.literal) connection()?.let { ic -> cursorIn(ic)?.let { corrections.reopen(ic, at = it) } }
        updateAutoShift()
    }

    /** Asked of the field: as a tap opens the keyboard, EditorInfo still has the cursor from before it. */
    private fun cursorIn(ic: InputConnection): Int? = TextSelection.of(ic, followed())?.end

    /** The app started the same field over: all that is kept is checked against the text when used. */
    fun resumeField() {
        suggestions.refresh()
        updateAutoShift()
    }

    fun onLanguageChanged() = suggestions.refresh()

    /** A tool or a paste is about to act: what the last key left pending no longer applies. */
    fun interrupt() {
        softSpaces.clear()
        lists.clear()
        undoArmed = false
        glidedWord.clear()
    }

    /** Text the keys did not write is at the cursor now. */
    fun onPasted() = suggestions.reset()

    /** Corrections and glides undone or redone are no longer what the bar and pill track. */
    fun onHistoryEdit() {
        corrections.leave()
        autoPairs.clear()
        lists.clear()
        suggestions.reset()
    }

    fun onSelectionChanged(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int) {
        if (newStart == newEnd) updateAutoShift()
        autoPairs.onSelectionChanged(connection())
        val typed = keyPressed && abs(newStart - oldStart) <= 1
        keyPressed = false
        if (corrections.onSelectionChanged(connection(), oldStart, oldEnd, newStart, newEnd, typed)) suggestions.sync()
        // Told of the new line: the next move of the cursor is that of the mark.
        connection()?.let(lists::follow)
    }

    /**
     * Mirrors the editor's caps mode into the one-shot shift wherever the cursor lands: after a
     * tap into the text, a deletion back to a sentence start, or text the keyboard committed.
     */
    private fun updateAutoShift() {
        if (!WritingSettings.AUTO_CAPS.get(context)) return
        val ic = connection()
        val capitalize = field.capsRequest != 0 &&
            (ic?.let(lists::startsWithCapital) ?: ((ic?.getCursorCapsMode(field.capsRequest) ?: 0) != 0))
        if (engine.setAutoShift(capitalize)) keys()?.updateShiftVisuals()
    }

    /** By default as far back as both the bar and Space read, so that they see the same token. */
    private fun textBefore(length: Int = 64): String = connection()?.getTextBeforeCursor(length, 0)?.toString().orEmpty()

    private fun textAfter(ic: InputConnection): String = ic.getTextAfterCursor(64, 0)?.toString().orEmpty()

    /** The word before the cursor once the last [skip] chars are ignored; "" at a sentence start. */
    fun previousWord(skip: Int): String = TextScan.previousWord(textBefore(), skip)

    /** The word and the token at the end of [before], what is before the cursor. */
    private fun wordAndToken(before: String): Pair<String, String> =
        TextScan.wordAtEnd(before) to before.takeLastWhile { !it.isWhitespace() }

    /** Kibo just stopped writing a word by itself: the bar says so, in case that was not meant. */
    private fun announce(held: LearnedVocabulary.Held) {
        bar()?.announceHeld(held) {
            LearnedVocabulary.release(context, held)
            suggestions.refresh()
        }
    }

    /** Carries out what the engine made of a key; false when nothing changed. */
    fun onKey(action: Int, payload: Int): Boolean {
        val ic = connection() ?: return false
        softSpaces.keyPressed()
        lists.keyPressed(ic)
        keyPressed = action != KrustBridge.ACTION_MOVE_CURSOR
        val justCorrected = undoArmed
        undoArmed = false
        val glided = glidedWord.take(ic)
        if (glided != null && (action == KrustBridge.ACTION_COMMIT_CHAR || action == KrustBridge.ACTION_ENTER)) {
            learning.settleDeletedGlide(glided.prevWord, glided.word)
        }
        return when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                writeChar(ic, payload, glided, justCorrected)
                true
            }
            KrustBridge.ACTION_BACKSPACE -> deleteBack(ic, glided, justCorrected)
            KrustBridge.ACTION_DELETE_WORD -> deleteWord(ic, glided)
            KrustBridge.ACTION_MOVE_CURSOR -> cursorEditor.moveBy(ic, payload).also { suggestions.sync() }
            KrustBridge.ACTION_ENTER -> {
                pressEnter(ic, glided)
                true
            }
            else -> false
        }
    }

    private fun writeChar(ic: InputConnection, codePoint: Int, glided: GlidedWord.Glide?, justCorrected: Boolean) {
        cursorEditor.stopSelecting()
        val text = String(Character.toChars(codePoint))
        if (field.literal) {
            ic.commitText(text, 1)
            return
        }
        val closedPair = autoPairs.stepOver(ic, text)
        val ch = text[0]
        when {
            glided != null -> commitAfterGlidedWord(ic, glided, text)
            text == " " -> commitSpace(ic)
            softSpaces.punctuate(ic, ch) -> suggestions.reset()
            ch in TextScan.WORD_END_PUNCTUATION && handleWordEndWithAutoCorrect(text) -> {}
            else -> {
                if (justCorrected && Character.isLetterOrDigit(codePoint) && corrections.lastSeparator != " ") {
                    revertLastAutoCorrection(ic, keepSeparator = true)
                }
                if (closedPair || !autoPairs.open(ic, text, WritingSettings.getAutoPairs(context))) ic.commitText(text, 1)
                // An apostrophe continues the word ("l'" -> "l'ho") and keeps its taps.
                val hasSuggestions = Character.isLetter(codePoint) || ch in TextScan.APOSTROPHES || Sums.mayEndWith(ch)
                if (hasSuggestions) suggestions.sync() else suggestions.reset()
            }
        }
    }

    private fun deleteBack(ic: InputConnection, glided: GlidedWord.Glide?, justCorrected: Boolean): Boolean {
        cursorEditor.stopSelecting()
        if (lists.takeBack(ic)) {
            suggestions.reset()
            return true
        }
        if (justCorrected && WritingSettings.UNDO_AUTOCORRECT.get(context) && revertLastAutoCorrection(ic, keepSeparator = false)) {
            suggestions.sync()
            return true
        }
        // Backspace right after a glide takes its whole word. The space in front stays, so the
        // next swipe or word lands where this one was.
        if (glided != null) {
            ic.deleteSurroundingText(glided.word.length, 0)
            learning.onGlideDeleted(glided)
            suggestions.reset()
            return true
        }
        val deleted = autoPairs.deletePair(ic) || cursorEditor.deleteCharBefore(ic)
        suggestions.sync()
        return deleted
    }

    private fun deleteWord(ic: InputConnection, glided: GlidedWord.Glide?): Boolean {
        cursorEditor.stopSelecting()
        val deleted = cursorEditor.deleteWordBefore(ic)
        if (glided != null) learning.onGlideDeleted(glided)
        suggestions.sync()
        return deleted
    }

    private fun pressEnter(ic: InputConnection, glided: GlidedWord.Glide?) {
        cursorEditor.stopSelecting()
        val imeAction = engine.getImeAction()
        if (glided == null && !field.literal) endWordAtEnter(newLine = imeAction == 0)
        suggestions.reset()
        val setting = WritingSettings.LISTS.get(context)
        val goesOn = imeAction == 0 && field.kind == FieldKind.TEXT && setting != WritingSettings.LISTS_NEVER
        if (goesOn && lists.enter(ic, withNumbers = setting == WritingSettings.LISTS_NUMBERS_TOO)) return
        if (imeAction != 0) ic.performEditorAction(imeAction) else ic.pressKey(KeyEvent.KEYCODE_ENTER)
    }

    /**
     * What follows a glided word, Gboard's way: a letter or digit starts the next word after a
     * space, Space writes just the space (the glide already picked the word: nothing to correct),
     * and punctuation sticks to the word.
     */
    private fun commitAfterGlidedWord(ic: InputConnection, glided: GlidedWord.Glide, text: String) {
        val startsNextWord = Character.isLetterOrDigit(text.codePointAt(0))
        ic.commitText(if (startsNextWord) " $text" else text, 1)
        if (startsNextWord) {
            suggestions.refresh()
        } else {
            suggestions.reset()
            if (text == " ") softSpaces.typed(glided.word)
        }
    }

    private fun commitSpace(ic: InputConnection) {
        if (softSpaces.confirm(ic)) return
        if (softSpaces.period(ic, WritingSettings.DOUBLE_SPACE_PERIOD.get(context))) {
            suggestions.reset()
            return
        }
        if (!handleWordEndWithAutoCorrect(" ")) {
            ic.commitText(" ", 1)
        }
        softSpaces.typed(ic)
    }

    /**
     * Ends the word before the cursor with [separator] (a space, punctuation, or "" where Enter
     * follows), replacing it with a shortcut or, if [correct], a clear correction first. False when
     * nothing was committed: the caller then types the separator itself.
     */
    private fun handleWordEndWithAutoCorrect(separator: String, correct: Boolean = true): Boolean {
        val ic = connection() ?: return false
        val before = textBefore()
        val (typed, token) = wordAndToken(before)
        val prevWord = if (field.learningAllowed) previousWord(token.length) else ""
        shortcutFor(token)?.let {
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
            val wordBefore = if (correction.original == typed) prevWord else previousWord(correction.original.length)
            writeCorrection(ic, correction, separator, wordBefore)
            return true
        }

        if (!insideToken) learnTyped(typed, prevWord, insisted)
        suggestions.reset()
        return false
    }

    private fun shortcutFor(token: String) = PersonalWords.matchShortcut(context, token, LanguageSettings.getWritingLanguages(context))

    private fun expandShortcut(ic: InputConnection, token: String, word: String, separator: String, prevWord: String) {
        learning.dropUndoneCorrection()
        ic.replaceAround(token.length, 0, word + separator)
        learning.onWritten(prevWord, word, WordLearning.PICKED)
        learning.count(Stat.WORDS)
        suggestions.reset()
    }

    private fun writeCorrection(ic: InputConnection, correction: WordSuggestions.Correction, separator: String, wordBefore: String) {
        val original = correction.original
        val cursorBefore = cursorIn(ic) ?: -1
        val styled = styleCorrection(correction.text, original)
        ic.inBatch {
            ic.deleteSurroundingText(original.length, 0)
            ic.commitText(styled, 1)
            ic.commitText(separator, 1)
        }
        if (cursorBefore >= original.length) {
            corrections.add(original, correction.text, wordBefore, separator, start = cursorBefore - original.length)
            undoArmed = true
        }
        learning.settleDeletedGlide(wordBefore, correction.text)
        learning.onChosenWritten(wordBefore, correction.text, WordLearning.CORRECTED)
        suggestions.reset()
    }

    /** [insisted]: kept after undoing its correction. It is no slip, so one use is enough to know it by. */
    private fun learnTyped(typed: String, prevWord: String, insisted: Boolean) {
        if (typed.isNotEmpty()) learning.count(Stat.WORDS)
        if (typed.length < 2) return
        learning.settleDeletedGlide(prevWord, typed)
        learning.onWritten(prevWord, typed, if (insisted) WordLearning.INSISTED else WordLearning.TYPED)
    }

    /**
     * Enter ends a word as Space does where it starts a [newLine]. Where it sends, the text goes as
     * the user sees it: the word is only learned, unless it may be a user name or an address, or
     * Space would have written another.
     */
    private fun endWordAtEnter(newLine: Boolean) {
        if (newLine) {
            handleWordEndWithAutoCorrect("")
            // Backspace takes the new line back, not the correction before it.
            undoArmed = false
            return
        }
        val before = textBefore()
        val (typed, token) = wordAndToken(before)
        if (!field.autoCorrectAllowed || TextScan.isInsideToken(typed, token)) {
            learning.dropUndoneCorrection()
            return
        }
        val insisted = typed == learning.insistedWord
        val spaceKeepsIt = suggestions.correctionOf(before) == null
        learning.settleUndoneCorrection(typed)
        val isShortcut = shortcutFor(token) != null
        if (insisted || !isShortcut && spaceKeepsIt) {
            learnTyped(typed, previousWord(token.length), insisted)
        } else if (typed.isNotEmpty()) {
            learning.count(Stat.WORDS)
        }
    }

    /**
     * Puts back what was typed before the autocorrection that just ended a word. Backspace drops
     * the separator with it; text typed straight after punctuation ([keepSeparator]) means the
     * word was part of a token such as "kibo.rs", which is not corrected.
     */
    private fun revertLastAutoCorrection(ic: InputConnection, keepSeparator: Boolean): Boolean {
        val rec = corrections.revertLast(ic, keepSeparator) ?: return false
        if (corrections.active === rec) dismissCorrection()
        learning.onCorrectionUndone(rec)
        return true
    }

    /** The words a swipe reads as, best first: shown while the finger moves, the first written once it lifts. */
    fun onGlide(
        decoded: List<String>,
        initialCharCommitted: Boolean,
        shiftState: Int,
        isFinal: Boolean
    ) {
        connection()?.let(lists::keyPressed)
        val candidates = SwipeTrust.bestFirst(context, decoded)
        val shiftedWords = candidates.map { applyShiftToWord(it, shiftState) }
        if (!isFinal) {
            // The bar now shows the swipe's words: a word typed before it must not be corrected
            // from them (it would become the glided word, written twice).
            suggestions.forget()
            bar()?.updateSuggestions(shiftedWords.take(3), willAutoReplace = shiftedWords.isNotEmpty())
            return
        }

        // Outside the glide's batch, so undo sees the letter the swipe started on leave with it.
        if (initialCharCommitted) inTurn { connection()?.deleteSurroundingText(1, 0) }
        val top = shiftedWords.firstOrNull()
        if (top == null) {
            inTurn(suggestions::refresh)
            return
        }
        inTurn(::endWordBeforeGlide)
        inTurn { writeGlide(top, candidates, shiftedWords) }
    }

    /**
     * A word typed right before a swipe ends there, corrected as Space would (as on Gboard) unless
     * the user turned that off.
     */
    private fun endWordBeforeGlide() {
        val ic = connection() ?: return
        softSpaces.clear()
        val kept = glidedWord.take(ic)
        val before = textBefore(3)
        val cutShort = TextScan.endsCutShort(before) && "IT" in LanguageSettings.getWritingLanguages(context)
        var ended = false
        if (kept != null) {
            learning.settleDeletedGlide(kept.prevWord, kept.word)
        } else if (cutShort || before.lastOrNull()?.isLetter() == true) {
            ended = handleWordEndWithAutoCorrect(" ", correct = WritingSettings.CORRECT_BEFORE_GLIDE.get(context))
        }
        // After a letter the swiped word brings its own space; after an apostrophe it would not.
        if (cutShort && !ended) ic.commitText(" ", 1)
        undoArmed = false
    }

    private fun writeGlide(top: String, candidates: List<String>, shiftedWords: List<String>) {
        val ic = connection() ?: return
        val glide = glidedWord.write(ic, top, previousWord(0), candidates)
        learning.onGlided(glide, keys()?.lastGlideTrace)
        keys()?.clearLetterTaps()
        suggestions.showGlided(shiftedWords)
    }

    private fun applyShiftToWord(word: String, shiftState: Int): String = when {
        shiftState == KrustBridge.SHIFT_CAPS -> word.uppercase()
        shiftState > KrustBridge.SHIFT_OFF -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    /**
     * Shift was pressed: with the cursor in a word or beside it, the bar offers that word in the
     * case the key now shows. False when there is nothing to offer.
     */
    fun onShiftPressed(): Boolean {
        val ic = connection() ?: return false
        if (field.literal || !SuggestionSettings.SUGGESTIONS_ENABLED.get(context) || !WritingSettings.SHIFT_WORD_CASE.get(context)) return false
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
            corrections.land(ic, cursorIn(ic) ?: -1)
        }
        return false
    }

    /** The word the cursor is in or beside, in its parts before and after it. */
    private fun wordAround(ic: InputConnection): Pair<String, String> {
        val after = textAfter(ic)
        return TextScan.wordAtEnd(textBefore()) to after.take(TextScan.restOfWord(after))
    }

    /** Puts the word at the cursor in the case of [recased]. The cursor stays where it was in it. */
    private fun recaseWord(recased: String) {
        val ic = connection() ?: return
        val (start, rest) = wordAround(ic)
        if (!(start + rest).equals(recased, ignoreCase = true)) return suggestions.refresh()
        val cursor = cursorIn(ic)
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
        if (engine.setAutoShift(false)) keys()?.updateShiftVisuals()
        suggestions.endCaseOffer()
    }

    fun onSuggestionPicked(chosenWord: String) {
        if (suggestions.isCaseOffer(chosenWord)) {
            recaseWord(chosenWord)
            return
        }
        if (corrections.active != null) {
            replaceActiveCorrection(chosenWord, reverting = false)
            return
        }
        val before = textBefore()
        val workedOut = suggestions.workedOut(before)
        when (chosenWord) {
            workedOut?.result?.trim() -> return writeOver(workedOut.written, workedOut.result)
            workedOut?.equation?.trim() -> return writeOver("", workedOut.equation.orEmpty())
        }
        if (chosenWord.none(Char::isLetter)) {
            commitEmojiAfterWord(chosenWord)
            return
        }
        val ic = connection() ?: return
        if (glidedWord.isAtCursor(ic)) {
            glidedWord.swap(ic, chosenWord)?.let { learning.onGlideSwapped(it, chosenWord) }
            return
        }
        writePicked(ic, before, chosenWord)
    }

    /** [chosenWord], picked from the bar, takes the place of what it was offered for at the end of [before]. */
    private fun writePicked(ic: InputConnection, before: String, chosenWord: String) {
        val (typed, token) = wordAndToken(before)
        // The bar may offer to correct the word before too.
        val ofBoth = suggestions.correctionOf(before)?.takeIf { ' ' in it.original }
        if (chosenWord == ofBoth?.text?.substringAfterLast(' ')) learning.keepBare(ofBoth.original.substringBefore(' '))
        val replaced = when (chosenWord) {
            shortcutFor(token)?.word -> token.length
            ofBoth?.text -> ofBoth.original.length
            else -> typed.length
        }
        val prevWord = previousWord(replaced)
        val after = textAfter(ic)
        // Inside a word it stands for all of it, unless picked to part what is before the cursor from the rest.
        val rest = if (typed.isEmpty() || chosenWord.equals(typed, ignoreCase = true)) 0 else TextScan.restOfWord(after)
        val next = after.getOrNull(rest)
        val takesSpace = next == null || next !in TextScan.WORD_END_PUNCTUATION
        // The space already there becomes the word's own, so the next key finds the text as after any pick.
        val removed = if (next == ' ') rest + 1 else rest

        ic.replaceAround(replaced, removed, if (takesSpace) "$chosenWord " else chosenWord)
        learning.settleUndoneCorrection(chosenWord)
        learning.settleDeletedGlide(prevWord, chosenWord)
        learning.restoreIfRemoved(chosenWord)
        learning.onChosenWritten(prevWord, chosenWord, WordLearning.PICKED)
        if (takesSpace) {
            suggestions.reset()
            softSpaces.inserted(chosenWord)
        } else {
            suggestions.refresh()
            softSpaces.clear()
        }
    }

    /** Puts the [result] of a sum or a conversion in the place of [written], which ends the text before the cursor. */
    private fun writeOver(written: String, result: String) {
        val ic = connection() ?: return
        ic.replaceAround(written.length, 0, result)
        suggestions.reset()
        softSpaces.clear()
    }

    /** An emoji picked from the bar follows the word, which stays as typed. */
    private fun commitEmojiAfterWord(emoji: String) {
        val ic = connection() ?: return
        val typed = TextScan.wordAtEnd(textBefore())
        val after = textAfter(ic)
        val rest = after.take(TextScan.restOfWord(after))
        val word = typed + rest
        if (word.isNotEmpty()) learning.count(Stat.WORDS)
        if (word.length >= 2) learning.onWritten(previousWord(typed.length), word, WordLearning.TYPED)
        val removed = if (after.getOrNull(rest.length) == ' ') rest.length + 1 else rest.length
        ic.replaceAround(0, removed, "$rest $emoji ")
        EmojiSettings.recordRecentEmoji(context, emoji)
        suggestions.reset()
        softSpaces.inserted(emoji)
    }

    fun onSuggestionRemoved(word: String) {
        learning.remove(word)
        bar()?.removeSuggestion(word)
        suggestions.refresh()
    }

    fun onRemovalUndone(word: String) {
        learning.restore(word)
        suggestions.refresh()
    }

    /** The pill to restore the original, beside the other readings of what was typed. */
    private fun showRevertOptions(rec: AutoCorrections.Record) {
        suggestions.forget()
        bar()?.setAutoCorrectRevertCandidate(rec.original, suggestions.alternativesTo(rec))
    }

    fun revertCorrection() {
        replaceActiveCorrection(corrections.active?.original ?: return, reverting = true)
    }

    fun dismissCorrection() {
        corrections.turnDown()
        suggestions.refresh()
    }

    /**
     * Puts [word] where the active correction is: its original ([reverting]) or another reading
     * picked from the bar. The space after it is soft, so the next Space or punctuation does not
     * double it.
     */
    private fun replaceActiveCorrection(word: String, reverting: Boolean) {
        val rec = corrections.active ?: return
        val ic = connection() ?: return
        val endsWithSpace = corrections.replaceActive(ic, word, cursorIn(ic)) ?: return dismissCorrection()
        undoArmed = false
        learning.onCorrectionReplaced(rec, word, reverting)
        suggestions.refresh()
        if (endsWithSpace) softSpaces.inserted(word) else softSpaces.clear()
    }
}
