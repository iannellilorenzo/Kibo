package com.iannox.kibo

import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.iannox.kibo.bar.CorrectionMenu
import com.iannox.kibo.bar.InlineAutofill
import com.iannox.kibo.clipboard.ClipEditActivity
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.clipboard.ClipboardSync
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.keyboard.ChangeCase
import com.iannox.kibo.keyboard.EditorCommand
import com.iannox.kibo.keyboard.FieldKind
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.keyboard.KeyboardFrame
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.keyboard.KeyboardTool
import com.iannox.kibo.keyboard.KeyboardView
import com.iannox.kibo.learning.GlideTuner
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.TapHabits
import com.iannox.kibo.panels.ComingBack
import com.iannox.kibo.pictures.PictureSender
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.PerApp
import com.iannox.kibo.settings.AutoBackup
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.StickerSharing
import com.iannox.kibo.themes.PhotoTurns
import com.iannox.kibo.themes.ThemeHours
import com.iannox.kibo.ui.AppLanguage
import com.iannox.kibo.ui.HandlerTimer
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.words.AndroidLanguages
import com.iannox.kibo.words.ContactNames
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.writing.CorrectionSpans
import com.iannox.kibo.writing.CursorEditor
import com.iannox.kibo.writing.CursorPlace
import com.iannox.kibo.writing.EditHistory
import com.iannox.kibo.writing.EditorCommands
import com.iannox.kibo.writing.FieldKey
import com.iannox.kibo.writing.FieldRestart
import com.iannox.kibo.writing.FieldStart
import com.iannox.kibo.writing.FieldStarts
import com.iannox.kibo.writing.FieldText
import com.iannox.kibo.writing.LostText
import com.iannox.kibo.writing.RecordingInputConnection
import com.iannox.kibo.writing.SuggestionActions
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines
import com.iannox.kibo.writing.TextSelection
import com.iannox.kibo.writing.VoiceTyping
import com.iannox.kibo.writing.WordWriter
import com.iannox.kibo.writing.WritingField
import com.iannox.kibo.writing.WritingSettings
import com.iannox.kibo.writing.correctedText

private const val SYSTEM_UI = "com.android.systemui"

/** How long after the screen turned a field may start again: time to tap it, where the app closed the keyboard. */
private const val TURN_SETTLES_MS = 10_000L

/** Coming back to an app, its field may start several times in a row: what is pasted at the first is lost. */
private const val FIELD_SETTLES_MS = 250L

