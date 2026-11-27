package com.iannox.kibo

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.SparseIntArray
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import kotlin.math.min

class KeyboardView(
    context: Context,
    private val onCommand: (action: Int, payload: Int) -> Boolean
) : LinearLayout(context) {

    private data class KeySpec(
        val label: String,
        val code: Int,
        val weight: Float = 1f,
        val style: Int = STYLE_NORMAL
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
    }

    private val baseBottomPad = dp(6)
    private val keyViews = ArrayList<TextView>(40)
    private val keySpecs = ArrayList<KeySpec>(40)
    private val activePointers = SparseIntArray()
    private val tempRect = Rect()
    private val screenLoc = IntArray(2)

    private var longPressDelayMs = KiboPrefs.DEFAULT_LONG_PRESS_MS.toLong()
    private var charDeleteSpeedMs = KiboPrefs.DEFAULT_CHAR_DELETE_MS.toLong()
    private var backspaceByWord = false
    private var wordDeleteSpeedMs = KiboPrefs.DEFAULT_WORD_DELETE_MS.toLong()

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
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            val nextDelay = if (useWordDelete) wordDeleteSpeedMs else charDeleteSpeedMs
            postDelayed(this, nextDelay)
        }
    }

    private var altPopup: PopupWindow? = null
    private val altCells = ArrayList<AltCell>()
    private var altRowCount = 1
    private var altAnchorY = 0f
    private var altPointerId = -1
    private var selectedAltIndex = -1
    private var pendingLongPressKeyIdx = -1
    private var pendingLongPressPointerId = -1

    private val longPressTrigger = Runnable {
        val keyIdx = pendingLongPressKeyIdx
        val pointerId = pendingLongPressPointerId
        if (keyIdx in keySpecs.indices && pointerId != -1) {
            showAltPopup(keyIdx, pointerId)
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColor(R.color.kb_background))
        val hPad = dp(4)
        val topPad = dp(6)
        setPadding(hPad, topPad, hPad, baseBottomPad)
        reloadPreferences()
        renderLayout()
    }

    fun reloadPreferences() {
        longPressDelayMs = KiboPrefs.getLongPressDelayMs(context).toLong()
        charDeleteSpeedMs = KiboPrefs.getBackspaceCharSpeedMs(context).toLong()
        backspaceByWord = KiboPrefs.isBackspaceByWordEnabled(context)
        wordDeleteSpeedMs = KiboPrefs.getBackspaceWordSpeedMs(context).toLong()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshInsets()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        applyBottomSystemInset(insets)
        return super.onApplyWindowInsets(insets)
    }

    fun refreshInsets() {
        applyBottomSystemInset(rootWindowInsets)
        requestApplyInsets()
    }

    private fun applyBottomSystemInset(insets: WindowInsets?) {
        val mask = WindowInsets.Type.navigationBars() or
                WindowInsets.Type.mandatorySystemGestures() or
                WindowInsets.Type.tappableElement() or
                WindowInsets.Type.displayCutout()
        val localBottom = insets?.getInsetsIgnoringVisibility(mask)?.bottom ?: 0
        val rootBottom = rootWindowInsets?.getInsetsIgnoringVisibility(mask)?.bottom ?: 0
        val targetBottom = baseBottomPad + maxOf(localBottom, rootBottom)
        if (paddingBottom != targetBottom) {
            setPadding(paddingLeft, paddingTop, paddingRight, targetBottom)
        }
    }

    fun renderLayout() {
        dismissAltPopup()
        cancelLongPressTimer()
        stopBackspaceRepeat()
        activePointers.clear()
        keyViews.clear()
        keySpecs.clear()
        removeAllViews()

        val layoutMode = KrustBridge.getLayoutMode()
        val shiftState = KrustBridge.getShiftState()
        val rows = buildRows(layoutMode, shiftState)
        val rowHeight = dp(52)
        val keyMargin = dp(3)

        for (row in rows) {
            val rowLayout = LinearLayout(context).apply {
                orientation = HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, rowHeight)
            }

            for (spec in row) {
                val tv = TextView(context).apply {
                    text = spec.label
                    gravity = Gravity.CENTER
                    isAllCaps = false
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (spec.label.length > 1) 15f else 21f)
                    typeface = if (spec.style != STYLE_NORMAL) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(
                        context.getColor(
                            if (spec.style == STYLE_ENTER) R.color.key_enter_text else R.color.key_text
                        )
                    )
                    setBackgroundResource(
                        when (spec.style) {
                            STYLE_ENTER -> R.drawable.bg_key_enter
                            STYLE_ACTION -> R.drawable.bg_key_action
                            else -> R.drawable.bg_key
                        }
                    )
                    layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight).apply {
                        setMargins(keyMargin, keyMargin, keyMargin, keyMargin)
                    }
                }
                keyViews.add(tv)
                keySpecs.add(spec)
                rowLayout.addView(tv)
            }
            addView(rowLayout)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        syncHitboxesToRust()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (altPopup != null) {
                    dismissAltPopup()
                }
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                val packed = KrustBridge.onPointerDown(pointerId, x, y)
                val keyIdx = ((packed ushr 48) and 0xFFL).toInt()

                if (keyIdx in keyViews.indices) {
                    activePointers.put(pointerId, keyIdx)
                    pressKeyVisual(keyIdx, x, y)
                    val code = keySpecs[keyIdx].code
                    if (code == KrustBridge.KEY_BACKSPACE) {
                        startBackspaceRepeat()
                    } else if (code > 0 && code != ' '.code) {
                        scheduleLongPress(keyIdx, pointerId)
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
                if (altPopup != null && pointerId == altPointerId) {
                    commitSelectedAltChar()
                }
                releasePointer(pointerId)
                val packed = KrustBridge.onPointerUp(pointerId)
                dispatchPackedCommand(packed)
            }
            MotionEvent.ACTION_CANCEL -> {
                dismissAltPopup()
                cancelLongPressTimer()
                stopBackspaceRepeat()
                KrustBridge.onPointerCancel()
                for (i in 0 until activePointers.size()) {
                    val keyIdx = activePointers.valueAt(i)
                    if (keyIdx in keyViews.indices) keyViews[keyIdx].isPressed = false
                }
                activePointers.clear()
            }
        }
        return true
    }

    private fun dispatchPackedCommand(packed: Long) {
        val flushChar = ((packed ushr 42) and 1L) == 1L
        val cancelLp = ((packed ushr 41) and 1L) == 1L
        val refresh = ((packed ushr 40) and 1L) == 1L
        val action = ((packed ushr 32) and 0xFFL).toInt()
        val payload = (packed and 0xFFFFFFFFL).toInt()

        if (cancelLp) {
            cancelLongPressTimer()
            stopBackspaceRepeat()
        }
        if (flushChar && payload > 0) {
            onCommand(KrustBridge.ACTION_COMMIT_CHAR, payload)
        }
        if (action != KrustBridge.ACTION_NONE) {
            val executed = onCommand(action, payload)
            if (executed && (action == KrustBridge.ACTION_MOVE_CURSOR || action == KrustBridge.ACTION_DELETE_WORD)) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        if (refresh) {
            renderLayout()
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

        KrustBridge.onLongPressActivated(pointerId)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        altPointerId = pointerId
        altCells.clear()

        val cellW = dp(40)
        val cellH = dp(44)
        val cellMargin = dp(2)
        val cellPitch = cellW + cellMargin * 2
        val containerPad = dp(4)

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
                setColor(context.getColor(R.color.key_action_bg))
            }
            elevation = dp(6).toFloat()
        }

        val anchor = keyViews[keyIdx]
        tempRect.set(0, 0, anchor.width, anchor.height)
        offsetDescendantRectToMyCoords(anchor, tempRect)
        altAnchorY = tempRect.exactCenterY()

        val colsCount = min(alts.length, ALT_MAX_COLS)
        val popupW = containerPad * 2 + colsCount * cellPitch
        val popupH = containerPad * 2 + altRowCount * (cellH + cellMargin * 2)

        getLocationInWindow(screenLoc)
        val col0CenterOffset = containerPad + cellPitch / 2
        val rawX = screenLoc[0] + tempRect.centerX() - col0CenterOffset
        val clampedX = rawX.coerceIn(dp(4), (width - popupW - dp(4)).coerceAtLeast(dp(4)))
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
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    typeface = Typeface.DEFAULT_BOLD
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

        val targetRow = if (altRowCount > 1 && (altAnchorY - pointerY) > dp(42)) 0 else altRowCount - 1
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
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun highlightAltIndex(index: Int) {
        selectedAltIndex = index
        for (i in altCells.indices) {
            val selected = i == index
            altCells[i].view.apply {
                setTextColor(
                    context.getColor(if (selected) R.color.key_enter_text else R.color.key_text)
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(
                        context.getColor(if (selected) R.color.key_enter_bg else android.R.color.transparent)
                    )
                }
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

    private fun pressKeyVisual(keyIdx: Int, rootX: Float, rootY: Float) {
        val view = keyViews[keyIdx]
        tempRect.set(0, 0, view.width, view.height)
        offsetDescendantRectToMyCoords(view, tempRect)
        view.drawableHotspotChanged(rootX - tempRect.left, rootY - tempRect.top)
        view.isPressed = true
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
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

    private fun buildRows(layoutMode: Int, shiftState: Int): List<List<KeySpec>> {
        return when (layoutMode) {
            KrustBridge.LAYOUT_SYMBOLS -> listOf(
                rowChars("1234567890"),
                rowChars("@#€_&-+()"),
                listOf(KeySpec("=\\<", KrustBridge.KEY_TO_SYMBOLS_ALT, 1.4f, STYLE_ACTION)) +
                        rowChars("*\"':;!?") +
                        listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.4f, STYLE_ACTION)),
                listOf(
                    KeySpec("ABC", KrustBridge.KEY_TO_LETTERS, 1.4f, STYLE_ACTION),
                    KeySpec(",", ','.code, 1f),
                    KeySpec(" ", ' '.code, 4.2f),
                    KeySpec(".", '.'.code, 1f),
                    KeySpec("↵", KrustBridge.KEY_ENTER, 1.4f, STYLE_ENTER)
                )
            )
            KrustBridge.LAYOUT_SYMBOLS_ALT -> listOf(
                rowChars("~`|•√π÷×§Δ"),
                rowChars("£¢¥^°={}\\"),
                listOf(KeySpec("?123", KrustBridge.KEY_TO_SYMBOLS, 1.4f, STYLE_ACTION)) +
                        rowChars("%©®™✓[]") +
                        listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.4f, STYLE_ACTION)),
                listOf(
                    KeySpec("ABC", KrustBridge.KEY_TO_LETTERS, 1.4f, STYLE_ACTION),
                    KeySpec("<", '<'.code, 1f),
                    KeySpec(" ", ' '.code, 4.2f),
                    KeySpec(">", '>'.code, 1f),
                    KeySpec("↵", KrustBridge.KEY_ENTER, 1.4f, STYLE_ENTER)
                )
            )
            KrustBridge.LAYOUT_NUMPAD -> listOf(
                rowChars("123") + listOf(KeySpec("-", '-'.code, 1f, STYLE_ACTION)),
                rowChars("456") + listOf(KeySpec(" ", ' '.code, 1f, STYLE_ACTION)),
                rowChars("789") + listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1f, STYLE_ACTION)),
                listOf(
                    KeySpec(",", ','.code, 1f, STYLE_ACTION),
                    KeySpec("0", '0'.code, 1f),
                    KeySpec(".", '.'.code, 1f, STYLE_ACTION),
                    KeySpec("↵", KrustBridge.KEY_ENTER, 1f, STYLE_ENTER)
                )
            )
            else -> {
                val upper = shiftState > KrustBridge.SHIFT_OFF
                val shiftLabel = if (shiftState == KrustBridge.SHIFT_CAPS) "⇪" else "⇧"
                listOf(
                    rowLetters("qwertyuiop", upper),
                    rowLetters("asdfghjkl", upper),
                    listOf(KeySpec(shiftLabel, KrustBridge.KEY_SHIFT, 1.4f, STYLE_ACTION)) +
                            rowLetters("zxcvbnm", upper) +
                            listOf(KeySpec("⌫", KrustBridge.KEY_BACKSPACE, 1.4f, STYLE_ACTION)),
                    listOf(
                        KeySpec("?123", KrustBridge.KEY_TO_SYMBOLS, 1.4f, STYLE_ACTION),
                        KeySpec(",", ','.code, 1f),
                        KeySpec(" ", ' '.code, 4.2f),
                        KeySpec(".", '.'.code, 1f),
                        KeySpec("↵", KrustBridge.KEY_ENTER, 1.4f, STYLE_ENTER)
                    )
                )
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