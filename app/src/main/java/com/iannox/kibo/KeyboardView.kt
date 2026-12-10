package com.iannox.kibo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.LruCache
import android.util.SparseIntArray
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.learning.GlideSampleRecorder
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min

class KeyboardView(
    context: Context,
    private val sendCommand: (action: Int, payload: Int) -> Boolean,
    private val onToolbarCommand: (cmd: Int, textArg: String?) -> Boolean,
    private val clipboardProvider: () -> List<KiboPrefs.ClipboardEntry>,
    private val onPinClipboard: (Long) -> Unit,
    private val onDeleteClipboard: (Long) -> Unit,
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
        val text: String,
        val row: Int,
        val col: Int,
        val centerX: Float
    )

    companion object {
        private const val STYLE_NORMAL = 0
        private const val STYLE_ACTION = 1
        private const val STYLE_ENTER = 2
        private const val ALT_MAX_COLS = 5
        const val SUGGESTION_STRIP_DP = 38
        // Longer than this, a swipe up is a slow glide rather than a flick.
        private const val SWIPE_UP_MAX_MS = 350L
        private const val SHARED_ROW_FADE_MS = 150L
        private const val SHARED_ROW_TIP_MS = 6000L
        private const val SHARED_ROW_TIP_MIN_MS = 1500L
        const val CMD_CLIPBOARD_PANEL = -500
        const val CMD_ONE_HANDED = -501
        const val CMD_EMOJI_PANEL = -502
        private const val KEY_EXIT_NUMPAD_OVERRIDE = -910
        private const val KEY_EMOJI = -920
        // Long-press cell that opens the emoji panel instead of typing itself.
        private const val EMOJI_OPENER = "\uD83D\uDE42"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    // Every tile is rebuilt on each refresh: a cache smaller than the history re-decodes them all from disk.
    private val thumbnailCache = LruCache<String, Bitmap>(KiboPrefs.MAX_CLIPBOARD_ITEMS)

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
    private var symbolsNumberRowEnabled = true
    private var keyHeightDp = KiboPrefs.DEFAULT_KEY_HEIGHT_DP
    private var splitLandscapeEnabled = true
    private var longPressDelayMs = KiboPrefs.DEFAULT_LONG_PRESS_MS.toLong()
    private var numpadLongPressDelayMs = KiboPrefs.DEFAULT_NUMPAD_LONG_PRESS_MS.toLong()
    private var charDeleteSpeedMs = KiboPrefs.DEFAULT_CHAR_DELETE_MS.toLong()
    private var backspaceByWord = false
    private var wordDeleteSpeedMs = KiboPrefs.DEFAULT_WORD_DELETE_MS.toLong()

    private var customSym1Chars = KiboPrefs.DEFAULT_SYM1_CHARS
    private var customSym2Chars = KiboPrefs.DEFAULT_SYM2_CHARS

    private var hapticEnabled = true
    private var keySoundEnabled = false
    private var keySoundVolume = 0.4f
    private var keyCornerRadiusDp = 8
    private var keyGapDp = 6
    private var keyLabelScale = 1f
    private var extraBottomPadPx = 0
    private var glideTrailScale = 1f
    // Pixel phones ship Google Sans Text as a system font family, as Gboard uses; elsewhere
    // the lookup falls back to the default sans-serif.
    private val keyFont = Typeface.create("google-sans-text", Typeface.NORMAL)
    private val letterTypeface = Typeface.create(keyFont, 500, false)
    private val labelTypeface = Typeface.create(keyFont, 600, false)
    private var keyHintsEnabled = false
    private var swipeUpEnabled = true
    private var swipeUpPreviewEnabled = true
    private var swipeUpChoices: Map<Char, Char> = emptyMap()
    private var animationsEnabled = true
    private var sharedRowTipShown = false
    // When the tip went up, 0 once it is gone: it covers the top rows, so typing on dismisses it.
    private var sharedRowTipAt = 0L
    private var flickPreviewShown = false
    private var toolbarInSuggestionRow = false
    // Set while the toolbar shares the suggestion row: it then shows only with nothing to suggest.
    private var sharedRowToolbar: View? = null
    private var sharedRowToggle: ImageButton? = null
    // The tools brought up over the words with the row's toggle; typing brings the words back.
    private var toolsOverWords = false
    // What the shared row last showed, null right after a rebuild so the first state lands unanimated.
    private var sharedRowShowsWords: Boolean? = null
    // The finger a swipe up for the corner character may come from, while it is the only one down.
    private var flickPointerId = -1
    private var flickKeyIdx = -1
    private var flickDownX = 0f
    private var flickDownY = 0f
    private var flickDownTime = 0L
    private var flickMaxDx = 0f
    // The letter layout's top row: a key's digit alternate follows its place there (AZERTY's a gets 1).
    private var letterTopRow = ""
    private var oneHandedEnabled = false
    private var oneHandedRight = true
    private var oneHandedWidthPct = 82
    private var oneHandedControls: View? = null
    private var rowHeightScales = FloatArray(KiboPrefs.ROW_HEIGHT_PCT.size) { 1f }
    private var hapticMuteDnd = true
    private var hapticMuteVibrate = false
    private var hapticMuteSilent = true

    private var lastAppliedEffectiveHeightDp = KiboPrefs.DEFAULT_KEY_HEIGHT_DP
    private var selectionModeVisual = false
    private var clipboardPanelOpen = false
    private var emojiPanelOpen = false
    private val panelOpen: Boolean get() = clipboardPanelOpen || emojiPanelOpen
    private var emojiVariantPopup: PopupWindow? = null
    private var tooltipPopup: PopupWindow? = null
    private val hideTooltip = Runnable {
        tooltipPopup?.dismiss()
        tooltipPopup = null
    }

    // Non-null while searching emoji: the letter keys type into this query, not into the app.
    private var emojiSearchQuery: StringBuilder? = null
    private var emojiSearchLabel: TextView? = null
    private var emojiSearchResults: LinearLayout? = null
    private var emojiKeyPlacement = KiboPrefs.EMOJI_KEY_COMMA
    private var fieldKind = FieldKind.TEXT
    private var expandedClipboardId: Long? = null
    private var numpadOverrideActive = false
    private var pendingHitboxSyncAfterRelease = false

    private var toolbarContainer: View? = null
    private var selectToggleView: View? = null
    private var clipboardToggleView: View? = null
    private var clipboardListContainer: LinearLayout? = null

    var onSuggestionPicked: ((String) -> Unit)? = null

    /** A suggestion the user long-pressed and then confirmed removing. */
    var onRemoveSuggestion: ((String) -> Unit)? = null
    var onUndoRemoveSuggestion: ((String) -> Unit)? = null

    var onGlideCandidates: ((candidates: List<String>, initialCharCommitted: Boolean, shiftState: Int, isFinal: Boolean) -> Unit)? = null
    /** Returns the word before the cursor, ignoring the letter committed by the glide's touch-down. */
    var glideContextProvider: ((initialCharCommitted: Boolean) -> String)? = null

    var onSpaceLongPress: (() -> Unit)? = null
    private var spaceHoldPointerId = -1
    private var spaceHoldDownX = 0f
    private var spaceHoldDownY = 0f
    private val spaceHoldTrigger = Runnable {
        if (spaceHoldPointerId != -1) {
            spaceHoldPointerId = -1
            cancelActiveTouches()
            triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
            onSpaceLongPress?.invoke()
        }
    }

    private var glideTypingEnabled = true
    private var glideTrailEnabled = true
    private var glideTrailStyle = KiboPrefs.GLIDE_TRAIL_STYLE_TAPERED
    private var glideTrailColor = KiboPrefs.DEFAULT_GLIDE_TRAIL_COLOR

    private var glidePointerId = -1
    private var glideDownX = 0f
    private var glideDownY = 0f
    private var glideActive = false
    private var glideInitialCharCommitted = false
    private var glideStartShiftState = KrustBridge.SHIFT_OFF
    private var glidePrevWord = ""
    private var keyGeometry: Triple<String, FloatArray, FloatArray>? = null
    /** The last finished swipe as the decoder saw it, for [GlideSampleRecorder]. */
    var lastGlideTrace: GlideSampleRecorder.Trace? = null
        private set
    private var lastLiveGlideDecodeMs = 0L
    private val glideDecodeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "KiboGlideDecode").apply { isDaemon = true }
    }
    private val glideDecodeGen = java.util.concurrent.atomic.AtomicInteger(0)
    private val glideRawXs = ArrayList<Float>(128)
    private val glideRawYs = ArrayList<Float>(128)
    private val glideNormXs = ArrayList<Float>(128)
    private val glideNormYs = ArrayList<Float>(128)

    private var trailFadeAlpha = 0f
    private val glideTrailPath = android.graphics.Path()
    private val glideTrailPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    private val smoothTrailStrokePx = 4.5f * resources.displayMetrics.density
    private val trailFadeStep = object : Runnable {
        override fun run() {
            if (trailFadeAlpha <= 0.04f) {
                trailFadeAlpha = 0f
                glideRawXs.clear()
                glideRawYs.clear()
                invalidate()
                return
            }
            trailFadeAlpha = (trailFadeAlpha - 0.14f).coerceAtLeast(0f)
            invalidate()
            mainHandler.postDelayed(this, 16L)
        }
    }

    private var suggestionBarContainer: LinearLayout? = null
    private val suggestionSlots = ArrayList<TextView>(3)
    private val suggestionDividers = ArrayList<View>(2)
    private var currentSuggestions: List<String> = emptyList()
    private var currentWillAutoReplace = false

    // Rebuilding the list under a finger cancels its swipe or long-press, so refreshes wait for the lift.
    private var clipboardCardTouched = false
    private var clipboardRefreshDeferred = false

    private val clipboardExpiryTicker = object : Runnable {
        override fun run() {
            if (!clipboardPanelOpen) return
            refreshClipboardPanel()
            mainHandler.postDelayed(this, 15_000L)
        }
    }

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

    private var activeToolbarRepeatCmd = 0
    private val toolbarRepeater = object : Runnable {
        override fun run() {
            val cmd = activeToolbarRepeatCmd
            if (cmd == 0) return
            val executed = onToolbarCommand(cmd, null)
            if (executed) {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            mainHandler.postDelayed(this, charDeleteSpeedMs.coerceAtLeast(35L))
        }
    }

    private val previewText = TextView(context).apply {
        gravity = Gravity.CENTER
        typeface = letterTypeface
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        elevation = dp(4).toFloat()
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

    private var symbolsHoldPointerId = -1
    private var symbolsHoldDownX = 0f
    private var symbolsHoldDownY = 0f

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

    private val numpadHoldTrigger = Runnable {
        val pid = symbolsHoldPointerId
        if (pid != -1) {
            symbolsHoldPointerId = -1
            dismissKeyPreview()
            cancelLongPressTimer()
            stopBackspaceRepeat()
            numpadOverrideActive = true
            triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
            renderLayout()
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

    fun resetTransientModes() {
        val hadOverride = numpadOverrideActive || emojiPanelOpen || emojiSearchQuery != null
        numpadOverrideActive = false
        clipboardPanelOpen = false
        emojiPanelOpen = false
        emojiSearchQuery = null
        dismissEmojiVariants()
        expandedClipboardId = null
        cancelSymbolsHoldTimer()
        if (hadOverride) {
            renderLayout()
        }
    }

    /** Addresses get their own keys: "/" or "@" by the space bar, domains on the period. */
    fun setFieldKind(kind: FieldKind) {
        fieldKind = kind
    }

    fun reloadPreferences() {
        themeMode = KiboPrefs.getThemeMode(context)
        palette = KeyboardPalette.resolve(context, themeMode)
        keyBordersEnabled = KiboPrefs.isKeyBordersEnabled(context)
        keyPreviewEnabled = KiboPrefs.isKeyPreviewEnabled(context)
        keyHintsEnabled = KiboPrefs.isKeyHintsEnabled(context)
        swipeUpEnabled = KiboPrefs.isSwipeUpAlternateEnabled(context)
        swipeUpPreviewEnabled = KiboPrefs.isSwipeUpPreviewEnabled(context)
        swipeUpChoices = KiboPrefs.getSwipeUpChoices(context)
        animationsEnabled = KiboPrefs.isAnimationsEnabled(context)
        sharedRowTipShown = KiboPrefs.isSharedRowTipShown(context)
        oneHandedEnabled = KiboPrefs.isOneHandedEnabled(context)
        oneHandedRight = KiboPrefs.isOneHandedRight(context)
        oneHandedWidthPct = KiboPrefs.ONE_HANDED_WIDTH_PCT.get(context)

        toolbarEnabled = KiboPrefs.isToolbarEnabled(context)
        toolbarMultiRowEnabled = KiboPrefs.isToolbarMultiRowEnabled(context)
        toolbarInSuggestionRow = KiboPrefs.isToolbarInSuggestionRow(context)
        emojiKeyPlacement = KiboPrefs.getEmojiKeyPlacement(context)
        enabledToolbarTools = KiboPrefs.getToolbarConfig(context)
            .filter { it.enabled && (it.tool != KiboPrefs.EMOJI_TOOL || emojiKeyPlacement == KiboPrefs.EMOJI_KEY_TOOLBAR) }
            .map { it.tool }

        numberRowEnabled = KiboPrefs.isNumberRowEnabled(context)
        symbolsNumberRowEnabled = KiboPrefs.isSymbolsNumberRowEnabled(context)
        keyHeightDp = KiboPrefs.getKeyHeightDp(context)
        splitLandscapeEnabled = KiboPrefs.isSplitLandscapeEnabled(context)
        longPressDelayMs = KiboPrefs.getLongPressDelayMs(context).toLong()
        numpadLongPressDelayMs = KiboPrefs.getNumpadLongPressMs(context).toLong()
        charDeleteSpeedMs = KiboPrefs.getBackspaceCharSpeedMs(context).toLong()
        backspaceByWord = KiboPrefs.isBackspaceByWordEnabled(context)
        wordDeleteSpeedMs = KiboPrefs.getBackspaceWordSpeedMs(context).toLong()

        customSym1Chars = KiboPrefs.getCustomSym1Chars(context)
        customSym2Chars = KiboPrefs.getCustomSym2Chars(context)

        hapticEnabled = KiboPrefs.isHapticEnabled(context)
        keySoundEnabled = KiboPrefs.isKeySoundEnabled(context)
        keySoundVolume = KiboPrefs.KEY_SOUND_VOLUME_PCT.get(context) / 100f
        keyCornerRadiusDp = KiboPrefs.KEY_CORNER_RADIUS_DP.get(context)
        keyGapDp = KiboPrefs.KEY_GAP_DP.get(context)
        keyLabelScale = KiboPrefs.KEY_LABEL_SCALE_PCT.get(context) / 100f
        extraBottomPadPx = dp(KiboPrefs.KEYBOARD_BOTTOM_PAD_DP.get(context))
        glideTrailScale = KiboPrefs.GLIDE_TRAIL_WIDTH_PCT.get(context) / 100f
        rowHeightScales = FloatArray(KiboPrefs.ROW_HEIGHT_PCT.size) { KiboPrefs.ROW_HEIGHT_PCT[it].get(context) / 100f }
        hapticMuteDnd = KiboPrefs.isHapticMuteDndEnabled(context)
        hapticMuteVibrate = KiboPrefs.isHapticMuteVibrateEnabled(context)
        hapticMuteSilent = KiboPrefs.isHapticMuteSilentEnabled(context)

        setBackgroundColor(palette.background)
        altSelectedBg.setColor(palette.keyEnterBg)
        previewText.setTextColor(palette.keyText)
        previewText.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(palette.popupBg)
            setStroke(dp(1), palette.borderColor)
        }

        glideTypingEnabled = KiboPrefs.isGlideTypingEnabled(context)
        glideTrailEnabled = KiboPrefs.isGlideTrailEnabled(context)
        glideTrailStyle = KiboPrefs.getGlideTrailStyle(context)
        glideTrailColor = if (themeMode == KiboPrefs.THEME_DYNAMIC) {
            palette.keyEnterBg
        } else {
            KiboPrefs.getGlideTrailColor(context)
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
        btn.background = toolbarButtonBackground(active)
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

    private fun playKeyClick(code: Int) {
        if (!keySoundEnabled) return
        val effect = when (code) {
            ' '.code -> AudioManager.FX_KEYPRESS_SPACEBAR
            KrustBridge.KEY_BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
            KrustBridge.KEY_ENTER -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        audioManager?.playSoundEffect(effect, keySoundVolume)
    }

    private fun triggerHaptic(constant: Int) {
        if (shouldAllowHaptic()) {
            performHapticFeedback(constant)
        }
    }

    private fun addGlidePoint(x: Float, y: Float) {
        glideRawXs.add(x)
        glideRawYs.add(y)
        glideNormXs.add((x / width.toFloat()).coerceIn(0f, 1f))
        glideNormYs.add((y / height.toFloat()).coerceIn(0f, 1f))
    }

    private fun resetGlideGesture(fadeOut: Boolean) {
        glideDecodeGen.incrementAndGet()
        glidePointerId = -1
        glideActive = false
        glideInitialCharCommitted = false
        glideNormXs.clear()
        glideNormYs.clear()
        if (fadeOut && glideTrailEnabled && glideRawXs.size >= 2) {
            trailFadeAlpha = 1f
            mainHandler.removeCallbacks(trailFadeStep)
            mainHandler.postDelayed(trailFadeStep, 30L)
        } else {
            trailFadeAlpha = 0f
            glideRawXs.clear()
            glideRawYs.clear()
            mainHandler.removeCallbacks(trailFadeStep)
            invalidate()
        }
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        val totalPts = glideRawXs.size
        if (!glideTrailEnabled || trailFadeAlpha <= 0f || totalPts < 2) return

        val rgb = glideTrailColor and 0x00FFFFFF
        val maxTailPoints = 26
        val startIdx = (totalPts - maxTailPoints).coerceAtLeast(0)

        if (glideTrailStyle == KiboPrefs.GLIDE_TRAIL_STYLE_SMOOTH) {
            // Quadratic segments through the midpoints keep the stroke C1-continuous
            // even at the coarse touch sampling rate of fast swipes.
            val lastIdx = totalPts - 1
            glideTrailPath.rewind()
            glideTrailPath.moveTo(glideRawXs[startIdx], glideRawYs[startIdx])
            for (i in (startIdx + 1) until lastIdx) {
                glideTrailPath.quadTo(
                    glideRawXs[i],
                    glideRawYs[i],
                    (glideRawXs[i] + glideRawXs[i + 1]) * 0.5f,
                    (glideRawYs[i] + glideRawYs[i + 1]) * 0.5f
                )
            }
            glideTrailPath.lineTo(glideRawXs[lastIdx], glideRawYs[lastIdx])
            glideTrailPaint.strokeWidth = smoothTrailStrokePx * glideTrailScale
            glideTrailPaint.color = rgb or ((trailFadeAlpha * 210f).toInt().coerceIn(0, 255) shl 24)
            canvas.drawPath(glideTrailPath, glideTrailPaint)
            return
        }

        val span = (totalPts - 1 - startIdx).coerceAtLeast(1)
        val maxStroke = dp(7).toFloat() * (0.45f + 0.55f * trailFadeAlpha) * glideTrailScale
        val minStroke = dp(1).toFloat() * glideTrailScale

        for (i in (startIdx + 1) until totalPts) {
            val t = (i - startIdx).toFloat() / span.toFloat()
            val eased = t * t
            val alphaInt = (trailFadeAlpha * (35f + 175f * eased)).toInt().coerceIn(0, 255)
            glideTrailPaint.color = rgb or (alphaInt shl 24)
            glideTrailPaint.strokeWidth = minStroke + (maxStroke - minStroke) * t
            canvas.drawLine(
                glideRawXs[i - 1],
                glideRawYs[i - 1],
                glideRawXs[i],
                glideRawYs[i],
                glideTrailPaint
            )
        }
    }
    fun cancelActiveTouches() {
        dismissKeyPreview()
        dismissAltPopup()
        cancelLongPressTimer()
        cancelSymbolsHoldTimer()
        resetGlideGesture(fadeOut = false)
        flickPointerId = -1
        stopBackspaceRepeat()
        stopToolbarRepeat()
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
        mainHandler.removeCallbacks(clipboardExpiryTicker)
        cancelActiveTouches()
        // A view replaced by onCreateInputView never sees onWindowHidden, which clears its popups.
        dismissEmojiVariants()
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

    private fun keyBackgroundForStyle(style: Int): android.graphics.drawable.Drawable {
        val radiusPx = dp(keyCornerRadiusDp).toFloat()
        val borderPx = if (keyBordersEnabled) dp(1) else 0
        return when (style) {
            STYLE_ENTER -> palette.buildKeyBackground(palette.keyEnterBg, palette.keyEnterPressed, radiusPx, 0)
            STYLE_ACTION -> palette.buildKeyBackground(palette.keyActionBg, palette.keyActionPressed, radiusPx, borderPx)
            else -> palette.buildKeyBackground(palette.keyBg, palette.keyPressed, radiusPx, borderPx)
        }
    }

    fun renderLayout() {
        cancelActiveTouches()
        mainHandler.removeCallbacks(clipboardExpiryTicker)
        keyViews.clear()
        keySpecs.clear()
        toolbarContainer = null
        sharedRowToolbar = null
        sharedRowToggle = null
        sharedRowShowsWords = null
        selectToggleView = null
        clipboardToggleView = null
        clipboardListContainer = null
        oneHandedControls = null
        removeAllViews()

        val bounds = currentWindowBoundsPx()
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val windowWidthDp = bounds.width() / density
        val windowHeightDp = bounds.height() / density
        val effectiveContentWidthDp = windowWidthDp

        val rustLayoutMode = KrustBridge.getLayoutMode()
        val effectiveLayoutMode = if (numpadOverrideActive) KrustBridge.LAYOUT_NUMPAD else rustLayoutMode
        val shiftState = KrustBridge.getShiftState()
        val isLandscape = windowWidthDp > windowHeightDp
        val isSplit = splitLandscapeEnabled && isLandscape && windowWidthDp >= 560f

        val splitGapWeight = if (isSplit) {
            ((windowWidthDp - 480f) / 140f).coerceIn(1.3f, 3.2f)
        } else {
            0f
        }

        val rows = buildRows(effectiveLayoutMode, shiftState, isSplit, splitGapWeight)
        val rowCount = rows.size.coerceAtLeast(1)

        val showToolbar = toolbarEnabled && enabledToolbarTools.isNotEmpty()
        val singleToolbarRowDp = if (isLandscape) 30 else 34
        val minToolSlotDp = if (effectiveContentWidthDp < 360f) 40f else 44f
        val maxColsPerRow = ((effectiveContentWidthDp - 8f) / minToolSlotDp).toInt().coerceAtLeast(4)
        // An emoji search takes the shared row whole, so the keyboard keeps its height while searching.
        val shareRow = showToolbar && toolbarInSuggestionRow && KiboPrefs.isSuggestionsEnabled(context)
        val toolbarRowCount = if (!showToolbar || shareRow) {
            0
        } else if (toolbarMultiRowEnabled) {
            ceil(enabledToolbarTools.size.toDouble() / maxColsPerRow).toInt().coerceAtLeast(1)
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

        if (emojiSearchQuery != null) {
            val strip = buildEmojiSearchStrip(if (shareRow) SUGGESTION_STRIP_DP else 44)
            // With no toolbar below it, only this keeps the strip's taps from being read as keys.
            toolbarContainer = strip
            addView(strip)
        } else if (shareRow) {
            val row = object : LinearLayout(context) {
                private var downX = 0f
                private var downY = 0f
                private var swiping = false

                override fun onInterceptTouchEvent(ev: MotionEvent) = trackSwipe(ev)

                // Also swallows taps in the gaps around the toggle, which would otherwise reach the
                // nearest key through findKeyIndexAt's slop.
                override fun onTouchEvent(ev: MotionEvent): Boolean {
                    trackSwipe(ev)
                    return true
                }

                private fun trackSwipe(ev: MotionEvent): Boolean {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = ev.x
                            downY = ev.y
                            swiping = false
                        }
                        MotionEvent.ACTION_MOVE -> if (!swiping) swiping = startsSharedRowSwipe(ev.x - downX, ev.y - downY)
                        MotionEvent.ACTION_UP -> if (swiping && abs(ev.x - downX) >= dp(32)) flipSharedRow()
                    }
                    return swiping
                }
            }.apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(palette.background)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(SUGGESTION_STRIP_DP))
            }
            sharedRowToggle = ImageButton(context).apply {
                setImageResource(R.drawable.ic_set_toolbar)
                scaleType = ImageView.ScaleType.CENTER
                minimumWidth = 0
                minimumHeight = 0
                layoutParams = LayoutParams(dp(34), dp(30)).apply { marginStart = dp(4) }
                setOnClickListener { flipSharedRow() }
                setOnLongClickListener {
                    triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                    // CLEAR_TOP + SINGLE_TOP reuse an open Settings, which then switches page in onNewIntent.
                    val intent = Intent(context, SettingsActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                        putExtra(SettingsActivity.EXTRA_PAGE, SettingsActivity.PAGE_TOOLBAR)
                    }
                    context.startActivity(intent)
                    true
                }
            }
            row.addView(sharedRowToggle)
            val slot = FrameLayout(context).apply {
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            }
            slot.addView(buildSuggestionStrip())
            val tools = buildScrollableToolbar(dp(SUGGESTION_STRIP_DP), effectiveContentWidthDp)
            slot.addView(tools)
            row.addView(slot)
            sharedRowToolbar = tools
            toolbarContainer = row
            addView(row)
            updateSuggestions(currentSuggestions, currentWillAutoReplace)
        } else if (KiboPrefs.isSuggestionsEnabled(context)) {
            addView(buildSuggestionStrip())
        }

        if (showToolbar && !shareRow) {
            val tbView = if (toolbarMultiRowEnabled) {
                buildMultiRowToolbar(dp(singleToolbarRowDp), toolbarRowCount)
            } else {
                buildScrollableToolbar(dp(singleToolbarRowDp), effectiveContentWidthDp)
            }
            toolbarContainer = tbView
            addView(tbView)
        }

        val rowHeights = IntArray(rows.size) { dp(Math.round(effectiveHeightDp * rowScales[it])) }
        // Each key takes half the gap on every side, so neighbours end up keyGapDp apart.
        val keyMargin = dp(keyGapDp) / 2

        if (clipboardPanelOpen) {
            addView(buildClipboardPanel(rowHeights.sum()))
            mainHandler.removeCallbacks(clipboardExpiryTicker)
            mainHandler.postDelayed(clipboardExpiryTicker, 15_000L)
            return
        }
        if (emojiPanelOpen) {
            // Takes the hidden suggestion bar's height too, so the keyboard keeps its size.
            val stripPx = if (KiboPrefs.isSuggestionsEnabled(context) && !shareRow) dp(SUGGESTION_STRIP_DP) else 0
            addView(buildEmojiPanel(rowHeights.sum() + stripPx))
            return
        }

        val charTextSp = (effectiveHeightDp * 0.40f).coerceIn(15f, 23f) * keyLabelScale
        val actionTextSp = (effectiveHeightDp * 0.28f).coerceIn(11f, 16f) * keyLabelScale

        // A split keyboard already puts the keys under both thumbs, so it takes precedence.
        val keysParent = if (oneHandedEnabled && !isSplit) buildOneHandedFrame() else this
        val lang = KiboPrefs.getActiveLanguage(context)
        val upper = shiftState > KrustBridge.SHIFT_OFF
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

                val effectiveStyle = if (spec.code == KrustBridge.KEY_SHIFT && upper) {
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
                        contentDescription = when (spec.code) {
                            KrustBridge.KEY_SHIFT -> "Shift"
                            KrustBridge.KEY_BACKSPACE -> "Delete"
                            KEY_EMOJI -> "Emoji"
                            else -> null
                        }
                        background = bgDrawable
                        layoutParams = keyParams
                    }
                } else {
                    val isSpaceLetterKey = spec.code == ' '.code && effectiveLayoutMode == KrustBridge.LAYOUT_LETTERS
                    val displayLabel = if (isSpaceLetterKey) {
                        KeyboardLayouts.spaceLabel(lang)
                    } else {
                        spec.label
                    }
                    val resolvedTextSp = when {
                        isSpaceLetterKey -> 12.5f
                        spec.label.length > 1 -> actionTextSp
                        else -> charTextSp
                    }
                    KeyLabelView(context).apply {
                        cornerHint = keyHint(spec.code, lang, upper)
                        hintPaint.textSize = sp(resolvedTextSp * 0.5f)
                        hintInset = dp(5).toFloat()
                        text = displayLabel
                        gravity = Gravity.CENTER
                        isAllCaps = false
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, resolvedTextSp)
                        typeface = if (effectiveStyle != STYLE_NORMAL || isSpaceLetterKey) labelTypeface else letterTypeface
                        setTextColor(fgColor)
                        alpha = if (isSpaceLetterKey) 0.65f else 1f
                        background = bgDrawable
                        layoutParams = keyParams
                    }
                }

                keyView.stateListAnimator = if (animationsEnabled) keyPressAnimator() else null
                keyViews.add(keyView)
                keySpecs.add(spec)
                rowLayout.addView(keyView)
            }
            keysParent.addView(rowLayout)
        }
    }

    // Bare icons with a round highlight, as on Gboard: key-like tiles made the toolbar read as a
    // second row of keys.
    private fun toolbarButtonBackground(active: Boolean) = StateListDrawable().apply {
        fun pill(color: Int) = GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(color)
        }
        addState(intArrayOf(android.R.attr.state_pressed), pill(if (active) palette.keyEnterPressed else palette.keyActionPressed))
        if (active) addState(intArrayOf(), pill(palette.keyEnterBg))
    }

    private fun createToolbarButtonView(
        tool: KiboPrefs.ToolbarTool,
        params: LayoutParams
    ): View {
        val isSelToggle = tool.cmd == KiboImeService.CMD_TOGGLE_SELECT
        val isClipToggle = tool.cmd == CMD_CLIPBOARD_PANEL
        val active = (isSelToggle && selectionModeVisual) || (isClipToggle && clipboardPanelOpen) ||
            (tool.cmd == CMD_ONE_HANDED && oneHandedEnabled) || (tool.cmd == CMD_EMOJI_PANEL && emojiPanelOpen)
        val fg = if (active) palette.keyEnterText else palette.keyText
        val bg = toolbarButtonBackground(active)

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
            btnView.setOnLongClickListener {
                triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                showTooltip(it, Rect(0, 0, it.width, it.height), tool.title)
                true
            }
            btnView.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) hideTooltipSoon()
                false
            }
            btnView.setOnClickListener {
                if (tool.cmd == CMD_EMOJI_PANEL) {
                    setEmojiPanelOpen(!emojiPanelOpen)
                } else if (tool.cmd == CMD_CLIPBOARD_PANEL) {
                    clipboardPanelOpen = !clipboardPanelOpen
                    emojiPanelOpen = false
                    expandedClipboardId = null
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    onToolbarCommand(CMD_CLIPBOARD_PANEL, null)
                    mainHandler.post { renderLayout() }
                } else if (tool.cmd == CMD_ONE_HANDED) {
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    setOneHanded(!oneHandedEnabled)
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
            text = "CLIPBOARD • TAP PASTE • SWIPE DEL • HOLD PIN"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.05f
            setTextColor(palette.keyText)
            alpha = 0.7f
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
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
            minimumWidth = 0
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                expandedClipboardId = null
                onClearClipboard()
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                refreshClipboardPanel()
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
            minimumWidth = 0
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(32))
            setOnClickListener {
                clipboardPanelOpen = false
                expandedClipboardId = null
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                mainHandler.post { renderLayout() }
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
        if (clipboardCardTouched) {
            clipboardRefreshDeferred = true
            return
        }
        val box = clipboardListContainer ?: return
        if (clipboardPanelOpen) {
            populateClipboardItems(box)
        }
    }

    private fun releaseClipboardCard() {
        clipboardCardTouched = false
        if (clipboardRefreshDeferred) {
            clipboardRefreshDeferred = false
            // Posted: a CANCEL can arrive from inside removeAllViews, mid-rebuild.
            mainHandler.post { refreshClipboardPanel() }
        }
    }

    private fun populateClipboardItems(listBox: LinearLayout) {
        listBox.removeAllViews()

        if (!KiboPrefs.hasScreenshotReadPermission(context)) {
            listBox.addView(Button(context).apply {
                text = "Tap to allow photo access for automatic screenshots"
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyEnterText)
                background = keyBackgroundForStyle(STYLE_ENTER)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
                setOnClickListener {
                    val intent = Intent(context, SettingsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra("request_media_permission", true)
                    }
                    context.startActivity(intent)
                }
            })
        }

        val entries = try {
            clipboardProvider()
        } catch (_: Exception) {
            emptyList()
        }

        if (entries.isEmpty()) {
            listBox.addView(TextView(context).apply {
                text = "Clipboard is empty — copy text or screenshots to see them here"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.keyText)
                alpha = 0.6f
                setPadding(dp(12), dp(28), dp(12), dp(28))
            })
            return
        }

        for (pair in entries.chunked(2)) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }

            val leftCard = buildClipboardCard(pair[0]).apply {
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(3)
                }
            }
            row.addView(leftCard)

            if (pair.size > 1) {
                val rightCard = buildClipboardCard(pair[1]).apply {
                    layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(3)
                    }
                }
                row.addView(rightCard)
            } else {
                row.addView(View(context).apply {
                    layoutParams = LayoutParams(0, 0, 1f).apply {
                        marginStart = dp(3)
                    }
                })
            }

            listBox.addView(row)
        }
    }

    private fun loadThumbnailBitmap(fileName: String): Bitmap? {
        thumbnailCache.get(fileName)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        val file = File(KiboClipboardProvider.getImagesDir(context), fileName)
        if (!file.exists()) return null

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 480 || bounds.outHeight / sample > 480) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            thumbnailCache.put(fileName, bmp)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildClipboardCard(entry: KiboPrefs.ClipboardEntry): View {
        val isExpanded = expandedClipboardId == entry.id

        val now = System.currentTimeMillis()
        val ttlMs = if (entry.pinned) {
            KiboPrefs.getClipboardPinnedTtlMinutes(context) * 60_000L
        } else {
            KiboPrefs.getClipboardTtlMinutes(context) * 60_000L
        }
        val remainingMin = (((entry.createdAtMs + ttlMs) - now).coerceAtLeast(0L) + 59_999L) / 60_000L
        val ttlBadgeText = if (remainingMin >= 60) {
            val h = remainingMin / 60
            val m = remainingMin % 60
            if (m == 0L) "${h}h" else "${h}h ${m}m"
        } else {
            "${remainingMin}m"
        }

        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = keyBackgroundForStyle(if (entry.pinned) STYLE_ACTION else STYLE_NORMAL)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        if (entry.isImage && entry.imageFileName != null) {
            val previewFrame = FrameLayout(context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (isExpanded) 130 else 86))
            }

            val imageView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(loadThumbnailBitmap(entry.imageFileName))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6).toFloat()
                    setColor(palette.background)
                }
                clipToOutline = true
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            previewFrame.addView(imageView)

            val metaPill = TextView(context).apply {
                text = if (entry.pinned) "📌 $ttlBadgeText" else ttlBadgeText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6).toFloat()
                    setColor(palette.popupBg)
                }
                setPadding(dp(6), dp(2), dp(6), dp(2))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                ).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
            }
            previewFrame.addView(metaPill)
            card.addView(previewFrame)
        } else {
            card.addView(TextView(context).apply {
                text = entry.text
                maxLines = if (isExpanded) 8 else 4
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(palette.keyText)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            })

            val footerRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                }
            }

            footerRow.addView(TextView(context).apply {
                text = if (entry.pinned) "📌 Pinned" else ""
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                alpha = 0.75f
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            })

            footerRow.addView(TextView(context).apply {
                text = ttlBadgeText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                alpha = 0.55f
            })

            card.addView(footerRow)
        }

        if (isExpanded) {
            val actionsBar = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                }
            }

            actionsBar.addView(Button(context).apply {
                text = if (entry.pinned) "Unpin" else "Pin"
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyEnterText)
                background = keyBackgroundForStyle(STYLE_ENTER)
                setPadding(dp(8), 0, dp(8), 0)
                minimumHeight = 0
                minimumWidth = 0
                layoutParams = LayoutParams(0, dp(30), 1f).apply {
                    marginEnd = dp(4)
                }
                setOnClickListener {
                    expandedClipboardId = null
                    onPinClipboard(entry.id)
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    refreshClipboardPanel()
                }
            })

            actionsBar.addView(Button(context).apply {
                text = "Del"
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                background = keyBackgroundForStyle(STYLE_ACTION)
                setPadding(dp(8), 0, dp(8), 0)
                minimumHeight = 0
                minimumWidth = 0
                layoutParams = LayoutParams(0, dp(30), 1f).apply {
                    marginEnd = dp(4)
                }
                setOnClickListener {
                    expandedClipboardId = null
                    onDeleteClipboard(entry.id)
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    refreshClipboardPanel()
                }
            })

            actionsBar.addView(Button(context).apply {
                text = "✕"
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                background = keyBackgroundForStyle(STYLE_ACTION)
                setPadding(dp(8), 0, dp(8), 0)
                minimumHeight = 0
                minimumWidth = 0
                layoutParams = LayoutParams(dp(30), dp(30))
                setOnClickListener {
                    expandedClipboardId = null
                    refreshClipboardPanel()
                }
            })

            card.addView(actionsBar)
        }

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val lpTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downRawX = 0f
        var downRawY = 0f
        var swiping = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!swiping) {
                longPressed = true
                triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                expandedClipboardId = if (expandedClipboardId == entry.id) null else entry.id
                clipboardCardTouched = false
                clipboardRefreshDeferred = false
                refreshClipboardPanel()
            }
        }

        card.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    swiping = false
                    longPressed = false
                    clipboardCardTouched = true
                    v.isPressed = true
                    mainHandler.postDelayed(longPressRunnable, lpTimeout)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!swiping && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f) {
                        swiping = true
                        v.isPressed = false
                        mainHandler.removeCallbacks(longPressRunnable)
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (swiping) {
                        v.translationX = dx
                        val progress = (abs(dx) / (v.width.coerceAtLeast(1) * 0.45f)).coerceIn(0f, 1f)
                        v.alpha = 1f - progress * 0.7f
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    v.isPressed = false
                    val dx = ev.rawX - downRawX
                    val swipedOut = swiping && abs(dx) >= v.width.coerceAtLeast(1) * 0.35f
                    // A swiped-out card keeps the list frozen until its exit animation ends.
                    if (!swipedOut) releaseClipboardCard()
                    if (swiping) {
                        if (swipedOut) {
                            val targetX = if (dx > 0) v.width.toFloat() else -v.width.toFloat()
                            triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                            v.animate()
                                .translationX(targetX)
                                .alpha(0f)
                                .setDuration(140L)
                                .setListener(object : AnimatorListenerAdapter() {
                                    override fun onAnimationEnd(animation: Animator) {
                                        if (expandedClipboardId == entry.id) {
                                            expandedClipboardId = null
                                        }
                                        clipboardCardTouched = false
                                        clipboardRefreshDeferred = false
                                        onDeleteClipboard(entry.id)
                                        refreshClipboardPanel()
                                    }
                                })
                                .start()
                        } else {
                            v.animate().translationX(0f).alpha(1f).setDuration(140L).start()
                        }
                    } else if (!longPressed) {
                        val ok = if (entry.isImage && entry.imageFileName != null) {
                            onToolbarCommand(KiboImeService.CMD_PASTE_IMAGE, entry.imageFileName)
                        } else {
                            onToolbarCommand(KiboImeService.CMD_PASTE_TEXT, entry.text)
                        }
                        if (!ok && entry.isImage) {
                            // The panel stays open on the tile, so the user can pick text instead.
                            triggerHaptic(HapticFeedbackConstants.REJECT)
                            showTooltip(v, Rect(0, 0, v.width, v.height), "This field can't take images")
                            mainHandler.postDelayed(hideTooltip, 2500L)
                            return@setOnTouchListener true
                        }
                        if (ok) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        clipboardPanelOpen = false
                        expandedClipboardId = null
                        mainHandler.post { renderLayout() }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    v.isPressed = false
                    releaseClipboardCard()
                    if (swiping) {
                        v.animate().translationX(0f).alpha(1f).setDuration(120L).start()
                    }
                    true
                }
                else -> false
            }
        }

        return card
    }

    private fun startToolbarRepeat(cmd: Int) {
        activeToolbarRepeatCmd = cmd
        mainHandler.removeCallbacks(toolbarRepeater)
        mainHandler.postDelayed(toolbarRepeater, 380L)
    }

    private fun stopToolbarRepeat() {
        activeToolbarRepeatCmd = 0
        mainHandler.removeCallbacks(toolbarRepeater)
    }

    fun updateShiftVisuals() {
        val shiftState = KrustBridge.getShiftState()
        val upper = shiftState > KrustBridge.SHIFT_OFF
        val lang = KiboPrefs.getActiveLanguage(context)
        for (i in keySpecs.indices) {
            val spec = keySpecs[i]
            if (spec.code == KrustBridge.KEY_SHIFT) {
                val icon = keyViews[i] as? ImageView ?: continue
                icon.setImageResource(shiftIcon(shiftState))
                icon.imageTintList = ColorStateList.valueOf(if (upper) palette.keyEnterText else palette.keyText)
                icon.background = keyBackgroundForStyle(if (upper) STYLE_ENTER else STYLE_ACTION)
                continue
            }
            val view = keyViews[i] as? TextView ?: continue
            if (spec.code > 0 && spec.code != ' '.code) {
                val ch = spec.code.toChar()
                if (ch.isLetter()) {
                    val nextLabel = if (upper) ch.uppercaseChar().toString() else ch.toString()
                    if (view.text != nextLabel) {
                        view.text = nextLabel
                        (view as? KeyLabelView)?.cornerHint = keyHint(spec.code, lang, upper)
                    }
                }
            }
        }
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
        if (panelOpen) return false
        val sb = suggestionBarContainer
        if (sb != null && sb.visibility == VISIBLE && ev.y <= sb.bottom) {
            return false
        }
        val tb = toolbarContainer
        if (tb != null && ev.y <= tb.bottom) {
            return false
        }
        val controls = oneHandedControls
        if (controls != null) {
            tempRect.set(0, 0, controls.width, controls.height)
            offsetDescendantRectToMyCoords(controls, tempRect)
            if (tempRect.contains(ev.x.toInt(), ev.y.toInt())) return false
        }
        return true
    }

    private fun findKeyIndexAt(x: Float, y: Float): Int {
        val ix = x.toInt()
        val iy = y.toInt()
        for (i in keyViews.indices) {
            val v = keyViews[i]
            tempRect.set(0, 0, v.width, v.height)
            offsetDescendantRectToMyCoords(v, tempRect)
            if (tempRect.contains(ix, iy)) {
                return i
            }
        }
        var bestIdx = -1
        var bestDist = dp(24).toFloat()
        for (i in keyViews.indices) {
            val v = keyViews[i]
            tempRect.set(0, 0, v.width, v.height)
            offsetDescendantRectToMyCoords(v, tempRect)
            val dx = when {
                x < tempRect.left -> tempRect.left - x
                x > tempRect.right -> x - tempRect.right
                else -> 0f
            }
            val dy = when {
                y < tempRect.top -> tempRect.top - y
                y > tempRect.bottom -> y - tempRect.bottom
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
        if (panelOpen) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // Not before it had a moment to be read: the first keys after it are mid-word.
                if (sharedRowTipAt != 0L && event.eventTime - sharedRowTipAt > SHARED_ROW_TIP_MIN_MS) {
                    sharedRowTipAt = 0L
                    mainHandler.removeCallbacks(hideTooltip)
                    hideTooltip.run()
                }
                if (toolsOverWords) {
                    toolsOverWords = false
                    updateSuggestions(currentSuggestions, currentWillAutoReplace)
                }
                // A finger landing while another holds a long-press popup releases that one first,
                // as LatinIME does: rolling onto the next key still writes the accent picked.
                if (altPopup != null) {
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
                    dismissKeyPreview()
                    scheduleSymbolsHold(pointerId, x, y)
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
                            dismissKeyPreview()
                        }
                    }
                }
                dispatchPackedCommand(packed)

                if (keyIdx in keySpecs.indices &&
                    keySpecs[keyIdx].code == ' '.code &&
                    activePointers.size() == 1
                ) {
                    spaceHoldPointerId = pointerId
                    spaceHoldDownX = x
                    spaceHoldDownY = y
                    mainHandler.removeCallbacks(spaceHoldTrigger)
                    mainHandler.postDelayed(spaceHoldTrigger, 420L)
                }

                val onLetter = !numpadOverrideActive &&
                    KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_LETTERS &&
                    keyIdx in keySpecs.indices &&
                    keySpecs[keyIdx].code > 0 &&
                    keySpecs[keyIdx].code.toChar().isLetter()
                if (swipeUpEnabled && onLetter && activePointers.size() == 1) {
                    flickPointerId = pointerId
                    flickKeyIdx = keyIdx
                    flickDownX = x
                    flickDownY = y
                    flickDownTime = event.eventTime
                    flickMaxDx = 0f
                    flickPreviewShown = false
                    // A finger held still sends no moves, so the preview could outlive the flick window.
                    mainHandler.removeCallbacks(swipeUpPreviewExpiry)
                    if (swipeUpPreviewEnabled) mainHandler.postDelayed(swipeUpPreviewExpiry, SWIPE_UP_MAX_MS)
                } else {
                    flickPointerId = -1
                    // With key previews on, this finger's key already took the popup over.
                    if (flickPreviewShown && !keyPreviewEnabled) dismissKeyPreview()
                    flickPreviewShown = false
                }

                // Arm glide tracking when a single finger touches down on a letter key in letters layout
                if (glideTypingEnabled &&
                    onLetter &&
                    emojiSearchQuery == null &&
                    activePointers.size() == 1 &&
                    width > 0 &&
                    height > 0
                ) {
                    mainHandler.removeCallbacks(trailFadeStep)
                    glidePointerId = pointerId
                    glideDownX = x
                    glideDownY = y
                    glideActive = false
                    glideInitialCharCommitted = (action == KrustBridge.ACTION_COMMIT_CHAR) || flushChar
                    glideStartShiftState = shiftBeforeDown
                    glideRawXs.clear()
                    glideRawYs.clear()
                    glideNormXs.clear()
                    glideNormYs.clear()
                    addGlidePoint(x, y)
                } else if (activePointers.size() > 1) {
                    // Multi-touch fast chord typing cancels single-finger glide
                    resetGlideGesture(fadeOut = false)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val maxNumpadDriftPx = dp(48).toFloat()
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (pointerId == spaceHoldPointerId &&
                        hypot(x - spaceHoldDownX, y - spaceHoldDownY) > dp(10).toFloat()
                    ) {
                        spaceHoldPointerId = -1
                        mainHandler.removeCallbacks(spaceHoldTrigger)
                    }

                    if (pointerId == flickPointerId) {
                        // The batched in-between samples too: a wobble mid-swipe can fall between frames.
                        for (h in 0 until event.historySize) {
                            flickMaxDx = maxOf(flickMaxDx, abs(event.getHistoricalX(i, h) - flickDownX))
                        }
                        flickMaxDx = maxOf(flickMaxDx, abs(x - flickDownX))
                        if (swipeUpPreviewEnabled) previewSwipeUp(x, y, event.eventTime)
                    }

                    if (pointerId == symbolsHoldPointerId) {
                        if (hypot(x - symbolsHoldDownX, y - symbolsHoldDownY) > maxNumpadDriftPx) {
                            cancelSymbolsHoldTimer()
                        }
                        continue
                    }

                    if (pointerId == glidePointerId && altPopup == null && width > 0 && height > 0) {
                        val startSlop = dp(20).toFloat()
                        if (!glideActive && hypot(x - glideDownX, y - glideDownY) > startSlop) {
                            glideActive = true
                            trailFadeAlpha = 1f
                            popLastLetterTap()
                            dismissKeyPreview()
                            cancelLongPressTimer()
                            val startIdx = activePointers.get(pointerId, -1)
                            if (startIdx in keyViews.indices) {
                                keyViews[startIdx].isPressed = false
                            }
                            glidePrevWord = glideContextProvider?.invoke(glideInitialCharCommitted).orEmpty()
                        }
                        if (glideActive) {
                            // Android batches touch samples per frame; on fast swipes the
                            // in-between ones carry the corners the decoder needs.
                            for (h in 0 until event.historySize) {
                                addGlidePoint(event.getHistoricalX(i, h), event.getHistoricalY(i, h))
                            }
                            addGlidePoint(x, y)
                            if (glideTrailEnabled) {
                                invalidate()
                            }
                            val now = android.os.SystemClock.uptimeMillis()
                            if (now - lastLiveGlideDecodeMs >= 45L && glideNormXs.size >= 4) {
                                lastLiveGlideDecodeMs = now
                                val xsSnapshot = glideNormXs.toFloatArray()
                                val ysSnapshot = glideNormYs.toFloatArray()
                                val hadInitial = glideInitialCharCommitted
                                val startShift = glideStartShiftState
                                val prevWord = glidePrevWord
                                val gen = glideDecodeGen.incrementAndGet()
                                glideDecodeExecutor.execute {
                                    if (glideDecodeGen.get() != gen) return@execute
                                    val live = KrustBridge.safeDecodeGlide(
                                        xsSnapshot,
                                        ysSnapshot,
                                        prevWord,
                                        maxResults = 3
                                    ).filter { it.isNotBlank() }
                                    if (live.isNotEmpty() && glideDecodeGen.get() == gen) {
                                        mainHandler.post {
                                            if (glideActive && glideDecodeGen.get() == gen) {
                                                onGlideCandidates?.invoke(live, hadInitial, startShift, false)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        continue
                    }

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
                val keyIdx = activePointers.get(pointerId, -1)
                if (pointerId == pendingLongPressPointerId) {
                    cancelLongPressTimer()
                }
                dismissKeyPreview()
                if (altPopup != null && pointerId == altPointerId) {
                    commitSelectedAltChar()
                }

                if (pointerId == spaceHoldPointerId) {
                    spaceHoldPointerId = -1
                    mainHandler.removeCallbacks(spaceHoldTrigger)
                }
                val releasedCode = if (keyIdx in keySpecs.indices) keySpecs[keyIdx].code else 0
                releasePointer(pointerId)

                val swipedUp = if (pointerId == flickPointerId) {
                    flickPointerId = -1
                    swipeUpChar(event.getX(idx), event.getY(idx), event.eventTime)
                } else null
                if (swipedUp != null) {
                    if (pointerId == glidePointerId) {
                        // The glide took back the tap its first key recorded; the flicked character is that tap.
                        if (glideActive && width > 0 && height > 0) {
                            recentTapXs.add((flickDownX / width).coerceIn(0f, 1f))
                            recentTapYs.add((flickDownY / height).coerceIn(0f, 1f))
                        }
                        resetGlideGesture(fadeOut = false)
                    }
                    // Drop the letter still pending in the engine, then release the finger there.
                    KrustBridge.onLongPressActivated(pointerId)
                    KrustBridge.onPointerUp(pointerId)
                    dispatchPackedCommand(KrustBridge.onDirectChar(swipedUp.code))
                    return true
                }

                if (pointerId == glidePointerId) {
                    val wasGliding = glideActive
                    val hadInitialChar = glideInitialCharCommitted
                    val prevWord = glidePrevWord
                    val startShift = glideStartShiftState
                    val normXsCopy = glideNormXs.toFloatArray()
                    val normYsCopy = glideNormYs.toFloatArray()
                    resetGlideGesture(fadeOut = wasGliding)

                    if (wasGliding) {
                        KrustBridge.onPointerUp(pointerId)
                        updateShiftVisuals()
                        val finalCandidates = KrustBridge.safeDecodeGlide(
                            normXsCopy,
                            normYsCopy,
                            prevWord,
                            maxResults = 3
                        ).filter { it.isNotBlank() }
                        lastGlideTrace = keyGeometry?.let { (chars, kxs, kys) ->
                            GlideSampleRecorder.Trace(normXsCopy, normYsCopy, chars, kxs, kys, height / width.toFloat())
                        }
                        onGlideCandidates?.invoke(finalCandidates, hadInitialChar, startShift, true)
                        return true
                    }
                }

                // Quick tap on ?123 -> switch Rust engine to Symbols layout cleanly
                if (releasedCode == KrustBridge.KEY_TO_SYMBOLS && !numpadOverrideActive &&
                    KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_LETTERS
                ) {
                    cancelSymbolsHoldTimer()
                    if (keyIdx in keyViews.indices) {
                        val v = keyViews[keyIdx]
                        tempRect.set(0, 0, v.width, v.height)
                        offsetDescendantRectToMyCoords(v, tempRect)
                        val cx = tempRect.exactCenterX()
                        val cy = tempRect.exactCenterY()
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
                    setEmojiPanelOpen(true)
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

    /** [label] stands in for the key's own, and shows even with key previews off. */
    private fun showKeyPreview(keyIdx: Int, label: CharSequence? = null) {
        if ((!keyPreviewEnabled && label == null) || altPopup != null || !isAttachedToWindow) return
        val spec = keySpecs.getOrNull(keyIdx) ?: return
        if (spec.code <= 0 || spec.code == ' '.code || spec.label.isEmpty()) return

        val anchor = keyViews[keyIdx]
        val tv = anchor as? TextView
        previewText.text = label ?: tv?.text ?: spec.label

        tempRect.set(0, 0, anchor.width, anchor.height)
        offsetDescendantRectToMyCoords(anchor, tempRect)
        getLocationInWindow(screenLoc)

        val popW = (anchor.width + dp(4)).coerceIn(dp(36), dp(56))
        val popH = anchor.height.coerceIn(dp(44), dp(60))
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

    private fun scheduleSymbolsHold(pointerId: Int, downX: Float, downY: Float) {
        cancelSymbolsHoldTimer()
        symbolsHoldPointerId = pointerId
        symbolsHoldDownX = downX
        symbolsHoldDownY = downY
        mainHandler.postDelayed(numpadHoldTrigger, numpadLongPressDelayMs)
    }

    private fun cancelSymbolsHoldTimer() {
        symbolsHoldPointerId = -1
        mainHandler.removeCallbacks(numpadHoldTrigger)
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
            if (!flickPreviewShown || !previewPopup.isShowing) showKeyPreview(flickKeyIdx, ch.toString())
            flickPreviewShown = true
        } else {
            retractSwipeUpPreview()
        }
    }

    private val swipeUpPreviewExpiry = Runnable { if (flickPointerId != -1) retractSwipeUpPreview() }

    private fun retractSwipeUpPreview() {
        if (!flickPreviewShown) return
        flickPreviewShown = false
        if (glideActive || !keyPreviewEnabled) dismissKeyPreview() else showKeyPreview(flickKeyIdx)
    }

    /**
     * The corner character a quick, straight swipe up from a letter types. Straight is what tells
     * it from a glide to the row above: rows are staggered, so a glide aims half a key aside.
     */
    private fun swipeUpChar(x: Float, y: Float, time: Long): Char? {
        val key = keyViews.getOrNull(flickKeyIdx) ?: return null
        val rise = flickDownY - y
        if (time - flickDownTime > SWIPE_UP_MAX_MS || rise < key.height * 0.6f || rise > key.height * 2.5f) return null
        if (maxOf(flickMaxDx, abs(x - flickDownX)) > key.width * 0.35f) return null
        val upper = KrustBridge.getShiftState() > KrustBridge.SHIFT_OFF
        return cornerChar(keySpecs[flickKeyIdx].code, KiboPrefs.getActiveLanguage(context), upper)
    }

    private fun cornerChar(code: Int, lang: String, upper: Boolean): Char? =
        KeyboardLayouts.letterHint(code, lang, upper, letterTopRow, swipeUpChoices[code.toChar().lowercaseChar()])

    private fun showAltPopup(keyIdx: Int, pointerId: Int) {
        val alts = altKeysFor(keySpecs[keyIdx].code)
        if (alts.isEmpty()) return
        if (pointerId == flickPointerId) flickPointerId = -1

        dismissKeyPreview()
        KrustBridge.onLongPressActivated(pointerId)
        triggerHaptic(HapticFeedbackConstants.LONG_PRESS)

        altPointerId = pointerId
        altCells.clear()
        selectedAltIndex = -1

        val anchor = keyViews[keyIdx]
        tempRect.set(0, 0, anchor.width, anchor.height)
        offsetDescendantRectToMyCoords(anchor, tempRect)
        altAnchorY = tempRect.exactCenterY()
        val anchorCenterX = tempRect.exactCenterX()
        val isRightSide = width > 0 && anchorCenterX > width * 0.55f

        val colsCount = min(alts.size, ALT_MAX_COLS)
        val containerPad = dp(3)
        val cellMargin = dp(1)
        val maxAvailablePopupW = (width - dp(8)).coerceAtLeast(dp(120))
        val wide = alts.any { it.length > 1 && it != EMOJI_OPENER }
        val altFontSp = if (wide) 14f else 19f
        // Endings like ".info" get just their text's width, not a fixed wide box.
        val widestText = if (wide) {
            val measure = Paint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, altFontSp, resources.displayMetrics) }
            alts.maxOf { measure.measureText(it) }.toInt()
        } else 0
        val idealCellW = if (wide) widestText + dp(14) else dp(34)
        val cellW = ((maxAvailablePopupW - containerPad * 2) / colsCount - cellMargin * 2)
            .coerceIn(dp(28), idealCellW.coerceAtLeast(dp(28)))
        val cellH = dp((lastAppliedEffectiveHeightDp * 0.8f).toInt().coerceIn(34, 40))
        val cellPitch = cellW + cellMargin * 2
        altSelectedBg.cornerRadius = cellH / 2f

        val rawRows: List<List<String>> = if (alts.size <= ALT_MAX_COLS) {
            listOf(alts)
        } else {
            listOf(alts.drop(ALT_MAX_COLS), alts.take(ALT_MAX_COLS))
        }
        val rows: List<List<String>> = if (isRightSide) {
            rawRows.map { it.reversed() }
        } else {
            rawRows
        }
        altRowCount = rows.size

        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(containerPad, containerPad, containerPad, containerPad)
            elevation = dp(4).toFloat()
        }

        val popupW = containerPad * 2 + colsCount * cellPitch
        val popupH = containerPad * 2 + altRowCount * (cellH + cellMargin * 2)
        container.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = (cellH / 2f + containerPad).coerceAtMost(popupH / 2f)
            setColor(palette.popupBg)
            setStroke(dp(1), palette.borderColor)
        }

        getLocationInWindow(screenLoc)
        val anchorColOffset = if (isRightSide) {
            popupW - containerPad - cellPitch / 2
        } else {
            containerPad + cellPitch / 2
        }
        val rawX = screenLoc[0] + tempRect.centerX() - anchorColOffset
        val minX = screenLoc[0] + dp(4)
        val maxX = (screenLoc[0] + width - popupW - dp(4)).coerceAtLeast(minX)
        val clampedX = rawX.coerceIn(minX, maxX)
        val popupY = screenLoc[1] + tempRect.top - popupH - dp(4)
        val localPopupLeft = (clampedX - screenLoc[0]).toFloat()

        var defaultCellIdx = 0
        var bestAnchorDist = Float.MAX_VALUE

        for (r in rows.indices) {
            val rowStr = rows[r]
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
            }
            for (c in rowStr.indices) {
                val cellText = rowStr[c]
                val tv = TextView(context).apply {
                    text = cellText
                    maxLines = 1
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, altFontSp)
                    typeface = letterTypeface
                    setTextColor(palette.keyText)
                    setBackgroundColor(Color.TRANSPARENT)
                    layoutParams = LayoutParams(cellW, cellH).apply {
                        setMargins(cellMargin, cellMargin, cellMargin, cellMargin)
                    }
                }
                val cellCenterX = localPopupLeft + containerPad + c * cellPitch + cellPitch / 2f
                val cellIdx = altCells.size
                if (r == rows.lastIndex) {
                    val distToKey = abs(cellCenterX - anchorCenterX)
                    if (distToKey < bestAnchorDist) {
                        bestAnchorDist = distToKey
                        defaultCellIdx = cellIdx
                    }
                }
                altCells.add(AltCell(tv, cellText, r, c, cellCenterX))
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
                val d = abs(pointerX - cell.centerX)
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
        val chosen = altCells.getOrNull(selectedAltIndex)?.text
        dismissAltPopup()
        when {
            chosen == null -> Unit
            chosen == EMOJI_OPENER -> setEmojiPanelOpen(true)
            chosen.codePointCount(0, chosen.length) == 1 ->
                dispatchPackedCommand(KrustBridge.onDirectChar(chosen.codePointAt(0)))
            else -> onToolbarCommand(KiboImeService.CMD_COMMIT_TEXT, chosen)
        }
    }

    private fun setEmojiPanelOpen(open: Boolean) {
        emojiPanelOpen = open
        emojiSearchQuery = null
        if (open) {
            clipboardPanelOpen = false
            expandedClipboardId = null
        }
        dismissEmojiVariants()
        triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
        // Rebuilding inside a child's click would remove that child mid-dispatch.
        mainHandler.post { renderLayout() }
    }

    private fun commitEmoji(emoji: String) {
        if (onToolbarCommand(KiboImeService.CMD_COMMIT_TEXT, emoji)) KiboPrefs.recordRecentEmoji(context, emoji)
    }

    private fun buildEmojiPanel(totalHeightPx: Int): View {
        val recent = KiboPrefs.getRecentEmoji(context)
        // Recent emoji follow the tone picked for them, or the default one, like the rest of the grid.
        val recentForms = recent.map { EmojiData.formsOf(context, it) }.distinctBy { it[0] }
        val sections = listOf(EmojiData.Category("Recent", "\uD83D\uDD58", recentForms)) +
            EmojiData.categories(context)
        val panel = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, totalHeightPx)
        }
        val grid = EmojiGridView(context).apply {
            setContent(sections, palette.keyText, palette.keyBg, "Emoji you use show up here")
            tones = KiboPrefs.getEmojiTones(context)
            defaultTone = KiboPrefs.getDefaultEmojiTone(context)
            onPick = { commitEmoji(it) }
            onLongPress = { forms, cell ->
                if (forms.size > 1) showEmojiVariants(this, forms, cell) else showEmojiName(this, cell, forms[0])
            }
            onLongPressEnd = { hideTooltipSoon() }
        }
        val scroller = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            addView(grid)
        }

        val tabs = ArrayList<TextView>(sections.size)
        val tabColor = if (themeMode == KiboPrefs.THEME_DYNAMIC) palette.keyEnterBg else KiboPrefs.getEmojiTabColor(context)
        fun highlightTab(index: Int) {
            for ((i, tab) in tabs.withIndex()) {
                tab.background = if (i == index) {
                    GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(tabColor)
                    }
                } else {
                    null
                }
            }
        }
        scroller.setOnScrollChangeListener { _, _, y, _, _ ->
            dismissEmojiVariants()
            highlightTab(grid.sectionAt(y + 1))
        }

        val barHeight = dp(44)
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, barHeight)
            setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        val abcColor = KiboPrefs.getEmojiAbcColor(context)
        bar.addView(TextView(context).apply {
            text = "ABC"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = labelTypeface
            setTextColor(if (Color.luminance(abcColor) < 0.5f) Color.WHITE else Color.BLACK)
            background = palette.buildKeyBackground(abcColor, lighten(abcColor), dp(keyCornerRadiusDp).toFloat(), 0)
            layoutParams = LayoutParams(dp(56), LayoutParams.MATCH_PARENT).apply { marginEnd = dp(4) }
            setOnClickListener { setEmojiPanelOpen(false) }
        })
        bar.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_key_enter_search)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Search emoji"
            layoutParams = LayoutParams(dp(40), LayoutParams.MATCH_PARENT)
            setOnClickListener { openEmojiSearch() }
        })
        val tabStrip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }
        for ((i, section) in sections.withIndex()) {
            tabStrip.addView(TextView(context).apply {
                text = section.icon
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                contentDescription = section.name
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    scroller.scrollTo(0, grid.sectionTop(i))
                    highlightTab(i)
                }
            }.also { tabs.add(it) })
        }
        bar.addView(tabStrip)
        bar.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_key_backspace)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Delete"
            background = keyBackgroundForStyle(STYLE_ACTION)
            layoutParams = LayoutParams(dp(56), LayoutParams.MATCH_PARENT).apply { marginStart = dp(4) }
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        if (onCommand(KrustBridge.ACTION_BACKSPACE, 0)) triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        startBackspaceRepeat()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        stopBackspaceRepeat()
                    }
                }
                true
            }
        })

        panel.addView(scroller)
        panel.addView(bar)
        highlightTab(0)
        return panel
    }

    /** The forms of a held emoji, one per row with its name, above it; a tap writes one. */
    private fun showEmojiVariants(grid: EmojiGridView, variants: List<String>, cell: Rect) {
        dismissEmojiVariants()
        val lang = KiboPrefs.getActiveLanguage(context)
        val pad = dp(4)
        val rowH = cell.height().coerceAtMost(dp(44))
        val list = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = (rowH / 2f + pad)
                setColor(palette.popupBg)
                setStroke(dp(1), palette.borderColor)
            }
            elevation = dp(4).toFloat()
        }
        for (variant in variants) {
            list.addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, dp(12), 0)
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                        cornerRadius = rowH / 2f
                        setColor(palette.keyBg)
                    })
                }
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, rowH)
                addView(TextView(context).apply {
                    text = variant
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, rowH * 0.55f)
                    layoutParams = LayoutParams(rowH, rowH)
                })
                addView(TextView(context).apply {
                    text = EmojiData.nameOf(context, lang, variant).orEmpty()
                    setTextColor(palette.keyText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                setOnClickListener {
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    commitEmoji(variant)
                    KiboPrefs.setEmojiTone(context, variants[0], variant)
                    grid.tones = KiboPrefs.getEmojiTones(context)
                    dismissEmojiVariants()
                }
            })
        }
        list.measure(
            MeasureSpec.makeMeasureSpec(width - dp(8), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val popupW = list.measuredWidth
        val popupH = list.measuredHeight
        getLocationInWindow(screenLoc)
        val minX = screenLoc[0] + dp(4)
        val maxX = (screenLoc[0] + width - popupW - dp(4)).coerceAtLeast(minX)
        val gridLoc = IntArray(2).also { grid.getLocationInWindow(it) }
        val x = (gridLoc[0] + cell.centerX() - popupW / 2).coerceIn(minX, maxX)
        // Six rows are taller than the space above most cells: they cover the grid, not leave the keyboard.
        val y = (gridLoc[1] + cell.top - popupH).coerceAtLeast(screenLoc[1])
        emojiVariantPopup = PopupWindow(list, popupW, popupH, false).apply {
            isTouchable = true
            isOutsideTouchable = true
            isClippingEnabled = false
            showAtLocation(this@KeyboardView, Gravity.NO_GRAVITY, x, y)
        }
    }

    private fun showEmojiName(anchor: View, area: Rect, emoji: String) {
        val name = EmojiData.nameOf(context, KiboPrefs.getActiveLanguage(context), emoji) ?: return
        showTooltip(anchor, area, name)
    }

    /** [label] over [area] of [anchor] (in its coordinates), or under it where the keyboard ends above. */
    private fun showTooltip(anchor: View, area: Rect, label: String) {
        mainHandler.removeCallbacks(hideTooltip)
        hideTooltip.run()
        val bubble = TextView(context).apply {
            text = label
            setTextColor(palette.keyText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(palette.popupBg)
                setStroke(dp(1), palette.borderColor)
            }
        }
        bubble.measure(
            MeasureSpec.makeMeasureSpec(width - dp(8), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val w = bubble.measuredWidth
        val h = bubble.measuredHeight
        getLocationInWindow(screenLoc)
        val anchorLoc = IntArray(2).also { anchor.getLocationInWindow(it) }
        val minX = screenLoc[0] + dp(4)
        val maxX = (screenLoc[0] + width - w - dp(4)).coerceAtLeast(minX)
        val x = (anchorLoc[0] + area.centerX() - w / 2).coerceIn(minX, maxX)
        val above = anchorLoc[1] + area.top - h - dp(4)
        val y = if (above >= screenLoc[1]) above else anchorLoc[1] + area.bottom + dp(4)
        tooltipPopup = PopupWindow(bubble, w, h, false).apply {
            isTouchable = false
            isClippingEnabled = false
            showAtLocation(this@KeyboardView, Gravity.NO_GRAVITY, x, y)
        }
    }

    /** Left up a moment after the finger lifts, to finish reading. */
    private fun hideTooltipSoon() {
        mainHandler.removeCallbacks(hideTooltip)
        if (tooltipPopup != null) mainHandler.postDelayed(hideTooltip, 1200L)
    }

    private fun dismissEmojiVariants() {
        emojiVariantPopup?.dismiss()
        emojiVariantPopup = null
        mainHandler.removeCallbacks(hideTooltip)
        hideTooltip.run()
    }

    /** The pressed shade of a custom key color. */
    private fun lighten(color: Int): Int = Color.rgb(
        (Color.red(color) + 40).coerceAtMost(255),
        (Color.green(color) + 40).coerceAtMost(255),
        (Color.blue(color) + 40).coerceAtMost(255)
    )

    /** Keys and glides go to the app, except while searching emoji: then they edit the query. */
    private fun onCommand(action: Int, payload: Int): Boolean {
        val query = emojiSearchQuery ?: return sendCommand(action, payload)
        when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> query.appendCodePoint(payload)
            KrustBridge.ACTION_BACKSPACE -> {
                if (query.isEmpty()) return false
                query.setLength(query.offsetByCodePoints(query.length, -1))
            }
            KrustBridge.ACTION_DELETE_WORD -> query.setLength(0)
            KrustBridge.ACTION_ENTER -> {
                emojiSearchQuery = null
                mainHandler.post { renderLayout() }
                return true
            }
            else -> return false
        }
        updateEmojiSearch()
        return true
    }

    private fun openEmojiSearch() {
        triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
        emojiPanelOpen = false
        dismissEmojiVariants()
        emojiSearchQuery = StringBuilder()
        // Parsed while the first letters are typed, not on the first keystroke.
        EmojiData.preload(context, KiboPrefs.getActiveLanguage(context))
        EmojiData.preload(context, "EN")
        mainHandler.post { renderLayout() }
    }

    /** Takes the suggestion bar's place: back to the panel, the query, and what it finds. */
    private fun buildEmojiSearchStrip(heightDp: Int): View {
        val strip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(4), dp(3), dp(6), dp(3))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(heightDp))
        }
        strip.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_tb_left)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Back to emoji"
            layoutParams = LayoutParams(dp(36), LayoutParams.MATCH_PARENT)
            setOnClickListener { setEmojiPanelOpen(true) }
        })
        val label = TextView(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            maxWidth = (resources.displayMetrics.widthPixels * 0.35f).toInt()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = keyFont
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.keyBg)
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { marginEnd = dp(6) }
        }
        val results = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        strip.addView(label)
        strip.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            addView(results, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        })
        emojiSearchLabel = label
        emojiSearchResults = results
        updateEmojiSearch()
        return strip
    }

    private fun updateEmojiSearch() {
        val query = emojiSearchQuery?.toString() ?: return
        emojiSearchLabel?.apply {
            text = query.ifEmpty { "Search emoji" }
            setTextColor(if (query.isEmpty()) palette.keyText and 0x80FFFFFF.toInt() else palette.keyText)
        }
        val results = emojiSearchResults ?: return
        results.removeAllViews()
        val found = if (query.isBlank()) {
            KiboPrefs.getRecentEmoji(context).map { EmojiData.toned(context, it) }.distinct()
        } else {
            EmojiData.search(context, KiboPrefs.getActiveLanguage(context), query).map { EmojiData.toned(context, it) }
        }
        for (emoji in found) {
            results.addView(TextView(context).apply {
                text = emoji
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                layoutParams = LayoutParams(dp(42), LayoutParams.MATCH_PARENT)
                setOnClickListener {
                    triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    commitEmoji(emoji)
                }
                setOnLongClickListener {
                    triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                    showEmojiName(it, Rect(0, 0, it.width, it.height), emoji)
                    true
                }
                setOnTouchListener { _, ev ->
                    if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) hideTooltipSoon()
                    false
                }
            })
        }
        (results.parent as? HorizontalScrollView)?.scrollTo(0, 0)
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
            playKeyClick(keySpecs[keyIdx].code)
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
        splitGapWeight: Float,
        emojiKey: Boolean = false
    ): List<KeySpec> {
        val enter = KeySpec(
            label = "",
            code = KrustBridge.KEY_ENTER,
            weight = 1.5f,
            style = STYLE_ENTER,
            iconRes = enterIconRes()
        )
        val leading = listOfNotNull(
            KeySpec(symbolsKeyLabel, symbolsKeyCode, 1.5f, STYLE_ACTION),
            if (emojiKey) KeySpec("", KEY_EMOJI, 1f, STYLE_ACTION, iconRes = R.drawable.ic_key_emoji) else null,
            KeySpec(leftSym.toString(), leftSym.code, 1f)
        )
        // The emoji key takes its width from the space bar, as Gboard's does.
        val spaceShare = if (emojiKey) 1f else 0f
        return if (isSplit) {
            leading + listOf(
                KeySpec(" ", ' '.code, 2.5f - spaceShare),
                spacer(splitGapWeight),
                KeySpec(" ", ' '.code, 2.5f),
                KeySpec(rightSym.toString(), rightSym.code, 1f),
                enter
            )
        } else {
            leading + listOf(
                KeySpec(" ", ' '.code, 5.0f - spaceShare),
                KeySpec(rightSym.toString(), rightSym.code, 1f),
                enter
            )
        }
    }

    private fun splitRow(left: List<KeySpec>, right: List<KeySpec>, isSplit: Boolean, splitGapWeight: Float): List<KeySpec> =
        if (isSplit) left + listOf(spacer(splitGapWeight)) + right else left + right

    private fun spacer(weight: Float): KeySpec =
        KeySpec(label = "", code = 0, weight = weight, isSpacer = true)

    // Keys sink a little while held, a press cue that stays visible around the thumb covering the key.
    // Hitboxes come from layout bounds, not transforms, so the scale never moves them.
    private fun keyPressAnimator() = StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), keyScale(0.94f, 40L))
        addState(IntArray(0), keyScale(1f, 120L))
    }

    private fun keyScale(scale: Float, durationMs: Long) = ObjectAnimator.ofPropertyValuesHolder(
        null as Any?,
        PropertyValuesHolder.ofFloat(View.SCALE_X, scale),
        PropertyValuesHolder.ofFloat(View.SCALE_Y, scale)
    ).setDuration(durationMs)

    private fun keyHint(code: Int, lang: String, upper: Boolean): String? = if (keyHintsEnabled) {
        cornerChar(code, lang, upper)?.toString()
    } else {
        null
    }

    private fun setOneHanded(enabled: Boolean) {
        oneHandedEnabled = enabled
        KiboPrefs.setOneHandedEnabled(context, enabled)
        // Rebuilding inside a child's click would remove that child mid-dispatch.
        mainHandler.post { renderLayout() }
    }

    /** Adds the one-handed row (keys plus a side column of controls) and returns the keys column. */
    private fun buildOneHandedFrame(): LinearLayout {
        val keys = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, oneHandedWidthPct.toFloat())
        }
        val controls = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, (100 - oneHandedWidthPct).toFloat())
            addView(oneHandedButton(
                if (oneHandedRight) R.drawable.ic_tb_left else R.drawable.ic_tb_right,
                "Move keyboard to the other side"
            ) {
                oneHandedRight = !oneHandedRight
                KiboPrefs.setOneHandedRight(context, oneHandedRight)
                mainHandler.post { renderLayout() }
            })
            addView(oneHandedButton(R.drawable.ic_one_handed_exit, "Full-width keyboard") { setOneHanded(false) })
        }
        oneHandedControls = controls
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            if (oneHandedRight) {
                addView(controls)
                addView(keys)
            } else {
                addView(keys)
                addView(controls)
            }
        })
        return keys
    }

    private fun oneHandedButton(iconRes: Int, description: String, onClick: () -> Unit) =
        ImageButton(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = description
            background = keyBackgroundForStyle(STYLE_ACTION)
            layoutParams = LayoutParams(dp(40), dp(40)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
            setOnClickListener {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    /** A key label with an optional corner hint: the first character its long-press offers. */
    private class KeyLabelView(context: Context) : TextView(context) {
        val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
        var hintInset = 0f
        // Not named `hint`: that would shadow TextView's empty-text hint.
        var cornerHint: String? = null
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val h = cornerHint ?: return
            hintPaint.color = currentTextColor
            hintPaint.alpha = 140
            canvas.drawText(h, width - hintInset, hintInset - hintPaint.ascent(), hintPaint)
        }
    }

    private fun shiftIcon(shiftState: Int): Int = when (shiftState) {
        KrustBridge.SHIFT_CAPS -> R.drawable.ic_key_caps_lock
        KrustBridge.SHIFT_OFF -> R.drawable.ic_key_shift
        else -> R.drawable.ic_key_shift_on
    }

    private fun buildRows(layoutMode: Int, shiftState: Int, isSplit: Boolean, splitGapWeight: Float): List<List<KeySpec>> {
        return when (layoutMode) {
            KrustBridge.LAYOUT_SYMBOLS -> {
                val s = if (customSym1Chars.length >= 19) customSym1Chars else KiboPrefs.DEFAULT_SYM1_CHARS
                val rows = ArrayList<List<KeySpec>>(4)
                if (symbolsNumberRowEnabled) {
                    rows.add(splitRow(rowChars("12345"), rowChars("67890"), isSplit, splitGapWeight))
                }
                rows.add(splitRow(rowChars(s.substring(0, 5)), rowChars(s.substring(5, 10)), isSplit, splitGapWeight))
                rows.add(
                    splitRow(
                        listOf(KeySpec("=\\<", KrustBridge.KEY_TO_SYMBOLS_ALT, 1.5f, STYLE_ACTION)) +
                                rowChars(s.substring(10, 14)),
                        rowChars(s.substring(14, 17)) +
                                listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.5f, STYLE_ACTION, iconRes = R.drawable.ic_key_backspace)),
                        isSplit,
                        splitGapWeight
                    )
                )
                rows.add(bottomRow("ABC", KrustBridge.KEY_TO_LETTERS, s[17], s[18], isSplit, splitGapWeight))
                rows
            }
            KrustBridge.LAYOUT_SYMBOLS_ALT -> {
                val s = if (customSym2Chars.length >= 29) customSym2Chars else KiboPrefs.DEFAULT_SYM2_CHARS
                val rows = ArrayList<List<KeySpec>>(5)
                if (symbolsNumberRowEnabled) {
                    rows.add(splitRow(rowChars("12345"), rowChars("67890"), isSplit, splitGapWeight))
                }
                rows.add(splitRow(rowChars(s.substring(0, 5)), rowChars(s.substring(5, 10)), isSplit, splitGapWeight))
                rows.add(splitRow(rowChars(s.substring(10, 15)), rowChars(s.substring(15, 20)), isSplit, splitGapWeight))
                rows.add(
                    splitRow(
                        listOf(KeySpec("?123", KrustBridge.KEY_TO_SYMBOLS, 1.5f, STYLE_ACTION)) +
                                rowChars(s.substring(20, 24)),
                        rowChars(s.substring(24, 27)) +
                                listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.5f, STYLE_ACTION, iconRes = R.drawable.ic_key_backspace)),
                        isSplit,
                        splitGapWeight
                    )
                )
                rows.add(bottomRow("ABC", KrustBridge.KEY_TO_LETTERS, s[27], s[28], isSplit, splitGapWeight))
                rows
            }
            KrustBridge.LAYOUT_NUMPAD -> {
                val bottomLeftKey = if (numpadOverrideActive) {
                    val exitCode = if (KrustBridge.getLayoutMode() == KrustBridge.LAYOUT_SYMBOLS) {
                        KrustBridge.KEY_TO_LETTERS
                    } else {
                        KEY_EXIT_NUMPAD_OVERRIDE
                    }
                    KeySpec("ABC", exitCode, 1f, STYLE_ACTION)
                } else {
                    KeySpec(" ", ' '.code, 1f, STYLE_ACTION)
                }
                // A computer keyboard's numeric pad: 7-8-9 on top, 1-2-3 just above the 0.
                listOf(
                    rowChars("789") + listOf(KeySpec("-", '-'.code, 1f, STYLE_ACTION)),
                    rowChars("456") + listOf(KeySpec(",", ','.code, 1f, STYLE_ACTION)),
                    rowChars("123") + listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1f, STYLE_ACTION, iconRes = R.drawable.ic_key_backspace)),
                    listOf(
                        bottomLeftKey,
                        KeySpec("0", '0'.code, 1f),
                        KeySpec(".", '.'.code, 1f, STYLE_ACTION),
                        KeySpec("", KrustBridge.KEY_ENTER, 1f, STYLE_ENTER, iconRes = enterIconRes())
                    )
                )
            }
            else -> {
                val upper = shiftState > KrustBridge.SHIFT_OFF
                val shiftLabel = if (shiftState == KrustBridge.SHIFT_CAPS) "⇪" else "⇧"
                val (top, middle, lower) = KiboPrefs.getLetterRows(context, KiboPrefs.getActiveLanguage(context))
                letterTopRow = top
                // Rows are measured against the wider of the top two: a shorter one gets equal gaps at
                // its edges (asdf…l), and Shift and Backspace take what the bottom letters leave.
                val width = maxOf(top.length, middle.length)
                val actionWeight = ((width - lower.length) / 2f).coerceAtLeast(1f)
                val rows = ArrayList<List<KeySpec>>(5)
                if (numberRowEnabled) {
                    rows.add(splitRow(rowChars("12345"), rowChars("67890"), isSplit, splitGapWeight))
                }
                for (row in listOf(top, middle)) {
                    val edge = if (row.length < width) listOf(spacer((width - row.length) / 2f)) else emptyList()
                    val half = (row.length + 1) / 2
                    rows.add(
                        splitRow(
                            edge + rowLetters(row.substring(0, half), upper),
                            rowLetters(row.substring(half), upper) + edge,
                            isSplit,
                            splitGapWeight
                        )
                    )
                }
                val lowerHalf = (lower.length + 1) / 2
                rows.add(
                    splitRow(
                        listOf(KeySpec(shiftLabel, KrustBridge.KEY_SHIFT, actionWeight, STYLE_ACTION, iconRes = shiftIcon(shiftState))) +
                                rowLetters(lower.substring(0, lowerHalf), upper),
                        rowLetters(lower.substring(lowerHalf), upper) +
                                listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, actionWeight, STYLE_ACTION, iconRes = R.drawable.ic_key_backspace)),
                        isSplit,
                        splitGapWeight
                    )
                )
                rows.add(
                    bottomRow(
                        "?123", KrustBridge.KEY_TO_SYMBOLS, KeyboardLayouts.commaKey(fieldKind), '.', isSplit, splitGapWeight,
                        emojiKey = emojiKeyPlacement == KiboPrefs.EMOJI_KEY_OWN
                    )
                )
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

    private fun resolveSuggestionAccentColor(): Int {
        return if (themeMode == KiboPrefs.THEME_DYNAMIC) {
            palette.keyEnterBg
        } else {
            KiboPrefs.getSuggestionAccentColor(context)
        }
    }


    fun removeSuggestion(word: String) =
        updateSuggestions(currentSuggestions.filterNot { it.equals(word, ignoreCase = true) })

    fun getPrimarySuggestion(): String? = currentSuggestions.firstOrNull()?.takeIf { it.isNotEmpty() }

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

    private var revertPillContainer: LinearLayout? = null
    private var revertWordTextView: TextView? = null
    private var revertCloseTextView: TextView? = null
    private var autoCorrectRevertWord: String? = null
    private var revertAlternatives: List<String> = emptyList()

    // Long-press asks before removing: a slightly slow tap must not silently drop a word.
    // Dragging a suggestion up removes it at once, as on Gboard; the pill then offers Undo.
    private var pendingRemovalWord: String? = null
    private var removalDone = false
    private var removalPillContainer: LinearLayout? = null
    private var removalLabel: TextView? = null
    private var removalConfirm: TextView? = null
    private var removalCancel: TextView? = null
    private val cancelPendingRemoval = Runnable { setPendingRemoval(null) }

    private fun setPendingRemoval(word: String?, done: Boolean = false) {
        mainHandler.removeCallbacks(cancelPendingRemoval)
        pendingRemovalWord = word
        removalDone = done
        if (word != null) mainHandler.postDelayed(cancelPendingRemoval, if (done) 4_000L else 6_000L)
        updateSuggestions(currentSuggestions, currentWillAutoReplace)
    }

    private fun removeSuggestionNow(word: String) {
        onRemoveSuggestion?.invoke(word)
        // After the callback, whose fresh suggestions would dismiss the pill.
        setPendingRemoval(word, done = true)
    }

    private fun isRemovable(word: String) = word.any(Char::isLetter) && onRemoveSuggestion != null

    // Material 3 error tones: palettes carry no error color, and the bar's brightness (light or
    // Dynamic-light vs dark, AMOLED, Dynamic-dark) decides which tone stays legible on it.
    private fun barIsLight() = Color.luminance(palette.background) > 0.5f
    private fun removalColor() = Color.parseColor(if (barIsLight()) "#B3261E" else "#F2B8B5")
    private fun onRemovalColor() = Color.parseColor(if (barIsLight()) "#FFFFFF" else "#601410")
    private fun withAlpha(color: Int, alpha: Float) = (color and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)

    /** Lifting a suggestion a bar's height above where it was touched removes it. */
    private fun enableDragToRemove(slot: TextView) {
        var downY = 0f
        var dragging = false
        var armed = false
        var restingBg: android.graphics.drawable.Drawable? = null
        var restingColor = 0
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        val dragBg = GradientDrawable().apply { cornerRadius = dp(16).toFloat() }
        fun showArmed(on: Boolean) {
            slot.setTextColor(if (on) removalColor() else restingColor)
            slot.paintFlags = if (on) {
                slot.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                slot.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
        }
        fun reset() {
            if (dragging) {
                showArmed(false)
                slot.background = restingBg
            }
            dragging = false
            armed = false
            slot.translationY = 0f
        }
        slot.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    reset()
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val lift = (downY - event.rawY).coerceAtLeast(0f)
                    if (!dragging && lift > slop * 2 && isRemovable(slot.text.toString().trim())) {
                        dragging = true
                        restingBg = slot.background
                        restingColor = slot.currentTextColor
                        slot.background = dragBg
                        slot.cancelLongPress()
                        slot.isPressed = false
                        slot.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) {
                        val threshold = slot.height.coerceAtLeast(dp(32)).toFloat()
                        val progress = (lift / threshold).coerceAtMost(1f)
                        val nowArmed = lift >= threshold
                        if (nowArmed != armed) {
                            armed = nowArmed
                            triggerHaptic(HapticFeedbackConstants.CLOCK_TICK)
                            showArmed(armed)
                        }
                        // The bar clips anything above it, so the word only rises a little; the
                        // red fill growing under it is what tells how close the release is.
                        slot.translationY = -progress * slot.height * 0.2f
                        dragBg.setColor(withAlpha(removalColor(), if (armed) 0.24f else 0.14f * progress))
                    }
                    dragging
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) return@setOnTouchListener false
                    val remove = armed
                    val word = slot.text.toString().trim()
                    reset()
                    if (remove) {
                        triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                        removeSuggestionNow(word)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    reset()
                    false
                }
                else -> dragging
            }
        }
    }

    var onRevertAutoCorrect: ((String) -> Unit)? = null
    var onDismissAutoCorrectRevert: (() -> Unit)? = null

    private fun buildSuggestionStrip(): LinearLayout {
        suggestionSlots.clear()
        suggestionDividers.clear()
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(SUGGESTION_STRIP_DP))
            visibility = if (KiboPrefs.isSuggestionsEnabled(context) && !panelOpen) VISIBLE else GONE
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
            setPadding(dp(12), dp(2), dp(6), dp(2))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        }

        val wordTv = TextView(context).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), dp(2), dp(8), dp(2))
            setOnClickListener {
                val w = autoCorrectRevertWord ?: return@setOnClickListener
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                onRevertAutoCorrect?.invoke(w)
            }
        }

        val closeTv = TextView(context).apply {
            text = "✕"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                onDismissAutoCorrectRevert?.invoke()
            }
        }

        pill.addView(wordTv)
        pill.addView(closeTv)
        bar.addView(pill)
        revertPillContainer = pill
        revertWordTextView = wordTv
        revertCloseTextView = closeTv

        val removalPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
            setPadding(dp(12), dp(3), dp(3), dp(3))
            // Full width, so a long word ellipsizes in the label instead of pushing the buttons out.
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        val label = TextView(context).apply {
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(8)
            setPadding(0, 0, dp(8), 0)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val confirm = TextView(context).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            setOnClickListener {
                val word = pendingRemovalWord ?: return@setOnClickListener
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                if (removalDone) {
                    setPendingRemoval(null)
                    onUndoRemoveSuggestion?.invoke(word)
                } else {
                    removeSuggestionNow(word)
                }
            }
        }
        val cancel = TextView(context).apply {
            text = "\u2715"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = "Dismiss"
            setPadding(dp(12), 0, dp(10), 0)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            setOnClickListener {
                triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                setPendingRemoval(null)
            }
        }
        removalPill.addView(label)
        removalPill.addView(confirm)
        removalPill.addView(cancel)
        bar.addView(removalPill)
        removalPillContainer = removalPill
        removalLabel = label
        removalConfirm = confirm
        removalCancel = cancel

        for (slotIdx in 0 until 3) {
            val isPrimary = (slotIdx == 1)
            if (slotIdx > 0) {
                bar.addView(View(context).apply {
                    setBackgroundColor(palette.keyText)
                    alpha = 0.14f
                    layoutParams = LayoutParams(dp(1), dp(18))
                }.also { suggestionDividers.add(it) })
            }
            val tv = TextView(context).apply {
                text = ""
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPrimary) 16f else 15f)
                typeface = keyFont
                setTextColor(palette.keyText)
                background = null
                setPadding(dp(8), dp(4), dp(8), dp(4))
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    if (slotIdx > 0) marginStart = dp(4)
                }
                setOnClickListener {
                    val chosen = text?.toString()?.trim().orEmpty()
                    if (chosen.isNotEmpty()) {
                        triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        onSuggestionPicked?.invoke(chosen)
                    }
                }
                setOnLongClickListener {
                    val chosen = text?.toString()?.trim().orEmpty()
                    if (!isRemovable(chosen)) return@setOnLongClickListener false
                    triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                    setPendingRemoval(chosen)
                    true
                }
            }
            enableDragToRemove(tv)
            suggestionSlots.add(tv)
            bar.addView(tv)
        }

        suggestionBarContainer = bar
        return bar
    }

    /** Shows the pill that restores [originalWord], beside other readings of it to pick instead. */
    fun setAutoCorrectRevertCandidate(originalWord: String?, alternatives: List<String> = emptyList()) {
        autoCorrectRevertWord = originalWord
        revertAlternatives = if (originalWord == null) emptyList() else alternatives
        updateSuggestions(currentSuggestions, currentWillAutoReplace)
    }

    /**
     * Once ever, the first time the toggle shows: the row's swipe and long press leave nothing on
     * screen to find them by. Counted as seen only once the bubble is actually up.
     */
    private fun showSharedRowTip() {
        val toggle = sharedRowToggle ?: return
        sharedRowTipShown = true
        toggle.post {
            if (!toggle.isAttachedToWindow || toggle.visibility != VISIBLE) {
                sharedRowTipShown = false
                return@post
            }
            showTooltip(
                toggle,
                Rect(0, 0, toggle.width, toggle.height),
                "Tap: tools over the words\nSwipe the row sideways: switch\nHold: toolbar settings"
            )
            mainHandler.postDelayed(hideTooltip, SHARED_ROW_TIP_MS)
            sharedRowTipAt = android.os.SystemClock.uptimeMillis()
            KiboPrefs.setSharedRowTipShown(context)
        }
    }

    private fun flipSharedRow() {
        toolsOverWords = !toolsOverWords
        triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
        updateSuggestions(currentSuggestions, currentWillAutoReplace)
    }

    /**
     * A sideways swipe on the shared row flips words and tools, while the toggle offers both. From
     * the tools it waits for their strip to reach its end, so scrolling them still works.
     */
    private fun startsSharedRowSwipe(dx: Float, dy: Float): Boolean {
        if (abs(dx) <= ViewConfiguration.get(context).scaledTouchSlop || abs(dx) < abs(dy) * 1.5f) return false
        if (sharedRowToggle?.visibility != VISIBLE) return false
        return sharedRowShowsWords == true || sharedRowToolbar?.canScrollHorizontally(if (dx > 0) -1 else 1) == false
    }

    // Words and tools share one FrameLayout slot, so the swap cross-fades in place.
    private fun switchSharedRow(words: View, tools: View, showWords: Boolean) {
        val previous = sharedRowShowsWords
        if (previous == showWords) return
        sharedRowShowsWords = showWords
        val incoming = if (showWords) words else tools
        val outgoing = if (showWords) tools else words
        incoming.animate().cancel()
        outgoing.animate().cancel()
        if (previous == null || !animationsEnabled) {
            incoming.alpha = 1f
            incoming.visibility = VISIBLE
            outgoing.alpha = 1f
            outgoing.visibility = GONE
            return
        }
        // A swap reversed mid-fade carries on from the current alpha instead of blinking.
        if (incoming.visibility != VISIBLE) incoming.alpha = 0f
        incoming.visibility = VISIBLE
        // The fading view still takes taps, so the one being revealed must sit on top of it.
        incoming.bringToFront()
        incoming.animate().alpha(1f).setDuration(SHARED_ROW_FADE_MS).start()
        outgoing.animate().alpha(0f).setDuration(SHARED_ROW_FADE_MS).withEndAction {
            outgoing.visibility = GONE
            outgoing.alpha = 1f
        }.start()
    }

    fun updateSuggestions(candidates: List<String>, willAutoReplace: Boolean = false) {
        // New suggestions mean the user moved on: the removal question no longer applies.
        if (candidates != currentSuggestions && pendingRemovalWord != null) {
            mainHandler.removeCallbacks(cancelPendingRemoval)
            pendingRemovalWord = null
            removalDone = false
        }
        currentSuggestions = candidates
        currentWillAutoReplace = willAutoReplace
        val enabled = KiboPrefs.isSuggestionsEnabled(context) && !panelOpen
        val bar = suggestionBarContainer ?: return
        val shared = sharedRowToolbar
        val hasWords = enabled && (pendingRemovalWord != null || !autoCorrectRevertWord.isNullOrEmpty() ||
            candidates.any { it.isNotBlank() })
        val showWords = if (shared == null) enabled else hasWords && !toolsOverWords
        sharedRowToggle?.apply {
            // Only with words to swap the tools for; with none, the tools already show.
            visibility = if (hasWords) VISIBLE else GONE
            background = toolbarButtonBackground(toolsOverWords)
            imageTintList = ColorStateList.valueOf(if (toolsOverWords) palette.keyEnterText else palette.keyText)
            contentDescription = if (toolsOverWords) "Show suggestions" else "Show tools"
        }
        if (hasWords && !sharedRowTipShown) showSharedRowTip()
        if (shared == null) {
            bar.visibility = if (showWords) VISIBLE else GONE
        } else {
            switchSharedRow(bar, shared, showWords)
        }
        if (!showWords) return

        val accentColor = resolveSuggestionAccentColor()
        val removal = pendingRemovalWord
        val removalPill = removalPillContainer
        if (removal == null) {
            removalPill?.visibility = GONE
        } else if (removalPill != null) {
            bar.gravity = Gravity.CENTER
            for (slot in suggestionSlots) slot.visibility = GONE
            for (divider in suggestionDividers) divider.visibility = GONE
            revertPillContainer?.visibility = GONE
            if (removalPill.visibility != VISIBLE) {
                removalPill.visibility = VISIBLE
                if (animationsEnabled) {
                    removalPill.alpha = 0f
                    removalPill.animate().alpha(1f).setDuration(140L).start()
                }
            }
            val danger = removalColor()
            removalPill.background = GradientDrawable().apply {
                cornerRadius = dp(17).toFloat()
                setColor(palette.keyBg)
                if (!removalDone) setStroke(dp(1), withAlpha(danger, 0.5f))
            }
            removalLabel?.apply {
                val quoted = "\u201c$removal\u201d"
                val (before, after) = if (removalDone) "" to " won\u2019t be suggested" else "Never suggest " to "?"
                text = SpannableStringBuilder(before).apply {
                    append(quoted, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(after)
                }
                setTextColor(palette.keyText)
                val icon = context.getDrawable(R.drawable.ic_sugg_remove)?.mutate()?.apply {
                    setTint(if (removalDone) palette.keyText else danger)
                    alpha = if (removalDone) 150 else 255
                    setBounds(0, 0, dp(18), dp(18))
                }
                setCompoundDrawablesRelative(icon, null, null, null)
            }
            removalConfirm?.apply {
                text = if (removalDone) "Undo" else "Remove"
                contentDescription = if (removalDone) "Undo removing $removal" else "Remove $removal from suggestions"
                setTextColor(if (removalDone) accentColor else onRemovalColor())
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    if (removalDone) setStroke(dp(1), accentColor) else setColor(danger)
                }
            }
            removalCancel?.setTextColor(withAlpha(palette.keyText, 0.7f))
            return
        }
        val revertWord = autoCorrectRevertWord
        if (!revertWord.isNullOrEmpty()) {
            // The pill leads; the two slots after it hold the alternatives, when there are any.
            val alternatives = revertAlternatives
            bar.gravity = if (alternatives.isEmpty()) Gravity.CENTER else Gravity.CENTER_VERTICAL
            for ((i, slot) in suggestionSlots.withIndex()) {
                val word = if (i == 0) null else alternatives.getOrNull(i - 1)
                slot.visibility = if (alternatives.isEmpty() || i == 0) GONE else VISIBLE
                slot.text = word.orEmpty()
                slot.isClickable = word != null
                slot.typeface = keyFont
                slot.setTextColor(palette.keyText)
                slot.background = null
            }
            for ((i, divider) in suggestionDividers.withIndex()) {
                divider.visibility = if (alternatives.isNotEmpty() && i == 1) VISIBLE else GONE
            }
            revertPillContainer?.apply {
                visibility = VISIBLE
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(
                        Color.argb(
                            38,
                            Color.red(accentColor),
                            Color.green(accentColor),
                            Color.blue(accentColor)
                        )
                    )
                    setStroke(dp(1), accentColor)
                }
            }
            revertWordTextView?.apply {
                text = "↩ \"$revertWord\""
                setTextColor(accentColor)
            }
            revertCloseTextView?.setTextColor(accentColor)
            return
        }

        bar.gravity = Gravity.CENTER_VERTICAL
        revertPillContainer?.visibility = GONE
        if (suggestionSlots.size < 3) return
        for (divider in suggestionDividers) divider.visibility = VISIBLE

        val highlightMode = KiboPrefs.getSuggestionHighlightMode(context)

        // Place top match in center slot (1), 2nd on left (0), 3rd on right (2)
        val slotOrder = arrayOf(
            candidates.getOrNull(1).orEmpty(),
            candidates.getOrNull(0).orEmpty(),
            candidates.getOrNull(2).orEmpty()
        )
        for (i in 0 until 3) {
            val slotView = suggestionSlots[i]
            slotView.visibility = VISIBLE
            val word = slotOrder[i]
            slotView.text = word
            slotView.isClickable = word.isNotEmpty()

            if (i == 1 && word.isNotEmpty() && willAutoReplace) {
                slotView.typeface = labelTypeface
                slotView.setTextColor(
                    if (highlightMode == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT) {
                        accentColor
                    } else {
                        palette.keyText
                    }
                )
                slotView.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(100).toFloat()
                    setColor(palette.keyBg)
                }
            } else {
                slotView.typeface = keyFont
                slotView.setTextColor(palette.keyText)
                slotView.background = null
            }
        }
    }
}