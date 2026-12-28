package com.iannox.kibo.bar

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlineContentView
import android.widget.inline.InlinePresentationSpec
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.withAlpha

/**
 * What a password manager or the system offers for the field, shown in the suggestion bar. Each
 * offer is drawn by its own app: Kibo asks for a size and a look, places the view it gets back in
 * [show], and never learns what it says.
 */
internal class InlineAutofill(private val context: Context, private val show: (List<View>) -> Unit) {
    private var answers = 0

    /** Null where the bar cannot take them, which leaves Android's own menu below the field. */
    fun request(): InlineSuggestionsRequest? {
        if (!KiboPrefs.INLINE_AUTOFILL.get(context) || !KiboPrefs.SUGGESTIONS_ENABLED.get(context)) return null
        val height = context.dp(CHIP_HEIGHT_DP)
        val spec = InlinePresentationSpec.Builder(Size(context.dp(48), height), Size(context.dp(260), height))
            .setStyle(chipStyle(KeyboardPalette.resolve(context)))
            .build()
        return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(MAX_CHIPS).build()
    }

    fun onAnswer(offers: List<InlineSuggestion>) {
        // Drawn by other processes, the views of an answer may come after the next one is in.
        val answer = ++answers
        if (offers.isEmpty()) return show(emptyList())
        val views = arrayOfNulls<View>(offers.size)
        var missing = offers.size
        offers.forEachIndexed { i, offer ->
            offer.inflate(context, Size(WRAP_CONTENT, WRAP_CONTENT), context.mainExecutor) { view ->
                views[i] = view
                if (--missing == 0 && answer == answers) show(views.filterNotNull())
            }
        }
    }

    fun clear() = onAnswer(emptyList())

    /**
     * The style as androidx.autofill's InlineSuggestionUi writes it, which is what managers look
     * for before offering anything here: written by hand, it spares Kibo its only dependency.
     */
    private fun chipStyle(palette: KeyboardPalette): Bundle {
        fun style(kind: String, fill: Bundle.() -> Unit) = Bundle().apply {
            putBoolean(kind, true)
            fill()
        }
        fun text(color: Int, sp: Float) = style("text_view_style") {
            putInt("text_color", color)
            putFloat("text_size", sp)
        }
        val chip = style("view_style") {
            putParcelable("background", Icon.createWithResource(context, R.drawable.bg_inline_suggestion).setTint(palette.keyBg))
            putIntArray("padding", intArrayOf(context.dp(12), 0, context.dp(12), 0))
        }
        return Bundle().apply {
            putStringArrayList("androidx.autofill.inline.ui.version:key", arrayListOf(UI_VERSION))
            putBundle(UI_VERSION, style("style_v1") {
                putInt("layout_direction", context.resources.configuration.layoutDirection)
                putBundle("chip_style", chip)
                putBundle("title_style", text(palette.keyText, 14f))
                putBundle("subtitle_style", text(withAlpha(palette.keyText, 0xB3), 12f))
            })
        }
    }

    companion object {
        const val CHIP_HEIGHT_DP = 32
        private const val MAX_CHIPS = 6
        private const val UI_VERSION = "androidx.autofill.inline.ui.version:v1"
    }
}

/** Offers side by side in the middle, scrolling where they do not fit. */
internal class InlineSuggestionStrip(context: Context) : HorizontalScrollView(context) {
    private val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val visible = Rect()

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(row)
    }

    fun setOffers(views: List<View>) {
        for (view in views) (view.parent as? LinearLayout)?.removeView(view)
        row.removeAllViews()
        for ((i, view) in views.withIndex()) {
            // Each comes with the size its app drew it at; a surface wraps nothing and would fill the row.
            row.addView(view, LinearLayout.LayoutParams(view.layoutParams).apply { marginStart = if (i > 0) context.dp(6) else 0 })
        }
        scrollTo(0, 0)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        clipOffers()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        clipOffers()
    }

    // Their surfaces lie over the window, which cannot cut off what scrolls past the strip's ends.
    private fun clipOffers() {
        for (i in 0 until row.childCount) {
            val offer = row.getChildAt(i) as? InlineContentView ?: continue
            visible.set(scrollX, 0, scrollX + width, height)
            offsetRectIntoDescendantCoords(offer, visible)
            offer.clipBounds = visible
        }
    }
}
