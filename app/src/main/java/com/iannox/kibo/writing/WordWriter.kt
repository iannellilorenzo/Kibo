package com.iannox.kibo.writing

import android.content.Context
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.WritingEngine
import com.iannox.kibo.answers.Sums
import com.iannox.kibo.keyboard.FieldKind
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.learning.SwipeTrust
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
    followed: () -> TextSelection? = { null },
    /** Runs an edit once the field can take it: one before may have made the app start it over. */
    private val inTurn: (() -> Unit) -> Unit = { it() },
    /** Writes back what the last Backspace deleted. */
    private val putBackDeletion: (InputConnection) -> Unit = {},
    styleCorrection: (String, String) -> CharSequence
) : CorrectionActions, SuggestionActions {
    private val state = WritingState(context, engine, bar, keys, connection, followed)
    private val corrections = state.corrections
    private val glidedWord = state.glidedWord
    private val softSpaces = state.softSpaces
    private val lists = state.lists
    private val learning = state.learning
    private val suggestions = state.suggestions
    private val endings = WordEndings(state, styleCorrection)
    private val picks = SuggestionPicks(state)
    private val autoPairs = AutoPairs()
    private val marks = WordMarks()
    private val field get() = state.field

    // The next move of the cursor is likely its doing.
    private var keyPressed = false

    /**
     * With the [sameText] as before, as when the keyboard was only closed or turned, a swiped or
     * picked word still gets its space from what follows: both are checked against the text when used.
     */
    fun startField(field: WritingField, sameText: Boolean = false) {
        state.field = field
        if (!sameText) {
            glidedWord.clear()
            state.glideReview.clear()
            softSpaces.clear()
        }
        autoPairs.clear()
        marks.clear()
        lists.clear()
        state.undoArmed = false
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
        if (!field.literal) connection()?.let { ic -> state.cursorIn(ic)?.let { corrections.reopen(ic, at = it) } }
        state.updateAutoShift()
    }

    /** The app started the same field over: all that is kept is checked against the text when used. */
    fun resumeField() {
        suggestions.refresh()
        state.updateAutoShift()
    }

    fun onLanguageChanged() = suggestions.refresh()

    /** A tool or a paste is about to act: what the last key left pending no longer applies. */
    fun interrupt() {
        softSpaces.clear()
        lists.clear()
        state.undoArmed = false
        glidedWord.clear()
    }

    /** The swiped word at the cursor, if it is one, which stops waiting there. */
    fun takeGlided(ic: InputConnection): GlidedWord.Glide? = glidedWord.take(ic)

    /** The word that called a sticker is gone: [glided], if it was swiped, taught nothing. */
    fun onCallingWordDropped(glided: GlidedWord.Glide?) {
        glided?.let(learning::onGlideDropped)
        suggestions.reset()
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

    /** Whether what is selected are words about to be deleted. */
    val isMarking get() = marks.isActive

    fun onSelectionChanged(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int) {
        if (isMarking) return
        if (newStart == newEnd) state.updateAutoShift()
        autoPairs.onSelectionChanged(connection())
        state.dropUndoIfLeft()
        val typed = keyPressed && abs(newStart - oldStart) <= 1
        keyPressed = false
        if (corrections.onSelectionChanged(connection(), oldStart, oldEnd, newStart, newEnd, typed)) suggestions.sync()
        // Told of the new line: the next move of the cursor is that of the mark.
        connection()?.let(lists::follow)
    }

    /** The word before the cursor once the last [skip] chars are ignored; "" at a sentence start. */
    fun previousWord(skip: Int): String = state.previousWord(skip)

    /** Carries out what the engine made of a key; false when nothing changed. */
    fun onKey(action: Int, payload: Int): Boolean = press(action, payload, newLine = false)

    /** Enter was asked for a new line, whatever it does here. A field that is looked up or left with it has no lines. */
    fun startLine(): Boolean = press(KrustBridge.ACTION_ENTER, 0, newLine = engine.getImeAction() in WITH_LINES)

    private fun press(action: Int, payload: Int, newLine: Boolean): Boolean {
        val ic = connection() ?: return false
        softSpaces.keyPressed()
        lists.keyPressed(ic)
        keyPressed = action != KrustBridge.ACTION_MOVE_CURSOR
        val justCorrected = state.undoArmed
        state.undoArmed = false
        val glided = glidedWord.take(ic)
        if (glided != null && (action == KrustBridge.ACTION_COMMIT_CHAR || action == KrustBridge.ACTION_ENTER)) {
            learning.settleDeletedGlide(glided.prevWord, glided.word)
        }
        val changed = when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                writeChar(ic, payload, glided, justCorrected)
                true
            }
            KrustBridge.ACTION_BACKSPACE -> deleteBack(ic, glided, justCorrected)
            KrustBridge.ACTION_DELETE_WORD -> deleteWord(ic, glided)
            KrustBridge.ACTION_MARK_WORDS -> markWords(ic, payload)
            KrustBridge.ACTION_END_MARK -> marks.end(ic, delete = payload != 0).also { suggestions.sync() }
            KrustBridge.ACTION_MOVE_CURSOR -> cursorEditor.moveBy(ic, payload).also { suggestions.sync() }
            KrustBridge.ACTION_ENTER -> {
                pressEnter(ic, glided, newLine)
                true
            }
            else -> false
        }
        if (action in DELETING) state.glideReview.onDeleted { state.textBefore() }
        return changed
    }

    private fun writeChar(ic: InputConnection, codePoint: Int, glided: GlidedWord.Glide?, justCorrected: Boolean) {
        cursorEditor.stopSelecting()
        val text = String(Character.toChars(codePoint))
        if (field.literal) {
            ic.commitText(text, 1)
            return
        }
        if (text == ":" && picks.closeName(ic, glided)) return
        val closedPair = autoPairs.stepOver(ic, text)
        val ch = text[0]
        when {
            glided != null -> commitAfterGlidedWord(ic, glided, text, closedPair)
            text == " " -> commitSpace(ic)
            softSpaces.punctuate(ic, ch) -> suggestions.reset()
            ch in TextScan.WORD_END_PUNCTUATION && endings.end(text) -> {}
            else -> {
                if (justCorrected && Character.isLetterOrDigit(codePoint) && corrections.last?.separator != " ") {
                    revertLastAutoCorrection(ic, keepSeparator = true)
                }
                if (closedPair || !openPair(ic, text)) ic.commitText(text, 1)
                // An apostrophe continues the word ("l'" -> "l'ho") and keeps its taps.
                val hasSuggestions = Character.isLetter(codePoint) || ch in TextScan.APOSTROPHES || Sums.mayEndWith(ch)
                if (hasSuggestions) suggestions.sync() else suggestions.reset()
            }
        }
    }

    /** With both signs written, what comes next are the words between them. */
    private fun openPair(ic: InputConnection, text: String): Boolean {
        if (!autoPairs.open(ic, text, WritingSettings.getAutoPairs(context))) return false
        if (WritingSettings.PAIR_TO_LETTERS.get(context)) keys()?.backToLetters()
        return true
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
            if (!endings.takeBackRevision(ic, glided)) ic.deleteSurroundingText(glided.word.length, 0)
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

    private fun markWords(ic: InputConnection, more: Int): Boolean {
        if (!marks.isActive) {
            cursorEditor.stopSelecting()
            // Nothing can be selected where the app does not tell the place of the cursor.
            if (state.cursorIn(ic) == null) return more > 0 && deleteWord(ic, glided = null)
            // The finger pressed the key only to swipe from it.
            putBackDeletion(ic)
            marks.begin(ic, state.cursorIn(ic) ?: return false)
        }
        return marks.move(ic, more)
    }

    private fun pressEnter(ic: InputConnection, glided: GlidedWord.Glide?, newLine: Boolean) {
        cursorEditor.stopSelecting()
        val imeAction = if (newLine) 0 else engine.getImeAction()
        if (glided == null && !field.literal) endings.endAtEnter(newLine = imeAction == 0)
        suggestions.reset()
        val setting = WritingSettings.LISTS.get(context)
        val goesOn = imeAction == 0 && field.kind == FieldKind.TEXT && setting != WritingSettings.LISTS_NEVER
        if (goesOn && lists.enter(ic, withNumbers = setting == WritingSettings.LISTS_NUMBERS_TOO)) return
        when {
            imeAction != 0 -> ic.performEditorAction(imeAction)
            !newLine -> ic.pressKey(KeyEvent.KEYCODE_ENTER)
            // Web chats send with Enter as well, and browsers press it for a "\n" written.
            field.isWebPage -> ic.pressKey(KeyEvent.KEYCODE_ENTER, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
            else -> ic.commitText("\n", 1)
        }
    }

    /**
     * What follows a glided word, Gboard's way: a letter or digit starts the next word after a
     * space, unless the user writes those, Space writes just the space (the glide already picked the
     * word: nothing to correct), and punctuation sticks to the word.
     */
    private fun commitAfterGlidedWord(ic: InputConnection, glided: GlidedWord.Glide, text: String, closedPair: Boolean) {
        val startsNextWord = Character.isLetterOrDigit(text.codePointAt(0))
        val needsSpace = startsNextWord && WritingSettings.SPACE_AROUND_GLIDE.get(context)
        if (closedPair || !openPair(ic, text)) ic.commitText(if (needsSpace) " $text" else text, 1)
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
        if (!endings.end(" ")) {
            ic.commitText(" ", 1)
        }
        softSpaces.typed(ic)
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
        state.undoArmed = false
        val candidates = readingsOf(decoded, initialCharCommitted)
        val shiftedWords = candidates.map { applyShiftToWord(it, shiftState) }
        if (!isFinal) {
            // The bar now shows the swipe's words: a word typed before it must not be corrected
            // from them (it would become the glided word, written twice).
            suggestions.forget()
            bar()?.offerEmoji(emptyList())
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
        inTurn(endings::endBeforeGlide)
        inTurn { writeGlide(top, candidates, shiftedWords) }
    }

    /** What a swipe [decoded] as these words means, best first, going by what the user did with those before it. */
    private fun readingsOf(decoded: List<String>, initialCharCommitted: Boolean): List<String> {
        val likeliest = SwipeTrust.bestFirst(context, decoded)
        if (!GlideSettings.SWIPE_AGAIN.get(context)) return likeliest
        // The letter the swipe started on may still be there.
        val again = learning.isSwipedAgain { state.previousWord(if (initialCharCommitted) 1 else 0) }
        return if (again) learning.untriedFirst(likeliest) else likeliest
    }

    private fun writeGlide(top: String, candidates: List<String>, shiftedWords: List<String>) {
        val ic = connection() ?: return
        val parted = WritingSettings.SPACE_AROUND_GLIDE.get(context) && !suggestions.isAskingEmoji(state.textBefore())
        val prevWord = state.previousWord(0)
        val again = learning.isSwipedAgain { prevWord }
        val glide = endings.reviseBefore(ic, glidedWord.write(ic, top, prevWord, candidates, parted))
        val trace = keys()?.lastGlideTrace
        // Drawn again, it is what the user settled for.
        state.glideReview.await(glide, trace.takeUnless { again })
        learning.onGlided(glide, trace)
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
    fun onShiftPressed(): Boolean = picks.offerCase()

    override fun onSuggestionPicked(chosenWord: String) {
        state.undoArmed = false
        if (corrections.active != null && !suggestions.isCaseOffer(chosenWord)) replaceActiveCorrection(chosenWord, reverting = false)
        else picks.write(chosenWord)
    }

    override fun moreSuggestions(): List<String> = suggestions.more(corrections.active)

    override fun removeSuggestion(word: String) {
        learning.remove(word)
        bar()?.removeSuggestion(word)
        suggestions.refresh()
    }

    override fun undoRemoving(word: String) {
        learning.restore(word)
        suggestions.refresh()
    }

    override fun canAddToDictionary(word: String): Boolean = learning.isNew(word)

    override fun addToDictionary(word: String): String {
        val before = state.textBefore()
        val startsSentence = state.previousWord(TextScan.wordAtEnd(before).length).isEmpty()
        val added = learning.addSuggested(word, startsSentence)
        suggestions.refresh()
        return added
    }

    override fun undoAdding(word: String) {
        learning.takeFromDictionary(word)
        suggestions.refresh()
    }

    /** Whether the bar has the original of the word the cursor is on. */
    val isOnCorrection get() = corrections.active != null

    override fun revertCorrection() {
        replaceActiveCorrection(corrections.active?.original ?: return, reverting = true)
    }

    override fun undoLastCorrection() {
        val undone = connection()?.let { corrections.revertLast(it, keepSeparator = true) }
        state.undoArmed = false
        if (undone != null) learning.onCorrectionReplaced(undone, undone.original, reverting = true)
        suggestions.refresh()
    }

    override fun keepOriginal() {
        learning.addToDictionary(corrections.active ?: return)
        revertCorrection()
    }

    override fun deleteCorrection() {
        val ic = connection() ?: return
        if (!corrections.deleteActive(ic, state.cursorIn(ic))) return dismissCorrection()
        state.undoArmed = false
        softSpaces.clear()
        suggestions.refresh()
    }

    override fun dismissCorrection() {
        corrections.turnDown()
        suggestions.refresh()
    }

    override fun leaveCorrection() {
        corrections.leave()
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
        val endsWithSpace = corrections.replaceActive(ic, word, state.cursorIn(ic)) ?: return dismissCorrection()
        state.undoArmed = false
        learning.onCorrectionReplaced(rec, word, reverting)
        suggestions.refresh()
        if (endsWithSpace) softSpaces.inserted(word) else softSpaces.clear()
    }

    private companion object {
        /** What Enter does in fields that may have more than one line. */
        val WITH_LINES = setOf(0, EditorInfo.IME_ACTION_SEND)

        val DELETING = setOf(KrustBridge.ACTION_BACKSPACE, KrustBridge.ACTION_DELETE_WORD, KrustBridge.ACTION_END_MARK)
    }
}
