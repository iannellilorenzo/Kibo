package com.iannox.kibo.bar

import android.graphics.Rect
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import android.widget.PopupWindow
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.writing.CorrectionActions

/**
 * What can be done with a corrected word, listed by the word itself once it is tapped: what was typed first, then what
 * else it may have been. It is the keyboard's window over the app's, so it takes no focus from the text.
 */
internal class CorrectionMenu(private val host: PanelHost, private val accentColor: () -> Int, private val actions: () -> CorrectionActions?) {
    private val context = host.view.context
    private var popup: PopupWindow? = null
    private var opening: Runnable? = null

    /** Tells where the cursor is on the screen, or null. */
    var findCursor: (onFound: (Rect?) -> Unit) -> Unit = { it(null) }

    /** [onRefused] runs if it can not open: the app does not say where the word is. */
    fun openSoon(original: String, others: List<String>, onRefused: () -> Unit) {
        close()
        // Screen readers are better off with the bar: they move the cursor to read, and tap nothing outside.
        if (context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) return onRefused()
        // A second tap selects the word instead.
        opening = object : Runnable {
            override fun run() = findCursor { cursor ->
                if (opening !== this) return@findCursor
                opening = null
                if (cursor != null && host.view.isShown) show(original, others, cursor) else onRefused()
            }
        }.also { host.view.postDelayed(it, ViewConfiguration.getDoubleTapTimeout().toLong()) }
    }

    /** Closes without a word: whoever asks knows why. */
    fun close() {
        opening?.let(host.view::removeCallbacks)
        opening = null
        val shown = popup ?: return
        popup = null
        shown.dismiss()
    }

    private fun show(original: String, others: List<String>, cursor: Rect) {
        val list = createList(original, others)
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val bars = screen.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        val room = Rect(screen.bounds).apply {
            top += bars.top
            bottom -= bars.bottom
            inset(context.dp(8), context.dp(4))
        }
        // As wide as its longest word.
        val anySize = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        list.measure(anySize, anySize)
        val width = minOf(list.measuredWidth, room.width(), context.dp(MAX_WIDTH_DP))
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), anySize)
        // Android draws the handle of the cursor over it, right below the line.
        val y = topOf(cursor.top, cursor.bottom + context.dp(HANDLE_DP), list.measuredHeight, room.top, room.bottom)
        val x = (cursor.centerX() - width / 2).coerceIn(room.left, room.right - width)
        // Popups go by the window they belong to, which may start lower than the screen.
        val onScreen = IntArray(2).also(host.view::getLocationOnScreen)
        val inWindow = IntArray(2).also(host.view::getLocationInWindow)
        popup = PopupWindow(list, width, list.measuredHeight, false).apply {
            isClippingEnabled = false
            isOutsideTouchable = true
            elevation = context.dp(8).toFloat()
            showAtLocation(host.view, Gravity.NO_GRAVITY, x - onScreen[0] + inWindow[0], y - onScreen[1] + inWindow[1])
            setOnDismissListener {
                if (popup !== this) return@setOnDismissListener
                popup = null
                actions()?.leaveCorrection()
            }
        }
    }

    private fun createList(original: String, others: List<String>) = context.column {
        val palette = host.palette
        background = context.roundedBox(palette.popupBg, 14).apply { setStroke(context.dp(1), palette.borderColor) }
        // The rows' ripples keep to its corners.
        clipToOutline = true
        minimumWidth = context.dp(MIN_WIDTH_DP)
        setPadding(0, context.dp(6), 0, context.dp(6))
        addRow(original, isOriginal = true, context.getString(R.string.restore_word, original)) { revertCorrection() }
        for (word in others) addRow(word) { onSuggestionPicked(word) }
        addView(View(context).apply { setBackgroundColor(withAlpha(palette.keyText, 0.18f)) }, fullWidth(context.dp(1)).apply {
            setMargins(0, context.dp(6), 0, context.dp(6))
        })
        // Corrected together with the word before it, it is no single word.
        if (' ' !in original) addRow(context.getString(R.string.add_to_dictionary), isAction = true) { keepOriginal() }
        addRow(context.getString(R.string.del), isAction = true) { deleteCorrection() }
    }

    private fun LinearLayout.addRow(
        label: String, isOriginal: Boolean = false, description: String? = null, isAction: Boolean = false, act: CorrectionActions.() -> Unit
    ) {
        val stands = isOriginal || isAction
        val color = if (stands) accentColor() else host.palette.keyText
        addView(context.textView(label, if (isAction) 15f else 17f, if (stands) host.labelFont else host.keyFont, color) {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = context.dp(ROW_DP)
            setPadding(context.dp(20), 0, context.dp(20), 0)
            background = context.rippleBackground(0)
            contentDescription = description
            if (isOriginal) {
                compoundDrawablePadding = context.dp(16)
                val undo = context.getDrawable(R.drawable.ic_tb_undo)?.mutate()?.apply {
                    setTint(color)
                    setBounds(0, 0, context.dp(18), context.dp(18))
                }
                setCompoundDrawablesRelative(null, null, undo, null)
            }
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                close()
                actions()?.act()
            }
        }, fullWidth())
    }

    companion object {
        private const val ROW_DP = 46
        private const val MIN_WIDTH_DP = 180
        private const val MAX_WIDTH_DP = 320

        private const val HANDLE_DP = 24

        /** Below the line that goes from [lineTop] to [lineBottom], or above it where the screen ends too soon. */
        fun topOf(lineTop: Int, lineBottom: Int, height: Int, roomTop: Int, roomBottom: Int): Int =
            if (lineBottom + height <= roomBottom) lineBottom else (lineTop - height).coerceAtLeast(roomTop)
    }
}
