package com.iannox.kibo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.icu.text.BreakIterator
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.GlideTuner
import com.iannox.kibo.learning.LearnedVocabulary

class KiboImeService : InputMethodService() {

    companion object {
        const val CMD_UNDO = 101
        const val CMD_REDO = 102
        const val CMD_CURSOR_LEFT = 103
        const val CMD_CURSOR_RIGHT = 104
        const val CMD_WORD_LEFT = 105
        const val CMD_WORD_RIGHT = 106
        const val CMD_LINE_START = 107
        const val CMD_LINE_END = 108
        const val CMD_TOGGLE_SELECT = 109
        const val CMD_SELECT_WORD = 110
        const val CMD_SELECT_ALL = 111
        const val CMD_CUT = 112
        const val CMD_COPY = 113
        const val CMD_PASTE = 114
        const val CMD_FORWARD_DELETE = 115
        const val CMD_PASTE_TEXT = 116
        const val CMD_OPEN_SETTINGS = 117
        const val CMD_SET_SELECT_MODE = 118
        const val CMD_PASTE_IMAGE = 119
        const val CMD_COMMIT_TEXT = 120

        // LatinIME uses 1100 ms; a little tighter keeps a slow "word, Space, Space" from ending sentences.
        private const val DOUBLE_SPACE_WINDOW_MS = 900L
        // Ends a word and corrects it, as Space does: closing brackets and quotes too ("(cjao)").
        private const val WORD_END_PUNCTUATION = ".,!?;:)]}\"»”…"
        // Punctuation that takes the place of the space a picked word left ("ciao )" -> "ciao) ");
        // a straight quote may open the next word, so it stays after the space.
        private const val AUTO_SPACE_SWAPS = ".,!?;:)]}»”…"
        // Apostrophes that may sit inside a word ("l'ho"): the keyboard's and the typographic one.
        private const val WORD_APOSTROPHES = "'\u2019"
        private const val MAX_AUTO_CLOSERS = 16
        private const val AUTO_CLOSER_TAIL_CHARS = 32
        // ClipDescription.EXTRA_IS_SENSITIVE, which password managers set; the constant is API 33.
        private const val EXTRA_CLIP_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        // Characters that join words into one token (URLs, emails, file names, paths).
        private const val TOKEN_JOINERS = "./@:_#\\"
    }

    private var keyboardView: KeyboardView? = null
    private var selectionModeActive = false
    private var selectionAnchor = -1
    private var clipboardManager: ClipboardManager? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var lastSyncedClipAt = 0L
    private val clipboardExpiry = Runnable { expireClipboard() }

    private var lastSyncedWord = ""
    private var lastSyncedToken = ""
    private var lastSyncedLang = ""

    private var ignoreNextAutoCorrectSelection = false

    // False in password fields and when the app requests incognito typing.
    private var learningAllowed = true

    private var fieldKind = FieldKind.TEXT

    // Addresses and passwords are typed as they are, never corrected.
    private var autoCorrectAllowed = true

    private val editHistory = EditHistory()
    private var recordingConnection: RecordingInputConnection? = null

    /** Every edit goes through the recording wrapper, so undo works in apps that have none. */
    override fun getCurrentInputConnection(): InputConnection? {
        val target = super.getCurrentInputConnection() ?: return null
        recordingConnection?.takeIf { it.wraps(target) }?.let { return it }
        return RecordingInputConnection(target, editHistory).also { recordingConnection = it }
    }

    /** (previous word, word) of the last glide commit, retracted if the user swaps it from the bar. */
    private var lastGlideCommit: Pair<String, String>? = null

    /**
     * The space after a word, while the keyboard may still rework it: punctuation moves in front
     * of it and a quick second Space turns it into ". ". [auto] spaces were inserted by the
     * keyboard (glide, bar pick), so Space confirms them instead of doubling them. [tail] is the
     * text expected before the cursor: any key consumes the soft space, and a cursor jump voids it.
     */
    private class SoftSpace(val tail: String, val auto: Boolean, val atMs: Long = SystemClock.uptimeMillis())

    private var softSpace: SoftSpace? = null

    /**
     * Closing brackets and quotes the keyboard wrote after the cursor, innermost last. Only these
     * are stepped over or removed with their opener: one the user typed is always theirs.
     */
    private val autoClosers = ArrayDeque<Char>()

    /**
     * The text after the cursor as the keyboard's last pair edit left it. Typing inside a pair
     * never changes it, so a different tail means the cursor was moved and [autoClosers] are stale.
     */
    private var autoCloserTail: String? = null

    private fun SoftSpace.isBeforeCursor(ic: InputConnection): Boolean =
        ic.getTextBeforeCursor(tail.length, 0)?.toString() == tail

    /** Restored by Backspace right after its autocorrection, so the next Space keeps it. */
    private var autoCorrectBlockedWord: String? = null

    /** Caps modes to ask the editor for, from the field's input type; 0 for addresses and passwords. */
    private var capsRequest = 0

    private fun autoCapsRequest(inputType: Int): Int {
        if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return 0
        when (inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> return 0
        }
        val requested = inputType and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        // Many plain text fields declare no caps mode; sentence caps is what users expect there.
        return if (requested != 0) requested else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }

    /**
     * Mirrors the editor's caps mode into the one-shot shift wherever the cursor lands: after a
     * tap into the text, a deletion back to a sentence start, or text the keyboard committed.
     */
    private fun updateAutoShift() {
        if (!KiboPrefs.isAutoCapsEnabled(this)) return
        val capitalize = capsRequest != 0 &&
            (currentInputConnection?.getCursorCapsMode(capsRequest) ?: 0) != 0
        if (KrustBridge.setAutoShift(capitalize)) keyboardView?.updateShiftVisuals()
    }

    /** The word before the cursor once the last [skip] chars are ignored; "" at a sentence start. */
    private fun previousWord(skip: Int): String =
        previousWordIn(currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty(), skip)

    private fun previousWordIn(before: String, skip: Int): String {
        val text = before.dropLast(skip).trimEnd(' ')
        if (text.isEmpty() || text.last() in ".!?\n") return ""
        return text.takeLastWhile { it.isLetter() || it == '\'' }.lowercase()
    }

    /** The user deleted the word the last glide wrote: its pair count and sample go too. */
    private fun retractLastGlide() {
        val (prevWord, word) = lastGlideCommit ?: return
        lastGlideCommit = null
        if (learningAllowed) KiboPrefs.recordWordHistory(this, prevWord, word, -1)
        GlideSampleRecorder.discard()
    }

    private fun learnCommittedWord(prevWord: String, word: String, boost: Int) {
        if (!learningAllowed) return
        KiboPrefs.recordLearnedWord(this, word, boost)
        KiboPrefs.recordWordHistory(this, prevWord, word, 1)
    }

    private fun extractWordAndTokenBeforeCursor(): Pair<String, String> {
        val before = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString() ?: return "" to ""
        val token = before.takeLastWhile { !it.isWhitespace() }
        return wordAtEnd(before) to token
    }

    /**
     * The word [text] ends with: letters and the apostrophes in them ("l'ho", or "l'" while the
     * next letters are still to come). A leading apostrophe is a quote, not part of the word.
     */
    private fun wordAtEnd(text: String): String =
        text.takeLastWhile { it.isLetter() || it in WORD_APOSTROPHES }.trimStart { it in WORD_APOSTROPHES }

    /**
     * Whether autocorrect would change [typed] into [top] beyond case or the apostrophe's style.
     * A word ending in an apostrophe is left as written: "po'" is complete, "dell'" unfinished.
     */
    private fun correctionChanges(typed: String, top: String?): Boolean =
        top != null && typed.lastOrNull()?.let { it in WORD_APOSTROPHES } == false &&
            !top.equals(typed.replace('’', '\''), ignoreCase = true)

