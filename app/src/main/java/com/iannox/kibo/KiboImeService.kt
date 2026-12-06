package com.iannox.kibo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.iannox.kibo.learning.GlideSampleRecorder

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
    }

    private var keyboardView: KeyboardView? = null
    private var selectionModeActive = false
    private var selectionAnchor = -1
    private var clipboardManager: ClipboardManager? = null

    private var lastSyncedWord = ""
    private var lastSyncedToken = ""
    private var lastSyncedLang = ""

    private var ignoreNextAutoCorrectSelection = false

    // False in password fields and when the app requests incognito typing.
    private var learningAllowed = true

    /** (previous word, word) of the last glide commit, retracted if the user swaps it from the bar. */
    private var lastGlideCommit: Pair<String, String>? = null

    /** The word before the cursor once the last [skip] chars are ignored; "" at a sentence start. */
    private fun previousWord(skip: Int): String {
        val before = currentInputConnection?.getTextBeforeCursor(64, 0)?.toString() ?: return ""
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
        val word = before.takeLastWhile { it.isLetter() }
        val token = before.takeLastWhile { !it.isWhitespace() }
        return word to token
    }

    private fun resetWordPrediction() {
        lastSyncedWord = ""
        lastSyncedToken = ""
        lastSyncedLang = ""
        lastGlidedWordLen = 0
        lastGlidedCommittedWithSpace = false
        keyboardView?.clearLetterTaps()
        keyboardView?.updateSuggestions(emptyList())
    }

    private fun syncWordPredictionFromCursor() {
        if (!KiboPrefs.isSuggestionsEnabled(this)) {
            keyboardView?.updateSuggestions(emptyList(), willAutoReplace = false)
            return
        }

        val activeLang = KiboPrefs.getActiveLanguage(this)
        val (word, token) = extractWordAndTokenBeforeCursor()

        if (word == lastSyncedWord && token == lastSyncedToken && activeLang == lastSyncedLang) {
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

        if (word.isEmpty()) {
            keyboardView?.clearLetterTaps()
            if (lastGlidedWordLen == 0) {
                keyboardView?.updateSuggestions(emptyList(), willAutoReplace = false)
            }
            return
        }
        lastGlidedWordLen = 0

        val (tapXs, tapYs) = keyboardView?.getTapCoordsForWordLength(word.length)
            ?: (FloatArray(word.length) { -1f } to FloatArray(word.length) { -1f })

        val predictions = KrustBridge.safePredictWord(
            typedWord = word,
            tapXs = tapXs,
            tapYs = tapYs,
            maxResults = 3
        ).filter { it.isNotBlank() }

        val top = predictions.firstOrNull()
        val willReplace = KiboPrefs.isAutoCorrectEnabled(this) &&
                word.length >= 2 &&
                top != null &&
                !top.equals(word, ignoreCase = true)

        val finalSlots = if (top != null && !top.equals(word, ignoreCase = true)) {
            listOfNotNull(top, predictions.getOrNull(1), word)
        } else {
            predictions
        }
        keyboardView?.updateSuggestions(finalSlots, willAutoReplace = willReplace)
    }

    private fun applySuggestionFromBar(chosenWord: String) {
        val ic = currentInputConnection ?: return
        val activeLang = KiboPrefs.getActiveLanguage(this)
        val (typed, token) = extractWordAndTokenBeforeCursor()
        val shortcutMatch = KiboPrefs.matchPersonalShortcut(this, token, activeLang)
        val usesShortcut = shortcutMatch != null && shortcutMatch.word == chosenWord
        val replacedGlide = lastGlideCommit.takeIf { !usesShortcut && typed.isEmpty() && lastGlidedWordLen > 0 }
        val prevWord = when {
            usesShortcut -> previousWord(token.length)
            typed.isNotEmpty() -> previousWord(typed.length)
            replacedGlide != null -> replacedGlide.first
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
            } else if (lastGlidedWordLen > 0) {
                ic.deleteSurroundingText(lastGlidedWordLen + 1, 0)
                ic.commitText("$chosenWord ", 1)
            } else {
                ic.commitText("$chosenWord ", 1)
            }
        } finally {
            ic.endBatchEdit()
        }
        lastGlidedWordLen = 0
        if (replacedGlide != null && learningAllowed) {
            KiboPrefs.recordWordHistory(this, replacedGlide.first, replacedGlide.second, -1)
            GlideSampleRecorder.relabel(chosenWord)
        }
        lastGlideCommit = null
        learnCommittedWord(prevWord, chosenWord, 250)
        resetWordPrediction()
    }

    private fun handleSpaceWithAutoCorrect(): Boolean {
        val ic = currentInputConnection ?: return false
        val activeLang = KiboPrefs.getActiveLanguage(this)
        val (typed, token) = extractWordAndTokenBeforeCursor()
        val shortcutMatch = KiboPrefs.matchPersonalShortcut(this, token, activeLang)
        val prevWord = if (learningAllowed) previousWord(token.length) else ""
        if (shortcutMatch != null) {
            ic.beginBatchEdit()
            try {
                ic.deleteSurroundingText(token.length, 0)
                ic.commitText("${shortcutMatch.word} ", 1)
            } finally {
                ic.endBatchEdit()
            }
            learnCommittedWord(prevWord, shortcutMatch.word, 250)
            resetWordPrediction()
            return true
        }

        if (typed.length >= 2 &&
            KiboPrefs.isSuggestionsEnabled(this) &&
            KiboPrefs.isAutoCorrectEnabled(this)
        ) {
            val top = keyboardView?.getPrimarySuggestion() ?: run {
                val (tapXs, tapYs) = keyboardView?.getTapCoordsForWordLength(typed.length)
                    ?: (FloatArray(typed.length) { -1f } to FloatArray(typed.length) { -1f })
                KrustBridge.safePredictWord(
                    typedWord = typed,
                    tapXs = tapXs,
                    tapYs = tapYs,
                    maxResults = 3
                ).firstOrNull { it.isNotBlank() }
            }
            if (top != null && !top.equals(typed, ignoreCase = true)) {
                val extracted = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                val cursorBefore = extracted?.selectionEnd ?: -1
                val styledTop = buildAutoCorrectedText(top, typed)

                ic.beginBatchEdit()
                try {
                    ic.deleteSurroundingText(typed.length, 0)
                    ic.commitText(styledTop, 1)
                    ic.commitText(" ", 1)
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
                            start = wordStart,
                            end = wordEnd
                        )
                    )
                    ignoreNextAutoCorrectSelection = true
                    lastKnownCursorPos = wordEnd + 1
                }

                learnCommittedWord(prevWord, top, 150)
                resetWordPrediction()
                return true
            }
        }

        if (typed.length >= 2) {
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

        if (ignoreNextAutoCorrectSelection) {
            ignoreNextAutoCorrectSelection = false
            lastKnownCursorPos = newSelEnd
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
                if (hit != null) {
                    activeRevertRecord = hit
                    lastKnownCursorPos = newSelStart
                    keyboardView?.setAutoCorrectRevertCandidate(hit.original)
                    return
                }
            }

            if (activeRevertRecord != null &&
                (newSelStart != newSelEnd || newSelStart !in activeRevertRecord!!.start..activeRevertRecord!!.end)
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

    private fun revertActiveAutoCorrection() {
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
        val oldSpanLen = rec.end - rec.start
        var netDocShift = rec.original.length - oldSpanLen

        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(beforeLen, afterLen)
            val nextChar = ic.getTextAfterCursor(1, 0)?.firstOrNull()
            when {
                nextChar == ' ' -> {
                    ic.deleteSurroundingText(0, 1)
                    ic.commitText("${rec.original} ", 1)
                }
                nextChar == null || nextChar.isLetterOrDigit() -> {
                    ic.commitText("${rec.original} ", 1)
                    netDocShift += 1
                }
                else -> {
                    ic.commitText(rec.original, 1)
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
        if (learningAllowed) {
            KiboPrefs.recordLearnedWord(this, rec.original, 500)
        }
        recentAutoCorrections.remove(rec)
        activeRevertRecord = null
        keyboardView?.setAutoCorrectRevertCandidate(null)
        resetWordPrediction()
    }

    private fun dismissActiveAutoCorrection() {
        val rec = activeRevertRecord
        if (rec != null) {
            recentAutoCorrections.remove(rec)
        }
        activeRevertRecord = null
        keyboardView?.setAutoCorrectRevertCandidate(null)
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
            keyboardView?.removeCallbacks(screenshotCheckRunnable)
            val delay = 350L
            android.os.Handler(android.os.Looper.getMainLooper()).apply {
                removeCallbacks(screenshotCheckRunnable)
                postDelayed(screenshotCheckRunnable, delay)
            }
        }
    }

    private fun syncSystemClipboard(notifyPanel: Boolean = false) {
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            if (cm != null && cm.hasPrimaryClip()) {
                val clip = cm.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    val clipTimestamp = clip.description?.timestamp ?: System.currentTimeMillis()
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

        // Also check recent MediaStore screenshots whenever clipboard syncs
        val appCtx = applicationContext
        Thread {
            if (KiboPrefs.syncRecentScreenshots(appCtx) && notifyPanel) {
                keyboardView?.post { keyboardView?.refreshClipboardPanel() }
            }
        }.start()
    }

    override fun onCreate() {
        super.onCreate()
        KiboPrefs.syncToRust(this)
        KiboDictionaryLoader.ensureLoadedAsync(this)
        clipboardManager = (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.also {
            it.addPrimaryClipChangedListener(clipListener)
        }

        contentResolver.registerContentObserver(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            screenshotObserver
        )
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)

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

    private var lastGlidedWordLen = 0
    private var lastGlidedCommittedWithSpace = false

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
        val top = candidates.firstOrNull()
        if (top == null) {
            if (initialCharCommitted) {
                ic.deleteSurroundingText(1, 0)
            }
            resetWordPrediction()
            return
        }

        val formattedTop = applyShiftToWord(top, shiftState)
        val prevWord = previousWord(if (initialCharCommitted) 1 else 0)

        ic.beginBatchEdit()
        try {
            if (initialCharCommitted) {
                ic.deleteSurroundingText(1, 0)
            }
            val prevChar = ic.getTextBeforeCursor(1, 0)?.firstOrNull()
            val needsLeadingSpace = prevChar != null && (prevChar.isLetterOrDigit() || prevChar in ".,!?;:")
            val prefix = if (needsLeadingSpace) " " else ""
            ic.commitText("$prefix$formattedTop ", 1)
        } finally {
            ic.endBatchEdit()
        }

        lastGlidedWordLen = formattedTop.length
        lastGlidedCommittedWithSpace = true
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
            onCommand = { action, payload -> handleRustCommand(action, payload) },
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

        view.onGlideCandidates = { candidates, initialCharCommitted, shiftState, isFinal ->
            handleGlideResult(candidates, initialCharCommitted, shiftState, isFinal)
        }
        view.glideContextProvider = { initialCharCommitted -> previousWord(if (initialCharCommitted) 1 else 0) }

        view.onSpaceLongPress = {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }

        view.onSpaceLongPress = {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }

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
        lastGlideCommit = null
        GlideSampleRecorder.flush(this)
        syncSystemClipboard(notifyPanel = false)
        keyboardView?.reloadPreferences()
        keyboardView?.setSelectionModeVisual(false)
        keyboardView?.renderLayout()
        keyboardView?.refreshInsets()
        syncWordPredictionFromCursor()
        clearAutoCorrectTracking()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        keyboardView?.resetTransientModes()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        keyboardView?.resetTransientModes()
    }

    private fun handleRustCommand(action: Int, payload: Int): Boolean {
        val ic = currentInputConnection ?: return false
        return when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                clearSelectionMode()
                val text = String(Character.toChars(payload))
                val ch = text.firstOrNull()
                if (text == " ") {
                    lastGlidedCommittedWithSpace = false
                    if (!handleSpaceWithAutoCorrect()) {
                        ic.commitText(" ", 1)
                    }
                } else if (lastGlidedCommittedWithSpace && ch != null && ch in ".,!?;:") {
                    ic.beginBatchEdit()
                    try {
                        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
                        if (before == " ") {
                            ic.deleteSurroundingText(1, 0)
                        }
                        ic.commitText("$ch ", 1)
                    } finally {
                        ic.endBatchEdit()
                    }
                    resetWordPrediction()
                } else {
                    lastGlidedCommittedWithSpace = false
                    ic.commitText(text, 1)
                    if (Character.isLetter(payload)) {
                        syncWordPredictionFromCursor()
                    } else {
                        resetWordPrediction()
                    }
                }
                true
            }
            KrustBridge.ACTION_BACKSPACE -> {
                clearSelectionMode()
                if (lastGlidedCommittedWithSpace && lastGlidedWordLen > 0) {
                    val before = ic.getTextBeforeCursor(lastGlidedWordLen + 1, 0)?.toString().orEmpty()
                    if (before.length == lastGlidedWordLen + 1 && before.endsWith(" ")) {
                        ic.deleteSurroundingText(lastGlidedWordLen + 1, 0)
                        retractLastGlide()
                        resetWordPrediction()
                        return true
                    }
                }
                val deleted = deleteSingleCharBeforeCursor(ic)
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

    private fun handleToolbarCommand(cmd: Int, textArg: String?): Boolean {
        if (cmd == CMD_OPEN_SETTINGS) {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            return true
        }

        val ic = currentInputConnection ?: return false
        return when (cmd) {
            CMD_UNDO -> ic.performContextMenuAction(android.R.id.undo)
            CMD_REDO -> ic.performContextMenuAction(android.R.id.redo)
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

    private fun deleteSingleCharBeforeCursor(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return true
        }
        val before = ic.getTextBeforeCursor(2, 0)
        if (before.isNullOrEmpty()) {
            return false
        }
        val deleteLen = if (before.length >= 2 && Character.isLowSurrogate(before[before.length - 1]) &&
            Character.isHighSurrogate(before[before.length - 2])
        ) {
            2
        } else {
            1
        }
        ic.deleteSurroundingText(deleteLen, 0)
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