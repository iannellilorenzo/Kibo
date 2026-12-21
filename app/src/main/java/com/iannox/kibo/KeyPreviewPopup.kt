package com.iannox.kibo

import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView

/** The enlarged character shown above a key while a finger covers it. */
internal class KeyPreviewPopup(private val keyboard: View, font: Typeface) {
    private val label = TextView(keyboard.context).apply {
        gravity = Gravity.CENTER
        typeface = font
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        elevation = dp(4).toFloat()
    }
    private val popup = PopupWindow(label, keyboard.dp(48), keyboard.dp(54), false).apply {
        isTouchable = false
        isClippingEnabled = false
    }
    private val keyboardLoc = IntArray(2)

    val isShowing get() = popup.isShowing

    fun setPalette(palette: KeyboardPalette) {
        label.setTextColor(palette.keyText)
        label.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = keyboard.dp(12).toFloat()
            setColor(palette.popupBg)
            setStroke(keyboard.dp(1), palette.borderColor)
        }
    }

    /** [text] above [key], in the keyboard's coordinates. */
    fun show(text: CharSequence, key: Rect) {
        label.text = text
        keyboard.getLocationInWindow(keyboardLoc)

        val w = (key.width() + keyboard.dp(4)).coerceIn(keyboard.dp(36), keyboard.dp(56))
        val h = key.height().coerceIn(keyboard.dp(44), keyboard.dp(60))
        val minX = keyboardLoc[0] + keyboard.dp(2)
        val maxX = (keyboardLoc[0] + keyboard.width - w - keyboard.dp(2)).coerceAtLeast(minX)
        val x = (keyboardLoc[0] + key.centerX() - w / 2).coerceIn(minX, maxX)
        val y = keyboardLoc[1] + key.top - h - keyboard.dp(4)

        if (popup.isShowing) {
            popup.update(x, y, w, h)
        } else {
            popup.width = w
            popup.height = h
            popup.showAtLocation(keyboard, Gravity.NO_GRAVITY, x, y)
        }
    }

    fun dismiss() {
        if (popup.isShowing) popup.dismiss()
    }
}