    private fun resetWordPrediction() {
        forgetSyncedWord()
        lastGlidedWordLen = 0
        keyboardView?.clearLetterTaps()
        keyboardView?.updateSuggestions(emptyList())
    }

    /** Makes the next [syncWordPredictionFromCursor] recompute the bar. */
    private fun forgetSyncedWord() {
        lastSyncedWord = ""
        lastSyncedToken = ""
        lastSyncedLang = ""
    }

    private fun typedPredictions(word: String, prevWord: String, maxResults: Int = 3): List<String> {
        val (tapXs, tapYs) = keyboardView?.getTapCoordsForWordLength(word.length)
            ?: (FloatArray(word.length) { -1f } to FloatArray(word.length) { -1f })
        return KrustBridge.safePredictWord(word, tapXs, tapYs, prevWord, maxResults).filter { it.isNotBlank() }
    }

    /**
     * Gboard-style next words once a word is done: after a space, or at the start of the text.
     * Not in addresses, and not where the app asks for no personal learning.
     */
    private fun nextWordSuggestions(before: String, prevWord: String): List<String> {
        if (!learningAllowed || fieldKind != FieldKind.TEXT) return emptyList()
        if (before.isNotEmpty() && !before.last().isWhitespace()) return emptyList()
        val capitalize = KrustBridge.getShiftState() > KrustBridge.SHIFT_OFF
        return KrustBridge.safePredictNextWords(prevWord, 3).map {
            if (capitalize) it.replaceFirstChar(Char::uppercaseChar) else it
        }
    }

    private fun syncWordPredictionFromCursor() {
        if (!KiboPrefs.isSuggestionsEnabled(this)) {
            keyboardView?.updateSuggestions(emptyList(), willAutoReplace = false)
            return
        }

        val activeLang = KiboPrefs.getActiveLanguage(this)
        val before = currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val token = before.takeLastWhile { !it.isWhitespace() }
        val word = wordAtEnd(before)
        // The bar keeps a glide's alternatives until its word gets its space.
        if (lastGlidedWordLen > 0 && lastGlideCommit?.second?.let(before::endsWith) == true) return

        // Next words depend on the shift state too, and cost little: only typed words are cached.
        if (word.isNotEmpty() && word == lastSyncedWord && token == lastSyncedToken && activeLang == lastSyncedLang) {
            return
        }
        lastSyncedWord = word
        lastSyncedToken = token
        lastSyncedLang = activeLang

        val shortcutMatch = KiboPrefs.matchPersonalShortcut(this, token, activeLang)
        if (shortcutMatch != null) {
            lastGlidedWordLen = 0
            keyboardView?.updateSuggestions(
                listOf(shortcutMatch.word, token),
                willAutoReplace = true
            )
            return
        }

        val prevWord = previousWordIn(before, word.length)
        lastGlidedWordLen = 0
        if (word.isEmpty()) {
            keyboardView?.clearLetterTaps()
            keyboardView?.updateSuggestions(nextWordSuggestions(before, prevWord), willAutoReplace = false)
            return
        }

        val predictions = typedPredictions(word, prevWord)
        val top = predictions.firstOrNull()
        val willReplace = autoCorrectAllowed &&
                KiboPrefs.isAutoCorrectEnabled(this) &&
                word.length >= 2 &&
                word != autoCorrectBlockedWord &&
                correctionChanges(word, top)

        // As on Gboard: the typed word on the left, the word Space will write in the middle.
        val finalSlots = if (top != null && !top.equals(word, ignoreCase = true)) {
            (listOf(top, word) + predictions.drop(1)).distinctBy { it.lowercase() }.take(3)
        } else {
            predictions
        }
        // An emoji the word names takes the right slot, as Gboard's emoji suggestions do.
        val emoji = if (fieldKind == FieldKind.TEXT && KiboPrefs.isEmojiSuggestionsEnabled(this)) {
            EmojiData.emojiFor(this, activeLang, word)?.let { EmojiData.toned(this, it) }
        } else {
            null
        }
        val slots = if (emoji == null) finalSlots else List(2) { finalSlots.getOrElse(it) { "" } } + emoji
        keyboardView?.updateSuggestions(slots, willAutoReplace = willReplace)
    }

    /** An emoji picked from the bar follows the word, which stays as typed. */
    private fun commitEmojiAfterWord(emoji: String) {
        val ic = currentInputConnection ?: return
        val typed = extractWordAndTokenBeforeCursor().first
        if (typed.length >= 2) learnCommittedWord(previousWord(typed.length), typed, 80)
        ic.commitText(" $emoji ", 1)
        KiboPrefs.recordRecentEmoji(this, emoji)
        resetWordPrediction()
        softSpace = SoftSpace("$emoji ", auto = true)
    }

    private fun applySuggestionFromBar(chosenWord: String) {
        if (activeRevertRecord != null) {
            replaceActiveCorrection(chosenWord, reverting = false)
            return
        }
        if (chosenWord.none(Char::isLetter)) {
            commitEmojiAfterWord(chosenWord)
            return
        }
        val ic = currentInputConnection ?: return
        if (glidedWordAtCursor(ic)) {
            replaceGlidedWord(ic, chosenWord)
            return
        }
        val activeLang = KiboPrefs.getActiveLanguage(this)
        val (typed, token) = extractWordAndTokenBeforeCursor()
        val shortcutMatch = KiboPrefs.matchPersonalShortcut(this, token, activeLang)
        val usesShortcut = shortcutMatch != null && shortcutMatch.word == chosenWord
        val prevWord = when {
            usesShortcut -> previousWord(token.length)
            typed.isNotEmpty() -> previousWord(typed.length)
            else -> previousWord(0)
        }

        ic.beginBatchEdit()
        try {
            if (usesShortcut) {
                ic.deleteSurroundingText(token.length, 0)
                ic.commitText("$chosenWord ", 1)
            } else if (typed.isNotEmpty()) {
                ic.deleteSurroundingText(typed.length, 0)
                ic.commitText("$chosenWord ", 1)
            } else {
                ic.commitText("$chosenWord ", 1)
            }
        } finally {
            ic.endBatchEdit()
        }
        lastGlideCommit = null
        restoreIfRemoved(chosenWord)
        learnCommittedWord(prevWord, chosenWord, 250)
        resetWordPrediction()
        softSpace = SoftSpace("$chosenWord ", auto = true)
    }

