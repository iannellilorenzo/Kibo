package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import com.iannox.kibo.R
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.keyboard.GlideTrails
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_NORMAL
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.keyboard.KeyboardSizes
import com.iannox.kibo.keyboard.KeyboardView
import com.iannox.kibo.keyboard.SampleBuffer
import com.iannox.kibo.keyboard.ToolbarConfig
import com.iannox.kibo.keyboard.TrailPainter
import com.iannox.kibo.themes.KeyFont
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.ui.LookSample
import com.iannox.kibo.words.LanguageSettings

/**
 * A still sketch of the keyboard drawn from the saved settings, so Settings can show a style
 * change while a slider moves instead of the next time the keyboard opens. It mirrors the sizing
 * rules of [KeyboardView.renderLayout] but never touches the engine.
 */
class KeyboardPreviewView(context: Context) : View(context), LookSample {

    private class Tool(val icon: Drawable?, val label: String?)

    private var rows: List<List<PreviewKey>> = emptyList()
    private var rowHeights = FloatArray(0)

    // A short swipe over c-i-a-o, to show the trail.
    private val trailWord = "ciao"

    private lateinit var palette: KeyboardPalette
    private lateinit var font: KeyFont
    private var rowHeightDp = KeyboardSettings.KEY_HEIGHT_DP.default
    private var gapPx = 0f
    private var bottomPadPx = 0f
    private var labelScale = 1f
    // Empty while suggestions are off; the middle one is what the trail spells.
    private var suggestionWords: List<String> = emptyList()
    private var tools: List<Tool> = emptyList()
    private var toolbarShared = false
    private var toolbarMultiRow = false
    private var toolbarRows = 0
    private var sharedToggleIcon: Drawable? = null
    private var oneHandedFraction = 1f
    private var oneHandedRight = true
    /** What the rows above the keys take of the width: as much as the keys, or all of it. */
    private var stripsFraction = 1f
    private var sideIcons: List<Drawable> = emptyList()
    private var trailEnabled = true
    private val trail = TrailPainter(resources.displayMetrics.density)
    private val trailXs = SampleBuffer(64)
    private val trailYs = SampleBuffer(64)
    private val backgrounds = arrayOfNulls<Drawable>(3)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyRect = RectF()
    private val keyCenters = HashMap<Char, PointF>()
    // Where the last frame drew each letter and the toolbar (its rows, or the shared row's toggle).
    private val letterRects = HashMap<Char, RectF>()
    private val toolbarArea = RectF()

    /** Set by a host that lets the sketch be tapped: a letter key, or the toolbar. */
    var onLetterTap: ((Char) -> Unit)? = null
    var onToolbarTap: (() -> Unit)? = null

    /** The theme it shows: the keyboard's own of the moment, unless set. */
    var themeSlot: () -> ThemeSlot = { ThemeSlot.current(context) }
        set(value) {
            field = value
            refresh()
        }

    /** What is different in the theme it shows. */
    internal var dress: KeyboardPalette.() -> KeyboardPalette = { this }
        set(value) {
            field = value
            readPalette(themeSlot().pick(context))
            invalidate()
        }

    private fun readPalette(theme: ThemePick) {
        // The app context, like the keyboard's: Settings may be forced dark by its AMOLED option.
        palette = KeyboardPalette.resolve(context.applicationContext, theme).dress()
        background = palette.backdrop(context, background)
    }

