package com.iannox.kibo.keyboard

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_NORMAL
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.themes.KeyFont
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.words.LanguageSettings

/** Draws each [KeySpec] in the user's colours, shape and sizes, and says its name to screen readers. */
internal class KeyViews(
    private val context: Context,
    private val font: () -> KeyFont,
    private val palette: () -> KeyboardPalette,
    private val cornerChar: (code: Int, lang: String, upper: Boolean) -> Char?
) {
    var cornerRadiusPx = 0f
        private set
    private var borderPx = 0
    private var marginPx = 0
    private var labelScale = 1f
    private var hintsEnabled = false
    private var animationsEnabled = true
    private var bounce = 0f

    /** [bounce] is how much of [KeyEffects.BOUNCE] the keys have, from 0 to 1. */
    fun reloadPreferences(bounce: Float) {
        this.bounce = bounce
        cornerRadiusPx = context.dp(KeyboardSettings.KEY_CORNER_RADIUS_DP.get(context)).toFloat()
        borderPx = if (KeyboardSettings.KEY_BORDERS.get(context)) context.dp(1) else 0
        // Each key takes half the gap on every side, so neighbours end up the whole gap apart.
        marginPx = context.dp(KeyboardSettings.KEY_GAP_DP.get(context)) / 2
        labelScale = KeyboardSettings.KEY_LABEL_SCALE_PCT.get(context) / 100f
        hintsEnabled = KeyboardSettings.KEY_HINTS.get(context)
        animationsEnabled = KeyboardSettings.ANIMATIONS.get(context)
    }

    fun background(style: Int): Drawable {
        val colors = palette()
        return when (style) {
            STYLE_ENTER -> colors.buildKeyBackground(colors.keyEnterBg, colors.keyEnterPressed, cornerRadiusPx, 0)
            STYLE_ACTION -> colors.buildKeyBackground(colors.keyActionBg, colors.keyActionPressed, cornerRadiusPx, borderPx)
            else -> colors.buildKeyBackground(colors.keyBg, colors.keyPressed, cornerRadiusPx, borderPx)
        }
    }

    /** [heightDp] is the height of an unscaled row, which the text follows. */
    fun build(spec: KeySpec, heightDp: Int, layoutMode: Int, shiftState: Int, lang: String): View {
        val upper = shiftState > KrustBridge.SHIFT_OFF
        val style = if (spec.code == KrustBridge.KEY_SHIFT && upper) STYLE_ENTER else spec.style
        val view = if (spec.iconRes != 0) iconKey(spec.iconRes, textColor(style)) else labelKey(spec, style, heightDp, layoutMode, lang, upper)
        view.background = background(style)
        palette().look.center(view)
        view.layoutParams = LinearLayout.LayoutParams(0, MATCH, spec.weight).apply {
            setMargins(marginPx, marginPx, marginPx, marginPx)
        }
        view.contentDescription = nameOf(spec.code)?.let(context::getString)
        if (spec.code == KrustBridge.KEY_SHIFT) view.stateDescription = shiftName(shiftState)
        if (spec.code == ' '.code && Incognito.isOn(context)) view.stateDescription = context.getString(R.string.incognito)
        view.stateListAnimator = when {
            bounce > 0f -> bounceAnimator()
            animationsEnabled -> pressAnimator()
            else -> null
        }
        return view
    }

    private fun iconKey(icon: Int, color: Int) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.CENTER
    }

    private fun labelKey(spec: KeySpec, style: Int, heightDp: Int, layoutMode: Int, lang: String, upper: Boolean): View {
        val namesLanguage = spec.code == ' '.code && layoutMode == KrustBridge.LAYOUT_LETTERS
        val isWord = spec.label.length > 1
        val textSp = when {
            namesLanguage -> 12.5f
            isWord -> (heightDp * 0.28f).coerceIn(11f, 16f) * labelScale
            else -> (heightDp * 0.40f).coerceIn(15f, 23f) * labelScale
        }
        return KeyLabelView(context).apply {
            cornerHint = hint(spec.code, lang, upper)
            hintPaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp * 0.5f, resources.displayMetrics)
            hintPaint.typeface = font().text
            hintInset = dp(5).toFloat()
            shadowPx = dp(palette().look.depthRightDp)
            text = if (namesLanguage) spaceLabel() else spec.label
            gravity = Gravity.CENTER
            isAllCaps = false
            if (isWord && !namesLanguage) {
                maxLines = 1
                setFittingTextSize(textSp)
            } else {
                textSize = textSp
            }
            typeface = if (style != STYLE_NORMAL || namesLanguage) font().labels else font().letters
            // Fonts for code join signs side by side into one.
            if (isWord) fontFeatureSettings = "'liga' 0, 'calt' 0"
            val color = textColor(style)
            val fadesColor = namesLanguage && !palette().fadesSpace
            setTextColor(if (fadesColor) withAlpha(color, 0xA6) else color)
            if (namesLanguage && !fadesColor) alpha = 0.65f
        }
    }

    // The toolbar may be hidden or scrolled away: the space bar tells that incognito is still on.
    private fun spaceLabel() = KeyboardLayouts.spaceLabel(
        LanguageSettings.getWritingLanguages(context),
        incognito = if (Incognito.isOn(context)) context.getString(R.string.incognito) else null
    )

    /** Redraws what Shift changes on a key: the case of a letter, or the look of Shift itself. */
    fun updateShift(view: View, spec: KeySpec, shiftState: Int, lang: String) {
        val upper = shiftState > KrustBridge.SHIFT_OFF
        if (spec.code == KrustBridge.KEY_SHIFT && view is ImageView) {
            val style = if (upper) STYLE_ENTER else STYLE_ACTION
            view.setImageResource(KeyRows.shiftIcon(shiftState))
            view.stateDescription = shiftName(shiftState)
            view.imageTintList = ColorStateList.valueOf(textColor(style))
            view.background = background(style)
        } else if (spec.code > 0 && view is KeyLabelView) {
            val ch = spec.code.toChar()
            if (!ch.isLetter()) return
            val label = (if (upper) ch.uppercaseChar() else ch).toString()
            if (view.text != label) {
                view.text = label
                view.cornerHint = hint(spec.code, lang, upper)
            }
        }
    }

    private fun textColor(style: Int) = palette().run { if (style == STYLE_ENTER) keyEnterText else keyText }

    private fun hint(code: Int, lang: String, upper: Boolean): String? =
        if (hintsEnabled) cornerChar(code, lang, upper)?.toString() else null

    /** The spoken name of a key whose label does not say it; null where it does. */
    private fun nameOf(code: Int): Int? = when (code) {
        KrustBridge.KEY_SHIFT -> R.string.shift
        KrustBridge.KEY_BACKSPACE -> R.string.delete
        KrustBridge.KEY_TO_SYMBOLS -> R.string.symbols
        KrustBridge.KEY_TO_SYMBOLS_ALT -> R.string.more_symbols
        KrustBridge.KEY_TO_LETTERS, KeySpec.KEY_EXIT_NUMPAD_OVERRIDE -> R.string.letters
        KrustBridge.KEY_ENTER -> when (KrustBridge.getImeAction()) {
            EditorInfo.IME_ACTION_SEARCH -> R.string.enter_search
            EditorInfo.IME_ACTION_SEND -> R.string.enter_send
            EditorInfo.IME_ACTION_GO -> R.string.enter_go
            EditorInfo.IME_ACTION_NEXT -> R.string.enter_next
            EditorInfo.IME_ACTION_DONE -> R.string.done
            else -> R.string.enter
        }
        KeySpec.KEY_EMOJI -> R.string.emoji
        ' '.code -> R.string.space
        else -> null
    }

    private fun shiftName(shiftState: Int): String = context.getString(
        when (shiftState) {
            KrustBridge.SHIFT_CAPS -> R.string.shift_locked
            KrustBridge.SHIFT_OFF -> R.string.shift_off
            else -> R.string.shift_on
        }
    )

    // Keys sink a little while held, a press cue that stays visible around the thumb covering the key.
    // Hitboxes come from layout bounds, not transforms, so the scale never moves them.
    private fun pressAnimator() = StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), scaleTo(0.94f, 40L))
        addState(IntArray(0), scaleTo(1f, 120L))
    }

    private fun bounceAnimator() = StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), scaleTo(1 - 0.25f * bounce, 50L))
        addState(IntArray(0), scaleTo(1f, 380L).apply { interpolator = OvershootInterpolator(2 + 4 * bounce) })
    }

    private fun scaleTo(scale: Float, durationMs: Long) = ObjectAnimator.ofPropertyValuesHolder(
        null as Any?,
        PropertyValuesHolder.ofFloat(View.SCALE_X, scale),
        PropertyValuesHolder.ofFloat(View.SCALE_Y, scale)
    ).setDuration(durationMs)

    /** A key label with an optional corner hint: the first character its long-press offers. */
    private class KeyLabelView(context: Context) : TextView(context) {
        val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
        var hintInset = 0f
        /** What the shadow takes on the side of the hint. */
        var shadowPx = 0
        // Not named `hint`: that would shadow TextView's empty-text hint.
        var cornerHint: String? = null
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val h = cornerHint ?: return
            hintPaint.color = currentTextColor
            hintPaint.alpha = 140
            canvas.drawText(h, width - hintInset - shadowPx, hintInset - hintPaint.ascent(), hintPaint)
        }
    }
}
