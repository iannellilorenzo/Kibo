package com.iannox.kibo.bar

import android.graphics.Rect
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.PopupWindow
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha

/** What can be done with a word, listed by it. It is the keyboard's window over the app's, so it takes no focus from the text. */
internal class WordMenu(private val host: PanelHost) {
    /** Reads [label], in the [color] of what stands out or in that of the other words. An [icon] of 0 is none. */
    class Row(
        val label: String,
        val color: Int? = null,
        val isAction: Boolean = false,
        val icon: Int = 0,
        val description: String? = null,
        val onPick: () -> Unit
    )

    private val context = host.view.context
    private var popup: PopupWindow? = null

    /** Screen readers are better off without: they tap nothing outside, which is what closes it. */
    val isOfUse get() = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled != true

    /** Closes without a word: whoever asks knows why. */
    fun close() {
        val shown = popup ?: return
        popup = null
        shown.dismiss()
    }

    /** Lists [groups], parted by a line, below the [word] or, if [above], over it. [onLeft] runs if none is picked. */
    fun open(groups: List<List<Row>>, word: Rect, above: Boolean, onLeft: () -> Unit = {}) {
        close()
        val list = createList(groups.filter { it.isNotEmpty() })
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val bars = screen.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        val room = Rect(screen.bounds).apply {
            top += bars.top
            bottom -= bars.bottom
            inset(context.dp(8), context.dp(4))
        }
        // As wide as its longest row.
        val anySize = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        list.measure(anySize, anySize)
        val width = minOf(list.measuredWidth, room.width(), context.dp(MAX_WIDTH_DP))
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), anySize)
        val y = topOf(word.top, word.bottom, list.measuredHeight, room.top, room.bottom, above)
        val x = (word.centerX() - width / 2).coerceIn(room.left, room.right - width)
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
                onLeft()
            }
        }
    }

    private fun createList(groups: List<List<Row>>) = context.column {
        val palette = host.palette
        background = context.roundedBox(palette.popupBg, 14).apply { setStroke(context.dp(1), palette.borderColor) }
        // The rows' ripples keep to its corners.
        clipToOutline = true
        minimumWidth = context.dp(MIN_WIDTH_DP)
        setPadding(0, context.dp(6), 0, context.dp(6))
        for ((i, rows) in groups.withIndex()) {
            if (i > 0) addView(View(context).apply { setBackgroundColor(withAlpha(palette.keyText, 0.18f)) }, fullWidth(context.dp(1)).apply {
                setMargins(0, context.dp(6), 0, context.dp(6))
            })
            for (row in rows) addView(createRow(row), fullWidth())
        }
    }

    private fun createRow(row: Row): View {
        val color = row.color ?: host.palette.keyText
        val font = if (row.color == null) host.keyFont else host.labelFont
        return context.textView(row.label, if (row.isAction) 15f else 17f, font, color) {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = context.dp(ROW_DP)
            setPadding(context.dp(20), 0, context.dp(20), 0)
            background = context.rippleBackground(0)
            contentDescription = row.description
            if (row.icon != 0) {
                compoundDrawablePadding = context.dp(16)
                val icon = context.getDrawable(row.icon)?.mutate()?.apply {
                    setTint(color)
                    setBounds(0, 0, context.dp(18), context.dp(18))
                }
                setCompoundDrawablesRelative(null, null, icon, null)
            }
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                close()
                row.onPick()
            }
        }
    }

    companion object {
        private const val ROW_DP = 46
        private const val MIN_WIDTH_DP = 180
        private const val MAX_WIDTH_DP = 320

        /** By a word that goes from [wordTop] to [wordBottom], on the other side of it where the screen ends too soon. */
        fun topOf(wordTop: Int, wordBottom: Int, height: Int, roomTop: Int, roomBottom: Int, above: Boolean): Int {
            val over = wordTop - height
            val fitsOver = over >= roomTop
            val fitsBelow = wordBottom + height <= roomBottom
            return if (if (above) fitsOver || !fitsBelow else !fitsBelow) over.coerceAtLeast(roomTop) else wordBottom
        }
    }
}
