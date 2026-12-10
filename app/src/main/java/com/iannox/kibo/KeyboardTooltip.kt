package com.iannox.kibo

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView

/**
 * The one text bubble the keyboard shows at a time: toolbar titles, emoji names, hints.
 * It stays within [keyboard]'s width, and drops below its anchor where the keyboard ends above.
 */
internal class KeyboardTooltip(
    private val keyboard: View,
    private val palette: () -> KeyboardPalette
) {
    private val handler = Handler(Looper.getMainLooper())
    private val keyboardLoc = IntArray(2)
    private val anchorLoc = IntArray(2)
    private var popup: PopupWindow? = null
    private val dismiss = Runnable {
        popup?.dismiss()
        popup = null
    }

    /** [label] over [area] of [anchor], in the anchor's coordinates. */
    fun show(anchor: View, label: String, area: Rect = Rect(0, 0, anchor.width, anchor.height)) {
        hide()
        val colors = palette()
        val context = keyboard.context
        val bubble = TextView(context).apply {
            text = label
            setTextColor(colors.keyText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
            background = GradientDrawable().apply {
                cornerRadius = context.dp(8).toFloat()
                setColor(colors.popupBg)
                setStroke(context.dp(1), colors.borderColor)
            }
        }
        bubble.measure(
            View.MeasureSpec.makeMeasureSpec(keyboard.width - context.dp(8), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val w = bubble.measuredWidth
        val h = bubble.measuredHeight
        keyboard.getLocationInWindow(keyboardLoc)
        anchor.getLocationInWindow(anchorLoc)
        val minX = keyboardLoc[0] + context.dp(4)
        val maxX = (keyboardLoc[0] + keyboard.width - w - context.dp(4)).coerceAtLeast(minX)
        val x = (anchorLoc[0] + area.centerX() - w / 2).coerceIn(minX, maxX)
        val above = anchorLoc[1] + area.top - h - context.dp(4)
        val y = if (above >= keyboardLoc[1]) above else anchorLoc[1] + area.bottom + context.dp(4)
        popup = PopupWindow(bubble, w, h, false).apply {
            isTouchable = false
            isClippingEnabled = false
            showAtLocation(keyboard, Gravity.NO_GRAVITY, x, y)
        }
    }

    /** Shows [label] for [durationMs], for messages nobody holds a finger on. */
    fun flash(anchor: View, label: String, durationMs: Long) {
        show(anchor, label)
        handler.postDelayed(dismiss, durationMs)
    }

    /** Left up a moment after the finger lifts, to finish reading. */
    fun hideSoon() {
        handler.removeCallbacks(dismiss)
        if (popup != null) handler.postDelayed(dismiss, 1200L)
    }

    fun hide() {
        handler.removeCallbacks(dismiss)
        dismiss.run()
    }
}
