package com.iannox.kibo

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.util.SparseIntArray
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView

class KeyboardView(
    context: Context,
    private val onCommand: (action: Int, codepoint: Int) -> Unit
) : LinearLayout(context) {

    private data class KeySpec(
        val label: String,
        val code: Int,
        val weight: Float = 1f,
        val style: Int = STYLE_NORMAL
    )

    companion object {
        private const val STYLE_NORMAL = 0
        private const val STYLE_ACTION = 1
        private const val STYLE_ENTER = 2
    }

    private val baseBottomPad = dp(6)
    private val keyViews = ArrayList<TextView>(40)
    private val keySpecs = ArrayList<KeySpec>(40)
    private val activePointers = SparseIntArray()
    private val tempRect = Rect()

    private var backspaceHeld = false
    private var backspaceTicks = 0
    private val backspaceRepeater = object : Runnable {
        override fun run() {
            if (!backspaceHeld) return
            backspaceTicks++
            onCommand(KrustBridge.ACTION_BACKSPACE, 0)
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val nextDelay = if (backspaceTicks > 20) 35L else 55L
            postDelayed(this, nextDelay)
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColor(R.color.kb_background))
        val hPad = dp(4)
        val topPad = dp(6)
        setPadding(hPad, topPad, hPad, baseBottomPad)
        renderLayout()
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

    // SoftInputWindow may consume navigation bar insets at the root container level;
    // reading rootWindowInsets with getInsetsIgnoringVisibility guarantees the exact IME bar height.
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

    // Centralize touch handling at the root container so multi-thumb rollover and future
    // glide gestures are never swallowed by individual child views.
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                val keyIdx = KrustBridge.hitTest(x, y)
                if (keyIdx in keyViews.indices) {
                    activePointers.put(pointerId, keyIdx)
                    pressKeyVisual(keyIdx, x, y)
                    triggerKey(keyIdx)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                releasePointer(pointerId)
            }
            MotionEvent.ACTION_CANCEL -> {
                stopBackspaceRepeat()
                for (i in 0 until activePointers.size()) {
                    val keyIdx = activePointers.valueAt(i)
                    if (keyIdx in keyViews.indices) keyViews[keyIdx].isPressed = false
                }
                activePointers.clear()
            }
        }
        return true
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

    private fun triggerKey(keyIdx: Int) {
        val spec = keySpecs[keyIdx]
        if (spec.code == KrustBridge.KEY_BACKSPACE) {
            startBackspaceRepeat()
        }
        val packed = KrustBridge.onKeyTrigger(spec.code)
        val refresh = ((packed ushr 40) and 1L) == 1L
        val action = ((packed ushr 32) and 0xFFL).toInt()
        val codepoint = (packed and 0xFFFFFFFFL).toInt()

        if (action != KrustBridge.ACTION_NONE) {
            onCommand(action, codepoint)
        }
        if (refresh) {
            renderLayout()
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