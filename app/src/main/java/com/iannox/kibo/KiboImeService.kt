package com.iannox.kibo

import android.content.ClipDescription
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.SuggestionSpan
import android.text.style.UpdateAppearance
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.GlideTuner
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.LearnedWords

class KiboImeService : InputMethodService() {

    companion object {

        // Characters that join words into one token (URLs, emails, file names, paths).
        private const val TOKEN_JOINERS = "./@:_#\\"

        // What learning a word adds to its frequency, by how clearly the user meant it.
        private const val LEARN_TYPED = 80
        private const val LEARN_CORRECTED = 150
        private const val LEARN_GLIDED = 200
        private const val LEARN_PICKED = 250
        private const val LEARN_INSISTED = 500
    }

    private var keyboardView: KeyboardView? = null
    private var viewLanguage = KiboPrefs.APP_LANGUAGE_SYSTEM
    private val cursorEditor = CursorEditor { keyboardView?.setSelectionModeVisual(it) }
    private val corrections = AutoCorrections { rec ->
        if (rec != null) showRevertOptions(rec) else keyboardView?.setAutoCorrectRevertCandidate(null)
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clipboardSync = ClipboardSync(this) { keyboardView?.refreshClipboardPanel() }

    private var lastSyncedWord = ""
    private var lastSyncedToken = ""
    private var lastSyncedLang = ""

    // False in password fields and when the app requests incognito typing.
    private var learningAllowed = true

    private var fieldKind = FieldKind.TEXT
    private var lastField: Pair<String?, Int?>? = null

    // Addresses and passwords are typed as they are, never corrected.
    private var autoCorrectAllowed = true

    private val editHistory = EditHistory()
    private var recordingConnection: RecordingInputConnection? = null

    /**
     * Every edit goes through this recording wrapper, so undo works in apps that have none. It never
     * takes the place of [currentInputConnection]: Android looks for its own there when an image is
     * pasted, and finding another it silently keeps the app from reading the image.
     */
    private val connection: InputConnection?
        get() {
            val target = currentInputConnection ?: return null
            recordingConnection?.takeIf { it.wraps(target) }?.let { return it }
            return RecordingInputConnection(target, editHistory).also { recordingConnection = it }
        }

    private val glidedWord = GlidedWord()

    /** Deleted whole by the user; the word written in its place may tell what the swipe meant. */
    private var deletedGlide: GlidedWord.Glide? = null

    private val softSpaces = SoftSpaces()

    private val autoPairs = AutoPairs()

    /** Undone by Backspace right after it was made, so the next Space keeps its original. */
    private var undoneCorrection: AutoCorrections.Record? = null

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
        if (!KiboPrefs.AUTO_CAPS.get(this)) return
        val capitalize = capsRequest != 0 &&
            (connection?.getCursorCapsMode(capsRequest) ?: 0) != 0
        if (KrustBridge.setAutoShift(capitalize)) keyboardView?.updateShiftVisuals()
    }

    /** The word before the cursor once the last [skip] chars are ignored; "" at a sentence start. */
    private fun previousWord(skip: Int): String =
        previousWordIn(connection?.getTextBeforeCursor(64, 0)?.toString().orEmpty(), skip)

    private fun previousWordIn(before: String, skip: Int): String {
        val text = before.dropLast(skip).trimEnd(' ')
        if (text.isEmpty() || text.last() in ".!?\n") return ""
        return text.takeLastWhile { it.isLetter() || it == '\'' }.lowercase()
    }

    /** The user deleted the word a glide wrote: what it taught and its sample go too. */
    private fun retract(glide: GlidedWord.Glide) {
        unlearnGlide(glide)
        deletedGlide = glide
        GlideSampleRecorder.discard()
    }

    private fun unlearnGlide(glide: GlidedWord.Glide) {
        if (!learningAllowed) return
        LearnedWords.recordPair(this, glide.prevWord, glide.word, -1)
        LearnedWords.unlearn(this, glide.word, LEARN_GLIDED)
    }

    /** [word] was written and kept after [prevWord], perhaps where a glided word was deleted. */
    private fun settleDeletedGlide(prevWord: String, word: String) {
        val deleted = deletedGlide ?: return
        deletedGlide = null
        if (learningAllowed && deleted.prevWord == prevWord) onSwipeReplaced(deleted, word)
    }

