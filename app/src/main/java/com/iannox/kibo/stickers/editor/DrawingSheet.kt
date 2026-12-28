package com.iannox.kibo.stickers.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.StickersPanel
import com.iannox.kibo.stickers.design.Drawing
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.hexOf
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped

/** Where [StickersPanel] lets a sticker be drawn with a finger. What is drawn stays until it is sent, kept or wiped. */
internal class DrawingSheet(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private val drawing = Drawing()
    private var paper: Paper? = null
    private val border get() = if (MakerSettings.DRAWING_BORDER.get(context)) dp(BORDER_DP).toFloat() else 0f

    val isEmpty get() = drawing.isEmpty

    /** While a sticker is made of it: what is drawn then would be wiped without being in it. */
    var isLocked = false
        set(value) {
            field = value
            paper?.finger = -1
        }

    private fun dp(value: Int) = context.dp(value)

    fun build(): View = context.column {
        layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
        setPadding(dp(4), dp(4), dp(4), dp(2))
        addView(context.row {
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(colors())
            }, stretched(MATCH))
            addView(widths(), wrapped(MATCH))
        }, fullWidth(dp(38)))
        addView(Paper(context).also { paper = it }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** Undoes the last stroke, wipes them all, and puts a border around them. */
    fun buttons(): View = context.row {
        fun add(icon: Int, name: Int, onTap: () -> Unit) = context.panelIcon(icon, name, palette.barText).also {
            it.onTap(host, onTap)
            addView(it, LinearLayout.LayoutParams(dp(44), MATCH))
        }
        add(R.drawable.ic_tb_undo, R.string.drawing_undo) { edit { undo() } }
        add(R.drawable.ic_sugg_remove, R.string.drawing_wipe, ::clear)
        lateinit var toggle: View
        toggle = add(R.drawable.ic_drawing_border, R.string.drawing_border) {
            val on = !MakerSettings.DRAWING_BORDER.get(context)
            MakerSettings.DRAWING_BORDER.set(context, on)
            toggle.showPicked(on)
            paper?.invalidate()
        }
        toggle.showPicked(MakerSettings.DRAWING_BORDER.get(context))
    }

    private fun View.showPicked(picked: Boolean) {
        isSelected = picked
        background = if (picked) context.roundedBox(withAlpha(palette.barText, 0x33), 10) else null
    }

    fun toBitmap(): Bitmap = drawing.toBitmap(Stickers.SIDE_PX, border)

    fun clear() = edit { clear() }

    private fun edit(change: Drawing.() -> Unit) {
        // Or a finger still drawing would go on from the stroke before.
        paper?.finger = -1
        drawing.change()
        paper?.invalidate()
    }

    private fun colors() = choices(
        (COLORS + ScreenSettings.getRecentColors(context).toList()).distinct(), MakerSettings.DRAWING_COLOR, sizeDp = 26,
        nameOf = { context.getString(R.string.drawing_color, hexOf(it)) }
    ) { it }

    private fun widths() = choices(
        WIDTHS_DP, MakerSettings.DRAWING_WIDTH_DP, sizeDp = null,
        nameOf = { context.getString(R.string.drawing_width, WIDTHS_DP.indexOf(it) + 1) }
    ) { palette.barText }

    /** Round samples of [values], one of them picked; as large as they say with no [sizeDp]. */
    private fun choices(values: List<Int>, setting: IntSetting, sizeDp: Int?, nameOf: (Int) -> String, colorOf: (Int) -> Int) = context.row {
        fun showChoice() {
            for ((i, value) in values.withIndex()) getChildAt(i).showPicked(value == setting.get(context))
        }
        for (value in values) addView(FrameLayout(context).apply {
            contentDescription = nameOf(value)
            addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colorOf(value))
                    // Black on a black keyboard, or white on a light one, would not show.
                    if (sizeDp != null) setStroke(dp(1), withAlpha(palette.barText, 0x66))
                }
            }, FrameLayout.LayoutParams(dp(sizeDp ?: value), dp(sizeDp ?: value), Gravity.CENTER))
            onTap(host) {
                setting.set(context, value)
                showChoice()
            }
        }, LinearLayout.LayoutParams(dp(34), MATCH))
        showChoice()
    }

    @SuppressLint("ViewConstructor")
    private inner class Paper(context: Context) : View(context) {
        init {
            // Neither light nor dark, whatever the theme: both black and white ink show.
            background = context.roundedBox(if (Color.luminance(palette.background) > 0.5f) 0xFFB9BBC1.toInt() else 0xFF6B6D73.toInt(), 14)
            clipToOutline = true
            contentDescription = context.getString(R.string.drawing_paper)
        }

        /** The one that draws: another finger, or the palm, leaves no line. */
        var finger = -1

        override fun onDraw(canvas: Canvas) = drawing.draw(canvas, border)

        // Nothing to click: there is no drawing without a finger.
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isLocked) return false
                    finger = event.getPointerId(0)
                    drawing.start(event.x, event.y, MakerSettings.DRAWING_COLOR.get(context), dp(MakerSettings.DRAWING_WIDTH_DP.get(context)).toFloat())
                }
                MotionEvent.ACTION_MOVE -> {
                    val i = event.findPointerIndex(finger)
                    if (i == -1) return true
                    for (h in 0 until event.historySize) drawing.lineTo(event.getHistoricalX(i, h), event.getHistoricalY(i, h))
                    drawing.lineTo(event.getX(i), event.getY(i))
                }
                MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == finger) finger = -1
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finger = -1
            }
            invalidate()
            return true
        }
    }

    private companion object {
        const val BORDER_DP = 4
        val WIDTHS_DP = listOf(4, 8, 14, 22)
        val COLORS = listOf(
            0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFF44336.toInt(), 0xFFFF9800.toInt(), 0xFFFFEB3B.toInt(), 0xFF4CAF50.toInt(), 0xFF2196F3.toInt(),
            0xFF9C27B0.toInt(), 0xFFF06292.toInt(), 0xFF795548.toInt(), 0xFFFFCC99.toInt(), 0xFF00BCD4.toInt(), 0xFF3F51B5.toInt(), 0xFF9E9E9E.toInt()
        )
    }
}
