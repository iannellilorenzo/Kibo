package com.iannox.kibo.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Build
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings

/** What boxes, buttons and keys are made of, whatever their colors: the theme has those. Stored by their place. */
enum class UiStyle(val title: Int) {
    MATERIAL(R.string.ui_style_material),
    /** Clear, with light along its edges, over a page with some color to show through. */
    GLASS(R.string.ui_style_glass),
    /** Lines in place of fills. */
    OUTLINE(R.string.ui_style_outline),
    /** Thick, as the keys of a keyboard on a desk, which go down when pressed. */
    RAISED(R.string.ui_style_raised),
    /** Thick lines and a sharp shadow. */
    BLOCKS(R.string.ui_style_blocks);

    /** How far the second color of the style is from the accent, for the two to be seen together. */
    internal val secondHue get() = if (this == BLOCKS) 180f else 60f

    companion object {
        /** Before Android 13 glass neither blurs nor bends. */
        val hasLens get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }

    /** Whether how far a box is from its shadow counts. */
    val isThick get() = this == RAISED || this == BLOCKS

    /**
     * How round a box of Kibo's screens is, meant to be [radiusDp]: blocks are cut square, and glass has no corners. The keys have a
     * setting for it.
     */
    fun radiusOnScreen(radiusDp: Int) = when {
        this == BLOCKS -> minOf(radiusDp, 6)
        this == GLASS && radiusDp >= 14 -> radiusDp + 6
        else -> radiusDp
    }
}

