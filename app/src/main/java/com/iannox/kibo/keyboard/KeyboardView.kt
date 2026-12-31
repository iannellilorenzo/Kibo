package com.iannox.kibo.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.clipboard.ClipStore
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.TapHabits
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.PhotoBackdrop
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.ui.GlassShine
import com.iannox.kibo.ui.HandlerTimer
import com.iannox.kibo.ui.dp
import com.iannox.kibo.writing.TypedKeys
import kotlin.math.roundToInt

class KeyboardView internal constructor(
    context: Context,
    private val sendCommand: (action: Int, payload: Int) -> Boolean,
    private val onEditorCommand: (EditorCommand) -> Boolean,
    clips: ClipStore
) : LinearLayout(context), TypedKeys {

    companion object {
        const val SUGGESTION_STRIP_DP = 38
        private const val AT_REST_MS = 400L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val shape = KeyboardShape(context)
    private val edges = SystemEdges(this)
    private val transition = PageTransition()
    private val pages = KeyPages(context, KrustBridge)

    private var theme = ThemePick.current(context)
    internal var palette = KeyboardPalette.resolve(context, theme)
        private set

    /** 0 while the keyboard is as wide as the screen. */
    val floatingWidthPx get() = shape.floatingWidthPx

    private var font = KeyFonts.of(context, theme)
    private val keys = ShownKeys(this, pages, { font }) { palette }
    private val grid get() = keys.grid
    private val tooltip = KeyboardTooltip(this) { palette }
    private val panelHost = object : PanelHost {
        override val view: View get() = this@KeyboardView
        override val panelWidth: Int get() = contentWidthPx
        override val palette: KeyboardPalette get() = this@KeyboardView.palette
        override val tooltip: KeyboardTooltip get() = this@KeyboardView.tooltip
        override val keyFont: Typeface get() = font.text
        override val labelFont: Typeface get() = font.labels
        override val keyCornerRadiusPx: Float get() = keys.cornerRadiusPx
        override fun keyBackground(style: Int) = keys.background(style)
        override fun haptic(constant: Int) = triggerHaptic(constant)
        override fun switchTo(panel: Panel) {
            if (panels.switchTo(panel)) renderSoon()
        }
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
    internal val panels: KeyboardPanels = KeyboardPanels(panelHost, clips) { ToolsPanel(panelHost, toolbar).build(it) }
    internal val toolbar = KeyboardToolbar(panelHost, ::isToolActive, ::runTool)
    internal val bar: KeyboardBar =
        KeyboardBar(panelHost, toolbar, panels, finishKeys = { touches.finishKeys() })
    private val oneHanded: OneHandedFrame = OneHandedFrame(panelHost, ::renderSoon)

    val isOneHanded get() = oneHanded.controls != null

    /** Where all goes but the buttons beside it: the keyboard itself, or its column for one hand. */
    private var content: LinearLayout = this
    private var keepsToSide = false

    /** Known before the layout: as the phone turns, a panel is built in a keyboard with no width yet. */
    private var contentWidthPx = 0

    /** The height of the rows of keys, without what is above and under them. */
    var keysHeightPx = 0
        private set

    private var pendingHitboxSyncAfterRelease = false

    private var toolbarContainer: View? = null

    /** Shift was pressed with no text selected. True when the bar offers a word for it. */
    var onShiftPressed: (() -> Boolean)? = null

    var onGlideCandidates: ((candidates: List<String>, initialCharCommitted: Boolean, shiftState: Int, isFinal: Boolean) -> Unit)? = null
    /** Returns the word before the cursor, ignoring the letter committed by the glide's touch-down. */
    var glideContextProvider: ((initialCharCommitted: Boolean) -> String)? = null

    /** A tool only the service can carry out: voice typing, or leaving for another keyboard or language. */
    var onServiceTool: ((KeyboardTool) -> Unit)? = null

    private val glide = GlideTracker(this) { words, initialCharCommitted, startShift ->
        bar.preferWords()
        onGlideCandidates?.invoke(words, initialCharCommitted, startShift, false)
    }
    /** The last finished swipe as the decoder saw it, for [GlideSampleRecorder]. */
    override var lastGlideTrace: GlideSampleRecorder.Trace? = null
        private set

    override fun readLastGlide(prevWord: String, max: Int): List<String> =
        lastGlideTrace?.let { GlideTracker.decode(it.xs, it.ys, prevWord, max) }.orEmpty()

    private val earlyGlide = EarlyGlide(mainHandler, ::writeGlide, onWritten = { router.routeWaiting() })

    private val touchedKeyboard = object : TouchedKeyboard {
        override val width: Int get() = this@KeyboardView.width
        override val height: Int get() = this@KeyboardView.height
        override var numpadOpen: Boolean by pages::numpadHeld
        override val searching: Boolean get() = panels.open.isSearch
        override val previewShowing: Boolean get() = keys.isPreviewShowing
        override val inAddress: Boolean get() = pages.fieldKind == FieldKind.URL || pages.fieldKind == FieldKind.EMAIL
        override fun px(dp: Int) = dp(dp).toFloat()
        override fun keyAt(x: Float, y: Float) = grid.keyAt(x, y)
        override fun codeOf(key: Int) = grid.spec(key)?.code ?: 0
        override fun keyWidth(key: Int) = grid.boundsOf(key).width()
        override fun keyHeight(key: Int) = grid.boundsOf(key).height()
        override fun keyCenterX(key: Int) = grid.boundsOf(key).exactCenterX()
        override fun keyCenterY(key: Int) = grid.boundsOf(key).exactCenterY()
        override fun alternatesOf(code: Int) = pages.alternatesOf(code)
        override fun cornerCharOf(key: Int): Char? = pages.cornerChar(codeOf(key))
        override fun showPressed(key: Int, x: Float, y: Float) = keys.press(key, x, y)
        override fun showReleased(key: Int) = keys.release(key)
        override fun glidedOver(x: Float, y: Float) = keys.glideOver(x, y)
        override fun showPreview(key: Int, text: String?) = keys.showPreview(key, text)
        override fun hidePreview() = keys.hidePreview()
        override fun showAlternates(pointerId: Int, texts: List<String>, key: Int) = keys.showAlternates(pointerId, texts, key)
        override fun haptic(constant: Int) = triggerHaptic(constant)
        override fun click(code: Int) = keys.click(code)
        override fun perform(action: Int, payload: Int) = onCommand(action, payload)
        override fun commitText(text: String) { onEditorCommand(CommitText(text)) }
        override fun edit(command: EditorCommand) = onEditorCommand(command)
        override fun showTrackpad(on: Boolean) = keys.fade(on)
        // Not in a password, whose dots would not show the change.
        override fun changeSelectionCase() =
            !panels.open.isSearch && pages.fieldKind != FieldKind.PASSWORD && onEditorCommand(ChangeCase)
        override fun shiftPressed() {
            // A word is worth more than an offer for a field already written in.
            if (!panels.open.isSearch && onShiftPressed?.invoke() == true) bar.preferWords()
        }
        override fun render() = renderLayout()
        override fun renderSoon() = this@KeyboardView.renderSoon()
        override fun updateShift() = updateShiftVisuals()
        override fun openNumpad() = this@KeyboardView.openNumpad()
        override fun toggleEmoji() = togglePanel(Panel.EMOJI)
        override fun runGesture(tool: ToolAction, held: Boolean) {
            // A search has no lines: Enter ends it, however long it is held.
            if (tool == EditorTool.NEW_LINE && searching) onCommand(KrustBridge.ACTION_ENTER, 0)
            else runTool(tool, if (held) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
        }
        override fun wordBeforeGlide(initialCharCommitted: Boolean) =
            glideContextProvider?.invoke(initialCharCommitted).orEmpty()
        override fun glided(stroke: GlideTracker.Stroke) = earlyGlide.onGlided(stroke)
        override fun allLifted() {
            if (!pendingHitboxSyncAfterRelease) return
            pendingHitboxSyncAfterRelease = false
            grid.syncToEngine()
        }
    }
    private val touches: KeyTouches = KeyTouches(touchedKeyboard, keys.altKeys, glide, HandlerTimer(mainHandler))
    private val screenReader = ScreenReaderKeys(context, touchedKeyboard, { touches }, ::tapKey)

    private val router: TouchRouter<MotionEvent> = TouchRouter(MotionEvents(), object : RoutedKeyboard<MotionEvent> {
        private val clicked = Runnable { router.clicked() }

        override val coversKeys get() = panels.open.coversKeys

        // With no layout on its way there is nothing to wait for, whatever became of it.
        override val isUnsettled get() = rebuildPosted || earlyGlide.isWaiting || unplaced && isLayoutRequested
        override val keysHeld get() = touches.anyFingerDown
        override fun isOnKeys(x: Float, y: Float) = this@KeyboardView.isOnKeys(x, y)
        override fun toViews(event: MotionEvent) = super@KeyboardView.dispatchTouchEvent(event)
        override fun toKeys(event: MotionEvent) = onTouchEvent(event)
        override fun beforeNextKey() = touches.finishPage()
        override fun beforeBar() {
            bar.forgetTouchedWord()
            touches.barTouched()
        }
        override fun barTouched() {
            touches.wordTouched = bar.isWordTouched
        }
        override fun waitForClick() {
            mainHandler.post(clicked)
        }
        override fun afterClick() {
            bar.forgetTouchedWord()
            touches.barReleased()
        }
    })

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

    override fun backToLetters() {
        val leftSymbols = KrustBridge.leaveSymbols()
        if (!leftSymbols && !pages.numpadHeld) return
        pages.numpadHeld = false
        renderSoon()
    }

    private fun openNumpad() {
        pages.numpadHeld = true
        triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
        renderLayout()
    }

    init {
        orientation = VERTICAL
        reloadPreferences()
    }

    fun resetTransientModes() {
        val hadNumpad = pages.numpadHeld
        pages.numpadHeld = false
        val panelClosed = panels.show(Panel.NONE)
        bar.closeMenus()
        // Meant for the field before.
        router.forgetWaiting()
        earlyGlide.forget()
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

    // The words are for where the cursor was.
    val openPage get() = OpenPage(panels.open.takeUnless { it == Panel.MORE_WORDS } ?: Panel.NONE, pages.numpadHeld, panels.target?.query.orEmpty())

    fun reopen(page: OpenPage) {
        pages.numpadHeld = page.numpadHeld
        // The field can start twice as the screen turns: a search open since the first time has moved on.
        if (panels.show(page.panel)) panels.target?.start(page.query)
    }

    /** As it was left. */
    internal fun goBackTo(panel: Panel) {
        panels.show(panel)
    }

    /** A tap on a panel's key or toolbar button opens it, or closes it when it is already open. */
    private fun togglePanel(target: Panel, haptic: Int = HapticFeedbackConstants.KEYBOARD_TAP) {
        triggerHaptic(haptic)
        if (panels.toggle(target)) renderSoon()
    }

    fun setFieldKind(kind: FieldKind) {
        pages.fieldKind = kind
        touches.glideAllowed = kind != FieldKind.PASSWORD
    }

    fun reloadPreferences() {
        theme = ThemePick.current(context)
        palette = KeyboardPalette.resolve(context, theme)
        font = KeyFonts.of(context, theme)
        oneHanded.reloadPreferences()
        shape.reloadPreferences()
        edges.reloadPreferences()
        transition.enabled = KeyboardSettings.PAGE_TRANSITIONS.get(context)
        pages.reloadPreferences()
        touches.reloadPreferences(context)
        keys.reloadPreferences(theme)
        toolbar.reloadPreferences()
        bar.reloadPreferences(theme)
        panels.reloadPreferences()

        background = palette.backdrop(context, background)
        // Shown it may be in a window that is not, as while the phone turns.
        updateShine(isShown && windowVisibility == VISIBLE)
        edges.matchNavigationIcons(palette.background, shape.floating)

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

    private fun triggerHaptic(constant: Int) = keys.haptic(constant)

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        keys.draw(canvas)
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
        edges.matchNavigationIcons(palette.background, shape.floating)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // The keys wait for the field, which almost always starts first, not to be made twice.
        if (childCount == 0) renderLayout()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    // Told as the keyboard opens and closes.
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateShine(isVisible)
    }

    private fun updateShine(isSeen: Boolean) = GlassShine.update(this, palette.look.style, KeyboardSettings.KEY_LIGHT_TILTS, isSeen)

    override fun onDetachedFromWindow() {
        cancelActiveTouches()
        bar.closeMenus()
        panels.onDetachedFromWindow()
        super.onDetachedFromWindow()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        edges.apply(insets, shape.floating)
        return super.onApplyWindowInsets(insets)
    }

    fun refreshInsets() {
        edges.apply(rootWindowInsets, shape.floating)
        requestApplyInsets()
    }

    /** What a screen reader calls what is on show; it reads each change out. */
    private fun nameOfPage(): Int = panels.open.title ?: when (pages.layoutMode) {
        KrustBridge.LAYOUT_SYMBOLS -> R.string.symbols
        KrustBridge.LAYOUT_SYMBOLS_ALT -> R.string.more_symbols
        KrustBridge.LAYOUT_NUMPAD -> R.string.numpad
        else -> R.string.letters
    }

    /** Presses a key as a finger would. */
    private fun tapKey(key: View) {
        val bounds = grid.boundsOf(key)
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val now = SystemClock.uptimeMillis()
        bar.onKeyDown(now)
        touches.down(0, x, y, now)
        touches.up(0, x, y, now)
    }

    fun renderLayout() {
        clear()
        accessibilityPaneTitle = context.getString(nameOfPage())

        val sizes = shape.sizes()
        // A split keyboard already puts the keys under both thumbs, and a floating one where they are.
        val hasSide = oneHanded.enabled && !sizes.isSplit && !shape.floating
        keepsToSide = hasSide && oneHanded.takesAll
        content = if (keepsToSide) oneHanded.addTo(this) else this
        val contentWidthDp = if (keepsToSide) oneHanded.columnOf(sizes.widthDp) else sizes.widthDp
        contentWidthPx = (contentWidthDp * resources.displayMetrics.density).roundToInt()

        val rows = pages.rows(sizes.splitGap)
        val above = shape.rowsAbove(sizes, toolbar.tools.size, contentWidthDp)
        val heights = shape.keyHeights(sizes, rows.size, above)
        val withTools = !shape.hidesTools(panels.open)
        addRowsAbove(above, sizes, contentWidthDp, withTools)

        // Takes the hidden suggestion bar's height too, so the keyboard keeps its size.
        val barPx = if (above.words && !above.shared) dp(SUGGESTION_STRIP_DP) else 0
        keysHeightPx = heights.rowsPx.sum()
        val first = content.childCount
        val panel = panels.build(keysHeightPx + barPx + if (withTools) 0 else shape.toolsHeightPx(sizes, above))
        if (panel != null) {
            content.addView(panel)
        } else {
            val keysColumn = if (hasSide && !keepsToSide) oneHanded.addTo(this) else content
            keys.build(rows, heights, keysColumn, screenReader)
        }
        TapHabits.use(context, gripFor(sizes))
        transition.onShown(content, panels.open, pages.layoutMode, first)
    }

    private fun gripFor(sizes: KeyboardSizes): TapHabits.Grip = when {
        shape.floating -> TapHabits.Grip.FLOATING
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE -> TapHabits.Grip.SIDEWAYS
        !oneHanded.enabled || sizes.isSplit -> TapHabits.Grip.UPRIGHT
        oneHanded.onRight -> TapHabits.Grip.RIGHT_HAND
        else -> TapHabits.Grip.LEFT_HAND
    }

    private fun addRowsAbove(above: KeyboardShape.RowsAbove, sizes: KeyboardSizes, widthDp: Float, withTools: Boolean) {
        val target = panels.target
        when {
            // With no toolbar below it, only counting as one keeps the strip's taps from being read as keys.
            target != null -> addToolbar(target.buildStrip(target.stripDp ?: if (above.shared) SUGGESTION_STRIP_DP else 44))
            above.shared -> if (withTools) addToolbar(bar.build(tools = toolbar.buildStrip(dp(SUGGESTION_STRIP_DP), widthDp - SharedRow.TOGGLE_DP)))
            above.words -> content.addView(bar.build(tools = null))
        }
        if (target == null && above.words) bar.refresh()
        if (above.toolRows == 0 || !withTools) return
        val rowPx = dp(sizes.toolbarRowDp)
        addToolbar(if (shape.toolbarInRows) toolbar.buildRows(rowPx, above.toolRows) else toolbar.buildStrip(rowPx, widthDp))
    }

    /** Drops every view, and what the parts of the keyboard keep of theirs. */
    private fun clear() {
        unplaced = true
        cancelActiveTouches()
        panels.detach()
        grid.clear()
        toolbarContainer = null
        toolbar.detach()
        bar.detach()
        oneHanded.detach()
        removeAllViews()
    }

    /** Touches down to the end of [view] are its own, not the keys'. */
    private fun addToolbar(view: View) {
        toolbarContainer = view
        content.addView(view)
    }

    private fun isToolActive(action: ToolAction): Boolean = when (action) {
        KeyboardTool.ONE_HANDED -> oneHanded.enabled
        KeyboardTool.FLOATING -> shape.floating
        KeyboardTool.INCOGNITO -> Incognito.isOn(context)
        is KeyboardTool -> action.panel == panels.open
        else -> false
    }

    private fun runTool(action: ToolAction, haptic: Int = HapticFeedbackConstants.KEYBOARD_TAP) {
        touches.finishKeys()
        (action as? KeyboardTool)?.panel?.let { return togglePanel(it, haptic) }
        when (action) {
            is EditorTool -> {
                if (onEditorCommand(action)) triggerHaptic(haptic)
                toolbar.refreshUndo()
            }
            is KeyboardTool -> {
                triggerHaptic(haptic)
                val page = panels.open.settingsPage
                // Those of the text are often used one after the other; these are what the user came for.
                if (panels.open == Panel.TOOLS) panelHost.switchTo(Panel.NONE)
                when (action) {
                    KeyboardTool.ONE_HANDED -> oneHanded.toggle()
                    // The service hears of the change, wherever it is made, and shows it.
                    KeyboardTool.INCOGNITO -> Incognito.toggle(context)
                    KeyboardTool.SETTINGS -> SettingsActivity.open(context, page)
                    else -> onServiceTool?.invoke(action)
                }
            }
        }
    }

    override fun updateShiftVisuals() = keys.updateShift()

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (touches.anyFingerDown) {
            pendingHitboxSyncAfterRelease = true
        } else {
            grid.syncToEngine()
        }
        unplaced = false
        if (router.hasWaiting) mainHandler.post(router::routeWaiting)
    }

    /** Since when no finger is on the keyboard. */
    private var restsSince = 0L

    /** Whether what happens in the text now is no doing of the keys: some apps take a moment to tell of it. */
    val isAtRest get() = SystemClock.uptimeMillis() - AT_REST_MS > restsSince

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val lifted = ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL
        restsSince = if (lifted) ev.eventTime else Long.MAX_VALUE
        (background as? PhotoBackdrop)?.onTouch()
        return router.onTouch(ev)
    }

    private fun isOnKeys(x: Float, y: Float): Boolean {
        // The rows of the column are placed from its own top, which is under the keyboard's padding.
        val yInContent = if (keepsToSide) y - paddingTop else y
        if (bar.covers(yInContent)) return false
        if (toolbarContainer?.let { yInContent <= it.bottom } == true) return false
        val controls = oneHanded.controls
        return controls == null || !grid.boundsOf(controls).contains(x.toInt(), y.toInt())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (panels.open.coversKeys) return super.onTouchEvent(event)
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                bar.onKeyDown(event.eventTime)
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

    private fun writeGlide(stroke: GlideTracker.Stroke) {
        val candidates = GlideTracker.decode(stroke.xs, stroke.ys, stroke.prevWord)
        lastGlideTrace = grid.letters?.let {
            GlideSampleRecorder.Trace(stroke.xs, stroke.ys, it.chars, it.xs, it.ys, height / width.toFloat())
        }
        onGlideCandidates?.invoke(candidates, stroke.initialCharCommitted, stroke.startShift, true)
    }

    /** Keys and glides go to the app, except while searching: then they edit the query. */
    private fun onCommand(action: Int, payload: Int): Boolean {
        panels.target?.let { return it.edit(action, payload) }
        // Moving about or deleting may well be to make room for what the bar offers.
        if (action == KrustBridge.ACTION_COMMIT_CHAR || action == KrustBridge.ACTION_ENTER) bar.preferWords()
        return sendCommand(action, payload)
    }

    override fun clearLetterTaps() = touches.letterTaps.clear()

    override fun getTapCoordsForWordLength(wordLen: Int): Pair<FloatArray, FloatArray> = touches.letterTaps.ofWord(wordLen)
}