    /** Swaps the glided word for an alternative from the bar; it still waits for its space. */
    private fun replaceGlidedWord(ic: InputConnection, chosenWord: String) {
        val (prevWord, glided) = lastGlideCommit ?: return
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(glided.length, 0)
            ic.commitText(chosenWord, 1)
        } finally {
            ic.endBatchEdit()
        }
        if (learningAllowed) {
            KiboPrefs.recordWordHistory(this, prevWord, glided, -1)
            GlideSampleRecorder.relabel(chosenWord)
        }
        restoreIfRemoved(chosenWord)
        learnCommittedWord(prevWord, chosenWord, 250)
        lastGlideCommit = prevWord to chosenWord
        lastGlidedWordLen = chosenWord.length
    }

    /** A removed suggestion goes for good; the bar's Undo or Settings > Learned words bring it back. */
    private fun removeSuggestion(word: String) {
        // The engine knows "acqua", not the "dell'acqua" the bar showed.
        LearnedVocabulary.removeFromSuggestions(this, KrustBridge.safeLearnableWord(word))
        keyboardView?.removeSuggestion(word)
        forgetSyncedWord()
        syncWordPredictionFromCursor()
    }

    private fun undoRemoveSuggestion(word: String) {
        LearnedVocabulary.restore(this, listOf(KrustBridge.safeLearnableWord(word)))
        forgetSyncedWord()
        syncWordPredictionFromCursor()
    }

    /** Picking or reverting to a removed word is a clear sign the user wants it back. */
    private fun restoreIfRemoved(word: String) {
        val learnable = KrustBridge.safeLearnableWord(word)
        if (LearnedVocabulary.isRemoved(this, learnable)) LearnedVocabulary.restore(this, listOf(learnable))
    }

    // Set by a correction and cleared by the next key, so only an immediate Backspace undoes it.
    private var undoArmed = false

    private fun commitSpace(ic: InputConnection, soft: SoftSpace?) {
        if (soft?.auto == true) {
            softSpace = SoftSpace(soft.tail, auto = false)
            return
        }
        if (soft != null &&
            SystemClock.uptimeMillis() - soft.atMs <= DOUBLE_SPACE_WINDOW_MS &&
            soft.tail.length >= 2 && soft.tail[soft.tail.length - 2].isLetterOrDigit() &&
            KiboPrefs.isDoubleSpacePeriodEnabled(this)
        ) {
            ic.beginBatchEdit()
            try {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
            } finally {
                ic.endBatchEdit()
            }
            resetWordPrediction()
            return
        }
        if (!handleWordEndWithAutoCorrect(" ")) {
            ic.commitText(" ", 1)
        }
        val before = ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()
        val token = before.removeSuffix(" ").takeLastWhile { !it.isWhitespace() }
        softSpace = if (before.endsWith(' ') && token.isNotEmpty()) SoftSpace("$token ", auto = false) else null
    }

    /**
     * Puts back what was typed before the autocorrection that just ended a word. Backspace drops
     * the separator with it; text typed straight after punctuation ([keepSeparator]) means the
     * word was part of a token such as "kibo.rs", which is not corrected.
     */
    private fun revertLastAutoCorrection(ic: InputConnection, keepSeparator: Boolean): Boolean {
        val rec = recentAutoCorrections.lastOrNull() ?: return false
        val expected = rec.replacement + rec.separator
        if (lastKnownCursorPos != rec.end + rec.separator.length ||
            ic.getTextBeforeCursor(expected.length, 0)?.toString() != expected
        ) {
            return false
        }
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(expected.length, 0)
            ic.commitText(if (keepSeparator) rec.original + rec.separator else rec.original, 1)
        } finally {
            ic.endBatchEdit()
        }
        recentAutoCorrections.removeLast()
        if (activeRevertRecord === rec) dismissActiveAutoCorrection()
        if (learningAllowed) KiboPrefs.recordWordHistory(this, rec.prevWord, rec.replacement, -1)
        autoCorrectBlockedWord = rec.original
        return true
    }

    /**
     * Ends the word before the cursor with [separator] (a space or punctuation), replacing it with
     * a shortcut or, if [correct], a clear correction first. False when nothing was committed: the
     * caller then types the separator itself.
     */
    private fun handleWordEndWithAutoCorrect(separator: String, correct: Boolean = true): Boolean {
        val ic = currentInputConnection ?: return false
        val activeLang = KiboPrefs.getActiveLanguage(this)
        val (typed, token) = extractWordAndTokenBeforeCursor()
        val shortcutMatch = KiboPrefs.matchPersonalShortcut(this, token, activeLang)
        val prevWord = if (learningAllowed) previousWord(token.length) else ""
        val blockedWord = autoCorrectBlockedWord
        autoCorrectBlockedWord = null
        if (shortcutMatch != null) {
            ic.beginBatchEdit()
            try {
                ic.deleteSurroundingText(token.length, 0)
                ic.commitText(shortcutMatch.word + separator, 1)
            } finally {
                ic.endBatchEdit()
            }
            learnCommittedWord(prevWord, shortcutMatch.word, 250)
            resetWordPrediction()
            return true
        }

        // "www.kibo" or "mario@mail": the word belongs to a longer token and is left alone.
        val insideToken = token.dropLast(typed.length).any { it.isDigit() || it in TOKEN_JOINERS }
        // English "i" on its own is always the pronoun, as on Gboard; other case changes are the user's.
        val englishI = typed == "i" && activeLang == "EN"
        if (correct &&
            (typed.length >= 2 || englishI) &&
            !insideToken &&
            typed != blockedWord &&
            autoCorrectAllowed &&
            KiboPrefs.isSuggestionsEnabled(this) &&
            KiboPrefs.isAutoCorrectEnabled(this)
        ) {
            // The bar is reused only while it still belongs to this word, not to the next-word row.
            val top = if (englishI) "I" else keyboardView?.getPrimarySuggestion()?.takeIf { lastSyncedWord == typed }
                ?: typedPredictions(typed, previousWord(typed.length)).firstOrNull()
            if (top != null && (englishI || correctionChanges(typed, top))) {
                val extracted = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                val cursorBefore = extracted?.selectionEnd ?: -1
                val styledTop = buildAutoCorrectedText(top, typed)

                ic.beginBatchEdit()
                try {
                    ic.deleteSurroundingText(typed.length, 0)
                    ic.commitText(styledTop, 1)
                    ic.commitText(separator, 1)
                } finally {
                    ic.endBatchEdit()
                }

                if (cursorBefore >= typed.length) {
                    val wordStart = cursorBefore - typed.length
                    val wordEnd = wordStart + top.length
                    if (recentAutoCorrections.size >= 5) {
                        recentAutoCorrections.removeFirst()
                    }
                    recentAutoCorrections.addLast(
                        AutoCorrectRecord(
                            original = typed,
                            replacement = top,
                            prevWord = prevWord,
                            separator = separator,
                            start = wordStart,
                            end = wordEnd
                        )
                    )
                    ignoreNextAutoCorrectSelection = true
                    lastKnownCursorPos = wordEnd + separator.length
                    undoArmed = true
                }

                learnCommittedWord(prevWord, top, 150)
                resetWordPrediction()
                return true
            }
        }

        if (typed.length >= 2 && !insideToken) {
            learnCommittedWord(prevWord, typed, 80)
        }
        resetWordPrediction()
        return false
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        editHistory.onSelectionUpdate(newSelStart, newSelEnd)
        if (newSelStart == newSelEnd) updateAutoShift()
        if (autoClosers.isNotEmpty() && autoCloserTailNow(currentInputConnection) != autoCloserTail) autoClosers.clear()

        if (ignoreNextAutoCorrectSelection) {
            ignoreNextAutoCorrectSelection = false
            lastKnownCursorPos = newSelEnd
            // Not a cursor landing on the correction, but the bar still moves on to the next word.
            syncWordPredictionFromCursor()
            return
        }

        if (recentAutoCorrections.isNotEmpty()) {
            if (oldSelStart >= 0 && oldSelStart == oldSelEnd && newSelStart == newSelEnd) {
                val delta = newSelStart - oldSelStart
                val iter = recentAutoCorrections.iterator()
                while (iter.hasNext()) {
                    val rec = iter.next()
                    if (oldSelStart < rec.start) {
                        rec.start += delta
                        rec.end += delta
                        if (rec.start < 0) iter.remove()
                    } else if (oldSelStart in (rec.start + 1) until rec.end && kotlin.math.abs(delta) == 1) {
                        iter.remove()
                    }
                }
            }

            if (newSelStart == newSelEnd && newSelStart != oldSelStart) {
                val hit = recentAutoCorrections.lastOrNull { newSelStart in it.start..it.end }
                val ic = currentInputConnection
                if (hit != null && ic != null && isIntact(ic, hit, newSelStart)) {
                    activeRevertRecord = hit
                    lastKnownCursorPos = newSelStart
                    showRevertOptions(hit)
                    return
                }
                // Edited since it was corrected: the word is the user's now, not a correction.
                if (hit != null) recentAutoCorrections.remove(hit)
            }

            val active = activeRevertRecord
            if (active != null &&
                (newSelStart != newSelEnd || newSelStart !in active.start..active.end || active !in recentAutoCorrections)
            ) {
                activeRevertRecord = null
                keyboardView?.setAutoCorrectRevertCandidate(null)
            }
        }

        lastKnownCursorPos = newSelStart
        if (activeRevertRecord == null) {
            syncWordPredictionFromCursor()
        }
    }

    /**
     * Whether the corrected word still reads as written, with no letter glued to either side:
     * the cursor reaching it may offer the original back, an edited word no longer may.
     */
    private fun isIntact(ic: InputConnection, rec: AutoCorrectRecord, cursor: Int): Boolean {
        val beforeLen = cursor - rec.start
        val afterLen = rec.end - cursor
        val before = ic.getTextBeforeCursor(beforeLen + 1, 0)?.toString() ?: return false
        val after = ic.getTextAfterCursor(afterLen + 1, 0)?.toString() ?: return false
        if (before.takeLast(beforeLen) + after.take(afterLen) != rec.replacement) return false
        val outsideBefore = before.dropLast(beforeLen).lastOrNull()
        val outsideAfter = after.drop(afterLen).firstOrNull()
        return outsideBefore?.isLetterOrDigit() != true && outsideAfter?.isLetterOrDigit() != true
    }

    /** The pill to restore the original, beside the other readings of what was typed. */
    private fun showRevertOptions(rec: AutoCorrectRecord) {
        forgetSyncedWord()
        val alternatives = KrustBridge.safePredictWord(
            rec.original,
            FloatArray(rec.original.length) { -1f },
            FloatArray(rec.original.length) { -1f },
            rec.prevWord,
            4
        ).filter {
            it.isNotBlank() && !it.equals(rec.replacement, ignoreCase = true) && !it.equals(rec.original, ignoreCase = true)
        }.take(2)
        keyboardView?.setAutoCorrectRevertCandidate(rec.original, alternatives)
    }

    private fun revertActiveAutoCorrection() {
        replaceActiveCorrection(activeRevertRecord?.original ?: return, reverting = true)
    }

    /**
     * Puts [word] where the active correction is: its original ([reverting]) or another reading
     * picked from the bar. The cursor ends after the word and one space, which the next Space or
     * punctuation treats like any soft space, so nothing doubles.
     */
    private fun replaceActiveCorrection(word: String, reverting: Boolean) {
        val rec = activeRevertRecord ?: return
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        val cursor = extracted?.selectionStart ?: lastKnownCursorPos
        if (cursor < rec.start || cursor > rec.end) {
            dismissActiveAutoCorrection()
            return
        }

        val beforeLen = cursor - rec.start
        val afterLen = rec.end - cursor
        var netDocShift = word.length - (rec.end - rec.start)
        var endsWithSpace = true
        // Read before editing: inside a batch edit Chrome and WebViews still answer with the old
        // text, so a cursor tapped mid-word would see a letter and add a space before the comma.
        val nextChar = ic.getTextAfterCursor(afterLen + 1, 0)?.getOrNull(afterLen)

        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(beforeLen, afterLen)
            when {
                nextChar == ' ' -> {
                    ic.deleteSurroundingText(0, 1)
                    ic.commitText("$word ", 1)
                }
                nextChar == null || nextChar.isLetterOrDigit() -> {
                    ic.commitText("$word ", 1)
                    netDocShift += 1
                }
                else -> {
                    ic.commitText(word, 1)
                    endsWithSpace = false
                }
            }
        } finally {
            ic.endBatchEdit()
        }

        for (other in recentAutoCorrections) {
            if (other !== rec && other.start >= rec.end) {
                other.start += netDocShift
                other.end += netDocShift
            }
        }

        ignoreNextAutoCorrectSelection = true
        undoArmed = false
        if (learningAllowed) {
            KiboPrefs.recordWordHistory(this, rec.prevWord, rec.replacement, -1)
            if (reverting) KiboPrefs.recordLearnedWord(this, word, 500) else learnCommittedWord(rec.prevWord, word, 250)
        }
        restoreIfRemoved(word)
        recentAutoCorrections.remove(rec)
        activeRevertRecord = null
        keyboardView?.setAutoCorrectRevertCandidate(null)
        resetWordPrediction()
        softSpace = if (endsWithSpace) SoftSpace("$word ", auto = true) else null
    }

    private fun dismissActiveAutoCorrection() {
        val rec = activeRevertRecord
        if (rec != null) {
            recentAutoCorrections.remove(rec)
        }
        activeRevertRecord = null
        keyboardView?.setAutoCorrectRevertCandidate(null)
        forgetSyncedWord()
        syncWordPredictionFromCursor()
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        syncSystemClipboard(notifyPanel = true)
    }

    private val screenshotCheckRunnable = Runnable {
        val appCtx = applicationContext
        Thread {
            val added = KiboPrefs.syncRecentScreenshots(appCtx)
            if (added) {
                keyboardView?.post { keyboardView?.refreshClipboardPanel() }
            }
        }.start()
    }

    private val screenshotObserver = object : android.database.ContentObserver(
        android.os.Handler(android.os.Looper.getMainLooper())
    ) {
        override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
            super.onChange(selfChange, uri)
            // One Handler for both calls: removeCallbacks only drops what that same Handler posted.
            mainHandler.removeCallbacks(screenshotCheckRunnable)
            mainHandler.postDelayed(screenshotCheckRunnable, 350L)
        }
    }

    private fun syncSystemClipboard(notifyPanel: Boolean = false) {
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            if (cm != null && cm.hasPrimaryClip()) {
                val clip = cm.primaryClip
                val clipTimestamp = clip?.description?.timestamp ?: System.currentTimeMillis()
                // Each keyboard opening syncs again: a clip already seen is not decoded twice.
                if (clip != null && clip.itemCount > 0 && clipTimestamp != lastSyncedClipAt &&
                    clip.description?.extras?.getBoolean(EXTRA_CLIP_IS_SENSITIVE) != true
                ) {
                    lastSyncedClipAt = clipTimestamp
                    val item = clip.getItemAt(0)
                    val uri = item?.uri ?: item?.intent?.data
                    val desc = clip.description
                    val hasImageMime = desc?.hasMimeType("image/*") == true ||
                            (0 until (desc?.mimeTypeCount ?: 0)).any { desc.getMimeType(it).startsWith("image/") }

                    if (uri != null || hasImageMime) {
                        val appCtx = applicationContext
                        Thread {
                            val saved = if (uri != null) {
                                KiboPrefs.recordClipboardImage(appCtx, uri, clipTimestamp)
                            } else {
                                false
                            }
                            val ssAdded = KiboPrefs.syncRecentScreenshots(appCtx)
                            if ((saved || ssAdded) && notifyPanel) {
                                keyboardView?.post { keyboardView?.refreshClipboardPanel() }
                            }
                            mainHandler.post { expireClipboard() }
                        }.start()
                        return
                    }

                    val coerced = item?.coerceToText(this)?.toString()
                    if (!coerced.isNullOrBlank()) {
                        val inserted = KiboPrefs.recordClipboardText(this, coerced, clipTimestamp)
                        if (inserted && notifyPanel) {
                            keyboardView?.refreshClipboardPanel()
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        expireClipboard()

        // Also check recent MediaStore screenshots whenever clipboard syncs
        val appCtx = applicationContext
        Thread {
            if (KiboPrefs.syncRecentScreenshots(appCtx) && notifyPanel) {
                keyboardView?.post { keyboardView?.refreshClipboardPanel() }
            }
        }.start()
    }

    /**
     * Drops what outlived its timer when it does, not at the next read, and wakes again for the
     * next one. An expired clip also leaves the system clipboard, where it would still paste.
     */
    private fun expireClipboard() {
        mainHandler.removeCallbacks(clipboardExpiry)
        val entries = KiboPrefs.getClipboardEntries(this)
        val now = System.currentTimeMillis()
        var next = KiboPrefs.clipboardExpiryAt(this, entries)
        try {
            val clip = clipboardManager?.primaryClip
            val copiedAt = clip?.description?.timestamp ?: 0L
            if (clip != null && copiedAt > 0) {
                val clipExpiry = copiedAt + KiboPrefs.getClipboardTtlMinutes(this) * 60_000L
                if (clipExpiry > now) {
                    next = minOf(next ?: clipExpiry, clipExpiry)
                } else {
                    val text = clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim('\u0000')
                    // A pinned text keeps its clip pasteable until its own, longer timer; an image clip goes at
                    // the normal one, since its URI matches no saved entry.
                    if (entries.none { !it.isImage && it.text == text }) clipboardManager?.clearPrimaryClip()
                }
            }
        } catch (_: Throwable) {
        }
        keyboardView?.refreshClipboardPanel()
        if (next != null) mainHandler.postDelayed(clipboardExpiry, (next - now).coerceAtLeast(1_000L))
    }

    override fun onCreate() {
        super.onCreate()
        // Without this the IME window stops at a landscape notch and leaves a bare strip there.
        window?.window?.let { w ->
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        KiboPrefs.syncToRust(this)
        KiboDictionaryLoader.ensureLoadedAsync(this)
        // Checking every emoji against the font takes a moment: done before the panel first opens.
        val appCtx = applicationContext
        Thread { EmojiData.categories(appCtx) }.start()
        EmojiData.preload(appCtx, KiboPrefs.getActiveLanguage(appCtx))
        clipboardManager = (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.also {
            it.addPrimaryClipChangedListener(clipListener)
        }
        expireClipboard()

        contentResolver.registerContentObserver(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            screenshotObserver
        )
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        mainHandler.removeCallbacksAndMessages(null)

        try {
            contentResolver.unregisterContentObserver(screenshotObserver)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun applyShiftToWord(word: String, shiftState: Int): String = when {
        shiftState == KrustBridge.SHIFT_CAPS -> word.uppercase()
        shiftState > KrustBridge.SHIFT_OFF -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    // Length of the word the last glide wrote, while it still ends at the cursor with no space
    // after it: as on Gboard, the space comes with what follows, so a sent message or a new
    // line never ends in one.
    private var lastGlidedWordLen = 0
    // 1 when that glide also wrote the space in front of its word.
    private var lastGlidePrefixLen = 0

    private fun glidedWordAtCursor(ic: InputConnection): Boolean {
        val word = lastGlideCommit?.second ?: return false
        return lastGlidedWordLen > 0 && lastGlidedWordLen == word.length &&
            ic.getTextBeforeCursor(word.length, 0)?.toString() == word
    }

    private fun syncLanguageFromSystemSubtype(subtype: InputMethodSubtype?) {
        val tag = subtype?.languageTag?.takeIf { it.isNotBlank() }
            ?: @Suppress("DEPRECATION") subtype?.locale
            ?: return
        val resolved = KiboPrefs.normalizeLangCode(tag)
        if (KiboPrefs.getActiveLanguage(this) != resolved) {
            KiboPrefs.setActiveLanguage(this, resolved)
            KiboDictionaryLoader.reloadAllAsync(this) {
                keyboardView?.post { keyboardView?.renderLayout() }
            }
        }
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        syncLanguageFromSystemSubtype(newSubtype)
        keyboardView?.renderLayout()
    }

    private fun handleGlideResult(
        candidates: List<String>,
        initialCharCommitted: Boolean,
        shiftState: Int,
        isFinal: Boolean
    ) {
        if (!isFinal) {
            // The bar now shows the swipe's words: a word typed before it must not be corrected
            // from them (it would become the glided word, written twice).
            forgetSyncedWord()
            val formattedLive = candidates.map { applyShiftToWord(it, shiftState) }
            val top = formattedLive.firstOrNull()
            val slots = if (top != null) {
                listOfNotNull(top, formattedLive.getOrNull(1), formattedLive.getOrNull(2))
            } else {
                emptyList()
            }
            keyboardView?.updateSuggestions(slots, willAutoReplace = top != null)
            return
        }

        val ic = currentInputConnection ?: return
        // Outside the glide's batch, so undo sees the letter the swipe started on leave with it.
        if (initialCharCommitted) ic.deleteSurroundingText(1, 0)
        val top = candidates.firstOrNull()
        if (top == null) {
            resetWordPrediction()
            return
        }

        val formattedTop = applyShiftToWord(top, shiftState)
        softSpace = null
        // A word typed right before the swipe ends here, corrected as Space would (as on Gboard)
        // unless the user turned that off.
        if (!glidedWordAtCursor(ic) && ic.getTextBeforeCursor(1, 0)?.firstOrNull()?.isLetter() == true) {
            handleWordEndWithAutoCorrect(" ", correct = KiboPrefs.isCorrectBeforeGlideEnabled(this))
        }
        undoArmed = false
        val prevWord = previousWord(0)
        val prevChar = ic.getTextBeforeCursor(1, 0)?.firstOrNull()
        val prefix = if (prevChar != null && (prevChar.isLetterOrDigit() || prevChar in WORD_END_PUNCTUATION)) " " else ""
        // A batch of its own: each glided word is one undo step.
        ic.beginBatchEdit()
        try {
            ic.commitText("$prefix$formattedTop", 1)
        } finally {
            ic.endBatchEdit()
        }

        lastGlidedWordLen = formattedTop.length
        lastGlidePrefixLen = prefix.length
        learnCommittedWord(prevWord, formattedTop, 200)
        lastGlideCommit = prevWord to formattedTop
        val trace = keyboardView?.lastGlideTrace
        if (trace != null && learningAllowed && KiboPrefs.isGlideRecordingEnabled(this)) {
            GlideSampleRecorder.begin(this, prevWord, formattedTop, trace)
        }
        keyboardView?.clearLetterTaps()

        val postSlots = candidates.map { applyShiftToWord(it, shiftState) }
        keyboardView?.updateSuggestions(postSlots, willAutoReplace = false)
    }

    override fun onCreateInputView(): View {
        syncSystemClipboard(notifyPanel = false)
        val view = KeyboardView(
            context = this,
            sendCommand = { action, payload -> handleRustCommand(action, payload) },
            onToolbarCommand = { cmd, textArg -> handleToolbarCommand(cmd, textArg) },
            clipboardProvider = {
                KiboPrefs.getClipboardEntries(this)
            },
            onPinClipboard = { id ->
                KiboPrefs.toggleClipboardPin(this, id)
            },
            onDeleteClipboard = { id ->
                val removed = KiboPrefs.deleteClipboardEntry(this, id)
                if (removed != null && !removed.isImage) {
                    clearSystemClipIfMatches(removed.text)
                }
            },
            onClearClipboard = {
                val currentText = currentSystemClipText()
                KiboPrefs.clearUnpinnedClipboard(this)
                if (currentText != null) {
                    clearSystemClipIfMatches(currentText)
                }
            }
        )

        view.onSuggestionPicked = { chosen -> applySuggestionFromBar(chosen) }
        view.onRemoveSuggestion = ::removeSuggestion
        view.onUndoRemoveSuggestion = ::undoRemoveSuggestion

        view.onGlideCandidates = { candidates, initialCharCommitted, shiftState, isFinal ->
            handleGlideResult(candidates, initialCharCommitted, shiftState, isFinal)
        }
        view.glideContextProvider = { initialCharCommitted -> previousWord(if (initialCharCommitted) 1 else 0) }

        view.onSpaceLongPress = {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }

        view.setFieldKind(fieldKind)
        view.onRevertAutoCorrect = { revertActiveAutoCorrection() }
        view.onDismissAutoCorrectRevert = { dismissActiveAutoCorrection() }

        keyboardView = view
        return view
    }
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onWindowShown() {
        super.onWindowShown()
        KiboPrefs.syncToRust(this)
        keyboardView?.reloadPreferences()
        keyboardView?.refreshInsets()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        editHistory.reset(info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        syncLanguageFromSystemSubtype(imm?.currentInputMethodSubtype)
        selectionModeActive = false
        selectionAnchor = -1
        KiboPrefs.syncToRust(this)
        val pkg = info?.packageName ?: ""
        val inputType = info?.inputType ?: 0
        val imeOptions = info?.imeOptions ?: 0
        KrustBridge.syncEditorInfo(pkg, inputType, imeOptions)
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val isPassword = when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
        learningAllowed = !isPassword && (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
        fieldKind = FieldKind.of(inputType)
        autoCorrectAllowed = !isPassword && fieldKind == FieldKind.TEXT
        keyboardView?.setFieldKind(fieldKind)
        capsRequest = autoCapsRequest(inputType)
        lastGlideCommit = null
        softSpace = null
        autoClosers.clear()
        undoArmed = false
        autoCorrectBlockedWord = null
        GlideSampleRecorder.flush(this)
        syncSystemClipboard(notifyPanel = false)
        keyboardView?.reloadPreferences()
        keyboardView?.setSelectionModeVisual(false)
        keyboardView?.renderLayout()
        keyboardView?.refreshInsets()
        syncWordPredictionFromCursor()
        clearAutoCorrectTracking()
        updateAutoShift()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        keyboardView?.resetTransientModes()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        keyboardView?.resetTransientModes()
        GlideTuner.retuneIfDue(this)
    }

    /**
     * What follows a glided word, Gboard's way: a letter or digit starts the next word after a
     * space, Space writes just the space (the glide already picked the word: nothing to correct),
     * and punctuation sticks to the word.
     */
    private fun commitAfterGlidedWord(ic: InputConnection, text: String, payload: Int) {
        when {
            text == " " -> {
                ic.commitText(" ", 1)
                resetWordPrediction()
                softSpace = SoftSpace("${lastGlideCommit?.second.orEmpty()} ", auto = false)
            }
            Character.isLetterOrDigit(payload) -> {
                ic.commitText(" $text", 1)
                forgetSyncedWord()
                syncWordPredictionFromCursor()
            }
            else -> {
                ic.commitText(text, 1)
                resetWordPrediction()
            }
        }
    }

    private fun handleRustCommand(action: Int, payload: Int): Boolean {
        val ic = currentInputConnection ?: return false
        val pendingSoftSpace = softSpace
        softSpace = null
        val armed = undoArmed
        undoArmed = false
        val glided = glidedWordAtCursor(ic)
        val glidedLen = lastGlidedWordLen
        lastGlidedWordLen = 0
        return when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                clearSelectionMode()
                val text = String(Character.toChars(payload))
                stepOverAutoCloser(ic, text)
                if (glided) {
                    commitAfterGlidedWord(ic, text, payload)
                    return true
                }
                val ch = text.firstOrNull()
                // ";" and ":" stay after a space the user typed: " :)" is a smiley, not punctuation.
                val swapsWithSpace = ch != null && ch in (if (pendingSoftSpace?.auto == true) AUTO_SPACE_SWAPS else ".,!?")
                val soft = pendingSoftSpace?.takeIf { (text == " " || swapsWithSpace) && it.isBeforeCursor(ic) }
                if (text == " ") {
                    commitSpace(ic, soft)
                } else if (soft != null) {
                    ic.beginBatchEdit()
                    try {
                        ic.deleteSurroundingText(1, 0)
                        ic.commitText("$ch ", 1)
                    } finally {
                        ic.endBatchEdit()
                    }
                    resetWordPrediction()
                    softSpace = SoftSpace(soft.tail.dropLast(1) + "$ch ", auto = true)
                } else if (ch == null || ch !in WORD_END_PUNCTUATION || !handleWordEndWithAutoCorrect(text)) {
                    if (armed && Character.isLetterOrDigit(payload) &&
                        recentAutoCorrections.lastOrNull()?.separator != " "
                    ) {
                        revertLastAutoCorrection(ic, keepSeparator = true)
                    }
                    if (!commitAutoPair(ic, text)) ic.commitText(text, 1)
                    // An apostrophe continues the word ("l'" -> "l'ho") and keeps its taps.
                    if (Character.isLetter(payload) || (ch != null && ch in WORD_APOSTROPHES)) {
                        syncWordPredictionFromCursor()
                    } else {
                        resetWordPrediction()
                    }
                }
                true
            }
            KrustBridge.ACTION_BACKSPACE -> {
                clearSelectionMode()
                if (armed && KiboPrefs.isUndoAutoCorrectEnabled(this) && revertLastAutoCorrection(ic, keepSeparator = false)) {
                    syncWordPredictionFromCursor()
                    return true
                }
                // Backspace right after a glide takes its whole word, and the space it put in front.
                if (glided) {
                    ic.deleteSurroundingText(glidedLen + lastGlidePrefixLen, 0)
                    retractLastGlide()
                    resetWordPrediction()
                    return true
                }
                val deleted = deleteAutoPair(ic) || deleteSingleCharBeforeCursor(ic)
                syncWordPredictionFromCursor()
                deleted
            }
            KrustBridge.ACTION_DELETE_WORD -> {
                clearSelectionMode()
                val deleted = deleteWordBeforeCursor(ic)
                syncWordPredictionFromCursor()
                deleted
            }
            KrustBridge.ACTION_MOVE_CURSOR -> {
                val moved = moveCursorClamped(ic, payload, extendSelection = selectionModeActive)
                syncWordPredictionFromCursor()
                moved
            }
            KrustBridge.ACTION_ENTER -> {
                clearSelectionMode()
                resetWordPrediction()
                val resolvedAction = KrustBridge.getImeAction()
                if (resolvedAction != 0) {
                    ic.performEditorAction(resolvedAction)
                } else {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
                true
            }
            else -> false
        }
    }

    /** Corrections and glides undone or redone are no longer what the bar and pill track. */
    private fun afterHistoryEdit(): Boolean {
        clearAutoCorrectTracking()
        autoClosers.clear()
        lastGlideCommit = null
        resetWordPrediction()
        return true
    }

    /**
     * What a hardware keyboard sends for undo (Ctrl+Z) and redo (Ctrl+Shift+Z): Chrome, WebViews
     * and Android's text fields all take it, once Kibo's own history has nothing left.
     */
    private fun sendCtrlShortcut(ic: InputConnection, keyCode: Int, shift: Boolean): Boolean {
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        return ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    private fun handleToolbarCommand(cmd: Int, textArg: String?): Boolean {
        if (cmd == CMD_OPEN_SETTINGS) {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            return true
        }

        val ic = currentInputConnection ?: return false
        softSpace = null
        undoArmed = false
        lastGlidedWordLen = 0
        return when (cmd) {
            CMD_UNDO -> if (editHistory.undo(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z, shift = false)
            CMD_REDO -> if (editHistory.redo(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z, shift = true)
            CMD_CURSOR_LEFT -> moveCursorClamped(ic, -1, extendSelection = selectionModeActive)
            CMD_CURSOR_RIGHT -> moveCursorClamped(ic, 1, extendSelection = selectionModeActive)
            CMD_WORD_LEFT -> moveByWord(ic, forward = false, extendSelection = selectionModeActive)
            CMD_WORD_RIGHT -> moveByWord(ic, forward = true, extendSelection = selectionModeActive)
            CMD_LINE_START -> moveToLineBoundary(ic, toEnd = false, extendSelection = selectionModeActive)
            CMD_LINE_END -> moveToLineBoundary(ic, toEnd = true, extendSelection = selectionModeActive)
            CMD_TOGGLE_SELECT -> toggleSelectionMode(ic)
            CMD_SELECT_WORD -> selectCurrentWord(ic)
            CMD_SELECT_ALL -> {
                val ok = ic.performContextMenuAction(android.R.id.selectAll)
                if (ok) {
                    selectionModeActive = true
                    selectionAnchor = 0
                    keyboardView?.setSelectionModeVisual(true)
                }
                ok
            }
            CMD_CUT -> {
                val selected = ic.getSelectedText(0)?.toString()
                val ok = ic.performContextMenuAction(android.R.id.cut)
                if (ok && !selected.isNullOrEmpty()) {
                    keyboardView?.refreshClipboardPanel()
                }
                clearSelectionMode()
                ok
            }
            CMD_COPY -> {
                val selected = ic.getSelectedText(0)?.toString()
                val ok = ic.performContextMenuAction(android.R.id.copy)
                if (ok && !selected.isNullOrEmpty()) {
                    keyboardView?.refreshClipboardPanel()
                }
                ok
            }
            CMD_PASTE -> {
                clearSelectionMode()
                ic.performContextMenuAction(android.R.id.paste)
            }
            CMD_PASTE_TEXT -> {
                val text = textArg ?: return false
                ic.commitText(text, 1)
                true
            }
            CMD_COMMIT_TEXT -> {
                val text = textArg ?: return false
                clearSelectionMode()
                ic.commitText(text, 1)
                resetWordPrediction()
                true
            }
            CMD_PASTE_IMAGE -> {
                val fileName = textArg ?: return false
                val file = java.io.File(KiboClipboardProvider.getImagesDir(this), fileName)
                if (!file.exists()) return false
                val contentUri = KiboClipboardProvider.getUriForFile(this, file)
                val info = android.view.inputmethod.InputContentInfo(
                    contentUri,
                    android.content.ClipDescription("Kibo Clipboard Image", arrayOf("image/png")),
                    null
                )
                val ok = ic.commitContent(
                    info,
                    android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                    null
                )
                if (!ok) {
                    android.widget.Toast.makeText(
                        this,
                        "This field doesn't support pasting images",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                ok
            }
            CMD_FORWARD_DELETE -> {
                clearSelectionMode()
                deleteSingleCharAfterCursor(ic)
            }
            else -> false
        }
    }

    private data class AutoCorrectRecord(
        val original: String,
        val replacement: String,
        val prevWord: String,
        val separator: String,
        var start: Int,
        var end: Int
    )

    private class ColoredUnderlineSpan(
        private val color: Int,
        private val thicknessPx: Float
    ) : android.text.style.CharacterStyle(), android.text.style.UpdateAppearance {
        override fun updateDrawState(tp: android.text.TextPaint) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                tp.underlineColor = color
                tp.underlineThickness = thicknessPx
            } else {
                tp.isUnderlineText = true
            }
        }
    }

    private val recentAutoCorrections = ArrayDeque<AutoCorrectRecord>()
    private var activeRevertRecord: AutoCorrectRecord? = null
    private var lastKnownCursorPos = -1

    private fun buildAutoCorrectedText(replacement: String, original: String): CharSequence {
        val themeMode = KiboPrefs.getThemeMode(this)
        val accentColor = if (themeMode == KiboPrefs.THEME_DYNAMIC) {
            KeyboardPalette.resolve(this, themeMode).keyEnterBg
        } else {
            KiboPrefs.getSuggestionAccentColor(this)
        }
        val thickness = resources.displayMetrics.density * 2f
        val spannable = android.text.SpannableString(replacement)
        spannable.setSpan(
            android.text.style.SuggestionSpan(
                this,
                arrayOf(original),
                android.text.style.SuggestionSpan.FLAG_AUTO_CORRECTION
            ),
            0,
            replacement.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        spannable.setSpan(
            ColoredUnderlineSpan(accentColor, thickness),
            0,
            replacement.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return spannable
    }

    private fun clearAutoCorrectTracking() {
        recentAutoCorrections.clear()
        activeRevertRecord = null
        lastKnownCursorPos = -1
        keyboardView?.setAutoCorrectRevertCandidate(null)
    }

    private fun clearSelectionMode() {
        if (selectionModeActive) {
            selectionModeActive = false
            selectionAnchor = -1
            keyboardView?.setSelectionModeVisual(false)
        }
    }

    private fun toggleSelectionMode(ic: InputConnection): Boolean {
        val (selStart, selEnd) = getSelectionOffsets(ic)
        if (!selectionModeActive) {
            selectionModeActive = true
            selectionAnchor = if (selStart >= 0) selStart else 0
            keyboardView?.setSelectionModeVisual(true)
        } else {
            selectionModeActive = false
            selectionAnchor = -1
            val collapseTo = if (selEnd >= 0) selEnd else selStart
            if (collapseTo >= 0) {
                ic.setSelection(collapseTo, collapseTo)
            }
            keyboardView?.setSelectionModeVisual(false)
        }
        return true
    }

    private fun selectCurrentWord(ic: InputConnection): Boolean {
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: ""
        val after = ic.getTextAfterCursor(64, 0)?.toString() ?: ""
        val (selStart, _) = getSelectionOffsets(ic)
        val cursorPos = if (selStart >= 0) selStart else before.length

        var leftCount = 0
        while (leftCount < before.length) {
            val ch = before[before.length - 1 - leftCount]
            if (ch.isLetterOrDigit() || ch == '_') leftCount++ else break
        }

        var rightCount = 0
        while (rightCount < after.length) {
            val ch = after[rightCount]
            if (ch.isLetterOrDigit() || ch == '_') rightCount++ else break
        }

        if (leftCount == 0 && rightCount == 0) return false
        val start = (cursorPos - leftCount).coerceAtLeast(0)
        val end = cursorPos + rightCount
        ic.setSelection(start, end)
        selectionModeActive = true
        selectionAnchor = start
        keyboardView?.setSelectionModeVisual(true)
        return true
    }

    private fun getSelectionOffsets(ic: InputConnection): Pair<Int, Int> {
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted != null && extracted.selectionStart >= 0) {
            return extracted.selectionStart to extracted.selectionEnd
        }
        val beforeLen = ic.getTextBeforeCursor(2048, 0)?.length ?: 0
        val selectedLen = ic.getSelectedText(0)?.length ?: 0
        return beforeLen to (beforeLen + selectedLen)
    }

    private fun applySelectionOrCursor(ic: InputConnection, targetPos: Int, extendSelection: Boolean): Boolean {
        if (extendSelection) {
            if (selectionAnchor < 0) {
                val (s, _) = getSelectionOffsets(ic)
                selectionAnchor = s
            }
            val start = minOf(selectionAnchor, targetPos)
            val end = maxOf(selectionAnchor, targetPos)
            ic.setSelection(start, end)
        } else {
            ic.setSelection(targetPos, targetPos)
        }
        return true
    }

    private fun moveByWord(ic: InputConnection, forward: Boolean, extendSelection: Boolean): Boolean {
        val (selStart, selEnd) = getSelectionOffsets(ic)
        val currentFocus = if (extendSelection && selectionAnchor >= 0) {
            if (selStart == selectionAnchor) selEnd else selStart
        } else {
            if (forward) selEnd else selStart
        }

        if (!forward) {
            val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return false
            if (before.isEmpty()) return false
            var i = before.length - 1
            while (i >= 0 && before[i].isWhitespace()) i--
            if (i >= 0) {
                if (before[i].isLetterOrDigit() || before[i] == '_') {
                    while (i >= 0 && (before[i].isLetterOrDigit() || before[i] == '_')) i--
                } else {
                    while (i >= 0 && !before[i].isWhitespace() && !before[i].isLetterOrDigit()) i--
                }
            }
            val delta = before.length - 1 - i
            if (delta <= 0) return false
            val target = (currentFocus - delta).coerceAtLeast(0)
            return applySelectionOrCursor(ic, target, extendSelection)
        } else {
            val after = ic.getTextAfterCursor(64, 0)?.toString() ?: return false
            if (after.isEmpty()) return false
            var i = 0
            while (i < after.length && after[i].isWhitespace()) i++
            if (i < after.length) {
                if (after[i].isLetterOrDigit() || after[i] == '_') {
                    while (i < after.length && (after[i].isLetterOrDigit() || after[i] == '_')) i++
                } else {
                    while (i < after.length && !after[i].isWhitespace() && !after[i].isLetterOrDigit()) i++
                }
            }
            if (i <= 0) return false
            val target = currentFocus + i
            return applySelectionOrCursor(ic, target, extendSelection)
        }
    }

    private fun moveToLineBoundary(ic: InputConnection, toEnd: Boolean, extendSelection: Boolean): Boolean {
        val (selStart, selEnd) = getSelectionOffsets(ic)
        val currentFocus = if (extendSelection && selectionAnchor >= 0) {
            if (selStart == selectionAnchor) selEnd else selStart
        } else {
            if (toEnd) selEnd else selStart
        }

        if (!toEnd) {
            val before = ic.getTextBeforeCursor(512, 0)?.toString() ?: return false
            if (before.isEmpty()) return false
            val lastNewline = before.lastIndexOf('\n')
            val delta = if (lastNewline >= 0) before.length - 1 - lastNewline else before.length
            if (delta <= 0) return false
            val target = (currentFocus - delta).coerceAtLeast(0)
            return applySelectionOrCursor(ic, target, extendSelection)
        } else {
            val after = ic.getTextAfterCursor(512, 0)?.toString() ?: return false
            if (after.isEmpty()) return false
            val nextNewline = after.indexOf('\n')
            val delta = if (nextNewline >= 0) nextNewline else after.length
            if (delta <= 0) return false
            val target = currentFocus + delta
            return applySelectionOrCursor(ic, target, extendSelection)
        }
    }

    /**
     * An opener from the enabled pairs gets its closer after the cursor, or wraps the selection.
     * Not before a word ("(ciao" stays as typed), and a quote right after a word closes, not opens.
     */
    private fun commitAutoPair(ic: InputConnection, text: String): Boolean {
        val opener = text.singleOrNull() ?: return false
        val pair = KiboPrefs.AUTO_PAIRS.firstOrNull { it[0] == opener } ?: return false
        if (pair !in KiboPrefs.getAutoPairs(this)) return false
        val closer = pair[1]
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("$opener$selected$closer", 1)
            return true
        }
        val next = ic.getTextAfterCursor(1, 0)?.firstOrNull()
        if (next != null && next.isLetterOrDigit()) return false
        if (opener == closer && ic.getTextBeforeCursor(1, 0)?.firstOrNull()?.isLetterOrDigit() == true) return false
        ic.beginBatchEdit()
        try {
            ic.commitText(text, 1)
            // 0 leaves the cursor before the closer.
            ic.commitText(closer.toString(), 0)
        } finally {
            ic.endBatchEdit()
        }
        if (autoClosers.size >= MAX_AUTO_CLOSERS) autoClosers.removeFirst()
        autoClosers.addLast(closer)
        autoCloserTail = autoCloserTailNow(ic)
        return true
    }

    private fun stepOverAutoCloser(ic: InputConnection, text: String) {
        val closer = text.singleOrNull() ?: return
        if (autoClosers.lastOrNull() != closer) return
        autoClosers.removeLast()
        if (ic.getTextAfterCursor(1, 0)?.firstOrNull() == closer) {
            ic.deleteSurroundingText(0, 1)
            autoCloserTail = autoCloserTailNow(ic)
        } else {
            // The cursor left the pair: none of the closers tracked are next to it any more.
            autoClosers.clear()
        }
    }

    /** Backspace on an opener whose closer the keyboard wrote right after takes both. */
    private fun deleteAutoPair(ic: InputConnection): Boolean {
        val closer = autoClosers.lastOrNull() ?: return false
        val opener = KiboPrefs.AUTO_PAIRS.firstOrNull { it[1] == closer }?.get(0) ?: return false
        if (ic.getTextBeforeCursor(1, 0)?.firstOrNull() != opener ||
            ic.getTextAfterCursor(1, 0)?.firstOrNull() != closer
        ) return false
        ic.deleteSurroundingText(1, 1)
        autoClosers.removeLast()
        autoCloserTail = autoCloserTailNow(ic)
        return true
    }

    private fun autoCloserTailNow(ic: InputConnection?): String? =
        ic?.getTextAfterCursor(AUTO_CLOSER_TAIL_CHARS, 0)?.toString()

    private fun deleteSingleCharBeforeCursor(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return true
        }
        // Long enough for the longest emoji sequences (a family with skin tones).
        val before = ic.getTextBeforeCursor(32, 0)?.toString()
        if (before.isNullOrEmpty()) {
            return false
        }
        val graphemes = BreakIterator.getCharacterInstance().apply { setText(before) }
        val start = graphemes.preceding(before.length).takeIf { it != BreakIterator.DONE } ?: 0
        ic.deleteSurroundingText((before.length - start).coerceAtLeast(1), 0)
        return true
    }

    private fun deleteSingleCharAfterCursor(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return true
        }
        val after = ic.getTextAfterCursor(2, 0)
        if (after.isNullOrEmpty()) {
            return false
        }
        val deleteLen = if (after.length >= 2 && Character.isHighSurrogate(after[0]) &&
            Character.isLowSurrogate(after[1])
        ) {
            2
        } else {
            1
        }
        ic.deleteSurroundingText(0, deleteLen)
        return true
    }

    private fun deleteWordBeforeCursor(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return true
        }

        val before = ic.getTextBeforeCursor(48, 0) ?: return false
        if (before.isEmpty()) return false

        var i = before.length - 1
        while (i >= 0 && before[i].isWhitespace()) {
            i--
        }
        if (i >= 0) {
            if (before[i].isLetterOrDigit() || before[i] == '_') {
                while (i >= 0 && (before[i].isLetterOrDigit() || before[i] == '_')) {
                    i--
                }
            } else {
                while (i >= 0 && !before[i].isWhitespace() && !before[i].isLetterOrDigit()) {
                    i--
                }
            }
        }

        val deleteCount = before.length - 1 - i
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
            return true
        }
        return false
    }

    private fun moveCursorClamped(ic: InputConnection, steps: Int, extendSelection: Boolean): Boolean {
        if (steps == 0) return false

        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted?.text != null) {
            val len = extracted.text.length
            val start = extracted.selectionStart.coerceIn(0, len)
            val end = extracted.selectionEnd.coerceIn(0, len)
            val currentPos = if (extendSelection && selectionAnchor >= 0) {
                if (start == selectionAnchor) end else start
            } else {
                if (steps > 0) maxOf(start, end) else minOf(start, end)
            }
            val targetPos = (currentPos + steps).coerceIn(0, len)
            if (targetPos == currentPos) return false
            return applySelectionOrCursor(ic, targetPos, extendSelection)
        }

        val beforeLen = ic.getTextBeforeCursor(512, 0)?.length ?: return false
        if (steps < 0) {
            val targetPos = (beforeLen + steps).coerceAtLeast(0)
            if (targetPos == beforeLen) return false
            return applySelectionOrCursor(ic, targetPos, extendSelection)
        } else {
            val afterLen = ic.getTextAfterCursor(steps + 4, 0)?.length ?: 0
            if (afterLen == 0) return false
            val targetPos = beforeLen + steps.coerceAtMost(afterLen)
            return applySelectionOrCursor(ic, targetPos, extendSelection)
        }
    }

    private fun currentSystemClipText(): String? = try {
        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
    } catch (_: Throwable) {
        null
    }

    private fun clearSystemClipIfMatches(deletedText: String) {
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val sysText = currentSystemClipText() ?: return
            if (sysText.trim('\u0000') == deletedText.trim('\u0000')) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    cm.clearPrimaryClip()
                } else {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
                }
            }
        } catch (_: Throwable) {
        }
    }
}