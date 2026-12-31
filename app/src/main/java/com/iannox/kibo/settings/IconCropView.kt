package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.view.MotionEvent
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.ui.PinchDrag
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withAlpha

/** A picture behind the shape this phone gives its icons: a finger moves it, two make it larger. */
@SuppressLint("ViewConstructor")
internal class IconCropView(context: Context, val picture: Bitmap, crop: IconCrop, back: Int) : View(context) {
    var crop = crop
        set(value) {
            field = value
            invalidate()
        }

    /** What fills the icon where the picture does not. */
    var back = back
        set(value) {
            field = value
            invalidate()
        }

    private val shade = Paint()
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2).toFloat()
    }
    private val shape = Path()
    private val around = Path()
    private var side = 1f

    private val fingers = PinchDrag { dx, dy, factor, focusX, focusY ->
        this.crop = this.crop.changed(dx / side, dy / side, factor, (focusX - width / 2f) / side, (focusY - height / 2f) / side)
    }

    /** Again after a change of theme, which puts this same view on a new screen. */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        shade.color = withAlpha(context.uiColor(R.color.kb_background), 0xBF)
        outline.color = context.uiColor(R.color.key_enter_bg)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        side = (minOf(w, h) - 2f * context.dp(EDGE_DP)).coerceAtLeast(1f)
        val icon = AdaptiveIconDrawable(null, null).apply { setBounds(0, 0, side.toInt(), side.toInt()) }
        shape.set(icon.iconMask)
        shape.offset((w - side) / 2, (h - side) / 2)
        around.reset()
        around.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        around.op(shape, Path.Op.DIFFERENCE)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(back)
        crop.draw(canvas, picture, side)
        canvas.drawPath(around, shade)
        canvas.drawPath(shape, outline)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        fingers.onTouch(event)
        return true
    }

    private companion object {
        const val EDGE_DP = 32
    }
}
