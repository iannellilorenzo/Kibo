package com.iannox.kibo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View

/**
 * A still sketch of the keyboard drawn from the saved settings, so Settings can show a style
 * change while a slider moves instead of the next time the keyboard opens. It mirrors the sizing
 * rules of [KeyboardView.renderLayout] but never touches the engine.
 */
class KeyboardPreviewView(context: Context) : View(context) {

    private class Key(val label: String, val weight: Float, val style: Int, val hint: String? = null)

    private var rows: List<List<Key>> = emptyList()
    private var rowHeights = FloatArray(0)

    // A short swipe over c-i-a-o, to show the trail width and color.
    private val trailWord = "ciao"

    private lateinit var palette: KeyboardPalette
    private var rowHeightDp = KiboPrefs.DEFAULT_KEY_HEIGHT_DP
    private var gapPx = 0f
    private var bottomPadPx = 0f
    private var labelScale = 1f
    private var hintsEnabled = false
    private var oneHandedFraction = 1f
    private var oneHandedRight = true
    private var sideIcons: List<Drawable> = emptyList()
    private var trailEnabled = true
    private var trailScale = 1f
    private var trailSmooth = false
    private var trailColor = 0
    private val backgrounds = arrayOfNulls<Drawable>(3)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyRect = RectF()
    // Same faces as KeyboardView: Google Sans Text where the system has it.
    private val letterTypeface = Typeface.create(Typeface.create("google-sans-text", Typeface.NORMAL), 500, false)
    private val labelTypeface = Typeface.create(letterTypeface, 600, false)
    private val keyCenters = HashMap<Char, Pair<Float, Float>>()

    init {
        refresh()
    }

    fun refresh() {
        val themeMode = KiboPrefs.getThemeMode(context)
        // The app context, like the keyboard's: Settings may be forced dark by its AMOLED option.
        palette = KeyboardPalette.resolve(context.applicationContext, themeMode)
        rowHeightDp = KiboPrefs.getKeyHeightDp(context)
        hintsEnabled = KiboPrefs.isKeyHintsEnabled(context)
        // Like the keyboard, a landscape split layout wins over one-handed mode.
        val config = resources.configuration
        val split = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            KiboPrefs.isSplitLandscapeEnabled(context) && config.screenWidthDp >= 560
        oneHandedFraction = if (!split && KiboPrefs.isOneHandedEnabled(context)) {
            KiboPrefs.ONE_HANDED_WIDTH_PCT.get(context) / 100f
        } else {
            1f
        }
        oneHandedRight = KiboPrefs.isOneHandedRight(context)
        sideIcons = listOfNotNull(
            context.getDrawable(if (oneHandedRight) R.drawable.ic_tb_left else R.drawable.ic_tb_right),
            context.getDrawable(R.drawable.ic_one_handed_exit)
        ).onEach { it.setTint(palette.keyText) }
        rows = buildRows()
        // Same bottom-up mapping as KeyboardView: index 0 is the space row.
        rowHeights = FloatArray(rows.size) { i ->
            dp(rowHeightDp) * KiboPrefs.ROW_HEIGHT_PCT[rows.size - 1 - i].get(context) / 100f
        }
        gapPx = dp(KiboPrefs.KEY_GAP_DP.get(context))
        bottomPadPx = dp(KiboPrefs.KEYBOARD_BOTTOM_PAD_DP.get(context))
        labelScale = KiboPrefs.KEY_LABEL_SCALE_PCT.get(context) / 100f
        trailEnabled = KiboPrefs.isGlideTypingEnabled(context) && KiboPrefs.isGlideTrailEnabled(context)
        trailScale = KiboPrefs.GLIDE_TRAIL_WIDTH_PCT.get(context) / 100f
        trailSmooth = KiboPrefs.getGlideTrailStyle(context) == KiboPrefs.GLIDE_TRAIL_STYLE_SMOOTH
        trailColor = if (themeMode == KiboPrefs.THEME_DYNAMIC) palette.keyEnterBg else KiboPrefs.getGlideTrailColor(context)

        val radius = dp(KiboPrefs.KEY_CORNER_RADIUS_DP.get(context))
        val border = if (KiboPrefs.isKeyBordersEnabled(context)) dp(1).toInt() else 0
        backgrounds[STYLE_NORMAL] = palette.buildKeyBackground(palette.keyBg, palette.keyPressed, radius, border)
        backgrounds[STYLE_ACTION] = palette.buildKeyBackground(palette.keyActionBg, palette.keyActionPressed, radius, border)
        backgrounds[STYLE_ENTER] = palette.buildKeyBackground(palette.keyEnterBg, palette.keyEnterPressed, radius, 0)
        requestLayout()
        invalidate()
    }

    private fun buildRows(): List<List<Key>> {
        val lang = KiboPrefs.getActiveLanguage(context)
        val (top, middle, lower) = KiboPrefs.getLetterRows(context, lang)
        // Same proportions as KeyboardView.buildRows.
        val width = maxOf(top.length, middle.length)
        val action = ((width - lower.length) / 2f).coerceAtLeast(1f)
        fun padded(row: String): List<Key> {
            val edge = if (row.length < width) listOf(Key("", (width - row.length) / 2f, STYLE_SPACER)) else emptyList()
            return edge + keys(row, lang, top) + edge
        }
        return buildList {
            if (KiboPrefs.isNumberRowEnabled(context)) add(keys("1234567890", lang, top))
            add(padded(top))
            add(padded(middle))
            add(listOf(Key("⇧", action, STYLE_ACTION)) + keys(lower, lang, top) + Key("⌫", action, STYLE_ACTION))
            val emojiKey = KiboPrefs.getEmojiKeyPlacement(context) == KiboPrefs.EMOJI_KEY_OWN
            add(listOfNotNull(
                Key("?123", 1.5f, STYLE_ACTION),
                if (emojiKey) Key("☺", 1f, STYLE_ACTION) else null,
                Key(",", 1f, STYLE_NORMAL),
                Key(KeyboardLayouts.spaceLabel(lang), if (emojiKey) 4f else 5f, STYLE_NORMAL),
                Key(".", 1f, STYLE_NORMAL),
                Key("⏎", 1.5f, STYLE_ENTER)
            ))
        }
    }

