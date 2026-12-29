package com.iannox.kibo.bar

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.wrapped

/** What the parts of the suggestion bar are built from, for them to look and answer alike. */
internal class BarPieces(val context: Context, val host: SuggestionBarHost) {
    val palette get() = host.palette

    val removalColor get() = removalColorOn(palette.background)
    val onRemovalColor get() = Color.parseColor(if (isLight(palette.background)) "#FFFFFF" else "#601410")

    fun onTap(view: TextView, action: () -> Unit) = view.setOnClickListener {
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        action()
    }

    /** Shows the start of [fullText]; [description] is a string that takes it. */
    fun chip(fullText: String, description: Int, icon: Int, onPick: () -> Unit) = TextView(context).apply {
        // Only its start fits, and a copied book must not be laid out to show it.
        val shown = startOf(fullText)
        text = shown
        contentDescription = context.getString(description, shown)
        setFittingTextSize(PRIMARY_SP)
        typeface = host.keyFont
        setTextColor(palette.keyText)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = context.dp(260)
        setPadding(context.dp(12), 0, context.dp(12), 0)
        compoundDrawablePadding = context.dp(8)
        setLeadingIcon(this, icon, host.accentColor)
        background = context.roundedBox(palette.keyBg, 16)
        layoutParams = wrapped(context.dp(InlineAutofill.CHIP_HEIGHT_DP))
        onTap(this, onPick)
    }

    /** A button for the selected text. */
    fun selectionButton(shown: CharSequence, name: Int, onPick: () -> Unit) =
        context.textView("", PRIMARY_SP, Typeface.DEFAULT, palette.keyText) {
            text = shown
            setFittingTextSize(PRIMARY_SP)
            contentDescription = context.getString(name)
            gravity = Gravity.CENTER
            background = context.roundedBox(palette.keyBg, 16)
            layoutParams = LinearLayout.LayoutParams(context.dp(56), context.dp(InlineAutofill.CHIP_HEIGHT_DP))
            onTap(this, onPick)
        }

    /** As wide as its [label], with a [dot] before it if there is one. */
    fun textButton(label: String, dot: Drawable? = null, onPick: () -> Unit) =
        context.textView(label, PRIMARY_SP, host.keyFont, palette.keyText) {
            setFittingTextSize(PRIMARY_SP)
            gravity = Gravity.CENTER
            minWidth = context.dp(56)
            setPadding(context.dp(12), 0, context.dp(12), 0)
            background = context.roundedBox(palette.keyBg, 16)
            layoutParams = wrapped(context.dp(InlineAutofill.CHIP_HEIGHT_DP))
            if (dot != null) {
                setCompoundDrawablesRelative(dot.apply { setBounds(0, 0, context.dp(10), context.dp(10)) }, null, null, null)
                compoundDrawablePadding = context.dp(6)
            }
            onTap(this, onPick)
        }

    /** The ✕ at the end of a pill. */
    fun closeButton(sizeSp: Float, startDp: Int, onClose: () -> Unit) = TextView(context).apply {
        text = "✕"
        setFittingTextSize(sizeSp)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        contentDescription = context.getString(R.string.dismiss)
        setPadding(context.dp(startDp), 0, context.dp(10), 0)
        layoutParams = wrapped(MATCH)
        onTap(this, onClose)
    }

    /** The [icon] of a pill, before its text; 0 for none. */
    fun setLeadingIcon(view: TextView, icon: Int, color: Int) {
        val drawable = if (icon == 0) null else context.getDrawable(icon)?.mutate()?.apply {
            setTint(color)
            setBounds(0, 0, context.dp(18), context.dp(18))
        }
        view.setCompoundDrawablesRelative(drawable, null, null, null)
    }

    companion object {
        /** The size of the top suggestion, for whatever takes its place to be as easy to read. */
        const val PRIMARY_SP = 16f
        const val SECONDARY_SP = 15f
        private const val CHIP_CHARS = 80
        /** What of a text there is room to show. */
        fun startOf(text: String) = text.take(CHIP_CHARS).trim().replace(LINE_BREAKS, " ")
        private val LINE_BREAKS = Regex("\\s+")
    }
}

// Material 3 error tones: palettes carry no error color, and the brightness behind it (light or
// Dynamic-light vs dark, AMOLED, Dynamic-dark) decides which tone stays legible.
internal fun removalColorOn(background: Int) = Color.parseColor(if (isLight(background)) "#B3261E" else "#F2B8B5")

private fun isLight(color: Int) = Color.luminance(color) > 0.5f
