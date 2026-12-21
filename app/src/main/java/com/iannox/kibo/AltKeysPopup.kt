package com.iannox.kibo

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.min

/** The popup as [KeyTouches] uses it; host tests replace it. */
internal interface AltKeys {
    val isShowing: Boolean

    /** The finger picking, or -1. */
    val pointerId: Int

    /** Picks the choice under a finger at ([x], [y]) in the keyboard's coordinates. True when the pick changed. */
    fun select(x: Float, y: Float): Boolean

    /** The picked text, closing the popup. */
    fun takeSelection(): String?
    fun dismiss()
}

/**
 * The characters a long press offers above its key. The finger that opened it slides along the
 * cells to pick one; it never takes touches itself, so the keyboard keeps the whole gesture.
 */
internal class AltKeysPopup(
    private val keyboard: View,
    private val typeface: Typeface,
    private val palette: () -> KeyboardPalette
) : AltKeys {
    private class Cell(val view: TextView, val text: String, val row: Int, val centerX: Float)

    private val cells = ArrayList<Cell>()
    private val keyboardLoc = IntArray(2)
    private var popup: PopupWindow? = null
    private var selected = -1
    private var rowCount = 1
    private var anchorCenterY = 0f
    private var rowSwitchPx = 0
    private val selectedBg = GradientDrawable()

    override var pointerId = -1
        private set
    override val isShowing get() = popup != null

    /**
     * [alts] over [anchor], a key in the keyboard's coordinates, with the cell nearest it picked.
     * Past [MAX_COLS] they wrap onto a second row above, and on the keyboard's right side every
     * row reads from the right, so the first choices stay under the finger.
     */
    fun show(pointerId: Int, alts: List<String>, anchor: Rect, keyHeightDp: Int) {
        dismiss()
        if (alts.isEmpty()) return
        this.pointerId = pointerId
        val context = keyboard.context
        val colors = palette()
        anchorCenterY = anchor.exactCenterY()
        val anchorCenterX = anchor.exactCenterX()
        val width = keyboard.width
        val isRightSide = width > 0 && anchorCenterX > width * 0.55f

        val colsCount = min(alts.size, MAX_COLS)
        val containerPad = context.dp(3)
        val cellMargin = context.dp(1)
        val maxPopupW = (width - context.dp(8)).coerceAtLeast(context.dp(120))
        val wide = alts.any { it.codePointCount(0, it.length) > 1 }
        val fontSp = if (wide) 14f else 19f
        // Endings like ".info" get just their text's width, not a fixed wide box.
        val idealCellW = if (wide) {
            val measure = Paint().apply {
                textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSp, context.resources.displayMetrics)
            }
            alts.maxOf { measure.measureText(it) }.toInt() + context.dp(14)
        } else {
            context.dp(34)
        }
        val cellW = ((maxPopupW - containerPad * 2) / colsCount - cellMargin * 2)
            .coerceIn(context.dp(28), idealCellW.coerceAtLeast(context.dp(28)))
        val cellH = context.dp((keyHeightDp * 0.8f).toInt().coerceIn(34, 40))
        val cellPitch = cellW + cellMargin * 2
        rowSwitchPx = context.dp((keyHeightDp * 0.75f).toInt().coerceAtLeast(28))
        selectedBg.cornerRadius = cellH / 2f
        selectedBg.setColor(colors.keyEnterBg)

        val inOrder = if (alts.size <= MAX_COLS) listOf(alts) else listOf(alts.drop(MAX_COLS), alts.take(MAX_COLS))
        val rows = if (isRightSide) inOrder.map { it.reversed() } else inOrder
        rowCount = rows.size

        val popupW = containerPad * 2 + colsCount * cellPitch
        val popupH = containerPad * 2 + rowCount * (cellH + cellMargin * 2)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(containerPad, containerPad, containerPad, containerPad)
            elevation = context.dp(4).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = (cellH / 2f + containerPad).coerceAtMost(popupH / 2f)
                setColor(colors.popupBg)
                setStroke(context.dp(1), colors.borderColor)
            }
        }

        keyboard.getLocationInWindow(keyboardLoc)
        // The first choice sits right over the key, then clamping keeps the popup on screen.
        val anchorColOffset = if (isRightSide) popupW - containerPad - cellPitch / 2 else containerPad + cellPitch / 2
        val minX = keyboardLoc[0] + context.dp(4)
        val maxX = (keyboardLoc[0] + width - popupW - context.dp(4)).coerceAtLeast(minX)
        val popupX = (keyboardLoc[0] + anchor.centerX() - anchorColOffset).coerceIn(minX, maxX)
        val popupY = keyboardLoc[1] + anchor.top - popupH - context.dp(4)
        val localLeft = (popupX - keyboardLoc[0]).toFloat()

        var nearest = 0
        var nearestDist = Float.MAX_VALUE
        for ((r, row) in rows.withIndex()) {
            val rowView = LinearLayout(context)
            for ((c, text) in row.withIndex()) {
                val view = TextView(context).apply {
                    this.text = text
                    maxLines = 1
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
                    typeface = this@AltKeysPopup.typeface
                    setTextColor(colors.keyText)
                    layoutParams = LinearLayout.LayoutParams(cellW, cellH).apply {
                        setMargins(cellMargin, cellMargin, cellMargin, cellMargin)
                    }
                }
                val centerX = localLeft + containerPad + c * cellPitch + cellPitch / 2f
                if (r == rows.lastIndex && abs(centerX - anchorCenterX) < nearestDist) {
                    nearestDist = abs(centerX - anchorCenterX)
                    nearest = cells.size
                }
                cells.add(Cell(view, text, r, centerX))
                rowView.addView(view)
            }
            container.addView(rowView)
        }

        popup = PopupWindow(container, popupW, popupH, false).apply {
            isTouchable = false
            isClippingEnabled = false
            showAtLocation(keyboard, Gravity.NO_GRAVITY, popupX, popupY)
        }
        highlight(nearest)
    }

    /** On the upper row once the finger has risen far enough, and there the cell nearest it. */
    override fun select(x: Float, y: Float): Boolean {
        val row = if (rowCount > 1 && anchorCenterY - y > rowSwitchPx) 0 else rowCount - 1
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in cells.indices) {
            val dist = abs(x - cells[i].centerX)
            if (cells[i].row == row && dist < bestDist) {
                best = i
                bestDist = dist
            }
        }
        if (best == -1 || best == selected) return false
        highlight(best)
        return true
    }

    override fun takeSelection(): String? {
        val text = cells.getOrNull(selected)?.text
        dismiss()
        return text
    }

    override fun dismiss() {
        popup?.dismiss()
        popup = null
        cells.clear()
        rowCount = 1
        pointerId = -1
        selected = -1
    }

    private fun highlight(index: Int) {
        val colors = palette()
        cells.getOrNull(selected)?.view?.apply {
            setTextColor(colors.keyText)
            setBackgroundColor(Color.TRANSPARENT)
        }
        selected = index
        cells.getOrNull(index)?.view?.apply {
            setTextColor(colors.keyEnterText)
            background = selectedBg
        }
    }

    private companion object {
        const val MAX_COLS = 5
    }
}
