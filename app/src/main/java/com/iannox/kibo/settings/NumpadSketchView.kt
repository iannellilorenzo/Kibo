package com.iannox.kibo.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.KeyRows
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_NORMAL
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.ui.dp

/** The numeric pad as [layout] arranges it, small and in the keyboard's colors, for Settings to choose by. */
internal class NumpadSketchView(context: Context, private val layout: Int) : View(context) {
    private var rows = readRows()
    private val icons = HashMap<Int, Drawable?>()

    private var palette = readPalette()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun readRows() = KeyRows(imeAction = 0, splitGap = 0f).numpad(
        KrustBridge.KEY_TO_LETTERS, CustomLayouts.numpadSigns(context), layout,
        space = KeyboardSettings.NUMPAD_SPACE.get(context) != KeyboardSettings.NUMPAD_SPACE_NONE
    )

    // The app context, like the keyboard's: Settings may be forced dark by its AMOLED option.
    private fun readPalette() = KeyboardPalette.resolve(context.applicationContext, ThemeSlot.current(context).pick(context))

    // The theme is chosen in another page, while this one waits out of sight.
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) return
        palette = readPalette()
        invalidate()
    }

    fun refresh() {
        rows = readRows()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rows.size * dp(ROW_DP) + 2 * dp(EDGE_DP))

    override fun onDraw(canvas: Canvas) {
        val edge = dp(EDGE_DP).toFloat()
        val gap = dp(2).toFloat()
        val radius = dp(6).toFloat()
        paint.color = palette.background
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(12).toFloat(), dp(12).toFloat(), paint)
        val keyHeight = dp(ROW_DP).toFloat()
        for ((r, row) in rows.withIndex()) {
            val unit = (width - 2 * edge) / row.sumOf { it.weight.toDouble() }.toFloat()
            var left = edge
            for (key in row) {
                val keyWidth = key.weight * unit
                val top = edge + r * keyHeight
                paint.color = when (key.style) {
                    STYLE_NORMAL -> palette.keyBg
                    STYLE_ENTER -> palette.keyEnterBg
                    else -> palette.keyActionBg
                }
                canvas.drawRoundRect(left + gap, top + gap, left + keyWidth - gap, top + keyHeight - gap, radius, radius, paint)
                drawLabel(canvas, key, left + keyWidth / 2, top + keyHeight / 2)
                left += keyWidth
            }
        }
    }

    private fun drawLabel(canvas: Canvas, key: KeySpec, centerX: Float, centerY: Float) {
        val color = if (key.style == STYLE_ENTER) palette.keyEnterText else palette.keyText
        if (key.iconRes != 0) {
            val half = dp(8)
            icons.getOrPut(key.iconRes) { context.getDrawable(key.iconRes)?.mutate() }?.run {
                setTint(color)
                setBounds(centerX.toInt() - half, centerY.toInt() - half, centerX.toInt() + half, centerY.toInt() + half)
                draw(canvas)
            }
            return
        }
        paint.color = color
        val sizeDp = if (key.label.length > 1) 10f else 15f
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, sizeDp, resources.displayMetrics)
        canvas.drawText(key.label, centerX, centerY - (paint.descent() + paint.ascent()) / 2, paint)
    }

    private companion object {
        const val ROW_DP = 30
        const val EDGE_DP = 6
    }
}
