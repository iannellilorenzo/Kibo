package com.iannox.kibo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A full color picker: saturation and brightness on a square, hue on a bar under it, the color
 * before and after side by side, and a hex field that follows the picker and drives it.
 * Opaque colors only, as every color it edits is drawn over the keyboard.
 */
class ColorPickerView(context: Context, initial: Int, recent: IntArray = IntArray(0)) : LinearLayout(context) {

    var color: Int = initial or OPAQUE
        private set

    // Kept apart from [color] so dragging to black or white does not lose the hue under the thumb.
    private val hsv = FloatArray(3).also { Color.colorToHSV(color, it) }
    private val density = resources.displayMetrics.density
    private val ink = context.uiColor(R.color.key_text)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val satVal = SatValSquare()
    private val hueBar = HueBar()
    private val after = View(context)
    private val hex = EditText(context)
    private var typing = false
    private val recentDots = ArrayList<Pair<View, Int>>()

    init {
        orientation = VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(satVal, LayoutParams(LayoutParams.MATCH_PARENT, dp(190)))
        addView(hueBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(12) })

        val before = View(context).apply {
            background = swatch(initial or OPAQUE, left = true)
            contentDescription = context.getString(R.string.previous_color)
            setOnClickListener { setColor(initial or OPAQUE) }
        }
        val compare = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(before, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(after, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        hex.apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(7))
            typeface = android.graphics.Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ink)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(context.uiColor(R.color.key_action_bg))
            }
            setPadding(dp(12), 0, dp(12), 0)
            contentDescription = context.getString(R.string.hex_color)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (typing) return
                    val digits = s?.toString()?.trim()?.removePrefix("#").orEmpty()
                    if (digits.length != 6) return
                    val rgb = digits.toIntOrNull(16) ?: return
                    typing = true
                    setColor(rgb or OPAQUE)
                    typing = false
                }
            })
        }
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(compare, LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(12) })
            addView(hex, LayoutParams(dp(112), dp(44)))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        if (recent.isNotEmpty()) addRecentRow(recent)
        render()
    }

    /** Colors picked before, so one can be reused for another part of the keyboard in one tap. */
    private fun addRecentRow(recent: IntArray) {
        addView(TextView(context).apply {
            text = context.getString(R.string.recent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(ink)
            alpha = 0.7f
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        for (c in recent) {
            val opaque = c or OPAQUE
            val dot = View(context).apply {
                contentDescription = context.getString(R.string.recent_color, hexOf(c))
                setOnClickListener { setColor(opaque) }
            }
            recentDots += dot to opaque
            row.addView(dot, LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(10) })
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    private fun setColor(value: Int) {
        Color.colorToHSV(value, hsv)
        render()
    }

    private fun render() {
        color = Color.HSVToColor(hsv)
        after.background = swatch(color, left = false)
        after.contentDescription = context.getString(R.string.new_color, hexOf(color))
        if (!typing) {
            typing = true
            hex.setText(hexOf(color))
            hex.setSelection(hex.text.length)
            typing = false
        }
        for ((dot, c) in recentDots) {
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                if (c == this@ColorPickerView.color) setStroke(dp(3), ink) else setStroke(dp(1), (ink and 0x00FFFFFF) or (0x33 shl 24))
            }
        }
        satVal.invalidate()
        hueBar.invalidate()
    }

    private fun hexOf(c: Int) = String.format("#%06X", 0xFFFFFF and c)

    private fun swatch(fill: Int, left: Boolean) = GradientDrawable().apply {
        val r = dp(14).toFloat()
        cornerRadii = if (left) floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r) else floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
        setColor(fill)
        setStroke(dp(1), (ink and 0x00FFFFFF) or (0x33 shl 24))
    }


    private fun drawThumb(canvas: Canvas, x: Float, y: Float, fill: Int) {
        thumbPaint.style = Paint.Style.FILL
        thumbPaint.color = fill
        canvas.drawCircle(x, y, 10 * density, thumbPaint)
        thumbPaint.style = Paint.Style.STROKE
        thumbPaint.strokeWidth = 3 * density
        thumbPaint.color = Color.WHITE
        canvas.drawCircle(x, y, 10 * density, thumbPaint)
        thumbPaint.strokeWidth = 1 * density
        thumbPaint.color = 0x66000000
        canvas.drawCircle(x, y, 11.5f * density, thumbPaint)
    }

    /** Thumbs sit inside the drawn area, so a pick at an edge stays visible and reachable. */
    private abstract inner class Track : View(context) {
        protected val inset = 11.5f * density
        protected val area = RectF()
        protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        protected val radius = 14 * density

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            area.set(inset, inset, w - inset, h - inset)
        }

        protected fun fx(x: Float) = ((x - area.left) / area.width()).coerceIn(0f, 1f)
        protected fun fy(y: Float) = ((y - area.top) / area.height()).coerceIn(0f, 1f)

        abstract fun pick(x: Float, y: Float)

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> parent.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_MOVE -> {}
                MotionEvent.ACTION_UP -> {
                    hex.clearFocus()
                    performClick()
                }
                else -> return true
            }
            pick(event.x, event.y)
            render()
            return true
        }

        override fun performClick(): Boolean = super.performClick()
    }

    private inner class SatValSquare : Track() {
        private var shadedHue = -1f
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            contentDescription = context.getString(R.string.saturation_and_brightness)
        }

        override fun pick(x: Float, y: Float) {
            hsv[1] = fx(x)
            hsv[2] = 1f - fy(y)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            shadedHue = -1f
            shade.shader = LinearGradient(0f, area.top, 0f, area.bottom, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            if (area.isEmpty) return
            if (shadedHue != hsv[0]) {
                shadedHue = hsv[0]
                val pure = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
                paint.shader = LinearGradient(area.left, 0f, area.right, 0f, Color.WHITE, pure, Shader.TileMode.CLAMP)
            }
            canvas.drawRoundRect(area, radius, radius, paint)
            canvas.drawRoundRect(area, radius, radius, shade)
            drawThumb(canvas, area.left + hsv[1] * area.width(), area.top + (1f - hsv[2]) * area.height(), color)
        }
    }

    private inner class HueBar : Track() {
        private val bar = RectF()

        init {
            contentDescription = context.getString(R.string.hue)
        }

        override fun pick(x: Float, y: Float) {
            hsv[0] = fx(x) * 360f
            // Picking a hue on a grey would change nothing visible: give it color to show.
            if (hsv[1] < 0.05f) hsv[1] = 1f
            if (hsv[2] < 0.05f) hsv[2] = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val hues = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
            paint.shader = LinearGradient(area.left, 0f, area.right, 0f, hues, null, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            if (area.isEmpty) return
            val cy = area.centerY()
            bar.set(area.left, cy - 8 * density, area.right, cy + 8 * density)
            canvas.drawRoundRect(bar, 8 * density, 8 * density, paint)
            drawThumb(canvas, area.left + hsv[0] / 360f * area.width(), cy, Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f)))
        }
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
    }
}
