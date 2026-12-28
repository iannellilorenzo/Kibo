package com.iannox.kibo.keyboard

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.answers.Reminders
import com.iannox.kibo.bar.SuggestionBar
import com.iannox.kibo.bar.SuggestionBarHost
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.clipboard.ClipOffer
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.ClipboardPanel
import com.iannox.kibo.emoji.EmojiPanel
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.panels.KeysTarget
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.SymbolsPanel
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.qr.QrMaker
import com.iannox.kibo.stickers.StickersPanel
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.PhotoBackdrop
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.isNight
import com.iannox.kibo.ui.HandlerTimer
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.FindReplace
import com.iannox.kibo.writing.TextLines
import com.iannox.kibo.writing.WritingBar
import com.iannox.kibo.writing.WrittenText

class KeyboardView(
    context: Context,
    private val sendCommand: (action: Int, payload: Int) -> Boolean,
    private val onEditorCommand: (EditorCommand) -> Boolean,
    clipboardProvider: () -> List<ClipboardHistory.Entry>,
    onPinClipboard: (Long) -> Unit,
    onDeleteClipboard: (Long) -> Unit,
    onClearClipboard: () -> Unit
) : LinearLayout(context), WritingBar {

    companion object {
        const val SUGGESTION_STRIP_DP = 38
        private const val EARLY_GLIDE_MAX_WAIT_MS = 2_000L
        /** Faint, as they type nothing meanwhile. */
        private const val TRACKPAD_ALPHA = 0.35f
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private val baseBottomPad = dp(6)
    private val grid = KeyGrid(this)
    private val pages = KeyPages(context, KrustBridge)

    private var theme = ThemePick.current(context)
    internal var palette = KeyboardPalette.resolve(context, theme)
        private set

    private var toolbarEnabled = true
    private var toolbarMultiRowEnabled = false
    private var wantedKeyHeightDp = KeyboardSettings.KEY_HEIGHT_DP.default
    private var splitLandscapeEnabled = true
    private var floating = false
    private var floatingWidthPct = KeyboardSettings.FLOATING_WIDTH_PCT.default

    /** 0 while the keyboard is as wide as the screen. */
    val floatingWidthPx: Int
        get() = if (floating) currentWindowBoundsPx().run { minOf(width(), height()) } * floatingWidthPct / 100 else 0

    private var extraBottomPadPx = 0
    private var font = KeyFonts.of(context, theme)
    private val altKeys = AltKeysPopup(this, { font.letters }) { palette }
    private val keys = KeyViews(context, { font }, { palette }, pages::cornerChar)
    private val keyPreview = KeyPreviewPopup(this)
    private val feedback = KeyFeedback(this)
    private val lights = KeyLightShow(this, grid)
    private val effects = KeyEffectShow(this)
    private var animationsEnabled = true
    private var toolbarInSuggestionRow = false
    private var rowHeightScales = FloatArray(KeyboardSettings.ROW_HEIGHT_PCT.size) { 1f }

    private var shownKeyHeightDp = KeyboardSettings.KEY_HEIGHT_DP.default
    private val tooltip = KeyboardTooltip(this) { palette }
    private var panel = Panel.NONE
    private val panelHost = object : PanelHost {
        override val view: View get() = this@KeyboardView
        override val palette: KeyboardPalette get() = this@KeyboardView.palette
        override val tooltip: KeyboardTooltip get() = this@KeyboardView.tooltip
        override val keyFont: Typeface get() = font.text
        override val labelFont: Typeface get() = font.labels
        override val keyCornerRadiusPx: Float get() = keys.cornerRadiusPx
        override fun keyBackground(style: Int) = keys.background(style)
        override fun haptic(constant: Int) = triggerHaptic(constant)
        override fun switchTo(panel: Panel) = switchPanel(panel)
        override fun perform(command: EditorCommand): Boolean {
            touches.finishKeys()
            return onEditorCommand(command)
        }
        override fun pressBackspace() {
            if (onCommand(KrustBridge.ACTION_BACKSPACE, 0)) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            touches.startBackspaceRepeat()
        }
        override fun releaseBackspace() = touches.stopBackspaceRepeat()
    }
    private val clipboardPanel = ClipboardPanel(
        panelHost, clipboardProvider, onPinClipboard, onDeleteClipboard, onClearClipboard
    )
    private val emojiPanel = EmojiPanel(panelHost)
    private val stickersPanel = StickersPanel(panelHost)
    private val symbolsPanel = SymbolsPanel(panelHost)

    /** What is written in the field, for [finder] and [qrMaker]; set by the service. */
    internal var writtenText: WrittenText? = null
    private val finder = FindReplace(panelHost) { writtenText }
    private val qrMaker = QrMaker(panelHost, { writtenText }, clipboardProvider)

    /** What the keys write in instead of the app, if anything. */
    private val search: KeysTarget?
        get() = when (panel) {
            Panel.FIND_REPLACE -> finder
            Panel.QR_CODE -> qrMaker
            Panel.EMOJI_SEARCH -> emojiPanel.search
            Panel.CLIPBOARD_SEARCH -> clipboardPanel.search
            Panel.STICKER_SEARCH -> stickersPanel.search
            else -> null
        }
    private val toolbar = KeyboardToolbar(panelHost, ::isToolActive) { runTool(it) }
    private val sharedRow = SharedRow(
        panelHost, toolbar, refresh = ::refreshSuggestionRow, openSettings = { openSettings(R.string.page_toolbar) }
    )
    private val oneHanded = OneHandedFrame(panelHost, ::renderSoon)

    private var pendingHitboxSyncAfterRelease = false

    private var toolbarContainer: View? = null

    var onSuggestionPicked: ((String) -> Unit)? = null

    /** A suggestion the user long-pressed and then confirmed removing. */
    var onRemoveSuggestion: ((String) -> Unit)? = null
    var onUndoRemoveSuggestion: ((String) -> Unit)? = null

    var onGlideCandidates: ((candidates: List<String>, initialCharCommitted: Boolean, shiftState: Int, isFinal: Boolean) -> Unit)? = null
    /** Returns the word before the cursor, ignoring the letter committed by the glide's touch-down. */
    var glideContextProvider: ((initialCharCommitted: Boolean) -> String)? = null

    /** A tool only the service can carry out: voice typing, or leaving for another keyboard or language. */
    var onServiceTool: ((KeyboardTool) -> Unit)? = null

    private val glide = GlideTracker(this) { words, initialCharCommitted, startShift ->
        suggestionBar.offers.preferWords()
        onGlideCandidates?.invoke(words, initialCharCommitted, startShift, false)
    }
    /** The last finished swipe as the decoder saw it, for [GlideSampleRecorder]. */
    override var lastGlideTrace: GlideSampleRecorder.Trace? = null
        private set

    private val suggestionBar = SuggestionBar(context, object : SuggestionBarHost {
        override val palette: KeyboardPalette get() = this@KeyboardView.palette
        override val keyFont: Typeface get() = font.text
        override val boldFont: Typeface get() = font.labels
        override val accentColor: Int get() = resolveSuggestionAccentColor()
        override val animationsEnabled: Boolean get() = this@KeyboardView.animationsEnabled
        override val canRemoveWords: Boolean get() = onRemoveSuggestion != null
        override fun haptic(constant: Int) = triggerHaptic(constant)
        override fun pick(word: String) {
            touches.finishKeys()
            onSuggestionPicked?.invoke(word)
        }
        override fun run(command: EditorCommand) {
            touches.finishKeys()
            onEditorCommand(command)
        }
        override fun remove(word: String) { onRemoveSuggestion?.invoke(word) }
        override fun undoRemove(word: String) { onUndoRemoveSuggestion?.invoke(word) }
        override fun revertAutoCorrect(word: String) { onRevertAutoCorrect?.invoke(word) }
        override fun dismissAutoCorrect() { onDismissAutoCorrectRevert?.invoke() }
        override fun refresh() = refreshSuggestionRow()
    })

    private val touchedKeyboard = object : TouchedKeyboard {
        override val width: Int get() = this@KeyboardView.width
        override val height: Int get() = this@KeyboardView.height
        override var numpadOpen: Boolean by pages::numpadHeld
        override val searching: Boolean get() = panel.isSearch
        override val previewShowing: Boolean get() = keyPreview.isShowing
        override fun px(dp: Int) = dp(dp).toFloat()
        override fun keyAt(x: Float, y: Float) = grid.keyAt(x, y)
        override fun codeOf(key: Int) = grid.spec(key)?.code ?: 0
        override fun keyWidth(key: Int) = grid.boundsOf(key).width()
        override fun keyHeight(key: Int) = grid.boundsOf(key).height()
        override fun keyCenterX(key: Int) = grid.boundsOf(key).exactCenterX()
        override fun keyCenterY(key: Int) = grid.boundsOf(key).exactCenterY()
        override fun alternatesOf(code: Int) = pages.alternatesOf(code)
        override fun cornerCharOf(key: Int): Char? = pages.cornerChar(codeOf(key))
        override fun showPressed(key: Int, x: Float, y: Float) {
            val view = grid.view(key) ?: return
            val bounds = grid.boundsOf(view)
            view.drawableHotspotChanged(x - bounds.left, y - bounds.top)
            view.isPressed = true
            // They would go on showing what was pressed.
            if (pages.fieldKind == FieldKind.PASSWORD) return
            lights.press(key)
            effects.press(x, y)
        }
        override fun showReleased(key: Int) { grid.view(key)?.isPressed = false }
        override fun glidedOver(x: Float, y: Float) = lights.glideOver(x, y)
        override fun showPreview(key: Int, text: String?) {
            if (!isAttachedToWindow) return
            val spec = grid.spec(key) ?: return
            if (spec.code <= 0 || spec.code == ' '.code || spec.label.isEmpty()) return
            keyPreview.show(text ?: (grid.view(key) as? TextView)?.text ?: spec.label, grid.boundsOf(key))
        }
        override fun hidePreview() = keyPreview.dismiss()
        override fun showAlternates(pointerId: Int, texts: List<String>, key: Int) =
            altKeys.show(pointerId, texts, grid.boundsOf(key), shownKeyHeightDp)
        override fun haptic(constant: Int) = triggerHaptic(constant)
        override fun click(code: Int) = feedback.click(code)
        override fun perform(action: Int, payload: Int) = onCommand(action, payload)
        override fun commitText(text: String) { onEditorCommand(CommitText(text)) }
        override fun edit(command: EditorCommand) = onEditorCommand(command)
        override fun showTrackpad(on: Boolean) = grid.forEach { key, _ -> if (on) key.alpha *= TRACKPAD_ALPHA else key.alpha /= TRACKPAD_ALPHA }
        // Not in a password, whose dots would not show the change.
        override fun changeSelectionCase() =
            !panel.isSearch && pages.fieldKind != FieldKind.PASSWORD && onEditorCommand(ChangeCase)
        override fun shiftPressed() {
            // A word is worth more than an offer for a field already written in.
            if (!panel.isSearch && onShiftPressed?.invoke() == true) suggestionBar.offers.preferWords()
        }
        override fun render() = renderLayout()
        override fun renderSoon() = this@KeyboardView.renderSoon()
        override fun updateShift() = updateShiftVisuals()
        override fun openNumpad() = this@KeyboardView.openNumpad()
        override fun toggleEmoji() = togglePanel(Panel.EMOJI)
        override fun runGesture(tool: ToolAction, held: Boolean) =
            runTool(tool, if (held) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
        override fun wordBeforeGlide(initialCharCommitted: Boolean) =
            glideContextProvider?.invoke(initialCharCommitted).orEmpty()
        override fun glided(stroke: GlideTracker.Stroke) = onGlided(stroke)
        override fun allLifted() {
            if (!pendingHitboxSyncAfterRelease) return
            pendingHitboxSyncAfterRelease = false
            grid.syncToEngine()
        }
    }
    private val touches: KeyTouches = KeyTouches(touchedKeyboard, altKeys, glide, HandlerTimer(mainHandler))

    /** The finger [onTouchEvent] is on, kept so that following it allocates nothing. */
    private val movedFinger = object : FingerMove {
        lateinit var event: MotionEvent
        var index = 0
        override val pointerId get() = event.getPointerId(index)
        override val x get() = event.getX(index)
        override val y get() = event.getY(index)
        override val time get() = event.eventTime
        override val historySize get() = event.historySize
        override fun historicalX(index: Int) = event.getHistoricalX(this.index, index)
        override fun historicalY(index: Int) = event.getHistoricalY(this.index, index)
        override fun historicalTime(index: Int) = event.getHistoricalEventTime(index)
    }

    private fun openNumpad() {
        pages.numpadHeld = true
        triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
        renderLayout()
    }

    init {
        orientation = VERTICAL
        val hPad = dp(4)
        val topPad = dp(4)
        setPadding(hPad, topPad, hPad, baseBottomPad)
        reloadPreferences()
        renderLayout()
    }

    fun refreshClipboardPanel() = clipboardPanel.refresh()

    fun resetTransientModes() {
        val hadNumpad = pages.numpadHeld
        pages.numpadHeld = false
        val panelClosed = setPanel(Panel.NONE)
        // Meant for the field before.
        waitingTouches.clear()
        earlyGlide = null
        touches.cancelNumpadHold()
        toolbar.scrollToStart()
        if (hadNumpad || panelClosed) {
            renderLayout()
        }
    }

    /** The panel or numpad open over the engine's page, for the view that takes this one's place to [reopen]. */
    class OpenPage internal constructor(
        internal val panel: Panel,
        internal val numpadHeld: Boolean,
        internal val query: String
    )

    val openPage get() = OpenPage(panel, pages.numpadHeld, search?.query.orEmpty())

    fun reopen(page: OpenPage) {
        pages.numpadHeld = page.numpadHeld
        // The field can start twice as the screen turns: a search open since the first time has moved on.
        if (setPanel(page.panel)) search?.start(page.query)
    }

    /** As it was left. */
    internal fun goBackTo(panel: Panel) {
        setPanel(panel)
    }

    /** Every panel change goes through here, so leaving a panel always cleans up after it. */
    private fun setPanel(target: Panel): Boolean {
        if (target == panel) return false
        if (panel == Panel.CLIPBOARD) clipboardPanel.onClosed()
        emojiPanel.dismissVariants()
        panel = target
        if (target != Panel.STICKERS) stickersPanel.leave()
        return true
    }

    private fun switchPanel(target: Panel) {
        // Not when the field is another one, where the place found would be anywhere.
        if (panel == Panel.FIND_REPLACE && target != panel) finder.finish()
        if (setPanel(target)) renderSoon()
    }

    /** A tap on a panel's key or toolbar button opens it, or closes it when it is already open. */
    private fun togglePanel(target: Panel, haptic: Int = HapticFeedbackConstants.KEYBOARD_TAP) {
        triggerHaptic(haptic)
        switchPanel(if (panel == target) Panel.NONE else target)
    }

    fun setFieldKind(kind: FieldKind) {
        pages.fieldKind = kind
        touches.glideAllowed = kind != FieldKind.PASSWORD
    }

    fun reloadPreferences() {
        theme = ThemePick.current(context)
        palette = KeyboardPalette.resolve(context, theme)
        font = KeyFonts.of(context, theme)
        animationsEnabled = KeyboardSettings.ANIMATIONS.get(context)
        oneHanded.reloadPreferences()
        floating = KeyboardSettings.FLOATING.get(context)
        floatingWidthPct = KeyboardSettings.FLOATING_WIDTH_PCT.get(context)

        toolbarEnabled = KeyboardSettings.TOOLBAR_ENABLED.get(context)
        toolbarMultiRowEnabled = KeyboardSettings.TOOLBAR_MULTI_ROW.get(context)
        toolbarInSuggestionRow = KeyboardSettings.TOOLBAR_SHARED_ROW.get(context)

        wantedKeyHeightDp = KeyboardSettings.KEY_HEIGHT_DP.get(context)
        splitLandscapeEnabled = KeyboardSettings.SPLIT_LANDSCAPE.get(context)

        pages.reloadPreferences()

        touches.reloadPreferences(context)
        val effect = KeyEffects.of(context, theme)
        keys.reloadPreferences(bounce = if (effect.style == KeyEffects.BOUNCE) effect.strength / 100f else 0f)
        effects.effect = effect
        effects.themeColor = palette.keyEnterBg
        feedback.reloadPreferences(theme)
        lights.light = KeyLights.of(context, theme)
        lights.themeColor = palette.keyEnterBg
        lights.followGlides = KeyboardSettings.KEY_LIGHT_GLIDE.get(context)
        toolbar.reloadPreferences()
        sharedRow.reloadPreferences()
        if (panel == Panel.QR_CODE) qrMaker.reloadStyle()
        extraBottomPadPx = dp(KeyboardSettings.KEYBOARD_BOTTOM_PAD_DP.get(context))
        rowHeightScales = FloatArray(KeyboardSettings.ROW_HEIGHT_PCT.size) { KeyboardSettings.ROW_HEIGHT_PCT[it].get(context) / 100f }

        background = palette.backdrop(context, background)
        matchNavigationIcons()
        keyPreview.setLook(palette, font.letters)

        glide.trailEnabled = GlideSettings.GLIDE_TRAIL_ENABLED.get(context)
        glide.trail.setLook(GlideTrails.of(context, theme), theme, palette.keyEnterBg, GlideSettings.GLIDE_TRAIL_WIDTH_PCT.get(context))
    }

    /** Posted: rebuilding inside a touch or a click would remove the view it is on mid-dispatch. */
    fun renderSoon() {
        rebuildPosted = true
        mainHandler.removeCallbacks(rebuild)
        mainHandler.post(rebuild)
    }

    private var rebuildPosted = false
    private val rebuild = Runnable {
        rebuildPosted = false
        touches.finishLetters()
        renderLayout()
    }

    /** The keys were rebuilt and have no place on screen yet. */
    private var unplaced = false

    fun setSelectionModeVisual(active: Boolean) {
        toolbar.selecting = active
    }

    private fun triggerHaptic(constant: Int) = feedback.haptic(constant)

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        lights.draw(canvas, keys.cornerRadiusPx)
        effects.draw(canvas)
        glide.draw(canvas)
    }

    private fun cancelActiveTouches() {
        toolbar.stopRepeat()
        touches.cancel()
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        reloadPreferences()
        renderLayout()
        refreshInsets()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshInsets()
        matchNavigationIcons()
    }

    override fun onDetachedFromWindow() {
        clipboardPanel.stopTicker()
        cancelActiveTouches()
        // A view replaced by onCreateInputView never sees onWindowHidden, which clears its popups.
        emojiPanel.dismissVariants()
        super.onDetachedFromWindow()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        applyBottomSystemInset(insets)
        return super.onApplyWindowInsets(insets)
    }

    fun refreshInsets() {
        applyBottomSystemInset(rootWindowInsets)
        requestApplyInsets()
    }

    /** The system draws its own keys over this background, white unless told that it is light. */
    private fun matchNavigationIcons() {
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        // Under a floating keyboard it is the app's background, which most likely looks as the phone does.
        val isLight = if (floatingWidthPx > 0) !context.isNight() else Color.luminance(palette.background) > 0.5f
        windowInsetsController?.setSystemBarsAppearance(if (isLight) lightBars else 0, lightBars)
    }

    private fun currentWindowBoundsPx(): Rect {
        val bounds = windowManager?.currentWindowMetrics?.bounds
        if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
            return bounds
        }
        val dm = resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    private fun applyBottomSystemInset(insets: WindowInsets?) {
        if (floating) return setPadding(dp(4), paddingTop, dp(4), 0)
        val mask = WindowInsets.Type.navigationBars() or
                WindowInsets.Type.mandatorySystemGestures() or
                WindowInsets.Type.tappableElement() or
                WindowInsets.Type.displayCutout()
        val localBottom = insets?.getInsetsIgnoringVisibility(mask)?.bottom ?: 0
        val rootBottom = rootWindowInsets?.getInsetsIgnoringVisibility(mask)?.bottom ?: 0
        val targetBottom = baseBottomPad + extraBottomPadPx + maxOf(localBottom, rootBottom)

        // The window spans the whole width, notch strip included, so the background fills it;
        // only the keys step aside from a cutout or a side navigation bar in landscape.
        val sideMask = WindowInsets.Type.displayCutout() or WindowInsets.Type.navigationBars()
        val side = (insets ?: rootWindowInsets)?.getInsetsIgnoringVisibility(sideMask)
        val targetLeft = dp(4) + (side?.left ?: 0)
        val targetRight = dp(4) + (side?.right ?: 0)

        if (paddingBottom != targetBottom || paddingLeft != targetLeft || paddingRight != targetRight) {
            setPadding(targetLeft, paddingTop, targetRight, targetBottom)
        }
    }

    /** What a screen reader calls what is on show; it reads each change out. */
    private fun nameOfLayout(layoutMode: Int): Int = when {
        panel == Panel.CLIPBOARD -> R.string.tool_clipboard
        panel == Panel.EMOJI -> R.string.emoji
        panel == Panel.STICKERS -> R.string.stickers
        panel == Panel.SYMBOLS -> R.string.tool_symbols
        panel == Panel.EMOJI_SEARCH -> R.string.search_emoji
        panel == Panel.CLIPBOARD_SEARCH -> R.string.search_clipboard
        panel == Panel.STICKER_SEARCH -> R.string.search_stickers
        panel == Panel.FIND_REPLACE -> R.string.tool_find_replace
        panel == Panel.QR_CODE -> R.string.tool_qr
        layoutMode == KrustBridge.LAYOUT_SYMBOLS -> R.string.symbols
        layoutMode == KrustBridge.LAYOUT_SYMBOLS_ALT -> R.string.more_symbols
        layoutMode == KrustBridge.LAYOUT_NUMPAD -> R.string.numpad
        else -> R.string.letters
    }

    private fun accessibilityOf(key: View, code: Int) = KeyAccessibility(
        press = { tapKey(key) },
        choices = {
            pages.alternatesOf(code).map { text ->
                KeyAccessibility.Choice(if (text == KeyTouches.EMOJI_OPENER) context.getString(R.string.emoji) else text) { touches.writeAlternate(text) }
            } + toolsOn(code, held = false).map { KeyAccessibility.Choice(context.getString(it.title)) { runTool(it.action) } }
        },
        hold = when (code) {
            KrustBridge.KEY_SHIFT -> KeyAccessibility.Hold(R.string.lock_shift) { lockShift(key) }
            KrustBridge.KEY_TO_SYMBOLS -> KeyAccessibility.Hold(R.string.numpad, ::openNumpad)
            KrustBridge.KEY_BACKSPACE -> KeyAccessibility.Hold(R.string.delete_word) { onCommand(KrustBridge.ACTION_DELETE_WORD, 0) }
            else -> toolsOn(code, held = true).firstOrNull()?.let { KeyAccessibility.Hold(it.title) { runTool(it.action) } }
        }
    )

    private fun toolsOn(code: Int, held: Boolean) =
        KeyGestures.assigned(context).filterKeys { it.code == code && it.isHold == held }.values
            // Nothing a screen reader could hold.
            .filter { it.action != KeyboardTool.TRACKPAD }

    /** Two quick taps lock Shift, after one more where a capital was already due: too fast to ask of a screen reader. */
    private fun lockShift(key: View) = repeat(3) {
        if (KrustBridge.getShiftState() != KrustBridge.SHIFT_CAPS) tapKey(key)
    }

    /** Presses a key as a finger would, so it goes through everything a touch does. */
    private fun tapKey(key: View) {
        val bounds = grid.boundsOf(key)
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, now, action, x, y, 0)
            onTouchEvent(event)
            event.recycle()
        }
    }

    fun renderLayout() {
        clear()
        val layoutMode = pages.layoutMode
        accessibilityPaneTitle = context.getString(nameOfLayout(layoutMode))

        val window = currentWindowBoundsPx()
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val widthDp = (if (floating) floatingWidthPx else window.width()) / density
        val sizes = KeyboardSizes(widthDp, window.height() / density, splitLandscapeEnabled && !floating)
        val rows = pages.rows(sizes.splitGap)

        val showSuggestions = SuggestionSettings.SUGGESTIONS_ENABLED.get(context)
        val showToolbar = toolbarEnabled && toolbar.tools.isNotEmpty()
        // A search takes the shared row whole, so the keyboard keeps its height while searching.
        val shareRow = showToolbar && toolbarInSuggestionRow && showSuggestions
        val toolbarRowCount = when {
            !showToolbar || shareRow -> 0
            toolbarMultiRowEnabled -> sizes.toolbarRows(toolbar.tools.size)
            else -> 1
        }

        // Rows are scaled bottom-up, so the space row keeps its setting on every layout page.
        val rowScales = FloatArray(rows.size) { i -> rowHeightScales.getOrElse(rows.size - 1 - i) { 1f } }
        // Narrower keys as tall as ever would look stretched.
        val keyHeightDp = if (floating) wantedKeyHeightDp * (100 + floatingWidthPct) / 200 else wantedKeyHeightDp
        shownKeyHeightDp = sizes.keyHeightDp(keyHeightDp, rowScales, toolbarRowCount)
        val rowHeights = IntArray(rows.size) { dp(Math.round(shownKeyHeightDp * rowScales[it])) }

        val search = search
        when {
            // With no toolbar below it, only counting as one keeps the strip's taps from being read as keys.
            search != null -> addToolbar(search.buildStrip(search.stripDp ?: if (shareRow) SUGGESTION_STRIP_DP else 44))
            shareRow -> {
                val tools = toolbar.buildStrip(dp(SUGGESTION_STRIP_DP), widthDp)
                addToolbar(sharedRow.build(buildSuggestionStrip(), tools))
                refreshSuggestionRow()
            }
            showSuggestions -> {
                addView(buildSuggestionStrip())
                refreshSuggestionRow()
            }
        }
        if (toolbarRowCount > 0) {
            val rowPx = dp(sizes.toolbarRowDp)
            addToolbar(
                if (toolbarMultiRowEnabled) toolbar.buildRows(rowPx, toolbarRowCount)
                else toolbar.buildStrip(rowPx, widthDp)
            )
        }

        // Takes the hidden suggestion bar's height too, so the keyboard keeps its size.
        val panelHeightPx = rowHeights.sum() + if (showSuggestions && !shareRow) dp(SUGGESTION_STRIP_DP) else 0
        when (panel) {
            Panel.CLIPBOARD -> addView(clipboardPanel.build(rowHeights.sum()))
            Panel.EMOJI -> addView(emojiPanel.build(panelHeightPx))
            Panel.STICKERS -> addView(stickersPanel.build(panelHeightPx))
            Panel.SYMBOLS -> addView(symbolsPanel.build(panelHeightPx))
            // A split keyboard already puts the keys under both thumbs, and a floating one where they are.
            else -> {
                val into = if (oneHanded.enabled && !sizes.isSplit && !floating) oneHanded.addTo(this) else this
                addKeys(rows, rowHeights, layoutMode, into)
            }
        }
    }

    /** Drops every view, and what the parts of the keyboard keep of theirs. */
    private fun clear() {
        unplaced = true
        cancelActiveTouches()
        clipboardPanel.detach()
        stickersPanel.detach()
        grid.clear()
        toolbarContainer = null
        toolbar.detach()
        sharedRow.detach()
        oneHanded.detach()
        removeAllViews()
    }

    /** Touches down to the end of [view] are its own, not the keys'. */
    private fun addToolbar(view: View) {
        toolbarContainer = view
        addView(view)
    }

    private fun addKeys(rows: List<List<KeySpec>>, heightsPx: IntArray, layoutMode: Int, into: LinearLayout) {
        val shiftState = KrustBridge.getShiftState()
        val lang = LanguageSettings.getActiveLanguage(context)
        for ((row, heightPx) in rows.zip(heightsPx.asIterable())) {
            into.addView(LinearLayout(context).apply {
                for (spec in row) {
                    if (spec.isSpacer) {
                        addView(View(context), LayoutParams(0, MATCH, spec.weight))
                        continue
                    }
                    val key = keys.build(spec, shownKeyHeightDp, layoutMode, shiftState, lang)
                    key.accessibilityDelegate = accessibilityOf(key, spec.code)
                    grid.add(key, spec)
                    addView(key)
                }
            }, fullWidth(heightPx))
        }
    }

    private fun isToolActive(action: ToolAction): Boolean = when (action) {
        KeyboardTool.CLIPBOARD -> panel == Panel.CLIPBOARD
        KeyboardTool.EMOJI -> panel == Panel.EMOJI
        KeyboardTool.STICKERS -> panel == Panel.STICKERS
        KeyboardTool.SYMBOLS -> panel == Panel.SYMBOLS
        KeyboardTool.FIND_REPLACE -> panel == Panel.FIND_REPLACE
        KeyboardTool.QR_CODE -> panel == Panel.QR_CODE
        KeyboardTool.ONE_HANDED -> oneHanded.enabled
        KeyboardTool.FLOATING -> floating
        KeyboardTool.INCOGNITO -> Incognito.isOn(context)
        else -> false
    }

    private fun runTool(action: ToolAction, haptic: Int = HapticFeedbackConstants.KEYBOARD_TAP) {
        touches.finishKeys()
        when (action) {
            KeyboardTool.EMOJI -> togglePanel(Panel.EMOJI, haptic)
            KeyboardTool.STICKERS -> togglePanel(Panel.STICKERS, haptic)
            KeyboardTool.SYMBOLS -> togglePanel(Panel.SYMBOLS, haptic)
            KeyboardTool.CLIPBOARD -> togglePanel(Panel.CLIPBOARD, haptic)
            KeyboardTool.FIND_REPLACE -> {
                if (panel != Panel.FIND_REPLACE) finder.start()
                togglePanel(Panel.FIND_REPLACE, haptic)
            }
            KeyboardTool.QR_CODE -> {
                if (panel != Panel.QR_CODE) qrMaker.start()
                togglePanel(Panel.QR_CODE, haptic)
            }
            is EditorTool -> if (onEditorCommand(action)) triggerHaptic(haptic)
            is KeyboardTool -> {
                triggerHaptic(haptic)
                when (action) {
                    KeyboardTool.ONE_HANDED -> oneHanded.toggle()
                    // The service hears of the change, wherever it is made, and shows it.
                    KeyboardTool.INCOGNITO -> Incognito.toggle(context)
                    KeyboardTool.SETTINGS -> openSettings()
                    else -> onServiceTool?.invoke(action)
                }
            }
        }
    }

    /** CLEAR_TOP + SINGLE_TOP reuse an open Settings, which then switches to [page] in onNewIntent. */
    private fun openSettings(page: Int? = null) {
        val intent = Intent(context, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (page != null) putExtra(SettingsActivity.EXTRA_PAGE, page)
        }
        context.startActivity(intent)
    }

    override fun updateShiftVisuals() {
        val shiftState = KrustBridge.getShiftState()
        val lang = LanguageSettings.getActiveLanguage(context)
        grid.forEach { view, spec -> keys.updateShift(view, spec, shiftState, lang) }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (touches.anyFingerDown) {
            pendingHitboxSyncAfterRelease = true
        } else {
            grid.syncToEngine()
        }
        unplaced = false
        if (waitingTouches.isNotEmpty()) mainHandler.post(::routeWaiting)
    }

    /** The finger on the bar or beside the keys, -1 with none there. */
    private var barFinger = -1
    private val barFingerProperties = arrayOf(MotionEvent.PointerProperties())
    private val barFingerCoords = arrayOf(MotionEvent.PointerCoords())

    /**
     * What is touched too early to be told apart waits here. Android posts the click of a view, so
     * a key touched right after a tool could act before it; until rebuilt keys are laid out, a
     * touch would find those of the page before; and a swipe still to be read is written first.
     */
    private val waitingTouches = ArrayDeque<MotionEvent>()
    private var tapEnding = false
    private val afterTap = Runnable {
        tapEnding = false
        suggestionBar.touchedWord = null
        touches.barReleased()
        routeWaiting()
    }

    // With no layout on its way there is nothing to wait for, whatever became of it.
    private fun mustWait() = tapEnding || rebuildPosted || earlyGlide != null || unplaced && isLayoutRequested

    private fun routeWaiting() {
        while (!mustWait()) {
            val next = waitingTouches.removeFirstOrNull() ?: break
            route(next)
            next.recycle()
        }
    }

    private fun waitForClick() {
        tapEnding = true
        mainHandler.post(afterTap)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        (background as? PhotoBackdrop)?.onTouch()
        if (waitingTouches.isEmpty() && !mustWait()) return route(ev)
        waitingTouches.addLast(MotionEvent.obtain(ev))
        routeWaiting()
        return true
    }

    /**
     * Android gives a whole gesture to whoever took its first finger, so a tool touched before the
     * last letter's finger lifted was lost, and a letter over a held tool too. Here each finger
     * goes where it landed.
     */
    private fun route(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (panel.coversKeys) {
            val handled = super.dispatchTouchEvent(ev)
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) waitForClick()
            return handled
        }
        val i = ev.actionIndex
        val landed = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN
        if (action == MotionEvent.ACTION_DOWN) barFinger = -1
        if (landed && !isOnKeys(ev.getX(i), ev.getY(i))) {
            if (barFinger != -1) {
                // One tap at a time there: the first ends, and this one comes after its click.
                sendToBar(ev, MotionEvent.ACTION_UP)
                barFinger = -1
                waitingTouches.addFirst(MotionEvent.obtain(ev))
                return true
            }
            suggestionBar.touchedWord = null
            touches.barTouched()
            barFinger = ev.getPointerId(i)
            return sendToBar(ev, MotionEvent.ACTION_DOWN).also {
                touches.wordTouched = !suggestionBar.touchedWord.isNullOrEmpty()
            }
        }
        if (landed && touches.anyFingerDown) {
            touches.finishPage()
            if (mustWait()) {
                waitingTouches.addFirst(MotionEvent.obtain(ev))
                return true
            }
        }
        if (ev.findPointerIndex(barFinger) == -1) return onTouchEvent(ev)
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_CANCEL) {
            if (ev.pointerCount > 1) onTouchEvent(ev)
            return sendToBar(ev, action)
        }
        if (ev.getPointerId(i) != barFinger) return onTouchEvent(ev)
        return sendToBar(ev, MotionEvent.ACTION_UP).also { barFinger = -1 }
    }

    /** Passes [barFinger] on as if it were the only one down. */
    private fun sendToBar(ev: MotionEvent, action: Int): Boolean {
        val handled = if (ev.pointerCount == 1) super.dispatchTouchEvent(ev) else sendAlone(ev, action)
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) waitForClick()
        return handled
    }

    private fun sendAlone(ev: MotionEvent, action: Int): Boolean {
        val index = ev.findPointerIndex(barFinger)
        ev.getPointerProperties(index, barFingerProperties[0])
        ev.getPointerCoords(index, barFingerCoords[0])
        val alone = MotionEvent.obtain(
            ev.downTime, ev.eventTime, action, 1, barFingerProperties, barFingerCoords, ev.metaState,
            ev.buttonState, ev.xPrecision, ev.yPrecision, ev.deviceId, ev.edgeFlags, ev.source, ev.flags
        )
        return super.dispatchTouchEvent(alone).also { alone.recycle() }
    }

    private fun isOnKeys(x: Float, y: Float): Boolean {
        val words = suggestionBar.view
        if (words != null && words.visibility == VISIBLE && y <= words.bottom) return false
        if (toolbarContainer?.let { y <= it.bottom } == true) return false
        val controls = oneHanded.controls
        return controls == null || !grid.boundsOf(controls).contains(x.toInt(), y.toInt())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (panel.coversKeys) return super.onTouchEvent(event)
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                sharedRow.onKeyDown(event.eventTime)
                touches.down(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
            }
            MotionEvent.ACTION_MOVE -> {
                movedFinger.event = event
                for (finger in 0 until event.pointerCount) {
                    movedFinger.index = finger
                    touches.move(movedFinger)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                touches.up(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
            MotionEvent.ACTION_CANCEL -> cancelActiveTouches()
        }
        return true
    }

    /** A swipe made as Kibo starts, before the words it could be are loaded: it would write nothing. */
    private var earlyGlide: GlideTracker.Stroke? = null
    private val readEarlyGlide = Runnable {
        val stroke = earlyGlide ?: return@Runnable
        earlyGlide = null
        writeGlide(stroke)
        routeWaiting()
    }

    private fun onGlided(stroke: GlideTracker.Stroke) {
        if (KiboDictionaryLoader.firstLoadOver) return writeGlide(stroke)
        earlyGlide = stroke
        // The keys wait behind it, so not for ever: a large imported dictionary may take longer.
        mainHandler.postDelayed(readEarlyGlide, EARLY_GLIDE_MAX_WAIT_MS)
        KiboDictionaryLoader.runAfterLoad { mainHandler.post(readEarlyGlide) }
    }

    private fun writeGlide(stroke: GlideTracker.Stroke) {
        val candidates = GlideTracker.decode(stroke.xs, stroke.ys, stroke.prevWord)
        lastGlideTrace = grid.letters?.let {
            GlideSampleRecorder.Trace(stroke.xs, stroke.ys, it.chars, it.xs, it.ys, height / width.toFloat())
        }
        onGlideCandidates?.invoke(candidates, stroke.initialCharCommitted, stroke.startShift, true)
    }

    /** Keys and glides go to the app, except while searching: then they edit the query. */
    private fun onCommand(action: Int, payload: Int): Boolean {
        search?.let { return it.edit(action, payload) }
        // Moving about or deleting may well be to make room for what the bar offers.
        if (action == KrustBridge.ACTION_COMMIT_CHAR || action == KrustBridge.ACTION_ENTER) suggestionBar.offers.preferWords()
        return sendCommand(action, payload)
    }

    /** Puts what other apps offer for the field in the suggestion bar; none gives it back to the words. */
    fun showInlineOffers(offers: List<View>) {
        suggestionBar.offers.setInline(offers)
        refreshSuggestionRow()
    }

    internal fun offerCopiedText(copied: ClipOffer.Copied?) {
        suggestionBar.offers.offerCopied(copied)
        refreshSuggestionRow()
    }

    /** What this field had in it when its app closed. */
    fun offerLostText(text: String?) {
        if (suggestionBar.offers.offerLost(text)) refreshSuggestionRow()
    }

    /** What there is for selected text: the [marks] for bold and the like if the app reads them, the [letters] of [FancyText] and what to do with its [lines]. */
    fun offerFormatting(marks: Boolean, letters: Boolean, lines: List<TextLines.Action>) {
        if (suggestionBar.offers.offerFormatting(marks, letters, lines)) refreshSuggestionRow()
    }

    /** Another field than the last is being written in. */
    fun startField() {
        suggestionBar.offers.startField()
        refreshSuggestionRow()
    }

    private fun resolveSuggestionAccentColor(): Int =
        if (theme.setsAccent) palette.keyEnterBg else SuggestionSettings.SUGGESTION_ACCENT_COLOR.get(context)

    /** Says once that Kibo stopped writing [held] by itself; [onUndo] puts things back. */
    override fun announceHeld(held: LearnedVocabulary.Held, onUndo: () -> Unit) {
        if (held.swipedAs == null) {
            suggestionBar.notice.announce(R.string.held_notice, held.word, onUndo = onUndo)
        } else {
            suggestionBar.notice.announce(R.string.swapped_notice, held.swipedAs, held.word, onUndo = onUndo)
        }
    }

    override fun removeSuggestion(word: String) =
        updateSuggestions(suggestionBar.candidates.filterNot { it.equals(word, ignoreCase = true) })

    override fun clearLetterTaps() = touches.letterTaps.clear()

    override fun getTapCoordsForWordLength(wordLen: Int): Pair<FloatArray, FloatArray> = touches.letterTaps.ofWord(wordLen)

    /** Shift was pressed with no text selected. True when the bar offers a word for it. */
    var onShiftPressed: (() -> Boolean)? = null
    var onRevertAutoCorrect: ((String) -> Unit)? = null
    var onDismissAutoCorrectRevert: (() -> Unit)? = null

    private fun buildSuggestionStrip() =
        suggestionBar.build(visible = SuggestionSettings.SUGGESTIONS_ENABLED.get(context) && !panel.coversKeys)

    /** Shows the pill that restores [originalWord], beside other readings of it to pick instead. */
    override fun setAutoCorrectRevertCandidate(originalWord: String?, alternatives: List<String>) {
        suggestionBar.revert.set(originalWord, alternatives)
        refreshSuggestionRow()
    }

    override fun updateSuggestions(candidates: List<String>, willAutoReplace: Boolean) {
        suggestionBar.setCandidates(candidates, willAutoReplace)
        refreshSuggestionRow()
    }

    override fun offerStickers(names: List<String>) {
        if (suggestionBar.extras.offerStickers(names)) refreshSuggestionRow()
    }

    override fun offerReminder(reminder: Reminders.Reminder?) {
        if (suggestionBar.extras.offerReminder(reminder)) refreshSuggestionRow()
    }

    /**
     * Decides whether the row shows the words or, sharing it, the tools, then fills the bar. Runs
     * whenever either side's state changes.
     */
    private fun refreshSuggestionRow() {
        val bar = suggestionBar.view ?: return
        val enabled = SuggestionSettings.SUGGESTIONS_ENABLED.get(context) && !panel.coversKeys
        val showWords = if (sharedRow.isBuilt) {
            sharedRow.show(bar, hasWords = enabled && suggestionBar.hasContent)
        } else {
            bar.visibility = if (enabled) VISIBLE else GONE
            enabled
        }
        if (showWords) suggestionBar.render()
    }
}