class KiboImeService : InputMethodService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var keyboardView: KeyboardView? = null
    private var keyboardFrame: KeyboardFrame? = null
    private var viewLanguage = ScreenSettings.APP_LANGUAGE_SYSTEM
    private val cursorEditor = CursorEditor({ editHistory.selection }) { keyboardView?.setSelectionModeVisual(it) }
    private val clipboardSync = ClipboardSync(this) {
        keyboardView?.panels?.clipboard?.refresh()
        offerCopiedText()
    }
    private val inlineAutofill = InlineAutofill(this) { keyboardView?.bar?.showInlineOffers(it) }

    // Held in a field: SharedPreferences keeps its listeners only weakly.
    private val privacyListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            Incognito.ON.key, Incognito.ON_IN_APP.key -> onIncognitoChanged()
            WritingSettings.TEXT_RECOVERY.key -> lostText.forget()
        }
    }

    /** Whether the field may hold words written in incognito. */
    private var fieldIsIncognito = false

    private var fieldKind = FieldKind.TEXT
    private val fieldStarts = FieldStarts()

    /** The screen turned at [atMs], with [page] on the keyboard. It is put back once, or again if the window closes. */
    private class Turn(var page: KeyboardView.OpenPage?, val atMs: Long) {
        var settled = false
    }

    private var turn: Turn? = null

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
            return RecordingInputConnection(target, editHistory) { fieldRestart.expected }.also { recordingConnection = it }
        }

    private val fieldRestart: FieldRestart = FieldRestart(HandlerTimer(mainHandler)) { currentInputConnection }

    /** What [ClipEditActivity] was left with, back in the app it is for. */
    private val pasteEdited = Runnable {
        val ic = connection ?: return@Runnable
        ComingBack.takeText(currentInputEditorInfo?.packageName)?.let { commands.paste(ic, it) }
    }

    private val lostText = LostText(
        HandlerTimer(mainHandler), SystemClock::elapsedRealtime, { currentInputConnection }, { editHistory.isTextOurs }
    ) { keyboardView?.bar?.offerLostText(it) }

    private val writer = WordWriter(
        this, KrustBridge, cursorEditor, { keyboardView?.bar }, { keyboardView }, { connection }, { editHistory.selection }, fieldRestart::write,
        editHistory::putBackDeletion
    ) { replacement, original -> correctedText(this, replacement, original) }
    private val writtenText = FieldText(
        writer, cursorEditor, { connection }, { editHistory.selection }, isReadable = { fieldKind != FieldKind.PASSWORD }, ::write
    )

    private val cursorPlace = CursorPlace(HandlerTimer(mainHandler)) { currentInputConnection }

    private val languages = AndroidLanguages(this)
    private val pictures = PictureSender(this) { currentInputEditorInfo }
    private val commands =
        EditorCommands(this, writer, cursorEditor, editHistory, lostText, clipboardSync, pictures, { currentInputEditorInfo }, ::onPasted)

    private var cursorMovedAt = 0L

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // Selected backwards with the arrows, its ends come across.
        editHistory.onSelectionUpdate(minOf(newSelStart, newSelEnd), maxOf(newSelStart, newSelEnd))
        offerFormatting()
        lostText.onTextChanged(readNow = newSelStart == 0 && newSelEnd == 0)
        // A silent field reads as an empty one, and the word being written would be forgotten.
        if (fieldRestart.isUnderWay()) return
        writer.onSelectionChanged(oldSelStart, oldSelEnd, newSelStart, newSelEnd)
        val now = SystemClock.uptimeMillis()
        if (opensCorrectionMenu()) {
            keyboardView?.bar?.onTextTapped(
                dragged = now - cursorMovedAt < CorrectionMenu.DRAG_END_MS,
                withPill = WritingSettings.CORRECTION_TAP.get(this) == WritingSettings.CORRECTION_BOTH
            )
        }
        cursorMovedAt = now
    }

    private fun opensCorrectionMenu(): Boolean =
        writer.isOnCorrection && WritingSettings.CORRECTION_TAP.get(this) != WritingSettings.CORRECTION_IN_BAR &&
            keyboardView?.isAtRest == true && connection?.let(CorrectionSpans::hasMenu) == false

    override fun onUpdateCursorAnchorInfo(info: CursorAnchorInfo) {
        super.onUpdateCursorAnchorInfo(info)
        cursorPlace.onTold(info)
    }

    override fun onCreate() {
        super.onCreate()
        PerApp.onKeyboardStarted()
        // Without this the IME window stops at a landscape notch and leaves a bare strip there.
        window?.window?.let { w ->
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        EngineSettings.sync(this)
        KiboDictionaryLoader.ensureLoadedAsync(this)
        // Checking every emoji against the font takes a moment: done before the panel first opens.
        AndroidLanguages.turnOnPicked(this)
        val appCtx = applicationContext
        Thread {
            EmojiData.categories(appCtx)
            // An update may have brought more ways to share than the user has turned off.
            if (!StickerSettings.STICKER_SHARE.get(appCtx)) StickerSharing.sync(appCtx)
        }.start()
        EmojiData.preload(appCtx, LanguageSettings.getActiveLanguage(appCtx))
        clipboardSync.start()
        KiboPrefs.registerChangeListener(this, privacyListener)
    }

    override fun onDestroy() {
        KiboPrefs.unregisterChangeListener(this, privacyListener)
        clipboardSync.stop()
        mainHandler.removeCallbacks(pasteEdited)
        lostText.stop()
        super.onDestroy()
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        // Not [newSubtype]: told late, it may be a switch another app has already followed.
        languages.sync(writtenIn = currentInputEditorInfo?.packageName.takeIf { isInputViewShown })
        keyboardView?.renderLayout()
        if (keyboardView != null) writer.onLanguageChanged()
    }

    override fun onCreateInputView(): View {
        clipboardSync.sync()
        viewLanguage = ScreenSettings.APP_LANGUAGE.get(this)
        val view = KeyboardView(
            context = AppLanguage.localize(this),
            sendCommand = { action, payload -> write { writer.onKey(action, payload) } },
            // Whether there is a selection to change is asked by every press of Shift, and can not wait.
            onEditorCommand = { if (it is ChangeCase) perform(it) else write { perform(it) } },
            clips = clipboardSync
        )

        view.bar.onPicked = { word -> fieldRestart.write { writer.onSuggestionPicked(word) } }
        view.bar.selectedText = { connection?.getSelectedText(0)?.toString() }
        view.bar.suggestions = object : SuggestionActions by writer {
            override fun undoAdding(word: String) {
                writer.undoAdding(word)
                LearnedVocabulary.applyToEngine(this@KiboImeService)
            }
        }
        view.bar.corrections = writer
        view.bar.correctionMenu.findCursor = cursorPlace::find

        view.onShiftPressed = { write(writer::onShiftPressed) }
        view.onGlideCandidates = writer::onGlide
        view.glideContextProvider = { initialCharCommitted -> writer.previousWord(if (initialCharCommitted) 1 else 0) }

        view.onServiceTool = ::run
        view.panels.writtenText = writtenText
        view.panels.onThemePicked = {
            redrawKeyboard()
            awaitThemeTurn()
        }
        val undoSteps = { if (fieldKind == FieldKind.PASSWORD) null else editHistory.steps }
        view.panels.undoSteps = undoSteps
        view.toolbar.undoSteps = undoSteps
        view.toolbar.canPutBackEmptied = lostText::canPutBackEmptied
        view.setFieldKind(fieldKind)

        keyboardView = view
        return KeyboardFrame(view.context, view, dock = { setFloating(false) }, reload = {
            reloadKeyboard()
            view.renderLayout()
        }).also { keyboardFrame = it }
    }

    private fun setFloating(on: Boolean) {
        KeyboardSettings.FLOATING.set(this, on)
        redrawKeyboard()
    }

    private fun redrawKeyboard() {
        reloadKeyboard()
        keyboardView?.renderSoon()
    }

    private fun reloadKeyboard() {
        keyboardView?.reloadPreferences()
        keyboardView?.refreshInsets()
        keyboardFrame?.reloadPreferences()
    }

    /** A floating keyboard takes no room from the app, which goes on getting the touches around it. */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val frame = keyboardFrame?.takeIf { it.isFloating && it.isShown } ?: return
        val height = window?.window?.decorView?.height ?: return
        outInsets.contentTopInsets = height
        outInsets.visibleTopInsets = height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(frame.cardBounds())
    }

    /** What [edit] tells, or true if it has to wait. */
    private fun write(edit: () -> Boolean): Boolean {
        var changed = true
        fieldRestart.write { changed = edit() }
        return changed
    }

    private fun onIncognitoChanged() {
        if (Incognito.isOn(this)) lostText.forget()
        if (!isInputViewShown) return
        keyboardView?.renderSoon()
        // Switched off, the field still holds what was written meanwhile: learning waits for the next one.
        if (!Incognito.isOn(this)) return
        val info = currentInputEditorInfo ?: return
        fieldIsIncognito = true
        writer.startField(WritingField.of(info.inputType, info.imeOptions, incognito = true, pictures.taken), sameText = true)
        writer.showField(sameField = true)
    }

    private fun run(tool: KeyboardTool) {
        when (tool) {
            KeyboardTool.VOICE -> VoiceTyping.start(this)
            KeyboardTool.FLOATING -> setFloating(!KeyboardSettings.FLOATING.get(this))
            KeyboardTool.RESIZE -> keyboardFrame?.startResizing()
            KeyboardTool.CHANGE_KEYBOARD -> getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
            KeyboardTool.NEXT_LANGUAGE -> languages.switchToNext()
            KeyboardTool.HIDE_KEYBOARD -> requestHideSelf(0)
            else -> Unit
        }
    }

    /** Not in a password, whose letters the bar would show. */
    private fun offerCopiedText() {
        val offered = clipboardSync.offered.takeIf {
            fieldKind != FieldKind.PASSWORD && ClipboardSettings.CLIPBOARD_SUGGESTION.get(this)
        }
        keyboardView?.bar?.offerCopiedText(offered)
    }

    private fun offerFormatting() {
        if (writer.isMarking) return
        val selected = editHistory.selection?.let { it.end - it.start } ?: 0
        val canStyle = fieldKind == FieldKind.TEXT && selected > 0
        val inputClass = (currentInputEditorInfo?.inputType ?: 0) and EditorInfo.TYPE_MASK_CLASS
        keyboardView?.bar?.offerFormatting(
            marks = canStyle && WritingSettings.QUICK_FORMAT.get(this) && TextFormat.marksOf(currentInputEditorInfo?.packageName) != null,
            // A field for numbers drops the signs, and the selection with them.
            letters = canStyle && WritingSettings.FANCY_TEXT.get(this) && inputClass == EditorInfo.TYPE_CLASS_TEXT,
            lines = if (canStyle && selected <= TextLines.MAX_CHARS) linesActions() else emptyList(),
            pins = selected > 0 && fieldKind != FieldKind.PASSWORD && ClipboardSettings.CLIP_PIN_SELECTED.get(this) && !Incognito.isOn(this)
        )
    }

    private fun linesActions(): List<TextLines.Action> {
        val wanted = WritingSettings.LINES.filterValues { it.get(this) }.keys
        if (wanted.isEmpty()) return emptyList()
        return TextLines.actionsFor(connection?.getSelectedText(0)?.toString().orEmpty()).filter { it in wanted }
    }

    private fun onPasted(text: String) {
        clipboardSync.onPasted(text)
        offerCopiedText()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onWindowShown() {
        super.onWindowShown()
        EngineSettings.sync(this)
        reloadKeyboard()
        awaitThemeTurn()
    }

    /** The other theme, or the next photo of this one, takes over at its hour even under the user's fingers. */
    private fun awaitThemeTurn() {
        mainHandler.removeCallbacks(turnTheme)
        listOfNotNull(ThemeHours.msToTurn(this), PhotoTurns.msToTurn(this)).minOrNull()?.let { mainHandler.postDelayed(turnTheme, it) }
    }

    private val turnTheme = Runnable {
        reloadKeyboard()
        keyboardView?.renderSoon()
        awaitThemeTurn()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        if (isInputViewShown) turn = Turn(keyboardView?.openPage, SystemClock.uptimeMillis())
        super.onConfigurationChanged(newConfig)
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        enterApp(attribute)
    }

    private fun enterApp(field: EditorInfo?) {
        val entered = field?.packageName ?: return
        // The notification shade and a screenshot's thumbnail take the focus over an app that is still there.
        if (entered != PerApp.front && entered != SYSTEM_UI) PerApp.onEntered(this, entered)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // The keyboard's texts are looked up as its views are built.
        if (ScreenSettings.APP_LANGUAGE.get(this) != viewLanguage) {
            setInputView(onCreateInputView())
            fieldStarts.forgetType()
        }
        // The same field starts over when it gets the focus back, as once a screenshot's thumbnail
        // goes: an open panel stays, or it would close just as the picture is about to be pasted.
        val start = fieldStarts.next(info, currentInputConnection?.getTextBeforeCursor(1, 0), restarting)
        if (!start.sameField) {
            keyboardView?.resetTransientModes()
            fieldRestart.drop()
        }
        if (!start.silent) followText(info, start.sameText)
        if (start.goesOn) {
            writer.resumeField()
            offerFormatting()
            lostText.resumeField(info?.hintText?.toString())
        } else {
            startField(info, start)
        }
        if (restarting) fieldRestart.finished()
        if (info?.privateImeOptions == KeyboardFrame.RESIZE_OPTION && info.packageName == packageName) keyboardFrame?.startResizing(onDone = { requestHideSelf(0) })
    }

    private fun startField(info: EditorInfo?, start: FieldStart) {
        languages.sync(writtenIn = info?.packageName)
        info?.packageName?.let(languages::follow)
        cursorEditor.reset()
        EngineSettings.sync(this)
        // The screen turned: the page and caps lock stay.
        val turned = turn?.takeIf { start.unchanged && !it.settled && SystemClock.uptimeMillis() - it.atMs < TURN_SETTLES_MS }
        if (turned == null) KrustBridge.syncEditorInfo(info?.packageName.orEmpty(), info?.inputType ?: 0, info?.imeOptions ?: 0)

        fieldIsIncognito = Incognito.isOn(this) || start.restarting && fieldIsIncognito
        val field = WritingField.of(info?.inputType ?: 0, info?.imeOptions ?: 0, fieldIsIncognito, pictures.taken)
        fieldKind = field.kind
        val sameLostText = lostText.startField(recoverableKey(info, field))
        keyboardView?.setFieldKind(fieldKind)
        if (!start.restarting) keyboardView?.bar?.startField()
        writer.startField(field, start.sameText)
        clipboardSync.sync()

        showKeyboard(turned)
        if (!start.silent) {
            turned?.settled = true
            writer.showField(start.sameField)
        }
        offerFormatting()
        if (start.silent) return
        // Many apps start a field over as they empty it. Another field of the same view starts over too.
        if (start.restarting && sameLostText) lostText.onTextChanged(readNow = true)
        lostText.offerIfEmpty()
    }

    /** Null where what is written is not to be kept. */
    private fun recoverableKey(info: EditorInfo?, field: WritingField): FieldKey? {
        if (field.kind != FieldKind.TEXT || !field.learningAllowed || !WritingSettings.TEXT_RECOVERY.get(this)) return null
        return FieldKey(info?.packageName.orEmpty(), info?.fieldId, info?.inputType ?: 0, info?.hintText?.toString())
    }

    /** For the field just started, as it was before the screen [turned] or another screen was opened from it. */
    private fun showKeyboard(turned: Turn?) {
        reloadKeyboard()
        keyboardView?.setSelectionModeVisual(false)
        turned?.page?.let { keyboardView?.reopen(it) }
        ComingBack.take()?.let { keyboardView?.goBackTo(it) }
        mainHandler.removeCallbacks(pasteEdited)
        mainHandler.postDelayed(pasteEdited, FIELD_SETTLES_MS)
        keyboardView?.renderLayout()
        keyboardView?.refreshInsets()
    }

    /** What was done to the [sameText] can still be undone, once the keyboard was closed or turned too. */
    private fun followText(info: EditorInfo?, sameText: Boolean) {
        val told = info?.takeIf { it.initialSelStart >= 0 }?.let { TextSelection(it.initialSelStart, it.initialSelEnd) }
        // [info] is as old as the connection: the cursor has moved since if only the keyboard was closed.
        val selection = currentInputConnection?.let { TextSelection.of(it, told) } ?: told
        val start = selection?.start ?: -1
        val end = selection?.end ?: -1
        if (sameText) editHistory.resume(start, end) else editHistory.reset(start, end)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        keyboardFrame?.stopResizing()
        lostText.endField()
        inlineAutofill.clear()
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        // Android may ask before onStartInput, and the offers take the colors of the app's theme.
        enterApp(currentInputEditorInfo)
        return inlineAutofill.request()
    }

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        inlineAutofill.onAnswer(response.inlineSuggestions)
        return true
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        KeySounds.rest()
        mainHandler.removeCallbacks(turnTheme)
        // Many apps close the keyboard as they turn: what it showed is for when it opens again.
        turn?.run {
            page = keyboardView?.openPage
            settled = false
        }
        keyboardView?.resetTransientModes()
        GlideTuner.retuneIfDue(this)
        TapHabits.save(this)
        ContactNames.reloadIfChanged(applicationContext)
        AutoBackup.runIfDue(this)
    }

    private fun perform(command: EditorCommand): Boolean = connection?.let { commands.perform(it, command) } ?: false
}
