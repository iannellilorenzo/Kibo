package com.iannox.kibo.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeyboardSettings

/** How far a box is from its shadow. */
internal const val DEPTH_DP = 3

/** What boxes, buttons and keys are made of, whatever their colors: the theme has those. Stored by their place. */
enum class UiStyle(val title: Int, internal val depthRightDp: Int = 0, internal val depthBottomDp: Int = 0) {
    MATERIAL(R.string.ui_style_material),
    /** Clear, with light along its edges, over a page with some color to show through. */
    GLASS(R.string.ui_style_glass),
    /** Lines in place of fills. */
    OUTLINE(R.string.ui_style_outline),
    /** Thick, as the keys of a keyboard on a desk, which go down when pressed. */
    RAISED(R.string.ui_style_raised, depthBottomDp = DEPTH_DP),
    /** Thick lines and a sharp shadow. */
    BLOCKS(R.string.ui_style_blocks, DEPTH_DP, DEPTH_DP);

    /** Brings what [view] has in it to the middle of its box, which leaves room for the shadow on two sides. */
    internal fun center(view: View) = with(view) {
        setPadding(paddingLeft, paddingTop, paddingRight + context.dp(depthRightDp), paddingBottom + context.dp(depthBottomDp))
    }

    /** What a box of this [color] is over its [page], which unlike the accent it may let through. */
    fun surface(color: Int, page: Int): Int = when (this) {
        // Over a photo the user has said how much of it keys let through.
        GLASS -> if (Color.alpha(color) < 255) color else withAlpha(color, 0x80)
        OUTLINE -> page
        else -> color
    }

    companion object {
        /** That of Kibo's own screens in one of them, or else that of the keyboard. */
        fun of(context: Context): UiStyle = if (context.isScreen()) ofScreens(context) else ofKeys(context)

        fun ofScreens(context: Context): UiStyle = entries[ScreenSettings.SCREEN_STYLE.get(context)]

        fun ofKeys(context: Context): UiStyle = entries[KeyboardSettings.KEY_STYLE.get(context)]
    }
}

/** Whether this is one of Kibo's own screens, or a dialog over it, and not the keyboard. */
internal tailrec fun Context.isScreen(): Boolean = when (this) {
    is Activity -> true
    is ContextWrapper -> baseContext?.isScreen() ?: false
    else -> false
}

/** Whether [color] is one of the boxes of Kibo's screens, and not the accent or one of the user's. */
internal fun Context.isSurface(color: Int) =
    color == uiColor(R.color.key_bg) || color == uiColor(R.color.key_action_bg) || color == uiColor(R.color.kb_background)

/** Fills a whole screen of Kibo's. */
internal fun View.paintPage() {
    val page = context.uiColor(R.color.kb_background)
    if (UiStyle.ofScreens(context) == UiStyle.GLASS) background = GlowBackdrop(page, context.uiColor(R.color.key_enter_bg)) else setBackgroundColor(page)
}

/** Dark on light and light on dark. */
internal fun inkOver(color: Int): Int = if (Color.luminance(color) > 0.4f) Color.BLACK else Color.WHITE