    private fun onSwipeReplaced(wrong: GlidedWord.Glide, meant: String) {
        SwipeTrust.onReplaced(this, wrong, meant)?.let { announce(LearnedVocabulary.Held(it.word, it.meant)) }
    }

    private fun onCorrectionUndone(word: String) {
        if (TrustStore.corrections.onUndone(this, word)) announce(LearnedVocabulary.Held(word))
    }

    /** Kibo just stopped writing a word by itself: the bar says so, in case that was not meant. */
    private fun announce(held: LearnedVocabulary.Held) {
        keyboardView?.announceHeld(held) {
            LearnedVocabulary.release(this, held)
            forgetSyncedWord()
            syncWordPredictionFromCursor()
        }
    }

    private fun learnCommittedWord(prevWord: String, word: String, boost: Int) {
        if (!learningAllowed) return
        LearnedWords.record(this, word, boost)
        LearnedWords.recordPair(this, prevWord, word, 1)
    }

    private fun extractWordAndTokenBeforeCursor(): Pair<String, String> {
        val before = connection?.getTextBeforeCursor(48, 0)?.toString() ?: return "" to ""
        val token = before.takeLastWhile { !it.isWhitespace() }
        return TextScan.wordAtEnd(before) to token
    }

    private fun resetWordPrediction() {
        forgetSyncedWord()
        glidedWord.clear()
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
        if (!KiboPrefs.SUGGESTIONS_ENABLED.get(this)) {
            keyboardView?.updateSuggestions(emptyList(), willAutoReplace = false)
            return
        }

        val activeLang = KiboPrefs.getActiveLanguage(this)
        val before = connection?.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val token = before.takeLastWhile { !it.isWhitespace() }
        val word = TextScan.wordAtEnd(before)
        // The bar keeps a glide's alternatives until its word gets its space.
        if (glidedWord.ends(before)) return

        // Next words depend on the shift state too, and cost little: only typed words are cached.
        if (word.isNotEmpty() && word == lastSyncedWord && token == lastSyncedToken && activeLang == lastSyncedLang) {
            return
        }
        lastSyncedWord = word
        lastSyncedToken = token
        lastSyncedLang = activeLang

        val shortcutMatch = PersonalWords.matchShortcut(this, token, activeLang)
        if (shortcutMatch != null) {
            glidedWord.clear()
            keyboardView?.updateSuggestions(
                listOf(shortcutMatch.word, token),
                willAutoReplace = true
            )
            return
        }

        val prevWord = previousWordIn(before, word.length)
        glidedWord.clear()
        if (word.isEmpty()) {
            keyboardView?.clearLetterTaps()
            keyboardView?.updateSuggestions(nextWordSuggestions(before, prevWord), willAutoReplace = false)
            return
        }

        val predictions = typedPredictions(word, prevWord)
        val top = predictions.firstOrNull()
        val willReplace = autoCorrectAllowed &&
                KiboPrefs.AUTO_CORRECT_ENABLED.get(this) &&
                word.length >= 2 &&
                word != undoneCorrection?.original &&
                AutoCorrections.changes(word, top) &&
                TrustStore.corrections.mayWrite(this, top.orEmpty())

        // As on Gboard: the typed word on the left, the word Space will write in the middle.
        val finalSlots = if (top != null && !top.equals(word, ignoreCase = true)) {
            (listOf(top, word) + predictions.drop(1)).distinctBy { it.lowercase() }.take(3)
        } else {
            predictions
        }
        // An emoji the word names takes the right slot, as Gboard's emoji suggestions do.
        val emoji = if (fieldKind == FieldKind.TEXT && KiboPrefs.EMOJI_SUGGESTIONS.get(this)) {
            EmojiData.emojiFor(this, activeLang, word)?.let { EmojiData.toned(this, it) }
        } else {
            null
        }
        val slots = if (emoji == null) finalSlots else List(2) { finalSlots.getOrElse(it) { "" } } + emoji
        keyboardView?.updateSuggestions(slots, willAutoReplace = willReplace)
    }