    init {
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(16))
        }
        refresh()
    }

    fun refresh() {
        val theme = themeSlot().pick(context)
        readPalette(theme)
        font = KeyFonts.of(context, theme)
        hintPaint.typeface = font.text
        val config = resources.configuration
        val sizes = KeyboardSizes(config.screenWidthDp.toFloat(), config.screenHeightDp.toFloat(), splitAllowed = KeyboardSettings.SPLIT_LANDSCAPE.get(context))
        readSuggestions()
        // Like the keyboard, a split layout wins over one-handed mode.
        readOneHanded(sizes.isSplit)
        readToolbar(sizes)
        readKeys()
        trailEnabled = GlideSettings.GLIDE_TYPING_ENABLED.get(context) && GlideSettings.GLIDE_TRAIL_ENABLED.get(context)
        trail.setLook(GlideTrails.of(context, theme), theme, palette.keyEnterBg, GlideSettings.GLIDE_TRAIL_WIDTH_PCT.get(context))
        requestLayout()
        invalidate()
    }

    private fun readSuggestions() {
        val beside = SIDE_WORDS[LanguageSettings.getActiveLanguage(context)] ?: ("the" to "thanks")
        val isShown = SuggestionSettings.SUGGESTIONS_ENABLED.get(context)
        suggestionWords = if (isShown) listOf(beside.first, trailWord, beside.second) else emptyList()
    }

    private fun readToolbar(sizes: KeyboardSizes) {
        tools = if (KeyboardSettings.TOOLBAR_ENABLED.get(context)) {
            ToolbarConfig.visibleTools(context).map { tool ->
                val icon = tool.iconRes.takeIf { it != 0 }?.let(::tintedForBar)
                Tool(icon, tool.textLabel)
            }
        } else {
            emptyList()
        }
        toolbarShared = tools.isNotEmpty() && suggestionWords.isNotEmpty() && KeyboardSettings.TOOLBAR_SHARED_ROW.get(context)
        toolbarMultiRow = KeyboardSettings.TOOLBAR_MULTI_ROW.get(context)
        toolbarRows = when {
            tools.isEmpty() || toolbarShared -> 0
            // For the screen the keyboard spans, and not this card.
            toolbarMultiRow -> sizes.toolbarRows(tools.size, sizes.widthDp * stripsFraction)
            else -> 1
        }
        sharedToggleIcon = tintedForBar(R.drawable.ic_set_toolbar)
    }

    private fun tintedForBar(icon: Int) = context.getDrawable(icon)?.mutate()?.apply { setTint(palette.barText) }

    private fun readOneHanded(split: Boolean) {
        val isOn = !split && KeyboardSettings.ONE_HANDED.get(context)
        oneHandedFraction = if (isOn) KeyboardSettings.ONE_HANDED_WIDTH_PCT.get(context) / 100f else 1f
        oneHandedRight = KeyboardSettings.ONE_HANDED_RIGHT.get(context)
        stripsFraction = if (KeyboardSettings.ONE_HANDED_WHOLE.get(context)) oneHandedFraction else 1f
        sideIcons = listOfNotNull(
            context.getDrawable(if (oneHandedRight) R.drawable.ic_tb_left else R.drawable.ic_tb_right),
            context.getDrawable(R.drawable.ic_one_handed_exit)
        ).map { it.mutate().apply { setTint(palette.keyText) } }
    }

    private fun readKeys() {
        rows = PreviewKey.rows(context)
        letterRects.clear()
        rowHeightDp = KeyboardSettings.KEY_HEIGHT_DP.get(context)
        // Same bottom-up mapping as KeyboardView: index 0 is the space row.
        rowHeights = FloatArray(rows.size) { i ->
            dp(rowHeightDp) * KeyboardSettings.ROW_HEIGHT_PCT[rows.size - 1 - i].get(context) / 100f
        }
        gapPx = dp(palette.shape.gapDp)
        bottomPadPx = dp(KeyboardSettings.KEYBOARD_BOTTOM_PAD_DP.get(context))
        labelScale = KeyboardSettings.KEY_LABEL_SCALE_PCT.get(context) / 100f

        val radius = dp(palette.shape.radiusDp)
        val border = if (palette.shape.hasBorders) dp(1).toInt() else 0
        backgrounds[STYLE_NORMAL] = palette.buildKeyBackground(palette.keyBg, palette.keyPressed, radius, border)
        backgrounds[STYLE_ACTION] = palette.buildKeyBackground(palette.keyActionBg, palette.keyActionPressed, radius, border)
        backgrounds[STYLE_ENTER] = palette.buildKeyBackground(palette.keyEnterBg, palette.keyEnterPressed, radius, 0)
        // As those of a view, for the glass to find what it is over.
        backgrounds.forEach { it?.callback = this }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = dp(4) + stripsHeight() + rowHeights.sum() + dp(6) + bottomPadPx
        setMeasuredDimension(width, height.toInt())
    }

    // Drawn once at each change of a setting.
    @SuppressLint("DrawAllocation")
    override fun onDraw(canvas: Canvas) {
        val charTextPx = sp((rowHeightDp * 0.40f).coerceIn(15f, 23f) * labelScale)
        val actionTextPx = sp((rowHeightDp * 0.28f).coerceIn(11f, 16f) * labelScale)
        val inset = gapPx / 2f
        val fullWidth = width - 2 * dp(4)
        val usableWidth = fullWidth * oneHandedFraction
        val left = dp(4) + if (oneHandedRight) fullWidth - usableWidth else 0f
        keyCenters.clear()

        val stripsWidth = fullWidth * stripsFraction
        val keysTop = drawStrips(canvas, dp(4), dp(4) + if (oneHandedRight) fullWidth - stripsWidth else 0f, stripsWidth)
        var top = keysTop
        for ((rowIdx, row) in rows.withIndex()) {
            val rowHeight = rowHeights[rowIdx]
            val unit = usableWidth / row.sumOf { it.spec.weight.toDouble() }.toFloat()
            var x = left
            for (key in row) {
                val keyWidth = key.spec.weight * unit
                if (!key.spec.isSpacer) {
                    keyRect.set(x + inset, top + inset, x + keyWidth - inset, top + rowHeight - inset)
                    backgrounds[key.spec.style]?.apply {
                        setBounds(keyRect.left.toInt(), keyRect.top.toInt(), keyRect.right.toInt(), keyRect.bottom.toInt())
                        draw(canvas)
                    }
                    // The shadow takes some of the key.
                    keyRect.right -= dp(palette.look.depthRightDp)
                    keyRect.bottom -= dp(palette.look.depthBottomDp)
                    textPaint.textSize = if (key.label.length > 1) actionTextPx else charTextPx
                    textPaint.typeface = if (key.spec.style == STYLE_NORMAL) font.letters else font.labels
                    textPaint.color = if (key.spec.style == STYLE_ENTER) palette.keyEnterText else palette.keyText
                    val baseline = keyRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(key.label, keyRect.centerX(), baseline, textPaint)
                    if (key.hint != null) {
                        hintPaint.textSize = charTextPx * 0.5f
                        hintPaint.color = textPaint.color
                        hintPaint.alpha = 140
                        canvas.drawText(key.hint, keyRect.right - dp(5), keyRect.top + dp(5) - hintPaint.ascent(), hintPaint)
                    }
                    if (key.char != null) keyCenters[key.char] = PointF(keyRect.centerX(), keyRect.centerY())
                    if (key.char?.isLetter() == true) letterRects.getOrPut(key.char) { RectF() }.set(keyRect)
                }
                x += keyWidth
            }
            top += rowHeight
        }

        if (oneHandedFraction < 1f) {
            drawOneHandedControls(canvas, if (oneHandedRight) dp(4) else left + usableWidth, fullWidth - usableWidth, if (stripsFraction < 1f) dp(4) else keysTop)
        }
        if (trailEnabled) drawTrail(canvas)
    }

    private fun stripsHeight(): Float =
        (if (suggestionWords.isEmpty()) 0f else dp(KeyboardView.SUGGESTION_STRIP_DP)) + toolbarRows * dp(TOOLBAR_ROW_DP)

    /** The suggestions' strip, shared with the toolbar's toggle when set so, then the toolbar's rows, all [across] wide from [left]. */
    private fun drawStrips(canvas: Canvas, top: Float, left: Float, across: Float): Float {
        var y = top
        toolbarArea.setEmpty()
        if (suggestionWords.isNotEmpty()) {
            val h = dp(KeyboardView.SUGGESTION_STRIP_DP)
            var x = left
            if (toolbarShared) {
                drawCentered(canvas, sharedToggleIcon, null, x + dp(21), y + h / 2f)
                toolbarArea.set(x, y, x + dp(38), y + h)
                x += dp(38)
            }
            val cell = (left + across - x) / suggestionWords.size
            textPaint.textSize = sp(15f)
            textPaint.color = palette.barText
            dividerPaint.color = palette.barText
            dividerPaint.alpha = 40
            for ((i, word) in suggestionWords.withIndex()) {
                textPaint.typeface = if (i == 1) font.labels else font.letters
                val cx = x + cell * (i + 0.5f)
                canvas.drawText(word, cx, y + h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
                if (i > 0) canvas.drawRect(x + cell * i, y + h * 0.3f, x + cell * i + dp(1), y + h * 0.7f, dividerPaint)
            }
            y += h
        }
        if (toolbarRows > 0) palette.tray(dp(palette.shape.radiusDp))?.apply {
            callback = this@KeyboardPreviewView
            setBounds(left.toInt(), (y + dp(1)).toInt(), (left + across).toInt(), (y + toolbarRows * dp(TOOLBAR_ROW_DP) - dp(1)).toInt())
            draw(canvas)
        }
        for (r in 0 until toolbarRows) {
            val rowTools = tools.subList(r * tools.size / toolbarRows, (r + 1) * tools.size / toolbarRows)
            // The scrolling row is cut at the edge; wrapped rows, even a lone one, share the width.
            val slot = if (toolbarMultiRow) across / rowTools.size else dp(46)
            for ((i, tool) in rowTools.withIndex()) {
                val cx = left + slot * (i + 0.5f)
                if (cx > left + across) break
                drawCentered(canvas, tool.icon, tool.label, cx, y + dp(TOOLBAR_ROW_DP) / 2f)
            }
            y += dp(TOOLBAR_ROW_DP)
        }
        if (toolbarRows > 0) toolbarArea.set(left, y - toolbarRows * dp(TOOLBAR_ROW_DP), left + across, y)
        return y
    }

    // Taps only: a drag is the page's scroll, which the ScrollView takes with a cancel.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Not gated on isEnabled: a card lock disables only the previews already shown, and the
        // host checks the lock that actually guards what a tap changes.
        if (onLetterTap == null && onToolbarTap == null) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val x = event.x
            val y = event.y
            if (toolbarArea.contains(x, y)) {
                onToolbarTap?.invoke()
            } else {
                letterRects.entries.firstOrNull { it.value.contains(x, y) }?.let { onLetterTap?.invoke(it.key) }
            }
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun drawCentered(canvas: Canvas, icon: Drawable?, label: String?, cx: Float, cy: Float) {
        if (icon != null) {
            val half = dp(10)
            icon.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            icon.draw(canvas)
        } else if (label != null) {
            textPaint.textSize = sp(12f)
            textPaint.typeface = font.labels
            textPaint.color = palette.barText
            canvas.drawText(label, cx, cy - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
        }
    }

    /** The switch-side and full-width buttons, centered in the strip the keys leave free. */
    private fun drawOneHandedControls(canvas: Canvas, x: Float, stripWidth: Float, keysTop: Float) {
        val size = dp(36)
        val gap = dp(12)
        val cx = x + stripWidth / 2f
        var top = (keysTop + height - bottomPadPx - sideIcons.size * size - (sideIcons.size - 1) * gap) / 2f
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

    private fun drawTrail(canvas: Canvas) {
        trailXs.clear()
        trailYs.clear()
        val points = trailWord.mapNotNull { keyCenters[it] }
        for ((from, to) in points.zipWithNext()) for (i in 0 until TRAIL_STEPS) {
            trailXs.add(from.x + (to.x - from.x) * i / TRAIL_STEPS)
            trailYs.add(from.y + (to.y - from.y) * i / TRAIL_STEPS)
        }
        points.lastOrNull()?.let {
            trailXs.add(it.x)
            trailYs.add(it.y)
        }
        trail.draw(canvas, trailXs, trailYs, from = 0, strength = 1f)
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private companion object {
        const val TRAIL_STEPS = 10
        // KeyboardView's portrait toolbar row.
        const val TOOLBAR_ROW_DP = 34

        // Common words either side of the trail's "ciao", in the active language.
        val SIDE_WORDS = mapOf(
            "IT" to ("come" to "grazie"),
            "EN" to ("the" to "thanks"),
            "ES" to ("que" to "gracias"),
            "DE" to ("die" to "danke"),
            "FR" to ("le" to "merci")
        )
    }
}
