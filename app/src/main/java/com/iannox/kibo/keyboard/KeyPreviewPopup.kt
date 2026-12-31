package com.iannox.kibo.keyboard

import android.graphics.Rect
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.floatOver

/** The enlarged character shown above a key while a finger covers it. */
internal class KeyPreviewPopup(private val keyboard: View) {
    private val label = TextView(keyboard.context).apply {
        gravity = Gravity.CENTER
        textSize = 24f
        elevation = dp(4).toFloat()
    }
    private val popup = PopupWindow(label, keyboard.dp(48), keyboard.dp(54), false).apply {
        isTouchable = false
        isClippingEnabled = false
    }
    private val keyboardLoc = IntArray(2)

    val isShowing get() = popup.isShowing

    fun setLook(palette: KeyboardPalette, font: Typeface) {
        label.typeface = font
        label.setTextColor(palette.keyText)
        label.background = palette.popupBox(keyboard.context, keyboard.dp(12).toFloat())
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

        label.background.floatOver(keyboard, x - keyboardLoc[0], y - keyboardLoc[1])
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
