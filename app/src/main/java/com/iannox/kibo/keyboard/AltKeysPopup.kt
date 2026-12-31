package com.iannox.kibo.keyboard

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fittingTextPx
import com.iannox.kibo.ui.floatOver
import com.iannox.kibo.ui.setFittingTextSize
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
    private val font: () -> Typeface,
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
        anchorCenterY = anchor.exactCenterY()
        rowSwitchPx = dp((keyHeightDp * 0.75f).toInt().coerceAtLeast(28))
        val width = keyboard.width
        val isRightSide = width > 0 && anchor.exactCenterX() > width * 0.55f
        val inOrder = if (alts.size <= MAX_COLS) listOf(alts) else listOf(alts.drop(MAX_COLS), alts.take(MAX_COLS))
        val rows = if (isRightSide) inOrder.map { it.reversed() } else inOrder
        rowCount = rows.size

        val sizes = sizesFor(alts, keyHeightDp)
        val popupW = pad * 2 + min(alts.size, MAX_COLS) * sizes.pitch
        val popupH = pad * 2 + rowCount * (sizes.cellH + margin * 2)
        keyboard.getLocationInWindow(keyboardLoc)
        // The first choice sits right over the key, then clamping keeps the popup on screen.
        val anchorColOffset = if (isRightSide) popupW - pad - sizes.pitch / 2 else pad + sizes.pitch / 2
        val minX = keyboardLoc[0] + dp(4)
        val maxX = (keyboardLoc[0] + width - popupW - dp(4)).coerceAtLeast(minX)
        val popupX = (keyboardLoc[0] + anchor.centerX() - anchorColOffset).coerceIn(minX, maxX)
        val popupY = keyboardLoc[1] + anchor.top - popupH - dp(4)

        val container = createContainer(cornerPx = (sizes.cellH / 2f + pad).coerceAtMost(popupH / 2f))
        fill(container, rows, sizes, left = (popupX - keyboardLoc[0]).toFloat() + pad)
        container.background.floatOver(keyboard, popupX - keyboardLoc[0], popupY - keyboardLoc[1])
        popup = PopupWindow(container, popupW, popupH, false).apply {
            isTouchable = false
            isClippingEnabled = false
            showAtLocation(keyboard, Gravity.NO_GRAVITY, popupX, popupY)
        }
        highlight(nearestTo(anchor.exactCenterX(), row = rows.lastIndex))
    }

    private fun dp(value: Int) = keyboard.context.dp(value)
    private val pad get() = dp(4)
    private val margin get() = dp(1)

    /** [pitch] is the width of a cell with its margins. */
    private class Sizes(val fontSp: Float, val cellW: Int, val cellH: Int, val pitch: Int)

    private fun sizesFor(alts: List<String>, keyHeightDp: Int): Sizes {
        val wide = alts.any { it.codePointCount(0, it.length) > 1 }
        val fontSp = if (wide) 14f else 19f
        // Endings like ".info" get just their text's width, not a fixed wide box.
        val idealCellW = if (wide) widestOf(alts, fontSp) + dp(14) else dp(34)
        val maxPopupW = (keyboard.width - dp(8)).coerceAtLeast(dp(120))
        val cellW = ((maxPopupW - pad * 2) / min(alts.size, MAX_COLS) - margin * 2)
            .coerceIn(dp(28), idealCellW.coerceAtLeast(dp(28)))
        return Sizes(fontSp, cellW, cellH = dp((keyHeightDp * 0.8f).toInt().coerceIn(34, 40)), pitch = cellW + margin * 2)
    }

    private fun createContainer(cornerPx: Float) = keyboard.context.column {
        setPadding(pad, pad, pad, pad)
        elevation = dp(4).toFloat()
        background = palette().popupBox(context, cornerPx)
    }

    /** The first cell of each of the [rows] begins at [left], in the keyboard's coordinates. */
    private fun fill(container: LinearLayout, rows: List<List<String>>, sizes: Sizes, left: Float) {
        selectedBg.cornerRadius = sizes.cellH / 2f
        selectedBg.setColor(palette().keyEnterBg)
        for ((r, row) in rows.withIndex()) {
            val rowView = LinearLayout(keyboard.context)
            for ((c, text) in row.withIndex()) {
                val view = buildCell(text, sizes.fontSp)
                cells.add(Cell(view, text, r, centerX = left + c * sizes.pitch + sizes.pitch / 2f))
                rowView.addView(view, LinearLayout.LayoutParams(sizes.cellW, sizes.cellH).apply {
                    setMargins(margin, margin, margin, margin)
                })
            }
            container.addView(rowView)
        }
    }

    private fun widestOf(texts: List<String>, fontSp: Float): Int {
        val measure = Paint().apply {
            textSize = keyboard.context.fittingTextPx(fontSp)
            typeface = font()
        }
        return texts.maxOf { measure.measureText(it) }.toInt()
    }

    private fun buildCell(text: String, fontSp: Float) = TextView(keyboard.context).apply {
        this.text = text
        maxLines = 1
        gravity = Gravity.CENTER
        setFittingTextSize(fontSp)
        typeface = font()
        setTextColor(palette().keyText)
    }

    /** The cell of [row] whose middle is the closest to [x], or -1. */
    private fun nearestTo(x: Float, row: Int): Int {
        var nearest = -1
        for (i in cells.indices) {
            if (cells[i].row != row) continue
            if (nearest == -1 || abs(x - cells[i].centerX) < abs(x - cells[nearest].centerX)) nearest = i
        }
        return nearest
    }

    /** On the upper row once the finger has risen far enough, and there the cell nearest it. */
    override fun select(x: Float, y: Float): Boolean {
        val row = if (rowCount > 1 && anchorCenterY - y > rowSwitchPx) 0 else rowCount - 1
        val nearest = nearestTo(x, row)
        if (nearest == -1 || nearest == selected) return false
        highlight(nearest)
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