    private fun keys(chars: String, lang: String, topRow: String) = chars.map {
        val hint = if (hintsEnabled) KeyboardLayouts.letterHint(it.code, lang, false, topRow)?.toString() else null
        Key(it.toString(), 1f, STYLE_NORMAL, hint)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = dp(4) + rowHeights.sum() + dp(6) + bottomPadPx
        setMeasuredDimension(width, height.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        backgroundPaint.color = palette.background
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(16), dp(16), backgroundPaint)

        val charTextPx = sp((rowHeightDp * 0.40f).coerceIn(15f, 23f) * labelScale)
        val actionTextPx = sp((rowHeightDp * 0.28f).coerceIn(11f, 16f) * labelScale)
        val inset = gapPx / 2f
        val fullWidth = width - 2 * dp(4)
        val usableWidth = fullWidth * oneHandedFraction
        val left = dp(4) + if (oneHandedRight) fullWidth - usableWidth else 0f
        keyCenters.clear()

        var top = dp(4)
        for ((rowIdx, row) in rows.withIndex()) {
            val rowHeight = rowHeights[rowIdx]
            val unit = usableWidth / row.sumOf { it.weight.toDouble() }.toFloat()
            var x = left
            for (key in row) {
                val keyWidth = key.weight * unit
                if (key.style != STYLE_SPACER) {
                    keyRect.set(x + inset, top + inset, x + keyWidth - inset, top + rowHeight - inset)
                    backgrounds[key.style]?.apply {
                        setBounds(keyRect.left.toInt(), keyRect.top.toInt(), keyRect.right.toInt(), keyRect.bottom.toInt())
                        draw(canvas)
                    }
                    val isChar = key.label.length == 1 && key.label[0].isLetterOrDigit()
                    textPaint.textSize = if (key.label.length > 1) actionTextPx else charTextPx
                    textPaint.typeface = if (key.style == STYLE_NORMAL) letterTypeface else labelTypeface
                    textPaint.color = if (key.style == STYLE_ENTER) palette.keyEnterText else palette.keyText
                    val baseline = keyRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(key.label, keyRect.centerX(), baseline, textPaint)
                    if (key.hint != null) {
                        hintPaint.textSize = charTextPx * 0.5f
                        hintPaint.color = textPaint.color
                        hintPaint.alpha = 140
                        canvas.drawText(key.hint, keyRect.right - dp(5), keyRect.top + dp(5) - hintPaint.ascent(), hintPaint)
                    }
                    if (isChar) keyCenters[key.label[0]] = keyRect.centerX() to keyRect.centerY()
                }
                x += keyWidth
            }
            top += rowHeight
        }

        if (oneHandedFraction < 1f) {
            drawOneHandedControls(canvas, if (oneHandedRight) dp(4) else left + usableWidth, fullWidth - usableWidth)
        }
        if (trailEnabled) drawTrail(canvas)
    }

    /** The switch-side and full-width buttons, centered in the strip the keys leave free. */
    private fun drawOneHandedControls(canvas: Canvas, x: Float, stripWidth: Float) {
        val size = dp(36)
        val gap = dp(12)
        val cx = x + stripWidth / 2f
        var top = (height - bottomPadPx - sideIcons.size * size - (sideIcons.size - 1) * gap) / 2f
        for (icon in sideIcons) {
            backgrounds[STYLE_ACTION]?.apply {
                setBounds((cx - size / 2f).toInt(), top.toInt(), (cx + size / 2f).toInt(), (top + size).toInt())
                draw(canvas)
            }
            val iw = icon.intrinsicWidth
            val ih = icon.intrinsicHeight
            val il = (cx - iw / 2f).toInt()
            val iconTop = (top + (size - ih) / 2f).toInt()
            icon.setBounds(il, iconTop, il + iw, iconTop + ih)
            icon.draw(canvas)
            top += size + gap
        }
    }

    /** Same two styles as the keyboard: even width, or tapered from thin to full at the finger. */
    private fun drawTrail(canvas: Canvas) {
        val points = trailWord.mapNotNull { keyCenters[it] }
        if (points.size < 2) return
        val steps = 10
        val total = (points.size - 1) * steps
        val maxStroke = dp(7) * trailScale
        val minStroke = dp(1) * trailScale
        val rgb = trailColor and 0x00FFFFFF
        var prev = points[0]
        for (i in 1..total) {
            val seg = minOf((i - 1) / steps, points.size - 2)
            val t = (i - seg * steps) / steps.toFloat()
            val (ax, ay) = points[seg]
            val (bx, by) = points[seg + 1]
            val next = ax + (bx - ax) * t to ay + (by - ay) * t
            val progress = if (trailSmooth) 1f else i / total.toFloat()
            trailPaint.strokeWidth = if (trailSmooth) dp(4.5f) * trailScale else minStroke + (maxStroke - minStroke) * progress
            trailPaint.color = rgb or ((35 + 175 * progress * progress).toInt().coerceIn(0, 255) shl 24)
            canvas.drawLine(prev.first, prev.second, next.first, next.second, trailPaint)
            prev = next
        }
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private companion object {
        const val STYLE_NORMAL = 0
        const val STYLE_ACTION = 1
        const val STYLE_ENTER = 2
        const val STYLE_SPACER = -1
    }
}
