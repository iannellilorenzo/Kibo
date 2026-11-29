package com.iannox.kibo

import android.app.NotificationManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.text.TextUtils
import android.util.SparseIntArray
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.min

class KeyboardView(
    context: Context,
    private val onCommand: (action: Int, payload: Int) -> Boolean,
    private val onToolbarCommand: (cmd: Int, textArg: String?) -> Boolean,
    private val clipboardProvider: () -> List<String>,
    private val onClearClipboard: () -> Unit
) : LinearLayout(context) {

    private data class KeySpec(
        val label: String,
        val code: Int,
        val weight: Float = 1f,
        val style: Int = STYLE_NORMAL,
        val iconRes: Int = 0,
        val isSpacer: Boolean = false
    )

    private data class AltCell(
        val view: TextView,
        val char: Char,
        val row: Int,
        val col: Int,
        val centerX: Float
    )

    companion object {
        private const val STYLE_NORMAL = 0
        private const val STYLE_ACTION = 1
        private const val STYLE_ENTER = 2
        private const val ALT_MAX_COLS = 5
        const val CMD_CLIPBOARD_PANEL = -500
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private val baseBottomPad = dp(6)
    private val keyViews = ArrayList<View>(50)
    private val keySpecs = ArrayList<KeySpec>(50)
    private val activePointers = SparseIntArray()
    private val tempRect = Rect()
    private val screenLoc = IntArray(2)

    private var themeMode = KiboPrefs.THEME_DYNAMIC
    private var palette = KeyboardPalette.resolve(context, themeMode)
    private var keyBordersEnabled = false
    private var keyPreviewEnabled = true

    private var toolbarEnabled = true
    private var toolbarMultiRowEnabled = false
    private var enabledToolbarTools: List<KiboPrefs.ToolbarTool> = emptyList()
    private var numberRowEnabled = false
    private var keyHeightDp = KiboPrefs.DEFAULT_KEY_HEIGHT_DP
    private var splitLandscapeEnabled = true
    private var longPressDelayMs = KiboPrefs.DEFAULT_LONG_PRESS_MS.toLong()
    private var charDeleteSpeedMs = KiboPrefs.DEFAULT_CHAR_DELETE_MS.toLong()
    private var backspaceByWord = false
    private var wordDeleteSpeedMs = KiboPrefs.DEFAULT_WORD_DELETE_MS.toLong()

    private var hapticEnabled = true
    private var hapticMuteDnd = true
    private var hapticMuteVibrate = false
    private var hapticMuteSilent = true

    private var lastAppliedEffectiveHeightDp = KiboPrefs.DEFAULT_KEY_HEIGHT_DP
    private var selectionModeVisual = false
    private var clipboardPanelOpen = false
    private var toolbarContainer: View? = null
    private var selectToggleView: View? = null
    private var clipboardToggleView: View? = null
    private var clipboardListContainer: LinearLayout? = null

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
            postDelayed(this, nextDelay)
        }
    }

    private var activeToolbarRepeatCmd = 0
    private val toolbarRepeater = object : Runnable {
        override fun run() {
            val cmd = activeToolbarRepeatCmd
            if (cmd == 0) return
            val executed = onToolbarCommand(cmd, null)
            if (executed) {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            postDelayed(this, charDeleteSpeedMs.coerceAtLeast(35L))
        }
    }

    private val previewText = TextView(context).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        elevation = dp(6).toFloat()
    }
    private val previewPopup = PopupWindow(previewText, dp(48), dp(54), false).apply {
        isTouchable = false
        isClippingEnabled = false
    }

    private var altPopup: PopupWindow? = null
    private val altCells = ArrayList<AltCell>()
    private var altRowCount = 1
    private var altAnchorY = 0f
    private var altPointerId = -1
    private var selectedAltIndex = -1
    private var pendingLongPressKeyIdx = -1
    private var pendingLongPressPointerId = -1

    private val altSelectedBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(8).toFloat()
    }

    private val longPressTrigger = Runnable {
        val keyIdx = pendingLongPressKeyIdx
        val pointerId = pendingLongPressPointerId
        if (keyIdx in keySpecs.indices && pointerId != -1) {
            showAltPopup(keyIdx, pointerId)
        }
    }

    init {
        orientation = VERTICAL
        val hPad = dp(4)
        val topPad = dp(4)
        setPadding(hPad, topPad, hPad, baseBottomPad)
        reloadPreferences()
        renderLayout()
    }

    fun reloadPreferences() {
        themeMode = KiboPrefs.getThemeMode(context)
        palette = KeyboardPalette.resolve(context, themeMode)
        keyBordersEnabled = KiboPrefs.isKeyBordersEnabled(context)
        keyPreviewEnabled = KiboPrefs.isKeyPreviewEnabled(context)

        toolbarEnabled = KiboPrefs.isToolbarEnabled(context)
        toolbarMultiRowEnabled = KiboPrefs.isToolbarMultiRowEnabled(context)
        enabledToolbarTools = KiboPrefs.getToolbarConfig(context)
            .filter { it.enabled }
            .map { it.tool }

        numberRowEnabled = KiboPrefs.isNumberRowEnabled(context)
        keyHeightDp = KiboPrefs.getKeyHeightDp(context)
        splitLandscapeEnabled = KiboPrefs.isSplitLandscapeEnabled(context)
        longPressDelayMs = KiboPrefs.getLongPressDelayMs(context).toLong()
        charDeleteSpeedMs = KiboPrefs.getBackspaceCharSpeedMs(context).toLong()
        backspaceByWord = KiboPrefs.isBackspaceByWordEnabled(context)
        wordDeleteSpeedMs = KiboPrefs.getBackspaceWordSpeedMs(context).toLong()

        hapticEnabled = KiboPrefs.isHapticEnabled(context)
        hapticMuteDnd = KiboPrefs.isHapticMuteDndEnabled(context)
        hapticMuteVibrate = KiboPrefs.isHapticMuteVibrateEnabled(context)
        hapticMuteSilent = KiboPrefs.isHapticMuteSilentEnabled(context)

        setBackgroundColor(palette.background)
        altSelectedBg.setColor(palette.keyEnterBg)
        previewText.setTextColor(palette.keyText)
        previewText.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(palette.popupBg)
            setStroke(dp(1), palette.borderColor)
        }
    }

    fun setSelectionModeVisual(active: Boolean) {
        selectionModeVisual = active
        val btn = selectToggleView ?: return
        val fg = if (active) palette.keyEnterText else palette.keyText
        if (btn is ImageButton) {
            btn.imageTintList = ColorStateList.valueOf(fg)
        } else if (btn is TextView) {
            btn.setTextColor(fg)
        }
        btn.background = keyBackgroundForStyle(if (active) STYLE_ENTER else STYLE_ACTION)
    }

    private fun shouldAllowHaptic(): Boolean {
        if (!hapticEnabled) return false

        if (hapticMuteDnd) {
            val filter = notificationManager?.currentInterruptionFilter
            if (filter != null && filter != NotificationManager.INTERRUPTION_FILTER_ALL) {
                return false
            }
        }

        val am = audioManager
        if (am != null) {
            val ringer = am.ringerMode
            if (hapticMuteVibrate && ringer == AudioManager.RINGER_MODE_VIBRATE) {
                return false
            }
            if (hapticMuteSilent) {
                val ringVolumeZero = ringer == AudioManager.RINGER_MODE_SILENT ||
                        (ringer == AudioManager.RINGER_MODE_NORMAL &&
                                am.getStreamVolume(AudioManager.STREAM_RING) == 0)
                if (ringVolumeZero) return false
            }
        }

        return true
    }

    private fun triggerHaptic(constant: Int) {
        if (shouldAllowHaptic()) {
            performHapticFeedback(constant)
        }
    }

    fun cancelActiveTouches() {
        dismissKeyPreview()
        dismissAltPopup()
        cancelLongPressTimer()
        stopBackspaceRepeat()
        stopToolbarRepeat()
        KrustBridge.onPointerCancel()
        for (i in 0 until activePointers.size()) {
            val keyIdx = activePointers.valueAt(i)
            if (keyIdx in keyViews.indices) keyViews[keyIdx].isPressed = false
        }
        activePointers.clear()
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
        cancelActiveTouches()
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
        val targetBottom = baseBottomPad + maxOf(localBottom, rootBottom)

        val bounds = currentWindowBoundsPx()
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val screenWidthDp = bounds.width() / density
        val maxContentWidthDp = 760f
        val horizontalCenterPad = if (screenWidthDp > maxContentWidthDp) {
            (((screenWidthDp - maxContentWidthDp) / 2f) * density).toInt()
        } else {
            dp(4)
        }

        if (paddingBottom != targetBottom || paddingLeft != horizontalCenterPad || paddingRight != horizontalCenterPad) {
            setPadding(horizontalCenterPad, paddingTop, horizontalCenterPad, targetBottom)
        }
    }

    private fun keyBackgroundForStyle(style: Int): android.graphics.drawable.Drawable {
        val radiusPx = dp(8).toFloat()
        val borderPx = if (keyBordersEnabled) dp(1) else 0
        return when (style) {
            STYLE_ENTER -> palette.buildKeyBackground(palette.keyEnterBg, palette.keyEnterPressed, radiusPx, 0)
            STYLE_ACTION -> palette.buildKeyBackground(palette.keyActionBg, palette.keyActionPressed, radiusPx, borderPx)
            else -> palette.buildKeyBackground(palette.keyBg, palette.keyPressed, radiusPx, borderPx)
        }
    }

    fun renderLayout() {
        cancelActiveTouches()
        keyViews.clear()
        keySpecs.clear()
        toolbarContainer = null
        selectToggleView = null
        clipboardToggleView = null
        clipboardListContainer = null
        removeAllViews()

        val bounds = currentWindowBoundsPx()
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val windowWidthDp = bounds.width() / density
        val windowHeightDp = bounds.height() / density
        val effectiveContentWidthDp = min(windowWidthDp, 760f)

        val layoutMode = KrustBridge.getLayoutMode()
        val shiftState = KrustBridge.getShiftState()
        val isLandscape = windowWidthDp > windowHeightDp
        val isSplit = splitLandscapeEnabled && isLandscape && windowWidthDp >= 560f

        val splitGapWeight = if (isSplit) {
            ((windowWidthDp - 480f) / 140f).coerceIn(1.3f, 3.2f)
        } else {
            0f
        }

        val rows = buildRows(layoutMode, shiftState, isSplit, splitGapWeight)
        val rowCount = rows.size.coerceAtLeast(1)

        val showToolbar = toolbarEnabled && enabledToolbarTools.isNotEmpty()
        val singleToolbarRowDp = if (isLandscape) 34 else 38
        val minToolSlotDp = if (effectiveContentWidthDp < 360f) 40f else 44f
        val maxColsPerRow = ((effectiveContentWidthDp - 8f) / minToolSlotDp).toInt().coerceAtLeast(4)
        val toolbarRowCount = if (!showToolbar) {
            0
        } else if (toolbarMultiRowEnabled) {
            ceil(enabledToolbarTools.size.toDouble() / maxColsPerRow).toInt().coerceAtLeast(1)
        } else {
            1
        }
        val totalToolbarHeightDp = toolbarRowCount * singleToolbarRowDp

        val maxKeyboardRatio = if (isLandscape) 0.58f else 0.52f
        val availableKeysHeightDp = (windowHeightDp * maxKeyboardRatio - totalToolbarHeightDp).coerceAtLeast(124f)
        val maxSafeRowHeightDp = (availableKeysHeightDp / rowCount).toInt().coerceAtLeast(31)
        val desiredHeightDp = if (isLandscape) (keyHeightDp * 0.85f).toInt().coerceAtLeast(34) else keyHeightDp
        val effectiveHeightDp = min(desiredHeightDp, maxSafeRowHeightDp)
        lastAppliedEffectiveHeightDp = effectiveHeightDp

        if (showToolbar) {
            val tbView = if (toolbarMultiRowEnabled) {
                buildMultiRowToolbar(dp(singleToolbarRowDp), toolbarRowCount)
            } else {
                buildScrollableToolbar(dp(singleToolbarRowDp), effectiveContentWidthDp)
            }
            toolbarContainer = tbView
            addView(tbView)
        }

        val rowHeight = dp(effectiveHeightDp)
        val keyMargin = dp(if (windowWidthDp < 360f) 2 else 3)

        if (clipboardPanelOpen) {
            addView(buildClipboardPanel(rowHeight * rowCount))
            return
        }

        val charTextSp = (effectiveHeightDp * 0.40f).coerceIn(15f, 23f)
        val actionTextSp = (effectiveHeightDp * 0.28f).coerceIn(11f, 16f)

        for (row in rows) {
            val rowLayout = LinearLayout(context).apply {
                orientation = HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, rowHeight)
            }

            for (spec in row) {
                if (spec.isSpacer) {
                    val spacer = View(context).apply {
                        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight)
                    }
                    rowLayout.addView(spacer)
                    continue
                }

                val effectiveStyle = if (spec.code == KrustBridge.KEY_SHIFT && shiftState > KrustBridge.SHIFT_OFF) {
                    STYLE_ENTER
                } else {
                    spec.style
                }
                val fgColor = if (effectiveStyle == STYLE_ENTER) palette.keyEnterText else palette.keyText
                val bgDrawable = keyBackgroundForStyle(effectiveStyle)
                val keyParams = LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight).apply {
                    setMargins(keyMargin, keyMargin, keyMargin, keyMargin)
                }

                val keyView: View = if (spec.iconRes != 0) {
                    ImageView(context).apply {
                        setImageResource(spec.iconRes)
                        imageTintList = ColorStateList.valueOf(fgColor)
                        scaleType = ImageView.ScaleType.CENTER
                        background = bgDrawable
                        layoutParams = keyParams
                    }
                } else {
                    TextView(context).apply {
                        text = spec.label
                        gravity = Gravity.CENTER
                        isAllCaps = false
                        setTextSize(
                            TypedValue.COMPLEX_UNIT_SP,
                            if (spec.label.length > 1) actionTextSp else charTextSp
                        )
                        typeface = if (effectiveStyle != STYLE_NORMAL) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        setTextColor(fgColor)
                        background = bgDrawable
                        layoutParams = keyParams
                    }
                }

                keyViews.add(keyView)
                keySpecs.add(spec)
                rowLayout.addView(keyView)
            }
            addView(rowLayout)
        }
    }

    private fun createToolbarButtonView(
        tool: KiboPrefs.ToolbarTool,
        params: LayoutParams
    ): View {
        val isSelToggle = tool.cmd == KiboImeService.CMD_TOGGLE_SELECT
        val isClipToggle = tool.cmd == CMD_CLIPBOARD_PANEL
        val active = (isSelToggle && selectionModeVisual) || (isClipToggle && clipboardPanelOpen)
        val fg = if (active) palette.keyEnterText else palette.keyText
        val bg = keyBackgroundForStyle(if (active) STYLE_ENTER else STYLE_ACTION)

        val btnView: View = if (tool.textLabel != null) {
            TextView(context).apply {
                text = tool.textLabel
                gravity = Gravity.CENTER
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(fg)
                contentDescription = tool.title
                background = bg
                isClickable = true
                isFocusable = true
                layoutParams = params
            }
        } else {
            ImageButton(context).apply {
                setImageResource(tool.iconRes)
                imageTintList = ColorStateList.valueOf(fg)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = tool.title
                background = bg
                minimumWidth = 0
                minimumHeight = 0
                layoutParams = params
            }
        }

        if (isSelToggle) selectToggleView = btnView
        if (isClipToggle) clipboardToggleView = btnView

        if (tool.repeater) {
            btnView.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        val ok = onToolbarCommand(tool.cmd, null)
                        if (ok) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        startToolbarRepeat(tool.cmd)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        stopToolbarRepeat()
                    }
                }
                true
            }
        } else {
            btnView.setOnClickListener {
                if (tool.cmd == CMD_CLIPBOARD_PANEL) {
                    clipboardPanelOpen = !clipboardPanelOpen
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    renderLayout()
                } else {
                    val ok = onToolbarCommand(tool.cmd, null)
                    if (ok) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                }
            }
        }

        return btnView
    }

    private fun buildScrollableToolbar(barHeightPx: Int, contentWidthDp: Float): View {
        val scroller = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, barHeightPx).apply {
                bottomMargin = dp(2)
            }
        }

        val strip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        }

        val btnHeight = (barHeightPx - dp(4)).coerceAtLeast(dp(26))
        val btnWidth = dp(if (contentWidthDp < 360f) 38 else 42)
        val btnMargin = dp(2)

        for (tool in enabledToolbarTools) {
            val params = LayoutParams(btnWidth, btnHeight).apply {
                setMargins(btnMargin, 0, btnMargin, 0)
            }
            strip.addView(createToolbarButtonView(tool, params))
        }

        scroller.addView(strip)
        return scroller
    }

    private fun buildMultiRowToolbar(rowHeightPx: Int, rowCount: Int): View {
        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(2)
            }
        }

        val btnHeight = (rowHeightPx - dp(4)).coerceAtLeast(dp(26))
        val btnMargin = dp(2)
        val total = enabledToolbarTools.size

        for (r in 0 until rowCount) {
            val start = (r * total) / rowCount
            val end = ((r + 1) * total) / rowCount
            val rowTools = enabledToolbarTools.subList(start, end)
            if (rowTools.isEmpty()) continue

            val rowStrip = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, rowHeightPx)
            }

            for (tool in rowTools) {
                val params = LayoutParams(0, btnHeight, 1f).apply {
                    setMargins(btnMargin, 0, btnMargin, 0)
                }
                rowStrip.addView(createToolbarButtonView(tool, params))
            }

            container.addView(rowStrip)
        }

        return container
    }

    private fun buildClipboardPanel(totalHeightPx: Int): View {
        val panel = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, totalHeightPx)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(36)).apply {
                bottomMargin = dp(6)
            }
        }

        topBar.addView(TextView(context).apply {
            text = "CLIPBOARD HISTORY"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(palette.keyText)
            alpha = 0.7f
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })

        topBar.addView(Button(context).apply {
            text = "Clear"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.keyText)
            background = keyBackgroundForStyle(STYLE_ACTION)
            setPadding(dp(10), 0, dp(10), 0)
            minimumHeight = 0
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                onClearClipboard()
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        })

        topBar.addView(Button(context).apply {
            text = "ABC"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.keyEnterText)
            background = keyBackgroundForStyle(STYLE_ENTER)
            setPadding(dp(12), 0, dp(12), 0)
            minimumHeight = 0
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(32))
            setOnClickListener {
                clipboardPanelOpen = false
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                renderLayout()
            }
        })

        panel.addView(topBar)

        val scroller = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val listBox = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        clipboardListContainer = listBox
        populateClipboardItems(listBox)

        scroller.addView(listBox)
        panel.addView(scroller)
        return panel
    }

    fun refreshClipboardPanel() {
        val box = clipboardListContainer ?: return
        if (clipboardPanelOpen) {
            populateClipboardItems(box)
        }
    }

    private fun populateClipboardItems(listBox: LinearLayout) {
        listBox.removeAllViews()
        val entries = clipboardProvider()
        if (entries.isEmpty()) {
            listBox.addView(TextView(context).apply {
                text = "Clipboard is empty — copy text to see it here"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.keyText)
                alpha = 0.6f
                setPadding(dp(12), dp(28), dp(12), dp(28))
            })
            return
        }

        for (item in entries) {
            val row = TextView(context).apply {
                text = item
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.keyText)
                background = keyBackgroundForStyle(STYLE_NORMAL)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
                setOnClickListener {
                    val ok = onToolbarCommand(KiboImeService.CMD_PASTE_TEXT, item)
                    if (ok) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    clipboardPanelOpen = false
                    renderLayout()
                }
            }
            listBox.addView(row)
        }
    }

    private fun startToolbarRepeat(cmd: Int) {
        activeToolbarRepeatCmd = cmd
        removeCallbacks(toolbarRepeater)
        postDelayed(toolbarRepeater, 380L)
    }

    private fun stopToolbarRepeat() {
        activeToolbarRepeatCmd = 0
        removeCallbacks(toolbarRepeater)
    }

    private fun updateShiftVisuals() {
        val shiftState = KrustBridge.getShiftState()
        val upper = shiftState > KrustBridge.SHIFT_OFF
        for (i in keySpecs.indices) {
            val spec = keySpecs[i]
            val view = keyViews[i] as? TextView ?: continue
            if (spec.code == KrustBridge.KEY_SHIFT) {
                view.text = if (shiftState == KrustBridge.SHIFT_CAPS) "⇪" else "⇧"
                view.setTextColor(if (upper) palette.keyEnterText else palette.keyText)
                view.background = keyBackgroundForStyle(if (upper) STYLE_ENTER else STYLE_ACTION)
            } else if (spec.code > 0 && spec.code != ' '.code) {
                val ch = spec.code.toChar()
                if (ch.isLetter()) {
                    val nextLabel = if (upper) ch.uppercaseChar().toString() else ch.toString()
                    if (view.text != nextLabel) {
                        view.text = nextLabel
                    }
                }
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        syncHitboxesToRust()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (clipboardPanelOpen) return false
        val tb = toolbarContainer
        if (tb != null && ev.y <= tb.bottom) {
            return false
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (clipboardPanelOpen) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (altPopup != null) {
                    dismissAltPopup()
                }
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                val packed = KrustBridge.onPointerDown(pointerId, x, y, event.eventTime)
                val keyIdx = ((packed ushr 48) and 0xFFL).toInt()
                val action = ((packed ushr 32) and 0xFFL).toInt()

                if (keyIdx in keyViews.indices) {
                    activePointers.put(pointerId, keyIdx)
                    val code = keySpecs[keyIdx].code
                    val deferHaptic = code == KrustBridge.KEY_BACKSPACE && action == KrustBridge.ACTION_BACKSPACE
                    pressKeyVisual(keyIdx, x, y, emitHaptic = !deferHaptic)
                    if (code == KrustBridge.KEY_BACKSPACE) {
                        startBackspaceRepeat()
                    } else if (code > 0 && code != ' '.code) {
                        showKeyPreview(keyIdx)
                        scheduleLongPress(keyIdx, pointerId)
                    } else {
                        dismissKeyPreview()
                    }
                }
                dispatchPackedCommand(packed)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (altPopup != null && pointerId == altPointerId) {
                        updateAltSelection(x, y)
                    } else {
                        val packed = KrustBridge.onPointerMove(pointerId, x, y)
                        dispatchPackedCommand(packed)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                if (pointerId == pendingLongPressPointerId) {
                    cancelLongPressTimer()
                }
                dismissKeyPreview()
                if (altPopup != null && pointerId == altPointerId) {
                    commitSelectedAltChar()
                }
                releasePointer(pointerId)
                val packed = KrustBridge.onPointerUp(pointerId)
                dispatchPackedCommand(packed)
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
            dismissKeyPreview()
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

    private fun showKeyPreview(keyIdx: Int) {
        if (!keyPreviewEnabled || altPopup != null || !isAttachedToWindow) return
        val spec = keySpecs.getOrNull(keyIdx) ?: return
        if (spec.code <= 0 || spec.code == ' '.code || spec.label.isEmpty()) return

        val anchor = keyViews[keyIdx]
        val tv = anchor as? TextView
        previewText.text = tv?.text ?: spec.label

        tempRect.set(0, 0, anchor.width, anchor.height)
        offsetDescendantRectToMyCoords(anchor, tempRect)
        getLocationInWindow(screenLoc)

        val popW = (anchor.width + dp(12)).coerceIn(dp(42), dp(64))
        val popH = (anchor.height + dp(8)).coerceIn(dp(46), dp(62))
        val rawX = screenLoc[0] + tempRect.centerX() - popW / 2
        val minX = screenLoc[0] + dp(2)
        val maxX = (screenLoc[0] + width - popW - dp(2)).coerceAtLeast(minX)
        val clampedX = rawX.coerceIn(minX, maxX)
        val popY = screenLoc[1] + tempRect.top - popH - dp(4)

        if (previewPopup.isShowing) {
            previewPopup.update(clampedX, popY, popW, popH)
        } else {
            previewPopup.width = popW
            previewPopup.height = popH
            previewPopup.showAtLocation(this, Gravity.NO_GRAVITY, clampedX, popY)
        }
    }

    private fun dismissKeyPreview() {
        if (previewPopup.isShowing) {
            previewPopup.dismiss()
        }
    }

    private fun scheduleLongPress(keyIdx: Int, pointerId: Int) {
        cancelLongPressTimer()
        pendingLongPressKeyIdx = keyIdx
        pendingLongPressPointerId = pointerId
        postDelayed(longPressTrigger, longPressDelayMs)
    }

    private fun cancelLongPressTimer() {
        pendingLongPressKeyIdx = -1
        pendingLongPressPointerId = -1
        removeCallbacks(longPressTrigger)
    }

    private fun showAltPopup(keyIdx: Int, pointerId: Int) {
        val spec = keySpecs[keyIdx]
        val alts = KrustBridge.getAlternates(spec.code)
        if (alts.isEmpty()) return

        dismissKeyPreview()
        KrustBridge.onLongPressActivated(pointerId)
        triggerHaptic(HapticFeedbackConstants.LONG_PRESS)

        altPointerId = pointerId
        altCells.clear()
        selectedAltIndex = -1

        val colsCount = min(alts.length, ALT_MAX_COLS)
        val containerPad = dp(4)
        val cellMargin = dp(2)
        val maxAvailablePopupW = (width - dp(8)).coerceAtLeast(dp(120))
        val idealCellW = dp(40)
        val cellW = ((maxAvailablePopupW - containerPad * 2) / colsCount - cellMargin * 2)
            .coerceIn(dp(28), idealCellW)
        val cellH = dp((lastAppliedEffectiveHeightDp * 0.85f).toInt().coerceIn(36, 46))
        val cellPitch = cellW + cellMargin * 2
        val altFontSp = if (cellW < dp(34)) 17f else 20f

        val rows: List<String> = if (alts.length <= ALT_MAX_COLS) {
            listOf(alts)
        } else {
            listOf(alts.substring(ALT_MAX_COLS), alts.substring(0, ALT_MAX_COLS))
        }
        altRowCount = rows.size

        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(containerPad, containerPad, containerPad, containerPad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(palette.popupBg)
                setStroke(dp(1), palette.borderColor)
            }
            elevation = dp(6).toFloat()
        }

        val anchor = keyViews[keyIdx]
        tempRect.set(0, 0, anchor.width, anchor.height)
        offsetDescendantRectToMyCoords(anchor, tempRect)
        altAnchorY = tempRect.exactCenterY()

        val popupW = containerPad * 2 + colsCount * cellPitch
        val popupH = containerPad * 2 + altRowCount * (cellH + cellMargin * 2)

        getLocationInWindow(screenLoc)
        val col0CenterOffset = containerPad + cellPitch / 2
        val rawX = screenLoc[0] + tempRect.centerX() - col0CenterOffset
        val minX = screenLoc[0] + dp(4)
        val maxX = (screenLoc[0] + width - popupW - dp(4)).coerceAtLeast(minX)
        val clampedX = rawX.coerceIn(minX, maxX)
        val popupY = screenLoc[1] + tempRect.top - popupH - dp(6)
        val localPopupLeft = (clampedX - screenLoc[0]).toFloat()

        var defaultCellIdx = 0
        for (r in rows.indices) {
            val rowStr = rows[r]
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
            }
            for (c in rowStr.indices) {
                val ch = rowStr[c]
                val tv = TextView(context).apply {
                    text = ch.toString()
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, altFontSp)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(palette.keyText)
                    setBackgroundColor(Color.TRANSPARENT)
                    layoutParams = LayoutParams(cellW, cellH).apply {
                        setMargins(cellMargin, cellMargin, cellMargin, cellMargin)
                    }
                }
                val cellCenterX = localPopupLeft + containerPad + c * cellPitch + cellPitch / 2f
                val cellIdx = altCells.size
                if (r == rows.lastIndex && c == 0) {
                    defaultCellIdx = cellIdx
                }
                altCells.add(AltCell(tv, ch, r, c, cellCenterX))
                rowView.addView(tv)
            }
            container.addView(rowView)
        }

        val popup = PopupWindow(container, popupW, popupH, false).apply {
            isTouchable = false
            isClippingEnabled = false
        }
        popup.showAtLocation(this, Gravity.NO_GRAVITY, clampedX, popupY)
        altPopup = popup
        highlightAltIndex(defaultCellIdx)
    }

    private fun updateAltSelection(pointerX: Float, pointerY: Float) {
        if (altCells.isEmpty()) return

        val rowThreshold = dp((lastAppliedEffectiveHeightDp * 0.75f).toInt().coerceAtLeast(28))
        val targetRow = if (altRowCount > 1 && (altAnchorY - pointerY) > rowThreshold) 0 else altRowCount - 1
        var bestIdx = -1
        var bestDist = Float.MAX_VALUE

        for (i in altCells.indices) {
            val cell = altCells[i]
            if (cell.row == targetRow) {
                val d = kotlin.math.abs(pointerX - cell.centerX)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = i
                }
            }
        }

        if (bestIdx != -1 && bestIdx != selectedAltIndex) {
            highlightAltIndex(bestIdx)
            triggerHaptic(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun highlightAltIndex(index: Int) {
        val prev = selectedAltIndex
        if (prev in altCells.indices && prev != index) {
            altCells[prev].view.apply {
                setTextColor(palette.keyText)
                setBackgroundColor(Color.TRANSPARENT)
            }
        }
        selectedAltIndex = index
        if (index in altCells.indices) {
            altCells[index].view.apply {
                setTextColor(palette.keyEnterText)
                background = altSelectedBg
            }
        }
    }

    private fun commitSelectedAltChar() {
        val idx = selectedAltIndex
        val chosen = altCells.getOrNull(idx)?.char
        dismissAltPopup()
        if (chosen != null) {
            val packed = KrustBridge.onDirectChar(chosen.code)
            dispatchPackedCommand(packed)
        }
    }

    private fun dismissAltPopup() {
        altPopup?.dismiss()
        altPopup = null
        altCells.clear()
        altRowCount = 1
        altPointerId = -1
        selectedAltIndex = -1
    }

    private fun pressKeyVisual(keyIdx: Int, rootX: Float, rootY: Float, emitHaptic: Boolean) {
        val view = keyViews[keyIdx]
        tempRect.set(0, 0, view.width, view.height)
        offsetDescendantRectToMyCoords(view, tempRect)
        view.drawableHotspotChanged(rootX - tempRect.left, rootY - tempRect.top)
        view.isPressed = true
        if (emitHaptic) {
            triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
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
    }

    private fun startBackspaceRepeat() {
        backspaceHeld = true
        backspaceTicks = 0
        removeCallbacks(backspaceRepeater)
        postDelayed(backspaceRepeater, 400L)
    }

    private fun stopBackspaceRepeat() {
        backspaceHeld = false
        removeCallbacks(backspaceRepeater)
    }

    private fun syncHitboxesToRust() {
        val count = keyViews.size
        if (count == 0) return
        val ids = IntArray(count)
        val codes = IntArray(count)
        val bounds = FloatArray(count * 4)

        for (i in 0 until count) {
            val v = keyViews[i]
            tempRect.set(0, 0, v.width, v.height)
            offsetDescendantRectToMyCoords(v, tempRect)
            ids[i] = i
            codes[i] = keySpecs[i].code
            val b = i * 4
            bounds[b] = tempRect.left.toFloat()
            bounds[b + 1] = tempRect.top.toFloat()
            bounds[b + 2] = tempRect.right.toFloat()
            bounds[b + 3] = tempRect.bottom.toFloat()
        }
        KrustBridge.updateKeyMap(ids, codes, bounds)
    }

    private fun enterIconRes(): Int =
        when (KrustBridge.getImeAction()) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_key_enter_search
            EditorInfo.IME_ACTION_SEND -> R.drawable.ic_key_enter_send
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_key_enter_go
            EditorInfo.IME_ACTION_DONE -> R.drawable.ic_key_enter_done
            else -> R.drawable.ic_key_enter_return
        }

    private fun bottomRow(
        symbolsKeyLabel: String,
        symbolsKeyCode: Int,
        leftSym: Char,
        rightSym: Char,
        isSplit: Boolean,
        splitGapWeight: Float
    ): List<KeySpec> {
        val enter = KeySpec(
            label = "",
            code = KrustBridge.KEY_ENTER,
            weight = 1.4f,
            style = STYLE_ENTER,
            iconRes = enterIconRes()
        )
        return if (isSplit) {
            listOf(
                KeySpec(symbolsKeyLabel, symbolsKeyCode, 1.4f, STYLE_ACTION),
                KeySpec(leftSym.toString(), leftSym.code, 1f),
                KeySpec(" ", ' '.code, 2.1f),
                spacer(splitGapWeight),
                KeySpec(" ", ' '.code, 2.1f),
                KeySpec(rightSym.toString(), rightSym.code, 1f),
                enter
            )
        } else {
            listOf(
                KeySpec(symbolsKeyLabel, symbolsKeyCode, 1.4f, STYLE_ACTION),
                KeySpec(leftSym.toString(), leftSym.code, 1f),
                KeySpec(" ", ' '.code, 4.2f),
                KeySpec(rightSym.toString(), rightSym.code, 1f),
                enter
            )
        }
    }

    private fun splitRow(left: List<KeySpec>, right: List<KeySpec>, isSplit: Boolean, splitGapWeight: Float): List<KeySpec> =
        if (isSplit) left + listOf(spacer(splitGapWeight)) + right else left + right

    private fun spacer(weight: Float): KeySpec =
        KeySpec(label = "", code = 0, weight = weight, isSpacer = true)

    private fun buildRows(layoutMode: Int, shiftState: Int, isSplit: Boolean, splitGapWeight: Float): List<List<KeySpec>> {
        return when (layoutMode) {
            KrustBridge.LAYOUT_SYMBOLS -> listOf(
                splitRow(rowChars("12345"), rowChars("67890"), isSplit, splitGapWeight),
                splitRow(rowChars("@#€_&"), rowChars("-+()"), isSplit, splitGapWeight),
                splitRow(
                    listOf(KeySpec("=\\<", KrustBridge.KEY_TO_SYMBOLS_ALT, 1.4f, STYLE_ACTION)) + rowChars("*\"':"),
                    rowChars(";!?") + listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.4f, STYLE_ACTION)),
                    isSplit,
                    splitGapWeight
                ),
                bottomRow("ABC", KrustBridge.KEY_TO_LETTERS, ',', '.', isSplit, splitGapWeight)
            )
            KrustBridge.LAYOUT_SYMBOLS_ALT -> listOf(
                splitRow(rowChars("~`|•√"), rowChars("π÷×§Δ"), isSplit, splitGapWeight),
                splitRow(rowChars("£¢¥^°"), rowChars("={}\\"), isSplit, splitGapWeight),
                splitRow(
                    listOf(KeySpec("?123", KrustBridge.KEY_TO_SYMBOLS, 1.4f, STYLE_ACTION)) + rowChars("%©®™"),
                    rowChars("✓[]") + listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.4f, STYLE_ACTION)),
                    isSplit,
                    splitGapWeight
                ),
                bottomRow("ABC", KrustBridge.KEY_TO_LETTERS, '<', '>', isSplit, splitGapWeight)
            )
            KrustBridge.LAYOUT_NUMPAD -> listOf(
                rowChars("123") + listOf(KeySpec("-", '-'.code, 1f, STYLE_ACTION)),
                rowChars("456") + listOf(KeySpec(" ", ' '.code, 1f, STYLE_ACTION)),
                rowChars("789") + listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1f, STYLE_ACTION)),
                listOf(
                    KeySpec(",", ','.code, 1f, STYLE_ACTION),
                    KeySpec("0", '0'.code, 1f),
                    KeySpec(".", '.'.code, 1f, STYLE_ACTION),
                    KeySpec("", KrustBridge.KEY_ENTER, 1f, STYLE_ENTER, iconRes = enterIconRes())
                )
            )
            else -> {
                val upper = shiftState > KrustBridge.SHIFT_OFF
                val shiftLabel = if (shiftState == KrustBridge.SHIFT_CAPS) "⇪" else "⇧"
                val rows = ArrayList<List<KeySpec>>(5)
                if (numberRowEnabled) {
                    rows.add(splitRow(rowChars("12345"), rowChars("67890"), isSplit, splitGapWeight))
                }
                rows.add(splitRow(rowLetters("qwert", upper), rowLetters("yuiop", upper), isSplit, splitGapWeight))
                rows.add(splitRow(rowLetters("asdfg", upper), rowLetters("hjkl", upper), isSplit, splitGapWeight))
                rows.add(
                    splitRow(
                        listOf(KeySpec(shiftLabel, KrustBridge.KEY_SHIFT, 1.4f, STYLE_ACTION)) +
                                rowLetters("zxcv", upper),
                        rowLetters("bnm", upper) +
                                listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.4f, STYLE_ACTION)),
                        isSplit,
                        splitGapWeight
                    )
                )
                rows.add(bottomRow("?123", KrustBridge.KEY_TO_SYMBOLS, ',', '.', isSplit, splitGapWeight))
                rows
            }
        }
    }

    private fun rowLetters(chars: String, upper: Boolean): List<KeySpec> =
        chars.map { c ->
            val display = if (upper) c.uppercaseChar().toString() else c.toString()
            KeySpec(display, c.code, 1f)
        }

    private fun rowChars(chars: String): List<KeySpec> =
        chars.map { c -> KeySpec(c.toString(), c.code, 1f) }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}