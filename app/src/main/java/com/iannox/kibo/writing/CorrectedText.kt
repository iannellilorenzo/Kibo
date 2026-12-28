package com.iannox.kibo.writing

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.SuggestionSpan
import android.text.style.UpdateAppearance
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.ThemePick

private class ColoredUnderlineSpan(private val color: Int, private val thicknessPx: Float) : CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) {
        tp.underlineColor = color
        tp.underlineThickness = thicknessPx
    }
}

/** [replacement] as it is written in place of [original]: underlined in the accent color, with the word typed to go back to. */
internal fun correctedText(context: Context, replacement: String, original: String): CharSequence {
    val theme = ThemePick.current(context)
    val accentColor = if (theme.setsAccent) {
        KeyboardPalette.resolve(context, theme).keyEnterBg
    } else {
        SuggestionSettings.SUGGESTION_ACCENT_COLOR.get(context)
    }
    val spans = listOf(
        SuggestionSpan(context, arrayOf(original), SuggestionSpan.FLAG_AUTO_CORRECTION),
        ColoredUnderlineSpan(accentColor, context.resources.displayMetrics.density * 2f)
    )
    return SpannableString(replacement).apply {
        for (span in spans) setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