    /** An emoji picked from the bar follows the word, which stays as typed. */
    private fun commitEmojiAfterWord(emoji: String) {
        val ic = connection ?: return
        val typed = extractWordAndTokenBeforeCursor().first
        if (typed.length >= 2) learnCommittedWord(previousWord(typed.length), typed, LEARN_TYPED)
        ic.commitText(" $emoji ", 1)
        KiboPrefs.recordRecentEmoji(this, emoji)
        resetWordPrediction()
        softSpaces.inserted(emoji)
    }

    private fun applySuggestionFromBar(chosenWord: String) {
        if (corrections.active != null) {
            replaceActiveCorrection(chosenWord, reverting = false)
            return
        }
        if (chosenWord.none(Char::isLetter)) {
            commitEmojiAfterWord(chosenWord)
            return
        }
        val ic = connection ?: return
        if (glidedWord.isAtCursor(ic)) {
            replaceGlidedWord(ic, chosenWord)
            return
        }
        val activeLang = KiboPrefs.getActiveLanguage(this)
        val (typed, token) = extractWordAndTokenBeforeCursor()
        val shortcutMatch = PersonalWords.matchShortcut(this, token, activeLang)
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
        settleUndoneCorrection(chosenWord)
        settleDeletedGlide(prevWord, chosenWord)
        restoreIfRemoved(chosenWord)
        learnCommittedWord(prevWord, chosenWord, LEARN_PICKED)
        if (learningAllowed) TrustStore.corrections.onWritten(this, chosenWord)
        resetWordPrediction()
        softSpaces.inserted(chosenWord)
    }

