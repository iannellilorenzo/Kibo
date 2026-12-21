package com.iannox.kibo

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.SparseIntArray
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.KeySpec.Companion.KEY_EMOJI
import com.iannox.kibo.KeySpec.Companion.KEY_EXIT_NUMPAD_OVERRIDE
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.LearnedVocabulary
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min

class KeyboardView(
    context: Context,
    private val sendCommand: (action: Int, payload: Int) -> Boolean,
    private val onEditorCommand: (EditorCommand) -> Boolean,
    clipboardProvider: () -> List<ClipboardHistory.Entry>,
    onPinClipboard: (Long) -> Unit,
    onDeleteClipboard: (Long) -> Unit,
    onClearClipboard: () -> Unit
) : LinearLayout(context) {

    companion object {
        const val SUGGESTION_STRIP_DP = 38
        // Held this long without drifting, space opens the system keyboard picker instead of typing.
        private const val SPACE_HOLD_MS = 420L
        // Long-press cell that opens the emoji panel instead of typing itself.
        private const val EMOJI_OPENER = "\uD83D\uDE42"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private val baseBottomPad = dp(6)
    private val keyViews = ArrayList<View>(50)
    private val keySpecs = ArrayList<KeySpec>(50)
    private val activePointers = SparseIntArray()
    private val tempRect = Rect()

    private var themeMode = KiboPrefs.THEME_DYNAMIC
    private var palette = KeyboardPalette.resolve(context, themeMode)
    private var keyPreviewEnabled = true

    private var toolbarEnabled = true
    private var toolbarMultiRowEnabled = false
    private var numberRowEnabled = false
    private var symbolsNumberRowEnabled = true
    private var keyHeightDp = KiboPrefs.KEY_HEIGHT_DP.default
    private var splitLandscapeEnabled = true
    private var longPressDelayMs = KiboPrefs.LONG_PRESS_DELAY_MS.default.toLong()
    private var numpadLongPressDelayMs = KiboPrefs.NUMPAD_LONG_PRESS_MS.default.toLong()
    private var charDeleteSpeedMs = KiboPrefs.BACKSPACE_CHAR_SPEED_MS.default.toLong()
    private var backspaceByWord = false
    private var wordDeleteSpeedMs = KiboPrefs.BACKSPACE_WORD_SPEED_MS.default.toLong()

    private var customSym1Chars = CustomLayouts.DEFAULT_SYM1_CHARS
    private var customSym2Chars = CustomLayouts.DEFAULT_SYM2_CHARS

    private var extraBottomPadPx = 0
    // Pixel phones ship Google Sans Text as a system font family, as Gboard uses; elsewhere
    // the lookup falls back to the default sans-serif.
    private val keyFont = Typeface.create("google-sans-text", Typeface.NORMAL)
    private val letterTypeface = Typeface.create(keyFont, 500, false)
    private val altKeys = AltKeysPopup(this, letterTypeface) { palette }
    private val labelTypeface = Typeface.create(keyFont, 600, false)
    private val keys = KeyViews(context, letterTypeface, labelTypeface, { palette }, ::cornerChar)
    private val keyPreview = KeyPreviewPopup(this, letterTypeface)
    private val feedback = KeyFeedback(this)
    private var swipeUpEnabled = true
    private var swipeUpPreviewEnabled = true
    private var swipeUpChoices: Map<Char, Char> = emptyMap()
    private var animationsEnabled = true
    private var toolbarInSuggestionRow = false
    private val swipeUp = SwipeUpTracker()
    // The letter layout's top row: a key's digit alternate follows its place there (AZERTY's a gets 1).
    private var letterTopRow = ""
    private var oneHandedEnabled = false
    private var oneHandedRight = true
    private var oneHandedWidthPct = 82
    private var oneHandedControls: View? = null
    private var rowHeightScales = FloatArray(KiboPrefs.ROW_HEIGHT_PCT.size) { 1f }

    private var lastAppliedEffectiveHeightDp = KiboPrefs.KEY_HEIGHT_DP.default
    private val tooltip = KeyboardTooltip(this) { palette }
    private var panel = Panel.NONE
    private val panelHost = object : PanelHost {
        override val view: View get() = this@KeyboardView
        override val palette: KeyboardPalette get() = this@KeyboardView.palette
        override val tooltip: KeyboardTooltip get() = this@KeyboardView.tooltip
        override val keyFont: Typeface get() = this@KeyboardView.keyFont
        override val labelFont: Typeface get() = labelTypeface
        override val keyCornerRadiusPx: Float get() = keys.cornerRadiusPx
        override fun keyBackground(style: Int) = keys.background(style)
        override fun haptic(constant: Int) = triggerHaptic(constant)
        override fun switchTo(panel: Panel) = switchPanel(panel)
        override fun perform(command: EditorCommand) = onEditorCommand(command)
        override fun pressBackspace() {
            if (onCommand(KrustBridge.ACTION_BACKSPACE, 0)) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            startBackspaceRepeat()
        }
        override fun releaseBackspace() = stopBackspaceRepeat()
    }
    private val clipboardPanel = ClipboardPanel(
        panelHost, clipboardProvider, onPinClipboard, onDeleteClipboard, onClearClipboard
    )
    private val emojiPanel = EmojiPanel(panelHost)
    private val toolbar = KeyboardToolbar(panelHost, ::isToolActive, ::runTool)
    private val sharedRow = SharedRow(
        panelHost, toolbar, refresh = ::refreshSuggestionRow, openSettings = { openSettings(R.string.page_toolbar) }
    )

    private var emojiKeyPlacement = KiboPrefs.EMOJI_KEY_COMMA
    private var fieldKind = FieldKind.TEXT
    private var numpadOverrideActive = false
    private var pendingHitboxSyncAfterRelease = false

    private var toolbarContainer: View? = null

    var onSuggestionPicked: ((String) -> Unit)? = null

    /** A suggestion the user long-pressed and then confirmed removing. */
    var onRemoveSuggestion: ((String) -> Unit)? = null
    var onUndoRemoveSuggestion: ((String) -> Unit)? = null

    var onGlideCandidates: ((candidates: List<String>, initialCharCommitted: Boolean, shiftState: Int, isFinal: Boolean) -> Unit)? = null
    /** Returns the word before the cursor, ignoring the letter committed by the glide's touch-down. */
    var glideContextProvider: ((initialCharCommitted: Boolean) -> String)? = null

    var onSpaceLongPress: (() -> Unit)? = null
    private val spaceHold = PointerHold(mainHandler) {
        cancelActiveTouches()
        triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
        onSpaceLongPress?.invoke()
    }

    private var glideTypingEnabled = true
    private val glide = GlideTracker(this) { words, initialCharCommitted, startShift ->
        onGlideCandidates?.invoke(words, initialCharCommitted, startShift, false)
    }
    private var keyGeometry: Triple<String, FloatArray, FloatArray>? = null
    /** The last finished swipe as the decoder saw it, for [GlideSampleRecorder]. */
    var lastGlideTrace: GlideSampleRecorder.Trace? = null
        private set

    private val suggestionBar = SuggestionBar(context, object : SuggestionBarHost {
        override val palette: KeyboardPalette get() = this@KeyboardView.palette
        override val keyFont: Typeface get() = this@KeyboardView.keyFont
        override val boldFont: Typeface get() = labelTypeface
        override val accentColor: Int get() = resolveSuggestionAccentColor()
        override val animationsEnabled: Boolean get() = this@KeyboardView.animationsEnabled
        override val canRemoveWords: Boolean get() = onRemoveSuggestion != null
        override fun haptic(constant: Int) = triggerHaptic(constant)
        override fun pick(word: String) { onSuggestionPicked?.invoke(word) }
        override fun remove(word: String) { onRemoveSuggestion?.invoke(word) }
        override fun undoRemove(word: String) { onUndoRemoveSuggestion?.invoke(word) }
        override fun revertAutoCorrect(word: String) { onRevertAutoCorrect?.invoke(word) }
        override fun dismissAutoCorrect() { onDismissAutoCorrectRevert?.invoke() }
        override fun refresh() = refreshSuggestionRow()
    })

    private var backspaceHeld = false
    private var backspaceTicks = 0
    private val backspaceRepeater = object : Runnable {
        override fun run() {
            if (!backspaceHeld) return
            backspaceTicks++
            val useWordDelete = backspaceByWord && backspaceTicks > 20
            val executed = if (useWordDelete) {
                onCommand(KrustBridge.ACTION_DELETE_WORD, 0)
            } else {
                onCommand(KrustBridge.ACTION_BACKSPACE, 0)
            }
            if (executed) {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            val nextDelay = if (useWordDelete) wordDeleteSpeedMs else charDeleteSpeedMs
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    private var pendingLongPressKeyIdx = -1
    private var pendingLongPressPointerId = -1

    private val longPressTrigger = Runnable {
        val keyIdx = pendingLongPressKeyIdx
        val pointerId = pendingLongPressPointerId
        if (keyIdx in keySpecs.indices && pointerId != -1) {
            showAltPopup(keyIdx, pointerId)
        }
    }

    // Holding ?123 opens the numpad; a quick tap still goes to symbols, on release.
    private val symbolsHold = PointerHold(mainHandler, ::openNumpad)

    private fun openNumpad() {
        keyPreview.dismiss()
        cancelLongPressTimer()
        stopBackspaceRepeat()
        numpadOverrideActive = true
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
        val hadOverride = numpadOverrideActive
        numpadOverrideActive = false
        val panelClosed = setPanel(Panel.NONE)
        symbolsHold.cancel()
        if (hadOverride || panelClosed) {
            renderLayout()
        }
    }

    /** Every panel change goes through here, so leaving a panel always cleans up after it. */
    private fun setPanel(target: Panel): Boolean {
        if (target == panel) return false
        if (panel == Panel.CLIPBOARD) clipboardPanel.onClosed()
        emojiPanel.dismissVariants()
        panel = target
        return true
    }

    private fun switchPanel(target: Panel) {
        // Posted: rebuilding inside a child's click would remove that child mid-dispatch.
        if (setPanel(target)) mainHandler.post { renderLayout() }
    }

    /** A tap on a panel's key or toolbar button opens it, or closes it when it is already open. */
    private fun togglePanel(target: Panel) {
        triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
        switchPanel(if (panel == target) Panel.NONE else target)
    }

    /** Addresses get their own keys: "/" or "@" by the space bar, domains on the period. */
    fun setFieldKind(kind: FieldKind) {
        fieldKind = kind
    }

    fun reloadPreferences() {
        themeMode = KiboPrefs.THEME_MODE.get(context)
        palette = KeyboardPalette.resolve(context, themeMode)
        keyPreviewEnabled = KiboPrefs.KEY_PREVIEW.get(context)
        swipeUpEnabled = KiboPrefs.SWIPE_UP_ALTERNATE.get(context)
        swipeUpPreviewEnabled = KiboPrefs.SWIPE_UP_PREVIEW.get(context)
        swipeUpChoices = KiboPrefs.getSwipeUpChoices(context)
        animationsEnabled = KiboPrefs.ANIMATIONS.get(context)
        oneHandedEnabled = KiboPrefs.ONE_HANDED.get(context)
        oneHandedRight = KiboPrefs.ONE_HANDED_RIGHT.get(context)
        oneHandedWidthPct = KiboPrefs.ONE_HANDED_WIDTH_PCT.get(context)

        toolbarEnabled = KiboPrefs.TOOLBAR_ENABLED.get(context)
        toolbarMultiRowEnabled = KiboPrefs.TOOLBAR_MULTI_ROW.get(context)
        toolbarInSuggestionRow = KiboPrefs.TOOLBAR_SHARED_ROW.get(context)
        emojiKeyPlacement = KiboPrefs.EMOJI_KEY_PLACEMENT.get(context)

        numberRowEnabled = KiboPrefs.NUMBER_ROW.get(context)
        symbolsNumberRowEnabled = KiboPrefs.SYMBOLS_NUMBER_ROW.get(context)
        keyHeightDp = KiboPrefs.KEY_HEIGHT_DP.get(context)
        splitLandscapeEnabled = KiboPrefs.SPLIT_LANDSCAPE.get(context)
        longPressDelayMs = KiboPrefs.LONG_PRESS_DELAY_MS.get(context).toLong()
        numpadLongPressDelayMs = KiboPrefs.NUMPAD_LONG_PRESS_MS.get(context).toLong()
        charDeleteSpeedMs = KiboPrefs.BACKSPACE_CHAR_SPEED_MS.get(context).toLong()
        backspaceByWord = KiboPrefs.BACKSPACE_BY_WORD.get(context)
        wordDeleteSpeedMs = KiboPrefs.BACKSPACE_WORD_SPEED_MS.get(context).toLong()

        customSym1Chars = CustomLayouts.sym1Chars(context)
        customSym2Chars = CustomLayouts.sym2Chars(context)

        keys.reloadPreferences()
        feedback.reloadPreferences()
        toolbar.reloadPreferences()
        sharedRow.reloadPreferences()
        extraBottomPadPx = dp(KiboPrefs.KEYBOARD_BOTTOM_PAD_DP.get(context))
        glide.trailWidthScale = KiboPrefs.GLIDE_TRAIL_WIDTH_PCT.get(context) / 100f
        rowHeightScales = FloatArray(KiboPrefs.ROW_HEIGHT_PCT.size) { KiboPrefs.ROW_HEIGHT_PCT[it].get(context) / 100f }

        setBackgroundColor(palette.background)
        keyPreview.setPalette(palette)

        glideTypingEnabled = KiboPrefs.GLIDE_TYPING_ENABLED.get(context)
        glide.trailEnabled = KiboPrefs.GLIDE_TRAIL_ENABLED.get(context)
        glide.trailStyle = KiboPrefs.GLIDE_TRAIL_STYLE.get(context)
        glide.trailColor = if (themeMode == KiboPrefs.THEME_DYNAMIC) {
            palette.keyEnterBg
        } else {
            KiboPrefs.GLIDE_TRAIL_COLOR.get(context)
        }
    }

    fun setSelectionModeVisual(active: Boolean) {
        toolbar.selecting = active
    }

    private fun triggerHaptic(constant: Int) = feedback.haptic(constant)

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        glide.draw(canvas)
    }

    fun cancelActiveTouches() {
        keyPreview.dismiss()
        altKeys.dismiss()
        cancelLongPressTimer()
        symbolsHold.cancel()
        spaceHold.cancel()
        glide.cancel()
        swipeUp.disarm()
        stopBackspaceRepeat()
        toolbar.stopRepeat()
        KrustBridge.onPointerCancel()
        for (i in 0 until activePointers.size()) {
            val keyIdx = activePointers.valueAt(i)
            if (keyIdx in keyViews.indices) keyViews[keyIdx].isPressed = false
        }
        activePointers.clear()
        if (pendingHitboxSyncAfterRelease) {
            pendingHitboxSyncAfterRelease = false
            syncHitboxesToRust()
        }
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

    private fun currentWindowBoundsPx(): Rect {
        val bounds = windowManager?.currentWindowMetrics?.bounds
        if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
            return bounds
        }
        val dm = resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    private fun applyBottomSystemInset(insets: WindowInsets?) {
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
        panel == Panel.EMOJI_SEARCH -> R.string.search_emoji
        layoutMode == KrustBridge.LAYOUT_SYMBOLS -> R.string.symbols
        layoutMode == KrustBridge.LAYOUT_SYMBOLS_ALT -> R.string.more_symbols
        layoutMode == KrustBridge.LAYOUT_NUMPAD -> R.string.numpad
        else -> R.string.letters
    }

    private fun accessibilityOf(key: View, code: Int) = KeyAccessibility(
        press = { tapKey(key) },
        choices = {
            altKeysFor(code).map { text ->
                KeyAccessibility.Choice(if (text == EMOJI_OPENER) context.getString(R.string.emoji) else text) { writeAltChar(text) }
            }
        },
        hold = when (code) {
            ' '.code -> KeyAccessibility.Hold(R.string.change_keyboard) { onSpaceLongPress?.invoke() }
            KrustBridge.KEY_SHIFT -> KeyAccessibility.Hold(R.string.lock_shift) { lockShift(key) }
            KrustBridge.KEY_TO_SYMBOLS -> KeyAccessibility.Hold(R.string.numpad, ::openNumpad)
            KrustBridge.KEY_BACKSPACE -> KeyAccessibility.Hold(R.string.delete_word) { onCommand(KrustBridge.ACTION_DELETE_WORD, 0) }
            else -> null
        }
    )

    /** Two quick taps lock Shift, after one more where a capital was already due: too fast to ask of a screen reader. */
    private fun lockShift(key: View) = repeat(3) {
        if (KrustBridge.getShiftState() != KrustBridge.SHIFT_CAPS) tapKey(key)
    }

    /** Presses a key as a finger would, so it goes through everything a touch does. */
    private fun tapKey(key: View) {
        val bounds = boundsOf(key)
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
        cancelActiveTouches()
        clipboardPanel.detach()
        keyViews.clear()
        keySpecs.clear()
        toolbarContainer = null
        toolbar.detach()
        sharedRow.detach()
        oneHandedControls = null
        removeAllViews()

        val bounds = currentWindowBoundsPx()
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val windowWidthDp = bounds.width() / density
        val windowHeightDp = bounds.height() / density
        val effectiveContentWidthDp = windowWidthDp

        val rustLayoutMode = KrustBridge.getLayoutMode()
        val effectiveLayoutMode = if (numpadOverrideActive) KrustBridge.LAYOUT_NUMPAD else rustLayoutMode
        accessibilityPaneTitle = context.getString(nameOfLayout(effectiveLayoutMode))
        val shiftState = KrustBridge.getShiftState()
        val isLandscape = windowWidthDp > windowHeightDp
        val isSplit = splitLandscapeEnabled && isLandscape && windowWidthDp >= 560f

        val splitGapWeight = if (isSplit) {
            ((windowWidthDp - 480f) / 140f).coerceIn(1.3f, 3.2f)
        } else {
            0f
        }

        val rows = buildRows(effectiveLayoutMode, shiftState, splitGapWeight)
        val rowCount = rows.size.coerceAtLeast(1)

        val showToolbar = toolbarEnabled && toolbar.tools.isNotEmpty()
        val singleToolbarRowDp = if (isLandscape) 30 else 34
        val minToolSlotDp = if (effectiveContentWidthDp < 360f) 40f else 44f
        val maxColsPerRow = ((effectiveContentWidthDp - 8f) / minToolSlotDp).toInt().coerceAtLeast(4)
        // An emoji search takes the shared row whole, so the keyboard keeps its height while searching.
        val shareRow = showToolbar && toolbarInSuggestionRow && KiboPrefs.SUGGESTIONS_ENABLED.get(context)
        val toolbarRowCount = if (!showToolbar || shareRow) {
            0
        } else if (toolbarMultiRowEnabled) {
            ceil(toolbar.tools.size.toDouble() / maxColsPerRow).toInt().coerceAtLeast(1)
        } else {
            1
        }
        val totalToolbarHeightDp = toolbarRowCount * singleToolbarRowDp

        val maxKeyboardRatio = if (isLandscape) 0.58f else 0.52f
        val availableKeysHeightDp = (windowHeightDp * maxKeyboardRatio - totalToolbarHeightDp).coerceAtLeast(124f)
        // Rows are scaled bottom-up, so the space row keeps its setting on every layout page.
        val rowScales = FloatArray(rows.size) { i -> rowHeightScales.getOrElse(rows.size - 1 - i) { 1f } }
        val maxSafeRowHeightDp = (availableKeysHeightDp / rowScales.sum().coerceAtLeast(1f)).toInt().coerceAtLeast(31)
        val desiredHeightDp = if (isLandscape) (keyHeightDp * 0.85f).toInt().coerceAtLeast(34) else keyHeightDp
        val effectiveHeightDp = min(desiredHeightDp, maxSafeRowHeightDp)
        lastAppliedEffectiveHeightDp = effectiveHeightDp

        if (panel == Panel.EMOJI_SEARCH) {
            val strip = emojiPanel.buildSearchStrip(if (shareRow) SUGGESTION_STRIP_DP else 44)
            // With no toolbar below it, only this keeps the strip's taps from being read as keys.
            toolbarContainer = strip
            addView(strip)
        } else if (shareRow) {
            val tools = toolbar.buildStrip(dp(SUGGESTION_STRIP_DP), effectiveContentWidthDp)
            val row = sharedRow.build(buildSuggestionStrip(), tools)
            toolbarContainer = row
            addView(row)
            refreshSuggestionRow()
        } else if (KiboPrefs.SUGGESTIONS_ENABLED.get(context)) {
            addView(buildSuggestionStrip())
            refreshSuggestionRow()
        }

        if (showToolbar && !shareRow) {
            val tbView = if (toolbarMultiRowEnabled) {
                toolbar.buildRows(dp(singleToolbarRowDp), toolbarRowCount)
            } else {
                toolbar.buildStrip(dp(singleToolbarRowDp), effectiveContentWidthDp)
            }
            toolbarContainer = tbView
            addView(tbView)
        }

        val rowHeights = IntArray(rows.size) { dp(Math.round(effectiveHeightDp * rowScales[it])) }

        if (panel == Panel.CLIPBOARD) {
            addView(clipboardPanel.build(rowHeights.sum()))
            return
        }
        if (panel == Panel.EMOJI) {
            // Takes the hidden suggestion bar's height too, so the keyboard keeps its size.
            val stripPx = if (KiboPrefs.SUGGESTIONS_ENABLED.get(context) && !shareRow) dp(SUGGESTION_STRIP_DP) else 0
            addView(emojiPanel.build(rowHeights.sum() + stripPx))
            return
        }

        // A split keyboard already puts the keys under both thumbs, so it takes precedence.
        val keysParent = if (oneHandedEnabled && !isSplit) buildOneHandedFrame() else this
        val lang = KiboPrefs.getActiveLanguage(context)
        for ((rowIdx, row) in rows.withIndex()) {
            val rowLayout = LinearLayout(context).apply {
                orientation = HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, rowHeights[rowIdx])
            }

            for (spec in row) {
                if (spec.isSpacer) {
                    val spacer = View(context).apply {
                        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight)
                    }
                    rowLayout.addView(spacer)
                    continue
                }

                val key = keys.build(spec, effectiveHeightDp, effectiveLayoutMode, shiftState, lang)
                key.accessibilityDelegate = accessibilityOf(key, spec.code)
                keyViews.add(key)
                keySpecs.add(spec)
                rowLayout.addView(key)
            }
            keysParent.addView(rowLayout)
        }
    }

    private fun isToolActive(action: ToolAction): Boolean = when (action) {
        KeyboardTool.CLIPBOARD -> panel == Panel.CLIPBOARD
        KeyboardTool.EMOJI -> panel == Panel.EMOJI
        KeyboardTool.ONE_HANDED -> oneHandedEnabled
        else -> false
    }

    private fun runTool(action: ToolAction) {
        when (action) {
            KeyboardTool.EMOJI -> togglePanel(Panel.EMOJI)
            KeyboardTool.CLIPBOARD -> togglePanel(Panel.CLIPBOARD)
            KeyboardTool.ONE_HANDED -> {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                setOneHanded(!oneHandedEnabled)
            }
            KeyboardTool.SETTINGS -> {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                openSettings()
            }
            is EditorTool -> if (onEditorCommand(action)) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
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

    fun updateShiftVisuals() {
        val shiftState = KrustBridge.getShiftState()
        val lang = KiboPrefs.getActiveLanguage(context)
        for (i in keySpecs.indices) keys.updateShift(keyViews[i], keySpecs[i], shiftState, lang)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (activePointers.size() == 0) {
            syncHitboxesToRust()
        } else {
            pendingHitboxSyncAfterRelease = true
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (panel.coversKeys) return false
        val sb = suggestionBar.view
        if (sb != null && sb.visibility == VISIBLE && ev.y <= sb.bottom) {
            return false
        }
        val tb = toolbarContainer
        if (tb != null && ev.y <= tb.bottom) {
            return false
        }
        val controls = oneHandedControls
        return controls == null || !boundsOf(controls).contains(ev.x.toInt(), ev.y.toInt())
    }

    /** Where [view], anywhere below this one, sits in its coordinates. Good until the next call. */
    private fun boundsOf(view: View): Rect {
        tempRect.set(0, 0, view.width, view.height)
        offsetDescendantRectToMyCoords(view, tempRect)
        return tempRect
    }

    private fun findKeyIndexAt(x: Float, y: Float): Int {
        val ix = x.toInt()
        val iy = y.toInt()
        for (i in keyViews.indices) {
            if (boundsOf(keyViews[i]).contains(ix, iy)) return i
        }
        var bestIdx = -1
        var bestDist = dp(24).toFloat()
        for (i in keyViews.indices) {
            val key = boundsOf(keyViews[i])
            val dx = when {
                x < key.left -> key.left - x
                x > key.right -> x - key.right
                else -> 0f
            }
            val dy = when {
                y < key.top -> key.top - y
                y > key.bottom -> y - key.bottom
                else -> 0f
            }
            val dist = hypot(dx, dy)
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
        return bestIdx
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (panel.coversKeys) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                sharedRow.onKeyDown(event.eventTime)
                // A finger landing while another holds a long-press popup releases that one first,
                // as LatinIME does: rolling onto the next key still writes the accent picked.
                if (altKeys.isShowing) {
                    commitSelectedAltChar()
                }
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                val localKeyIdx = findKeyIndexAt(x, y)
                val localCode = if (localKeyIdx in keySpecs.indices) keySpecs[localKeyIdx].code else 0

                // Defer ?123 switch so quick tap -> Symbols and hold -> Numpad
                if (localCode == KrustBridge.KEY_TO_SYMBOLS && !numpadOverrideActive &&
                    KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_LETTERS
                ) {
                    activePointers.put(pointerId, localKeyIdx)
                    pressKeyVisual(localKeyIdx, x, y, emitHaptic = true)
                    keyPreview.dismiss()
                    symbolsHold.start(pointerId, x, y, numpadLongPressDelayMs, dp(48).toFloat())
                    return true
                }

                val shiftBeforeDown = KrustBridge.getShiftState()
                val packed = KrustBridge.onPointerDown(pointerId, x, y, event.eventTime)
                val rustKeyIdx = ((packed ushr 48) and 0xFFL).toInt()
                val keyIdx = if (rustKeyIdx in keyViews.indices) rustKeyIdx else localKeyIdx
                val action = ((packed ushr 32) and 0xFFL).toInt()
                val flushChar = ((packed ushr 42) and 1L) == 1L

                if (keyIdx in keyViews.indices) {
                    activePointers.put(pointerId, keyIdx)
                    val code = keySpecs[keyIdx].code

                    // Apostrophes are taps of the word too ("l'ho"), so taps and letters stay aligned.
                    if (code > 0 && KeyboardLayouts.isLetterKey(code.toChar()) && width > 0 && height > 0) {
                        recentTapXs.add((x / width.toFloat()).coerceIn(0f, 1f))
                        recentTapYs.add((y / height.toFloat()).coerceIn(0f, 1f))
                    } else if (code == KrustBridge.KEY_BACKSPACE) {
                        popLastLetterTap()
                    } else if (code == KrustBridge.KEY_ENTER) {
                        clearLetterTaps()
                    }

                    val deferHaptic = code == KrustBridge.KEY_BACKSPACE && action == KrustBridge.ACTION_BACKSPACE
                    pressKeyVisual(keyIdx, x, y, emitHaptic = !deferHaptic)
                    when {
                        code == KrustBridge.KEY_BACKSPACE -> {
                            startBackspaceRepeat()
                        }
                        code > 0 && code != ' '.code -> {
                            showKeyPreview(keyIdx)
                            scheduleLongPress(keyIdx, pointerId, longPressDelayMs)
                        }
                        else -> {
                            keyPreview.dismiss()
                        }
                    }
                }
                dispatchPackedCommand(packed)

                if (keyIdx in keySpecs.indices &&
                    keySpecs[keyIdx].code == ' '.code &&
                    activePointers.size() == 1
                ) {
                    spaceHold.start(pointerId, x, y, SPACE_HOLD_MS, dp(10).toFloat())
                }

                val onLetter = !numpadOverrideActive &&
                    KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_LETTERS &&
                    keyIdx in keySpecs.indices &&
                    keySpecs[keyIdx].code > 0 &&
                    keySpecs[keyIdx].code.toChar().isLetter()
                if (swipeUpEnabled && onLetter && activePointers.size() == 1) {
                    swipeUp.arm(pointerId, keyIdx, x, y, event.eventTime)
                    // A finger held still sends no moves, so the preview could outlive the flick window.
                    mainHandler.removeCallbacks(swipeUpPreviewExpiry)
                    if (swipeUpPreviewEnabled) mainHandler.postDelayed(swipeUpPreviewExpiry, SwipeUpTracker.MAX_MS)
                } else {
                    swipeUp.disarm()
                    // With key previews on, this finger's key already took the popup over.
                    if (swipeUp.previewShown && !keyPreviewEnabled) keyPreview.dismiss()
                    swipeUp.previewShown = false
                }

                // Arm glide tracking when a single finger touches down on a letter key in letters layout
                if (glideTypingEnabled &&
                    onLetter &&
                    panel != Panel.EMOJI_SEARCH &&
                    activePointers.size() == 1 &&
                    width > 0 &&
                    height > 0
                ) {
                    val initialCharCommitted = action == KrustBridge.ACTION_COMMIT_CHAR || flushChar
                    glide.arm(pointerId, x, y, initialCharCommitted, shiftBeforeDown)
                } else if (activePointers.size() > 1) {
                    // Multi-touch fast chord typing cancels single-finger glide
                    glide.cancel()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    spaceHold.move(pointerId, x, y)

                    if (pointerId == swipeUp.pointerId) {
                        for (h in 0 until event.historySize) swipeUp.track(event.getHistoricalX(i, h))
                        swipeUp.track(x)
                        if (swipeUpPreviewEnabled) previewSwipeUp(x, y, event.eventTime)
                    }

                    if (pointerId == symbolsHold.pointerId) {
                        symbolsHold.move(pointerId, x, y)
                        continue
                    }

                    if (pointerId == glide.pointerId && !altKeys.isShowing && width > 0 && height > 0) {
                        if (glide.passedSlop(x, y, dp(20).toFloat())) {
                            popLastLetterTap()
                            keyPreview.dismiss()
                            cancelLongPressTimer()
                            val startIdx = activePointers.get(pointerId, -1)
                            if (startIdx in keyViews.indices) {
                                keyViews[startIdx].isPressed = false
                            }
                            glide.start(glideContextProvider?.invoke(glide.initialCharCommitted).orEmpty())
                        }
                        if (glide.isActive) glide.addSamples(event, i)
                        continue
                    }

                    if (altKeys.isShowing && pointerId == altKeys.pointerId) {
                        if (altKeys.select(x, y)) triggerHaptic(HapticFeedbackConstants.CLOCK_TICK)
                    } else {
                        val packed = KrustBridge.onPointerMove(pointerId, x, y)
                        dispatchPackedCommand(packed)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val keyIdx = activePointers.get(pointerId, -1)
                if (pointerId == pendingLongPressPointerId) {
                    cancelLongPressTimer()
                }
                keyPreview.dismiss()
                if (altKeys.isShowing && pointerId == altKeys.pointerId) {
                    commitSelectedAltChar()
                }

                spaceHold.release(pointerId)
                val releasedCode = if (keyIdx in keySpecs.indices) keySpecs[keyIdx].code else 0
                releasePointer(pointerId)

                val swipedUp = if (pointerId == swipeUp.pointerId) {
                    swipeUp.disarm()
                    swipeUpChar(event.getX(idx), event.getY(idx), event.eventTime)
                } else null
                if (swipedUp != null) {
                    if (pointerId == glide.pointerId) {
                        // The glide took back the tap its first key recorded; the flicked character is that tap.
                        if (glide.isActive && width > 0 && height > 0) {
                            recentTapXs.add((swipeUp.downX / width).coerceIn(0f, 1f))
                            recentTapYs.add((swipeUp.downY / height).coerceIn(0f, 1f))
                        }
                        glide.cancel()
                    }
                    // Drop the letter still pending in the engine, then release the finger there.
                    KrustBridge.onLongPressActivated(pointerId)
                    KrustBridge.onPointerUp(pointerId)
                    dispatchPackedCommand(KrustBridge.onDirectChar(swipedUp.code))
                    return true
                }

                val stroke = if (pointerId == glide.pointerId) glide.finish() else null
                if (stroke != null) {
                    KrustBridge.onPointerUp(pointerId)
                    updateShiftVisuals()
                    val candidates = GlideTracker.decode(stroke.xs, stroke.ys, stroke.prevWord)
                    lastGlideTrace = keyGeometry?.let { (chars, kxs, kys) ->
                        GlideSampleRecorder.Trace(stroke.xs, stroke.ys, chars, kxs, kys, height / width.toFloat())
                    }
                    onGlideCandidates?.invoke(candidates, stroke.initialCharCommitted, stroke.startShift, true)
                    return true
                }

                // Quick tap on ?123 -> switch Rust engine to Symbols layout cleanly
                if (releasedCode == KrustBridge.KEY_TO_SYMBOLS && !numpadOverrideActive &&
                    KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_LETTERS
                ) {
                    symbolsHold.cancel()
                    if (keyIdx in keyViews.indices) {
                        val key = boundsOf(keyViews[keyIdx])
                        val cx = key.exactCenterX()
                        val cy = key.exactCenterY()
                        val downPacked = KrustBridge.onPointerDown(pointerId, cx, cy, event.eventTime)
                        dispatchPackedCommand(downPacked)
                        val upPacked = KrustBridge.onPointerUp(pointerId)
                        dispatchPackedCommand(upPacked)
                    }
                    return true
                }

                val packed = KrustBridge.onPointerUp(pointerId)
                if (releasedCode == KEY_EXIT_NUMPAD_OVERRIDE) {
                    numpadOverrideActive = false
                    mainHandler.post { renderLayout() }
                } else if (releasedCode == KEY_EMOJI) {
                    togglePanel(Panel.EMOJI)
                } else {
                    if (releasedCode == KrustBridge.KEY_TO_LETTERS) {
                        numpadOverrideActive = false
                    }
                    dispatchPackedCommand(packed)
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelActiveTouches()
        }
        return true
    }

    private fun dispatchPackedCommand(packed: Long) {
        val refreshShift = ((packed ushr 43) and 1L) == 1L
        val flushChar = ((packed ushr 42) and 1L) == 1L
        val cancelLp = ((packed ushr 41) and 1L) == 1L
        val refreshUi = ((packed ushr 40) and 1L) == 1L
        val action = ((packed ushr 32) and 0xFFL).toInt()
        val payload = (packed and 0xFFFFFFFFL).toInt()

        if (cancelLp) {
            keyPreview.dismiss()
            cancelLongPressTimer()
            stopBackspaceRepeat()
        }
        if (flushChar && payload > 0) {
            onCommand(KrustBridge.ACTION_COMMIT_CHAR, payload)
        }
        if (action != KrustBridge.ACTION_NONE) {
            val executed = onCommand(action, payload)
            if (executed) {
                when (action) {
                    KrustBridge.ACTION_BACKSPACE -> triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    KrustBridge.ACTION_MOVE_CURSOR,
                    KrustBridge.ACTION_DELETE_WORD -> triggerHaptic(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
        if (refreshUi) {
            renderLayout()
        } else if (refreshShift) {
            updateShiftVisuals()
        }
    }

    /** [label] stands in for the key's own, and shows even with key previews off. */
    private fun showKeyPreview(keyIdx: Int, label: CharSequence? = null) {
        if ((!keyPreviewEnabled && label == null) || altKeys.isShowing || !isAttachedToWindow) return
        val spec = keySpecs.getOrNull(keyIdx) ?: return
        if (spec.code <= 0 || spec.code == ' '.code || spec.label.isEmpty()) return

        val key = keyViews[keyIdx]
        keyPreview.show(label ?: (key as? TextView)?.text ?: spec.label, boundsOf(key))
    }

    private fun scheduleLongPress(keyIdx: Int, pointerId: Int, delayMs: Long) {
        cancelLongPressTimer()
        pendingLongPressKeyIdx = keyIdx
        pendingLongPressPointerId = pointerId
        mainHandler.postDelayed(longPressTrigger, delayMs)
    }

    private fun cancelLongPressTimer() {
        pendingLongPressKeyIdx = -1
        pendingLongPressPointerId = -1
        mainHandler.removeCallbacks(longPressTrigger)
    }

    /** What a long press on [code] offers: accents, domain endings in addresses, or symbols. */
    private fun altKeysFor(code: Int): List<String> {
        val lang = KiboPrefs.getActiveLanguage(context)
        val upper = KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_LETTERS &&
            KrustBridge.getShiftState() > KrustBridge.SHIFT_OFF
        KeyboardLayouts.letterAlternates(code, lang, upper, letterTopRow)?.let { return it.map(Char::toString) }
        if (code == '.'.code) KeyboardLayouts.periodAlternates(fieldKind, lang)?.let { return it }
        val symbols = KrustBridge.getAlternates(code).map(Char::toString)
        return if (code == ','.code && emojiKeyPlacement == KiboPrefs.EMOJI_KEY_COMMA) listOf(EMOJI_OPENER) + symbols else symbols
    }

    // Shown only while lifting the finger would type it: drifting aside or taking too long takes it back.
    private fun previewSwipeUp(x: Float, y: Float, time: Long) {
        val ch = swipeUpChar(x, y, time)
        if (ch != null) {
            if (!swipeUp.previewShown || !keyPreview.isShowing) showKeyPreview(swipeUp.keyIdx, ch.toString())
            swipeUp.previewShown = true
        } else {
            retractSwipeUpPreview()
        }
    }

    private val swipeUpPreviewExpiry = Runnable { if (swipeUp.pointerId != -1) retractSwipeUpPreview() }

    private fun retractSwipeUpPreview() {
        if (!swipeUp.previewShown) return
        swipeUp.previewShown = false
        if (glide.isActive || !keyPreviewEnabled) keyPreview.dismiss() else showKeyPreview(swipeUp.keyIdx)
    }

    /** The corner character lifting the swiping finger at ([x], [y]) would type, if any. */
    private fun swipeUpChar(x: Float, y: Float, time: Long): Char? {
        val key = keyViews.getOrNull(swipeUp.keyIdx) ?: return null
        if (!swipeUp.completesAt(x, y, time, key.width, key.height)) return null
        val upper = KrustBridge.getShiftState() > KrustBridge.SHIFT_OFF
        return cornerChar(keySpecs[swipeUp.keyIdx].code, KiboPrefs.getActiveLanguage(context), upper)
    }

    private fun cornerChar(code: Int, lang: String, upper: Boolean): Char? =
        KeyboardLayouts.letterHint(code, lang, upper, letterTopRow, swipeUpChoices[code.toChar().lowercaseChar()])

    private fun showAltPopup(keyIdx: Int, pointerId: Int) {
        val alts = altKeysFor(keySpecs[keyIdx].code)
        if (alts.isEmpty()) return
        if (pointerId == swipeUp.pointerId) swipeUp.disarm()

        keyPreview.dismiss()
        KrustBridge.onLongPressActivated(pointerId)
        triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
        altKeys.show(pointerId, alts, boundsOf(keyViews[keyIdx]), lastAppliedEffectiveHeightDp)
    }

    private fun commitSelectedAltChar() {
        altKeys.takeSelection()?.let(::writeAltChar)
    }

    private fun writeAltChar(chosen: String) {
        when {
            chosen == EMOJI_OPENER -> togglePanel(Panel.EMOJI)
            chosen.codePointCount(0, chosen.length) == 1 ->
                dispatchPackedCommand(KrustBridge.onDirectChar(chosen.codePointAt(0)))
            else -> onEditorCommand(CommitText(chosen))
        }
    }

    /** Keys and glides go to the app, except while searching emoji: then they edit the query. */
    private fun onCommand(action: Int, payload: Int): Boolean =
        if (panel == Panel.EMOJI_SEARCH) emojiPanel.editQuery(action, payload) else sendCommand(action, payload)

    private fun pressKeyVisual(keyIdx: Int, rootX: Float, rootY: Float, emitHaptic: Boolean) {
        val view = keyViews[keyIdx]
        val bounds = boundsOf(view)
        view.drawableHotspotChanged(rootX - bounds.left, rootY - bounds.top)
        view.isPressed = true
        if (emitHaptic) {
            triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            feedback.click(keySpecs[keyIdx].code)
        }
    }

    private fun releasePointer(pointerId: Int) {
        val keyIdx = activePointers.get(pointerId, -1)
        activePointers.delete(pointerId)
        if (keyIdx in keyViews.indices) {
            keyViews[keyIdx].isPressed = false
            if (keySpecs[keyIdx].code == KrustBridge.KEY_BACKSPACE) {
                stopBackspaceRepeat()
            }
        }
        if (activePointers.size() == 0 && pendingHitboxSyncAfterRelease) {
            pendingHitboxSyncAfterRelease = false
            syncHitboxesToRust()
        }
    }

    private fun startBackspaceRepeat() {
        backspaceHeld = true
        backspaceTicks = 0
        mainHandler.removeCallbacks(backspaceRepeater)
        mainHandler.postDelayed(backspaceRepeater, 400L)
    }

    private fun stopBackspaceRepeat() {
        backspaceHeld = false
        mainHandler.removeCallbacks(backspaceRepeater)
    }

    private fun syncHitboxesToRust() {
        val count = keyViews.size
        if (count == 0) return
        val ids = IntArray(count)
        val codes = IntArray(count)
        val bounds = FloatArray(count * 4)

        for (i in 0 until count) {
            val key = boundsOf(keyViews[i])
            ids[i] = i
            codes[i] = keySpecs[i].code
            val b = i * 4
            bounds[b] = key.left.toFloat()
            bounds[b + 1] = key.top.toFloat()
            bounds[b + 2] = key.right.toFloat()
            bounds[b + 3] = key.bottom.toFloat()
        }

        KrustBridge.updateKeyMap(ids, codes, bounds)

        if (width > 0 && height > 0) {
            val chars = StringBuilder()
            val xs = ArrayList<Float>(26)
            val ys = ArrayList<Float>(26)
            val wF = width.toFloat()
            val hF = height.toFloat()
            for (i in 0 until count) {
                val c = keySpecs[i].code
                if (c > 0 && c.toChar().isLetter()) {
                    val b = i * 4
                    val cx = (bounds[b] + bounds[b + 2]) * 0.5f
                    val cy = (bounds[b + 1] + bounds[b + 3]) * 0.5f
                    chars.append(c.toChar().lowercaseChar())
                    xs.add((cx / wF).coerceIn(0f, 1f))
                    ys.add((cy / hF).coerceIn(0f, 1f))
                }
            }
            if (chars.isNotEmpty()) {
                val geometry = Triple(chars.toString(), xs.toFloatArray(), ys.toFloatArray())
                keyGeometry = geometry
                KrustBridge.safeUpdateKeyGeometry(geometry.first, geometry.second, geometry.third)
            }
        }
    }

    private fun setOneHanded(enabled: Boolean) {
        oneHandedEnabled = enabled
        KiboPrefs.ONE_HANDED.set(context, enabled)
        // Rebuilding inside a child's click would remove that child mid-dispatch.
        mainHandler.post { renderLayout() }
    }

    /** Adds the one-handed row (keys plus a side column of controls) and returns the keys column. */
    private fun buildOneHandedFrame(): LinearLayout {
        val keysColumn = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, oneHandedWidthPct.toFloat())
        }
        val controls = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, (100 - oneHandedWidthPct).toFloat())
            addView(oneHandedButton(
                if (oneHandedRight) R.drawable.ic_tb_left else R.drawable.ic_tb_right,
                context.getString(R.string.one_handed_switch_side)
            ) {
                oneHandedRight = !oneHandedRight
                KiboPrefs.ONE_HANDED_RIGHT.set(context, oneHandedRight)
                mainHandler.post { renderLayout() }
            })
            addView(oneHandedButton(R.drawable.ic_one_handed_exit, context.getString(R.string.full_width_keyboard)) { setOneHanded(false) })
        }
        oneHandedControls = controls
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            if (oneHandedRight) {
                addView(controls)
                addView(keysColumn)
            } else {
                addView(keysColumn)
                addView(controls)
            }
        })
        return keysColumn
    }

    private fun oneHandedButton(iconRes: Int, description: String, onClick: () -> Unit) =
        ImageButton(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = description
            background = keys.background(KeySpec.STYLE_ACTION)
            layoutParams = LayoutParams(dp(40), dp(40)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
            setOnClickListener {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }

    private fun buildRows(layoutMode: Int, shiftState: Int, splitGap: Float): List<List<KeySpec>> {
        val rows = KeyRows(KrustBridge.getImeAction(), splitGap)
        return when (layoutMode) {
            KrustBridge.LAYOUT_SYMBOLS -> rows.symbols(customSym1Chars, symbolsNumberRowEnabled)
            KrustBridge.LAYOUT_SYMBOLS_ALT -> rows.moreSymbols(customSym2Chars, symbolsNumberRowEnabled)
            KrustBridge.LAYOUT_NUMPAD -> rows.numpad(
                when {
                    !numpadOverrideActive -> null
                    KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_SYMBOLS -> KrustBridge.KEY_TO_LETTERS
                    else -> KEY_EXIT_NUMPAD_OVERRIDE
                }
            )
            else -> {
                val letters = CustomLayouts.letterRows(context, KiboPrefs.getActiveLanguage(context))
                letterTopRow = letters[0]
                rows.letters(
                    letters,
                    shiftState,
                    numberRowEnabled,
                    KeyboardLayouts.commaKey(fieldKind),
                    emojiKey = emojiKeyPlacement == KiboPrefs.EMOJI_KEY_OWN
                )
            }
        }
    }

    private fun resolveSuggestionAccentColor(): Int {
        return if (themeMode == KiboPrefs.THEME_DYNAMIC) {
            palette.keyEnterBg
        } else {
            KiboPrefs.SUGGESTION_ACCENT_COLOR.get(context)
        }
    }

    /** Says once that Kibo stopped writing [held] by itself; [onUndo] puts things back. */
    fun announceHeld(held: LearnedVocabulary.Held, onUndo: () -> Unit) {
        if (held.swipedAs == null) {
            suggestionBar.announce(R.string.held_notice, held.word, onUndo = onUndo)
        } else {
            suggestionBar.announce(R.string.swapped_notice, held.swipedAs, held.word, onUndo = onUndo)
        }
    }

    fun removeSuggestion(word: String) =
        updateSuggestions(suggestionBar.candidates.filterNot { it.equals(word, ignoreCase = true) })

    fun getPrimarySuggestion(): String? = suggestionBar.candidates.firstOrNull()?.takeIf { it.isNotEmpty() }

    private val recentTapXs = ArrayList<Float>(32)
    private val recentTapYs = ArrayList<Float>(32)

    fun clearLetterTaps() {
        recentTapXs.clear()
        recentTapYs.clear()
    }

    fun popLastLetterTap() {
        if (recentTapXs.isNotEmpty()) recentTapXs.removeAt(recentTapXs.size - 1)
        if (recentTapYs.isNotEmpty()) recentTapYs.removeAt(recentTapYs.size - 1)
    }

    fun getTapCoordsForWordLength(wordLen: Int): Pair<FloatArray, FloatArray> {
        if (wordLen <= 0 || recentTapXs.size != wordLen || recentTapYs.size != wordLen) {
            return FloatArray(wordLen) { -1f } to FloatArray(wordLen) { -1f }
        }
        return recentTapXs.toFloatArray() to recentTapYs.toFloatArray()
    }

    var onRevertAutoCorrect: ((String) -> Unit)? = null
    var onDismissAutoCorrectRevert: (() -> Unit)? = null

    private fun buildSuggestionStrip() =
        suggestionBar.build(visible = KiboPrefs.SUGGESTIONS_ENABLED.get(context) && !panel.coversKeys)

    /** Shows the pill that restores [originalWord], beside other readings of it to pick instead. */
    fun setAutoCorrectRevertCandidate(originalWord: String?, alternatives: List<String> = emptyList()) {
        suggestionBar.setRevert(originalWord, alternatives)
        refreshSuggestionRow()
    }

    fun updateSuggestions(candidates: List<String>, willAutoReplace: Boolean = false) {
        suggestionBar.setCandidates(candidates, willAutoReplace)
        refreshSuggestionRow()
    }

    /**
     * Decides whether the row shows the words or, sharing it, the tools, then fills the bar. Runs
     * whenever either side's state changes.
     */
    private fun refreshSuggestionRow() {
        val bar = suggestionBar.view ?: return
        val enabled = KiboPrefs.SUGGESTIONS_ENABLED.get(context) && !panel.coversKeys
        val showWords = if (sharedRow.isBuilt) {
            sharedRow.show(bar, hasWords = enabled && suggestionBar.hasContent)
        } else {
            bar.visibility = if (enabled) VISIBLE else GONE
            enabled
        }
        if (showWords) suggestionBar.render()
    }
}
