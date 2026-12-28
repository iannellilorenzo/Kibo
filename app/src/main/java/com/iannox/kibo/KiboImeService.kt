package com.iannox.kibo

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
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
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.Toast
import com.iannox.kibo.bar.InlineAutofill
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.clipboard.ClipEditActivity
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.clipboard.ClipboardSync
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.keyboard.ChangeCase
import com.iannox.kibo.keyboard.CommitText
import com.iannox.kibo.keyboard.Decorate
import com.iannox.kibo.keyboard.EditClip
import com.iannox.kibo.keyboard.EditorCommand
import com.iannox.kibo.keyboard.EditorTool
import com.iannox.kibo.keyboard.FieldKind
import com.iannox.kibo.keyboard.Format
import com.iannox.kibo.keyboard.KeyboardFrame
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.keyboard.KeyboardTool
import com.iannox.kibo.keyboard.KeyboardView
import com.iannox.kibo.keyboard.PasteCopied
import com.iannox.kibo.keyboard.PasteImage
import com.iannox.kibo.keyboard.SendCode
import com.iannox.kibo.keyboard.SendSticker
import com.iannox.kibo.keyboard.Start
import com.iannox.kibo.keyboard.StopSelecting
import com.iannox.kibo.keyboard.Tidy
import com.iannox.kibo.learning.GlideTuner
import com.iannox.kibo.panels.ComingBack
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.settings.PerApp
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.ThemeHours
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.ui.AppLanguage
import com.iannox.kibo.ui.HandlerTimer
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages
import com.iannox.kibo.writing.CursorEditor
import com.iannox.kibo.writing.EditHistory
import com.iannox.kibo.writing.FieldKey
import com.iannox.kibo.writing.FieldRestart
import com.iannox.kibo.writing.RecordingInputConnection
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines
import com.iannox.kibo.writing.TextRecovery
import com.iannox.kibo.writing.TextSelection
import com.iannox.kibo.writing.VoiceTyping
import com.iannox.kibo.writing.WordWriter
import com.iannox.kibo.writing.WritingField
import com.iannox.kibo.writing.WritingSettings
import com.iannox.kibo.writing.WrittenText
import com.iannox.kibo.writing.pressKey
import java.io.File

private const val SYSTEM_UI = "com.android.systemui"

/** How long after the screen turned a field may start again: time to tap it, where the app closed the keyboard. */
private const val TURN_SETTLES_MS = 10_000L

private const val READ_TEXT_EVERY_MS = 500L
/** Coming back to an app, its field may start several times in a row: what is pasted at the first is lost. */
private const val FIELD_SETTLES_MS = 250L

/** How much of the text is read on each side of the cursor. */
private const val MAX_READ = 10_000