    /** Swaps the glided word for an alternative from the bar; it still waits for its space. */
    private fun replaceGlidedWord(ic: InputConnection, chosenWord: String) {
        val replaced = glidedWord.swap(ic, chosenWord) ?: return
        unlearnGlide(replaced)
        if (learningAllowed) {
            onSwipeReplaced(replaced, chosenWord)
            GlideSampleRecorder.relabel(chosenWord)
        }
        restoreIfRemoved(chosenWord)
        learnCommittedWord(replaced.prevWord, chosenWord, LEARN_PICKED)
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

    private fun commitSpace(ic: InputConnection) {
        if (softSpaces.confirm(ic)) return
        if (softSpaces.period(ic, KiboPrefs.DOUBLE_SPACE_PERIOD.get(this))) {
            resetWordPrediction()
            return
        }
        if (!handleWordEndWithAutoCorrect(" ")) {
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
        if (corrections.active === rec) dismissActiveAutoCorrection()
        unlearnCorrection(rec)
        undoneCorrection = rec
        return true
    }

    /** What writing the correction taught goes with it, or each wrong one would make the next likelier. */
    private fun unlearnCorrection(rec: AutoCorrections.Record) {
        if (!learningAllowed) return
        LearnedWords.recordPair(this, rec.prevWord, rec.replacement, -1)
        LearnedWords.unlearn(this, rec.replacement, LEARN_CORRECTED)
    }

    /** The word a correction was undone on ended as [written], which tells whether it was wrong. */
    private fun settleUndoneCorrection(written: String) {
        val undone = undoneCorrection ?: return
        undoneCorrection = null
        if (learningAllowed && undone.wasWrong(written)) onCorrectionUndone(undone.replacement)
    }

    /**
     * Ends the word before the cursor with [separator] (a space or punctuation), replacing it with
     * a shortcut or, if [correct], a clear correction first. False when nothing was committed: the
     * caller then types the separator itself.
     */
    private fun handleWordEndWithAutoCorrect(separator: String, correct: Boolean = true): Boolean {
        val ic = connection ?: return false
        val activeLang = KiboPrefs.getActiveLanguage(this)
        val (typed, token) = extractWordAndTokenBeforeCursor()
        val shortcutMatch = PersonalWords.matchShortcut(this, token, activeLang)
        val prevWord = if (learningAllowed) previousWord(token.length) else ""
        val blockedWord = undoneCorrection?.original
        if (shortcutMatch != null) {
            undoneCorrection = null
            ic.beginBatchEdit()
            try {
                ic.deleteSurroundingText(token.length, 0)
                ic.commitText(shortcutMatch.word + separator, 1)
            } finally {
                ic.endBatchEdit()
            }
            learnCommittedWord(prevWord, shortcutMatch.word, LEARN_PICKED)
            resetWordPrediction()
            return true
        }

        // "www.kibo" or "mario@mail": the word belongs to a longer token and is left alone.
        val insideToken = token.dropLast(typed.length).any { it.isDigit() || it in TOKEN_JOINERS }
        if (insideToken) undoneCorrection = null else settleUndoneCorrection(typed)
        // English "i" on its own is always the pronoun, as on Gboard; other case changes are the user's.
        val englishI = typed == "i" && activeLang == "EN"
        if (correct &&
            (typed.length >= 2 || englishI) &&
            !insideToken &&
            typed != blockedWord &&
            autoCorrectAllowed &&
            KiboPrefs.SUGGESTIONS_ENABLED.get(this) &&
            KiboPrefs.AUTO_CORRECT_ENABLED.get(this)
        ) {
            // The bar is reused only while it still belongs to this word, not to the next-word row.
            val top = if (englishI) "I" else keyboardView?.getPrimarySuggestion()?.takeIf { lastSyncedWord == typed }
                ?: typedPredictions(typed, previousWord(typed.length)).firstOrNull()
            if (top != null &&
                (englishI || AutoCorrections.changes(typed, top)) &&
                TrustStore.corrections.mayWrite(this, top)
            ) {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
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
                    corrections.add(typed, top, prevWord, separator, start = cursorBefore - typed.length)
                    undoArmed = true
                }

                settleDeletedGlide(prevWord, top)
                learnCommittedWord(prevWord, top, LEARN_CORRECTED)
                if (learningAllowed) TrustStore.corrections.onWritten(this, top)
                resetWordPrediction()
                return true
            }
        }

        if (typed.length >= 2 && !insideToken) {
            settleDeletedGlide(prevWord, typed)
            // Kept after undoing its correction: no slip, so one use is enough to know it by.
            learnCommittedWord(prevWord, typed, if (typed == blockedWord) LEARN_INSISTED else LEARN_TYPED)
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
        autoPairs.onSelectionChanged(connection)

        if (corrections.onSelectionChanged(connection, oldSelStart, oldSelEnd, newSelStart, newSelEnd)) {
            syncWordPredictionFromCursor()
        }
    }

    /** The pill to restore the original, beside the other readings of what was typed. */
    private fun showRevertOptions(rec: AutoCorrections.Record) {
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
        replaceActiveCorrection(corrections.active?.original ?: return, reverting = true)
    }

    /**
     * Puts [word] where the active correction is: its original ([reverting]) or another reading
     * picked from the bar. The space after it is soft, so the next Space or punctuation does not
     * double it.
     */
    private fun replaceActiveCorrection(word: String, reverting: Boolean) {
        val rec = corrections.active ?: return
        val ic = connection ?: return
        val cursor = ic.getExtractedText(ExtractedTextRequest(), 0)?.selectionStart
        val endsWithSpace = corrections.replaceActive(ic, word, cursor) ?: return dismissActiveAutoCorrection()
        undoArmed = false
        unlearnCorrection(rec)
        if (learningAllowed) {
            onCorrectionUndone(rec.replacement)
            if (reverting) LearnedWords.record(this, word, LEARN_INSISTED) else learnCommittedWord(rec.prevWord, word, LEARN_PICKED)
        }
        restoreIfRemoved(word)
        resetWordPrediction()
        if (endsWithSpace) softSpaces.inserted(word) else softSpaces.clear()
    }

    private fun dismissActiveAutoCorrection() {
        corrections.dismissActive()
        forgetSyncedWord()
        syncWordPredictionFromCursor()
    }

    override fun onCreate() {
        super.onCreate()
        // Without this the IME window stops at a landscape notch and leaves a bare strip there.
        window?.window?.let { w ->
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        KiboPrefs.syncToRust(this)
        KiboDictionaryLoader.ensureLoadedAsync(this)
        // Checking every emoji against the font takes a moment: done before the panel first opens.
        val appCtx = applicationContext
        Thread { EmojiData.categories(appCtx) }.start()
        EmojiData.preload(appCtx, KiboPrefs.getActiveLanguage(appCtx))
        clipboardSync.start()
    }

    override fun onDestroy() {
        clipboardSync.stop()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun applyShiftToWord(word: String, shiftState: Int): String = when {
        shiftState == KrustBridge.SHIFT_CAPS -> word.uppercase()
        shiftState > KrustBridge.SHIFT_OFF -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    private fun syncLanguageFromSystemSubtype(subtype: InputMethodSubtype?) {
        val tag = subtype?.languageTag?.takeIf { it.isNotBlank() }
            ?: @Suppress("DEPRECATION") subtype?.locale
            ?: return
        val resolved = Languages.normalize(tag)
        if (KiboPrefs.getActiveLanguage(this) != resolved) KiboPrefs.setActiveLanguage(this, resolved)
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        syncLanguageFromSystemSubtype(newSubtype)
        keyboardView?.renderLayout()
    }

    private fun handleGlideResult(
        decoded: List<String>,
        initialCharCommitted: Boolean,
        shiftState: Int,
        isFinal: Boolean
    ) {
        val candidates = SwipeTrust.bestFirst(this, decoded)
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

        val ic = connection ?: return
        // Outside the glide's batch, so undo sees the letter the swipe started on leave with it.
        if (initialCharCommitted) ic.deleteSurroundingText(1, 0)
        val top = candidates.firstOrNull()
        if (top == null) {
            resetWordPrediction()
            return
        }

        val formattedTop = applyShiftToWord(top, shiftState)
        softSpaces.clear()
        // A word typed right before the swipe ends here, corrected as Space would (as on Gboard)
        // unless the user turned that off.
        val kept = glidedWord.take(ic)
        if (kept != null) {
            settleDeletedGlide(kept.prevWord, kept.word)
        } else if (ic.getTextBeforeCursor(1, 0)?.firstOrNull()?.isLetter() == true) {
            handleWordEndWithAutoCorrect(" ", correct = KiboPrefs.CORRECT_BEFORE_GLIDE.get(this))
        }
        undoArmed = false
        val prevWord = previousWord(0)
        val glide = glidedWord.write(ic, formattedTop, prevWord, candidates)
        learnCommittedWord(prevWord, formattedTop, LEARN_GLIDED)
        if (learningAllowed) SwipeTrust.onWritten(this, glide)
        val trace = keyboardView?.lastGlideTrace
        if (trace != null && learningAllowed && KiboPrefs.GLIDE_RECORDING.get(this)) {
            GlideSampleRecorder.begin(this, prevWord, formattedTop, trace)
        }
        keyboardView?.clearLetterTaps()

        val postSlots = candidates.map { applyShiftToWord(it, shiftState) }
        keyboardView?.updateSuggestions(postSlots, willAutoReplace = false)
    }

    override fun onCreateInputView(): View {
        clipboardSync.sync()
        viewLanguage = KiboPrefs.APP_LANGUAGE.get(this)
        val view = KeyboardView(
            context = AppLanguage.localize(this),
            sendCommand = { action, payload -> handleRustCommand(action, payload) },
            onEditorCommand = { perform(it) },
            clipboardProvider = {
                ClipboardHistory.entries(this)
            },
            onPinClipboard = { id ->
                ClipboardHistory.togglePin(this, id)
            },
            onDeleteClipboard = clipboardSync::delete,
            onClearClipboard = clipboardSync::clearUnpinned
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
        // The keyboard's texts are looked up as its views are built.
        if (KiboPrefs.APP_LANGUAGE.get(this) != viewLanguage) setInputView(onCreateInputView())
        // The same field starts over when it gets the focus back, as once a screenshot's thumbnail
        // goes: an open panel stays, or it would close just as the picture is about to be pasted.
        val field = info?.packageName to info?.fieldId
        if (field != lastField) keyboardView?.resetTransientModes()
        lastField = field
        editHistory.reset(info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        syncLanguageFromSystemSubtype(imm?.currentInputMethodSubtype)
        cursorEditor.reset()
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
        glidedWord.clear()
        softSpaces.clear()
        autoPairs.clear()
        undoArmed = false
        undoneCorrection = null
        deletedGlide = null
        GlideSampleRecorder.flush(this)
        clipboardSync.sync()
        keyboardView?.reloadPreferences()
        keyboardView?.setSelectionModeVisual(false)
        keyboardView?.renderLayout()
        keyboardView?.refreshInsets()
        syncWordPredictionFromCursor()
        corrections.clear()
        updateAutoShift()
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
    private fun commitAfterGlidedWord(ic: InputConnection, glided: GlidedWord.Glide, text: String) {
        val startsNextWord = Character.isLetterOrDigit(text.codePointAt(0))
        ic.commitText(if (startsNextWord) " $text" else text, 1)
        if (startsNextWord) {
            forgetSyncedWord()
            syncWordPredictionFromCursor()
        } else {
            resetWordPrediction()
            if (text == " ") softSpaces.typed(glided.word)
        }
    }

    private fun handleRustCommand(action: Int, payload: Int): Boolean {
        val ic = connection ?: return false
        softSpaces.keyPressed()
        val armed = undoArmed
        undoArmed = false
        val glided = glidedWord.take(ic)
        if (glided != null && (action == KrustBridge.ACTION_COMMIT_CHAR || action == KrustBridge.ACTION_ENTER)) {
            settleDeletedGlide(glided.prevWord, glided.word)
        }
        return when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                cursorEditor.stopSelecting()
                val text = String(Character.toChars(payload))
                val closedPair = autoPairs.stepOver(ic, text)
                if (glided != null) {
                    commitAfterGlidedWord(ic, glided, text)
                    return true
                }
                val ch = text.firstOrNull()
                if (text == " ") {
                    commitSpace(ic)
                } else if (ch != null && softSpaces.punctuate(ic, ch)) {
                    resetWordPrediction()
                } else if (ch == null || ch !in TextScan.WORD_END_PUNCTUATION || !handleWordEndWithAutoCorrect(text)) {
                    if (armed && Character.isLetterOrDigit(payload) &&
                        corrections.lastSeparator != " "
                    ) {
                        revertLastAutoCorrection(ic, keepSeparator = true)
                    }
                    if (closedPair || !autoPairs.open(ic, text, KiboPrefs.getAutoPairs(this))) ic.commitText(text, 1)
                    // An apostrophe continues the word ("l'" -> "l'ho") and keeps its taps.
                    if (Character.isLetter(payload) || (ch != null && ch in TextScan.APOSTROPHES)) {
                        syncWordPredictionFromCursor()
                    } else {
                        resetWordPrediction()
                    }
                }
                true
            }
            KrustBridge.ACTION_BACKSPACE -> {
                cursorEditor.stopSelecting()
                if (armed && KiboPrefs.UNDO_AUTOCORRECT.get(this) && revertLastAutoCorrection(ic, keepSeparator = false)) {
                    syncWordPredictionFromCursor()
                    return true
                }
                // Backspace right after a glide takes its whole word. The space in front stays, so the
                // next swipe or word lands where this one was.
                if (glided != null) {
                    ic.deleteSurroundingText(glided.word.length, 0)
                    retract(glided)
                    resetWordPrediction()
                    return true
                }
                val deleted = autoPairs.deletePair(ic) || cursorEditor.deleteCharBefore(ic)
                syncWordPredictionFromCursor()
                deleted
            }
            KrustBridge.ACTION_DELETE_WORD -> {
                cursorEditor.stopSelecting()
                val deleted = cursorEditor.deleteWordBefore(ic)
                if (glided != null) retract(glided)
                syncWordPredictionFromCursor()
                deleted
            }
            KrustBridge.ACTION_MOVE_CURSOR -> {
                val moved = cursorEditor.moveBy(ic, payload)
                syncWordPredictionFromCursor()
                moved
            }
            KrustBridge.ACTION_ENTER -> {
                cursorEditor.stopSelecting()
                resetWordPrediction()
                val resolvedAction = KrustBridge.getImeAction()
                if (resolvedAction != 0) {
                    ic.performEditorAction(resolvedAction)
                } else {
                    ic.pressKey(KeyEvent.KEYCODE_ENTER)
                }
                true
            }
            else -> false
        }
    }

    /** Corrections and glides undone or redone are no longer what the bar and pill track. */
    private fun afterHistoryEdit(): Boolean {
        corrections.clear()
        autoPairs.clear()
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
        return ic.pressKey(keyCode, meta)
    }

    private fun perform(command: EditorCommand): Boolean {
        val ic = connection ?: return false
        softSpaces.clear()
        undoArmed = false
        glidedWord.clear()
        return when (command) {
            is EditorTool -> perform(ic, command)
            // A paste replaces the selection, so the anchor and the word being predicted go with it.
            is CommitText -> {
                cursorEditor.stopSelecting()
                ic.commitText(command.text, 1)
                resetWordPrediction()
                true
            }
            is PasteImage -> pasteImage(ic, command.fileName)
        }
    }

    private fun perform(ic: InputConnection, tool: EditorTool): Boolean = when (tool) {
        EditorTool.UNDO -> if (editHistory.undo(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z, shift = false)
        EditorTool.REDO -> if (editHistory.redo(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z, shift = true)
        EditorTool.CURSOR_LEFT -> cursorEditor.moveBy(ic, -1)
        EditorTool.CURSOR_RIGHT -> cursorEditor.moveBy(ic, 1)
        EditorTool.WORD_LEFT -> cursorEditor.moveByWord(ic, forward = false)
        EditorTool.WORD_RIGHT -> cursorEditor.moveByWord(ic, forward = true)
        EditorTool.LINE_START -> cursorEditor.moveToLineEdge(ic, toEnd = false)
        EditorTool.LINE_END -> cursorEditor.moveToLineEdge(ic, toEnd = true)
        EditorTool.TOGGLE_SELECT -> cursorEditor.toggleSelecting(ic)
        EditorTool.SELECT_WORD -> cursorEditor.selectWord(ic)
        EditorTool.SELECT_ALL -> cursorEditor.selectAll(ic)
        // The copied text reaches the panel through clipListener, once the app has set the clip.
        EditorTool.CUT -> ic.performContextMenuAction(android.R.id.cut).also { cursorEditor.stopSelecting() }
        EditorTool.COPY -> ic.performContextMenuAction(android.R.id.copy)
        EditorTool.PASTE -> {
            cursorEditor.stopSelecting()
            ic.performContextMenuAction(android.R.id.paste)
        }
        EditorTool.FORWARD_DELETE -> {
            cursorEditor.stopSelecting()
            cursorEditor.deleteCharAfter(ic)
        }
    }

    /** False when the app takes no images: the clipboard panel says so on the tile that was tapped. */
    private fun pasteImage(ic: InputConnection, fileName: String): Boolean {
        val file = java.io.File(KiboClipboardProvider.getImagesDir(this), fileName)
        if (!file.exists()) return false
        val info = InputContentInfo(
            KiboClipboardProvider.getUriForFile(this, file),
            ClipDescription("Kibo Clipboard Image", arrayOf("image/png")),
            null
        )
        return ic.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
    }

    private class ColoredUnderlineSpan(
        private val color: Int,
        private val thicknessPx: Float
    ) : CharacterStyle(), UpdateAppearance {
        override fun updateDrawState(tp: TextPaint) {
            tp.underlineColor = color
            tp.underlineThickness = thicknessPx
        }
    }

    private fun buildAutoCorrectedText(replacement: String, original: String): CharSequence {
        val themeMode = KiboPrefs.THEME_MODE.get(this)
        val accentColor = if (themeMode == KiboPrefs.THEME_DYNAMIC) {
            KeyboardPalette.resolve(this, themeMode).keyEnterBg
        } else {
            KiboPrefs.SUGGESTION_ACCENT_COLOR.get(this)
        }
        val thickness = resources.displayMetrics.density * 2f
        val spannable = SpannableString(replacement)
        spannable.setSpan(
            SuggestionSpan(this, arrayOf(original), SuggestionSpan.FLAG_AUTO_CORRECTION),
            0,
            replacement.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        spannable.setSpan(
            ColoredUnderlineSpan(accentColor, thickness),
            0,
            replacement.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return spannable
    }
}