/** A [style] as strong as the user wants it. */
data class BoxLook(
    val style: UiStyle,
    /** How much of the page the glass lets through. */
    val clearPct: Int = CLEAR_PCT,
    /** How far a thick box is from its shadow. */
    val depthDp: Int = DEPTH_DP,
    /** How much there is to see of what the style has behind the boxes. */
    val backdropPct: Int = BACKDROP_PCT,
    /** The color that goes with the accent, or [AS_ACCENT] for one that comes from it. */
    val second: Int = AS_ACCENT,
    /** How much the glass blurs what is behind it. */
    val frostPct: Int = FROST_PCT,
    /** How much its edges bend it. */
    val bendPct: Int = BEND_PCT,
    /** The color of the glass, or [NO_TINT] for that of the theme. */
    val tint: Int = NO_TINT
) {
    internal val depthRightDp get() = if (style == UiStyle.BLOCKS) depthDp else 0
    internal val depthBottomDp get() = if (style.isThick) depthDp else 0

    /** Brings what [view] has in it to the middle of its box, which leaves room for the shadow on two sides. */
    internal fun center(view: View) = BoxLook(UiStyle.MATERIAL).center(view, now = this)

    /** The same for a [view] that was in the middle of a box of this look, and is in one that looks as [now]. */
    internal fun center(view: View, now: BoxLook) = with(view) {
        setPadding(
            paddingLeft, paddingTop,
            paddingRight + context.dp(now.depthRightDp) - context.dp(depthRightDp),
            paddingBottom + context.dp(now.depthBottomDp) - context.dp(depthBottomDp)
        )
    }

    /** What a box of this [color] is, which unlike the accent may let its page through. */
    fun surface(color: Int): Int =
        // Over a photo the user has said how much of it keys let through.
        if (style == UiStyle.GLASS && Color.alpha(color) == 255) withAlpha(color, (100 - clearPct) / 100f) else color

    /** What goes with this [accent]. */
    internal fun secondOf(accent: Int) = if (second == AS_ACCENT) turned(accent, style.secondHue) else second

    companion object {
        const val BACKDROP_PCT = 100
        val BACKDROP_RANGE = 0..100
        const val AS_ACCENT = 0
        const val NO_TINT = 0
        const val CLEAR_PCT = 50
        val CLEAR_RANGE = 20..80
        const val FROST_PCT = 25
        val FROST_RANGE = 0..100
        const val BEND_PCT = 100
        val BEND_RANGE = 0..200
        const val DEPTH_DP = 3
        val DEPTH_RANGE = 1..6

        /** Past it the grey of the descriptions, smaller than letters on keys, is hard to read on the dark. */
        const val MOST_CLEAR_SCREEN = 70

        /** That of Kibo's own screens in one of them, or else that of the keyboard. */
        fun of(context: Context): BoxLook = if (context.isScreen()) ofScreens(context) else ofKeys(context)

        fun ofScreens(context: Context): BoxLook {
            val style = UiStyle.entries.getOrNull(ScreenSettings.SCREEN_STYLE.get(context))
                ?: return ofAllKeys(context).run { copy(clearPct = minOf(clearPct, MOST_CLEAR_SCREEN)) }
            return BoxLook(
                style,
                ScreenSettings.SCREEN_CLEAR_PCT.get(context),
                ScreenSettings.SCREEN_DEPTH_DP.get(context),
                ScreenSettings.SCREEN_BACKDROP_PCT.get(context),
                ScreenSettings.SCREEN_SECOND_COLOR.get(context),
                ScreenSettings.SCREEN_FROST_PCT.get(context),
                ScreenSettings.SCREEN_BEND_PCT.get(context),
                ScreenSettings.SCREEN_TINT.get(context)
            )
        }

        /** That of a [theme] of the user's, or else the one all themes share. */
        fun ofKeys(context: Context, theme: ThemePick = ThemePick.current(context)): BoxLook = ofTheme(context, theme) ?: ofAllKeys(context)

        private fun ofTheme(context: Context, theme: ThemePick) =
            if (theme.mode == ThemeSettings.THEME_OWN) OwnThemes.find(context, theme.own)?.look else null

        /** Has the keys of the theme that is on made in [style]: its own if it has one, or else that of all. */
        fun wear(context: Context, style: UiStyle) {
            val theme = ThemePick.current(context)
            val own = ofTheme(context, theme)
            if (own == null) KeyboardSettings.KEY_STYLE.set(context, style.ordinal)
            else OwnThemes.change(context, theme.own) { copy(look = own.copy(style = style)) }
        }

        fun ofAllKeys(context: Context) = BoxLook(
            UiStyle.entries[KeyboardSettings.KEY_STYLE.get(context)],
            KeyboardSettings.KEY_CLEAR_PCT.get(context),
            KeyboardSettings.KEY_DEPTH_DP.get(context),
            KeyboardSettings.KEY_BACKDROP_PCT.get(context),
            KeyboardSettings.KEY_SECOND_COLOR.get(context),
            KeyboardSettings.KEY_FROST_PCT.get(context),
            KeyboardSettings.KEY_BEND_PCT.get(context),
            KeyboardSettings.KEY_TINT.get(context)
        )
    }
}

/** Whether this is one of Kibo's own screens, or a dialog over it, and not the keyboard. */
internal tailrec fun Context.isScreen(): Boolean = when (this) {
    is Activity -> true
    is ContextWrapper -> baseContext?.isScreen() ?: false
    else -> false
}

/** Whether [color] is one of the boxes of Kibo's screens, and not the accent or one of the user's. */
internal fun Context.isSurface(color: Int) = ScreenTheme.coat(this).run { color == surface || color == action || color == page }

/** Fills a whole screen of Kibo's. */
internal fun View.paintPage() {
    val look = BoxLook.ofScreens(context)
    val page = look.backdrop(context.uiColor(R.color.kb_background), context.uiColor(R.color.key_enter_bg))
    (page as? StyleBackdrop)?.onSeen = { isSeen -> GlassShine.update(this, look.style, ScreenSettings.SCREEN_LIGHT_TILTS, isSeen) }
    background = page
}

/** Dark on light and light on dark. */
internal fun inkOver(color: Int): Int = if (Color.luminance(color) > 0.4f) Color.BLACK else Color.WHITE