class KiboImeService : InputMethodService() {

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
            WritingSettings.TEXT_RECOVERY.key -> forgetWritten()
        }
    }

    /** Whether the field may hold words written in incognito. */
    private var fieldIsIncognito = false

    private var fieldKind = FieldKind.TEXT
    private var lastField: Pair<String?, Int?>? = null
    private var lastFieldType: Pair<Int?, Int?>? = null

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

    private val fieldRestart: FieldRestart = FieldRestart(HandlerTimer(Handler(Looper.getMainLooper()))) { currentInputConnection }

    private val textReader = Handler(Looper.getMainLooper())
    private val readText = Runnable { followWritten() }

    /** What [ClipEditActivity] was left with, back in the app it is for. */
    private val pasteEdited = Runnable {
        val ic = connection ?: return@Runnable
        ComingBack.takeText(currentInputEditorInfo?.packageName)?.let { paste(ic, it) }
    }

    /** The field under way, null where what is written is not to be kept. */
    private var recoverable: FieldKey? = null

    /** The field opened empty with a lost text to offer, and nothing was written since: the app did not empty it now. */
    private var offeringLost = false

    // What is offered is forgotten with the rest.
    private val textRecovery =
        TextRecovery(HandlerTimer(Handler(Looper.getMainLooper())), SystemClock::elapsedRealtime) { offerLostText() }

    private val writer = WordWriter(
        this, KrustBridge, cursorEditor, { keyboardView?.bar }, { keyboardView }, { connection }, { editHistory.selection }, fieldRestart::write,
        ::buildAutoCorrectedText
    )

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
        followWrittenSoon(now = newSelStart == 0 && newSelEnd == 0)
        // A silent field reads as an empty one, and the word being written would be forgotten.
        if (!fieldRestart.isUnderWay()) writer.onSelectionChanged(oldSelStart, oldSelEnd, newSelStart, newSelEnd)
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
        val appCtx = applicationContext
        Thread { EmojiData.categories(appCtx) }.start()
        EmojiData.preload(appCtx, LanguageSettings.getActiveLanguage(appCtx))
        clipboardSync.start()
        KiboPrefs.registerChangeListener(this, privacyListener)
    }

    override fun onDestroy() {
        KiboPrefs.unregisterChangeListener(this, privacyListener)
        clipboardSync.stop()
        textReader.removeCallbacks(readText)
        textReader.removeCallbacks(pasteEdited)
        textRecovery.clear()
        super.onDestroy()
    }

    private fun languageOf(subtype: InputMethodSubtype?): String? =
        (subtype?.languageTag?.takeIf { it.isNotBlank() } ?: @Suppress("DEPRECATION") subtype?.locale)?.let(Languages::normalize)

    /** Kibo's languages turned on in Android's settings. */
    private fun enabledLanguages(imm: InputMethodManager): Map<String, InputMethodSubtype> {
        val kibo = imm.enabledInputMethodList.firstOrNull { it.packageName == packageName } ?: return emptyMap()
        return imm.getEnabledInputMethodSubtypeList(kibo, true).mapNotNull { s -> languageOf(s)?.let { it to s } }.toMap()
    }

    /** Takes over Android's language, switched to while writing in [writtenIn], or in no app. */
    private fun syncLanguage(imm: InputMethodManager, writtenIn: String?) {
        val language = languageOf(imm.currentInputMethodSubtype) ?: return
        // Kibo's own switches are in the settings before Android tells of them.
        val previous = LanguageSettings.getActiveLanguage(this)
        if (previous == language) return
        // From a language just turned off it was Android that switched, not the user.
        if (LanguageSettings.LANGUAGE_PER_APP.get(this) && previous in enabledLanguages(imm)) {
            PerApp.onLanguageSwitched(this, writtenIn, language)
        }
        LanguageSettings.setActiveLanguage(this, language)
    }

    private fun followAppLanguage(imm: InputMethodManager, app: String) {
        if (!LanguageSettings.LANGUAGE_PER_APP.get(this)) return
        val enabled = enabledLanguages(imm)
        val language = PerApp.languageFor(this, app, enabled.keys)
        if (language == LanguageSettings.getActiveLanguage(this)) return
        val subtype = enabled[language] ?: return
        LanguageSettings.setActiveLanguage(this, language)
        switchInputMethod(ComponentName(this, javaClass).flattenToShortString(), subtype)
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        // Not [newSubtype]: told late, it may be a switch another app has already followed.
        getSystemService(InputMethodManager::class.java)
            ?.let { syncLanguage(it, currentInputEditorInfo?.packageName.takeIf { isInputViewShown }) }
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
            clipboardProvider = {
                ClipboardHistory.entries(this)
            },
            onPinClipboard = { id ->
                ClipboardHistory.togglePin(this, id)
            },
            onDeleteClipboard = clipboardSync::delete,
            onClearClipboard = clipboardSync::clearUnpinned
        )

        view.bar.onPicked = { word -> fieldRestart.write { writer.onSuggestionPicked(word) } }
        view.bar.onRemoved = writer::onSuggestionRemoved
        view.bar.onRemovalUndone = writer::onRemovalUndone
        view.bar.onCorrectionReverted = { writer.revertCorrection() }
        view.bar.onRevertDismissed = writer::dismissCorrection

        view.onShiftPressed = { write(writer::onShiftPressed) }
        view.onGlideCandidates = writer::onGlide
        view.glideContextProvider = { initialCharCommitted -> writer.previousWord(if (initialCharCommitted) 1 else 0) }

        view.onServiceTool = ::run
        view.panels.writtenText = writtenText
        view.setFieldKind(fieldKind)

        keyboardView = view
        return KeyboardFrame(view.context, view, dock = { setFloating(false) }).also { keyboardFrame = it }
    }

    private fun setFloating(on: Boolean) {
        KeyboardSettings.FLOATING.set(this, on)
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
        if (Incognito.isOn(this)) forgetWritten()
        if (!isInputViewShown) return
        keyboardView?.renderSoon()
        // Switched off, the field still holds what was written meanwhile: learning waits for the next one.
        if (!Incognito.isOn(this)) return
        val info = currentInputEditorInfo ?: return
        fieldIsIncognito = true
        writer.startField(WritingField.of(info.inputType, info.imeOptions, incognito = true, picturesTaken()), sameText = true)
        writer.showField(sameField = true)
    }

    private fun run(tool: KeyboardTool) {
        when (tool) {
            KeyboardTool.VOICE -> startVoiceTyping()
            KeyboardTool.FLOATING -> setFloating(!KeyboardSettings.FLOATING.get(this))
            KeyboardTool.CHANGE_KEYBOARD -> getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
            KeyboardTool.NEXT_LANGUAGE -> switchToNextLanguage()
            KeyboardTool.HIDE_KEYBOARD -> requestHideSelf(0)
            else -> Unit
        }
    }

    /** Among those turned on in Android's settings. With only one, there is where to turn on another. */
    private fun switchToNextLanguage() {
        val enabled = getSystemService(InputMethodManager::class.java)?.let(::enabledLanguages).orEmpty()
        val languages = Languages.SUPPORTED.filter(enabled::containsKey)
        if (languages.size < 2) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val next = languages[(languages.indexOf(LanguageSettings.getActiveLanguage(this)) + 1) % languages.size]
        switchInputMethod(ComponentName(this, javaClass).flattenToShortString(), enabled.getValue(next))
    }

    private fun startVoiceTyping() {
        val voice = VoiceTyping.find(this, LanguageSettings.getActiveLanguage(this))
        if (voice != null) {
            switchInputMethod(voice.imeId, voice.subtype)
            return
        }
        Toast.makeText(this, AppLanguage.localize(this).getString(R.string.voice_none), Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Not in a password, whose letters the bar would show. */
    private fun offerCopiedText() {
        val offered = clipboardSync.offered.takeIf {
            fieldKind != FieldKind.PASSWORD && ClipboardSettings.CLIPBOARD_SUGGESTION.get(this)
        }
        keyboardView?.bar?.offerCopiedText(offered)
    }

    private fun offerFormatting() {
        val selected = editHistory.selection?.let { it.end - it.start } ?: 0
        val canStyle = fieldKind == FieldKind.TEXT && selected > 0
        val inputClass = (currentInputEditorInfo?.inputType ?: 0) and EditorInfo.TYPE_MASK_CLASS
        keyboardView?.bar?.offerFormatting(
            marks = canStyle && WritingSettings.QUICK_FORMAT.get(this) && TextFormat.marksOf(currentInputEditorInfo?.packageName) != null,
            // A field for numbers drops the signs, and the selection with them.
            letters = canStyle && WritingSettings.FANCY_TEXT.get(this) && inputClass == EditorInfo.TYPE_CLASS_TEXT,
            lines = if (canStyle && selected <= TextLines.MAX_CHARS) linesActions() else emptyList()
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

    /** The text is read now and then as it is written, and at once when it may have just been emptied. */
    private fun followWrittenSoon(now: Boolean) {
        val field = recoverable ?: return
        val written = editHistory.isTextOurs
        if (!written && !textRecovery.follows(field)) return
        if (written) offeringLost = false
        if (now) {
            textReader.removeCallbacks(readText)
            followWritten()
        } else if (!textReader.hasCallbacks(readText)) {
            textReader.postDelayed(readText, READ_TEXT_EVERY_MS)
        }
    }

    private fun followWritten() {
        val field = recoverable ?: return
        // A field that starts over has no text to tell for a moment.
        val text = currentInputConnection?.let(::readAll) ?: return
        when {
            text.isNotBlank() -> {
                textRecovery.onWritten(field, text)
                // The app may put a draft back once the field is open.
                offerLost(null)
            }
            // Emptied by the user, who has Undo for it.
            editHistory.isTextOurs -> textRecovery.forget(field)
            !offeringLost -> textRecovery.onEmptied(field)
        }
    }

    private val writtenText = object : WrittenText {
        override fun read(): WrittenText.Part? {
            val ic = connection?.takeIf { fieldKind != FieldKind.PASSWORD } ?: return null
            val selection = TextSelection.of(ic, editHistory.selection) ?: return null
            val before = ic.getTextBeforeCursor(MAX_READ, 0) ?: return null
            val after = ic.getTextAfterCursor(MAX_READ, 0) ?: return null
            val selected = ic.getSelectedText(0) ?: ""
            // An editor that hands over only part of a long selection would have the rest in the wrong place.
            if (selected.length != selection.end - selection.start) return null
            return WrittenText.Part("$before$selected$after", selection.start - before.length, selection)
        }

        override fun select(start: Int, end: Int) {
            connection?.setSelection(start, end)
        }

        override fun replace(start: Int, current: String, text: String): Boolean = write {
            val ic = connection ?: return@write false
            writer.interrupt()
            cursorEditor.stopSelecting()
            ic.setSelection(start, start + current.length)
            if (ic.getSelectedText(0)?.toString() != current) return@write false
            ic.commitText(text, 1)
            writer.onPasted()
            true
        }
    }

    private fun readAll(ic: InputConnection): String? {
        val before = ic.getTextBeforeCursor(MAX_READ, 0) ?: return null
        val after = ic.getTextAfterCursor(MAX_READ, 0) ?: return null
        return "$before${ic.getSelectedText(0) ?: ""}$after"
    }

    private fun isEmpty(ic: InputConnection) = readAll(ic)?.isEmpty() == true

    /** Undo in a field its app emptied: there is nothing else to take back. */
    private fun putBackEmptied(ic: InputConnection): Boolean {
        val text = recoverable?.let(textRecovery::emptiedFrom)?.takeIf { isEmpty(ic) } ?: return false
        return ic.commitText(text, 1)
    }

    private fun offerLostText() {
        val lost = recoverable?.let(textRecovery::lostBy)
        offerLost(lost?.takeIf { currentInputConnection?.let(::isEmpty) == true })
    }

    private fun offerLost(text: String?) {
        offeringLost = text != null
        keyboardView?.bar?.offerLostText(text)
    }

    /** What is written in this field from now on is not kept either. */
    private fun forgetWritten() {
        recoverable = null
        textRecovery.clear()
        offerLost(null)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onWindowShown() {
        super.onWindowShown()
        EngineSettings.sync(this)
        reloadKeyboard()
        awaitThemeTurn()
    }

    private val clock = Handler(Looper.getMainLooper())

    /** The other theme takes over at its hour even under the user's fingers. */
    private fun awaitThemeTurn() {
        clock.removeCallbacksAndMessages(null)
        val wait = ThemeHours.msToTurn(this) ?: return
        clock.postDelayed({
            reloadKeyboard()
            keyboardView?.renderSoon()
            awaitThemeTurn()
        }, wait)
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
            lastFieldType = null
        }
        // The same field starts over when it gets the focus back, as once a screenshot's thumbnail
        // goes: an open panel stays, or it would close just as the picture is about to be pasted.
        val fieldId = info?.packageName to info?.fieldId
        val fieldType = info?.inputType to info?.imeOptions
        val sameField = fieldId == lastField
        val unchanged = sameField && fieldType == lastFieldType
        val before = currentInputConnection?.getTextBeforeCursor(1, 0)
        // An emptied field is a new text.
        val sameText = unchanged && before?.isEmpty() != true
        // While the screen turns the field starts once more with nobody there: it is followed again once it answers.
        val silent = sameText && before == null
        if (!sameField) {
            keyboardView?.resetTransientModes()
            fieldRestart.drop()
        }
        lastField = fieldId
        lastFieldType = fieldType
        if (!silent) followText(info, sameText)
        // Some web pages and apps start their field over at every letter: beginning anew each time
        // would let go of the keys held, the page and caps lock.
        if (restarting && sameText && !silent) {
            writer.resumeField()
            offerFormatting()
            // On a web page this may be another field, with only its hint to tell.
            recoverable = recoverable?.copy(hint = info?.hintText?.toString())
            followWrittenSoon(now = false)
            fieldRestart.finished()
            return
        }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (imm != null) {
            syncLanguage(imm, info?.packageName)
            info?.packageName?.let { followAppLanguage(imm, it) }
        }
        cursorEditor.reset()
        EngineSettings.sync(this)
        val pkg = info?.packageName ?: ""
        val inputType = info?.inputType ?: 0
        val imeOptions = info?.imeOptions ?: 0
        // The screen turned: the page and caps lock stay.
        val turned = turn?.takeIf { unchanged && !it.settled && SystemClock.uptimeMillis() - it.atMs < TURN_SETTLES_MS }
        if (turned == null) KrustBridge.syncEditorInfo(pkg, inputType, imeOptions)
        fieldIsIncognito = Incognito.isOn(this) || restarting && fieldIsIncognito
        val field = WritingField.of(inputType, imeOptions, fieldIsIncognito, picturesTaken())
        fieldKind = field.kind
        val followed = recoverable
        recoverable = FieldKey(pkg, info?.fieldId, inputType, info?.hintText?.toString()).takeIf {
            field.kind == FieldKind.TEXT && field.learningAllowed && WritingSettings.TEXT_RECOVERY.get(this)
        }
        keyboardView?.setFieldKind(fieldKind)
        if (!restarting) keyboardView?.bar?.startField()
        writer.startField(field, sameText)
        clipboardSync.sync()
        reloadKeyboard()
        keyboardView?.setSelectionModeVisual(false)
        turned?.page?.let { keyboardView?.reopen(it) }
        ComingBack.take()?.let { keyboardView?.goBackTo(it) }
        textReader.removeCallbacks(pasteEdited)
        textReader.postDelayed(pasteEdited, FIELD_SETTLES_MS)
        if (!silent) turned?.settled = true
        keyboardView?.renderLayout()
        keyboardView?.refreshInsets()
        if (!silent) writer.showField(sameField)
        offerFormatting()
        if (!silent) {
            // Many apps start a field over as they empty it. Another field of the same view starts over too.
            if (restarting && recoverable == followed) followWrittenSoon(now = true)
            offerLostText()
        }
        if (restarting) fieldRestart.finished()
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
        if (textReader.hasCallbacks(readText)) {
            textReader.removeCallbacks(readText)
            // Closing, a field may read as empty with its text still there to be lost.
            val field = recoverable
            val text = currentInputConnection?.let(::readAll)
            if (field != null && !text.isNullOrBlank()) textRecovery.onWritten(field, text)
        }
        recoverable = null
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
        clock.removeCallbacksAndMessages(null)
        // Many apps close the keyboard as they turn: what it showed is for when it opens again.
        turn?.run {
            page = keyboardView?.openPage
            settled = false
        }
        keyboardView?.resetTransientModes()
        GlideTuner.retuneIfDue(this)
    }

    private fun afterHistoryEdit(): Boolean {
        writer.onHistoryEdit()
        return true
    }

    /**
     * What a hardware keyboard sends, as for undo (Ctrl+Z) and redo (Ctrl+Shift+Z): Chrome, WebViews
     * and Android's text fields all take those, once Kibo's own history has nothing left.
     */
    private fun sendCtrlShortcut(ic: InputConnection, keyCode: Int, shift: Boolean): Boolean {
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        return ic.pressKey(keyCode, meta)
    }

    private fun perform(command: EditorCommand): Boolean {
        val ic = connection ?: return false
        // Every press of Shift asks for it: with nothing selected the last word must not notice.
        if (command is ChangeCase) return cursorEditor.changeCase(ic).also { if (it) writer.interrupt() }
        writer.interrupt()
        return when (command) {
            ChangeCase -> false
            is EditorTool -> perform(ic, command)
            StopSelecting -> {
                cursorEditor.stopSelecting()
                true
            }
            // A paste replaces the selection, so the anchor and the word being predicted go with it.
            is CommitText -> paste(ic, command.text)
            is PasteCopied -> paste(ic, ClipboardSettings.cleanLinks(this, command.text)).also { onPasted(command.text) }
            is Start -> try {
                startActivity(command.action.intent(this))
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
            is EditClip -> {
                startActivity(
                    Intent(this, ClipEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        .putExtra(ClipEditActivity.EXTRA_CLIP, command.id)
                        .putExtra(ClipEditActivity.EXTRA_APP, currentInputEditorInfo?.packageName)
                )
                // Offered on, it would take the place of the words to edit it with.
                onPasted(command.text)
                true
            }
            is Format -> {
                val marks = TextFormat.marksOf(currentInputEditorInfo?.packageName) ?: return false
                cursorEditor.format(ic, marks, command.style)
            }
            is Decorate -> cursorEditor.decorate(ic, command.style)
            is Tidy -> cursorEditor.tidy(ic, command.action)
            is PasteImage -> pasteImage(ic, command.fileName)
            is SendCode -> send(ic, KiboClipboardProvider.getUriForCode(this, File(command.name)), "QR", "image/png")
            is SendSticker -> sendSticker(ic, command.name).also { if (it && command.byWord) dropCallingWord(ic, command.name) }
        }
    }

    private fun paste(ic: InputConnection, text: String): Boolean {
        cursorEditor.stopSelecting()
        ic.commitText(text, 1)
        writer.onPasted()
        return true
    }

    private fun perform(ic: InputConnection, tool: EditorTool): Boolean = when (tool) {
        EditorTool.UNDO -> if (editHistory.undo(ic) || putBackEmptied(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z, shift = false)
        EditorTool.REDO -> if (editHistory.redo(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z, shift = true)
        EditorTool.CURSOR_LEFT -> cursorEditor.moveBy(ic, -1)
        EditorTool.CURSOR_RIGHT -> cursorEditor.moveBy(ic, 1)
        EditorTool.WORD_LEFT -> cursorEditor.moveByWord(ic, forward = false)
        EditorTool.WORD_RIGHT -> cursorEditor.moveByWord(ic, forward = true)
        EditorTool.LINE_START -> cursorEditor.moveToLineEdge(ic, toEnd = false)
        EditorTool.LINE_END -> cursorEditor.moveToLineEdge(ic, toEnd = true)
        EditorTool.LINE_UP -> takesLines() && cursorEditor.moveByLine(ic, down = false)
        EditorTool.LINE_DOWN -> takesLines() && cursorEditor.moveByLine(ic, down = true)
        EditorTool.TOGGLE_SELECT -> cursorEditor.toggleSelecting(ic)
        EditorTool.SELECT_WORD -> cursorEditor.selectWord(ic)
        EditorTool.SELECT_ALL -> cursorEditor.selectAll(ic)
        // The copied text reaches the panel through ClipboardSync, once the app has set the clip.
        EditorTool.CUT -> ic.performContextMenuAction(android.R.id.cut).also { cursorEditor.stopSelecting() }
        EditorTool.COPY -> ic.performContextMenuAction(android.R.id.copy)
        EditorTool.PASTE -> {
            cursorEditor.stopSelecting()
            clipboardSync.offered?.let { onPasted(it.text) }
            val copied = clipboardSync.currentClipText()
            val clean = copied?.let { ClipboardSettings.cleanLinks(this, it) }
            // The app pastes what was copied as it is, with its style if it has one.
            if (clean == null || clean == copied) ic.performContextMenuAction(android.R.id.paste) else paste(ic, clean)
        }
        EditorTool.FORWARD_DELETE -> {
            cursorEditor.stopSelecting()
            cursorEditor.deleteCharAfter(ic)
        }
        EditorTool.BOLD -> format(ic, TextFormat.Style.BOLD, KeyEvent.KEYCODE_B)
        EditorTool.ITALIC -> format(ic, TextFormat.Style.ITALIC, KeyEvent.KEYCODE_I)
        EditorTool.STRIKETHROUGH -> format(ic, TextFormat.Style.STRIKETHROUGH, KeyEvent.KEYCODE_X, shift = true)
    }

    /** In a field of one line an arrow goes elsewhere, as to the addresses a browser suggests. */
    private fun takesLines(): Boolean {
        val lines = EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or EditorInfo.TYPE_TEXT_FLAG_IME_MULTI_LINE
        return (currentInputEditorInfo?.inputType ?: 0) and lines != 0
    }

    /** With the marks the app reads, or else with the [shortcut] a hardware keyboard has for it. */
    private fun format(ic: InputConnection, style: TextFormat.Style, shortcut: Int, shift: Boolean = false): Boolean {
        val marks = TextFormat.marksOf(currentInputEditorInfo?.packageName) ?: return sendCtrlShortcut(ic, shortcut, shift)
        return cursorEditor.formatWord(ic, marks, style)
    }

    /** False when the app takes no images: the clipboard panel says so on the tile that was tapped. */
    private fun pasteImage(ic: InputConnection, fileName: String): Boolean {
        val file = File(KiboClipboardProvider.getImagesDir(this), fileName)
        if (!file.exists()) return false
        return send(ic, KiboClipboardProvider.getUriForFile(this, file), "Kibo Clipboard Image", "image/png")
    }

    private fun sendSticker(ic: InputConnection, name: String): Boolean {
        val accepted = picturesTaken()
        val sound = Stickers.soundToSend(this, name)
        if (sound != null && !Stickers.takesVideo(accepted) && share(sound)) {
            Stickers.recordUse(this, name)
            return true
        }
        val (file, kind) = Stickers.toSend(this, name, accepted) ?: return false
        return send(ic, KiboClipboardProvider.getUriForSticker(this, file), "Kibo Sticker", kind)
    }

    /** Most apps take no video from a keyboard, but nearly all do from their sharing screen. */
    private fun share(video: File): Boolean {
        val app = currentInputEditorInfo?.packageName
        // Kibo itself would make another sticker of it.
        if (app == null || app == packageName) return false
        val uri = KiboClipboardProvider.getUriForSticker(this, video)
        val send = Intent(Intent.ACTION_SEND).setType(Stickers.VIDEO).putExtra(Intent.EXTRA_STREAM, uri).setPackage(app)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The right to read it is passed on only for what is in the clip.
        send.clipData = ClipData.newRawUri(null, uri)
        return try {
            startActivity(send)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            // Only some may share with it.
            false
        }
    }

    private fun picturesTaken(): List<String> = currentInputEditorInfo?.contentMimeTypes?.toList().orEmpty()

    /** Written only to find the sticker, the word would be left behind. In a longer text it is part of it. */
    private fun dropCallingWord(ic: InputConnection, sticker: String) {
        if (!SuggestionSettings.STICKER_REPLACES_WORD.get(this)) return
        val before = ic.getTextBeforeCursor(StickerWords.MAX_LENGTH + 2, 0) ?: return
        if (!ic.getTextAfterCursor(1, 0).isNullOrEmpty() || !StickerWords.isOnly(this, sticker, before.toString())) return
        ic.deleteSurroundingText(before.length, 0)
        writer.onPasted()
    }

    private fun send(ic: InputConnection, picture: Uri, label: String, kind: String): Boolean {
        val info = InputContentInfo(picture, ClipDescription(label, arrayOf(kind)), null)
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
        val theme = ThemePick.current(this)
        val accentColor = if (theme.setsAccent) {
            KeyboardPalette.resolve(this, theme).keyEnterBg
        } else {
            SuggestionSettings.SUGGESTION_ACCENT_COLOR.get(this)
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
