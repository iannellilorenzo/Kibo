package com.iannox.kibo.themes

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.StyleBackdrop
import com.iannox.kibo.ui.StyleCoat
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.backdrop
import com.iannox.kibo.ui.blend
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.floatOver
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.styledBox
import com.iannox.kibo.ui.withAlpha

internal data class KeyboardPalette(
    val background: Int,
    val keyBg: Int,
    val keyPressed: Int,
    val keyActionBg: Int,
    val keyActionPressed: Int,
    val keyEnterBg: Int,
    val keyEnterPressed: Int,
    val keyText: Int,
    val keyEnterText: Int,
    val borderColor: Int,
    val popupBg: Int,
    /** For what is written on [background] itself, off the keys. */
    val barText: Int = keyText,
    /** Whether the whole space bar is faded, or its label alone: between colors far apart it would turn gray. */
    val fadesSpace: Boolean = true,
    val photo: Photo? = null,
    val look: BoxLook = BoxLook(UiStyle.MATERIAL),
    val shape: KeyShape = KeyShape(KeyboardSettings.KEY_CORNER_RADIUS_DP.default, KeyboardSettings.KEY_GAP_DP.default, KeyboardSettings.KEY_BORDERS.default)
) {
    /** A [picture] under a [veil], a color that lets some of it through. */
    data class Photo(val picture: BackPicture, val veil: Int, val place: PhotoPlace = PhotoPlace())

    /** What a strip over the keyboard is filled with, for the photo or what a style has behind its keys to show through. */
    val strip: Int get() = if (photo == null && look.style == UiStyle.MATERIAL) background else Color.TRANSPARENT

    /** In the place of the [current] one, which stays if the photo is the same: one that moves would start over. */
    fun backdrop(context: Context, current: Drawable?): Drawable {
        val isGlass = look.style == UiStyle.GLASS && UiStyle.hasLens
        if (photo != null && current is PhotoBackdrop && current.look.picture == photo.picture) return current.apply { change(photo, isGlass) }
        val picture = photo?.picture?.still(context) ?: return plainBackdrop(current)
        return PhotoBackdrop(context.applicationContext, picture, photo, isGlass)
    }

    private fun plainBackdrop(current: Drawable?): Drawable =
        if (current is StyleBackdrop && current.isOf(look, background, keyEnterBg)) current else look.backdrop(background, keyEnterBg)

    /** In the colors of a [look], but for the page and the keys the user has [picked][isPicked]. */
    private fun dressed(look: BoxLook, isPicked: Boolean): KeyboardPalette {
        if (look.style == UiStyle.MATERIAL) return this
        val coat = StyleCoat(background, opaque(keyBg), opaque(keyActionBg)).dressed(look, keyEnterBg, keyText, isPicked)
        return copy(
            look = look,
            background = coat.page,
            keyBg = withAlpha(coat.surface, Color.alpha(keyBg)),
            keyPressed = blend(coat.surface, keyText, 0.16f),
            keyActionBg = withAlpha(coat.action, Color.alpha(keyActionBg)),
            keyActionPressed = blend(coat.action, keyText, 0.18f),
            popupBg = if (look.style == UiStyle.GLASS && (isPicked || look.tint == BoxLook.NO_TINT)) popupBg else coat.surface,
            // Half gone, a box would look broken next to the others.
            fadesSpace = false
        )
    }

    /** With what Kibo draws behind the keys, unless there is a photo there. */
    fun over(pick: ScenePick?): KeyboardPalette {
        if (pick == null || photo != null) return this
        val drawn = DrawnScene.of(pick.scene, this)
        val behind = drawn.colors.map { blend(background, it, pick.strengthPct / 100f) } + background
        // Glass has a say of its own in how much it lets through.
        fun thin(color: Int) = if (look.style == UiStyle.GLASS) color else withAlpha(color, readableShare(color, keyText, behind, pick.keyOpacityPct) / 100f)
        return copy(
            keyBg = thin(keyBg), keyActionBg = thin(keyActionBg), fadesSpace = false,
            photo = Photo(drawn, withAlpha(background, 1 - pick.strengthPct / 100f))
        )
    }

    companion object {
        private const val READABLE = 4.5f

        /** How much of a [key] there has to be over what is [behind] it, not less than [wantedPct], for the [text] on it to be easy to read. */
        internal fun readableShare(key: Int, text: Int, behind: List<Int>, wantedPct: Int): Int {
            // Or not much harder than on the key alone.
            val enough = minOf(READABLE, contrast(key, text) * 0.75f)
            return (wantedPct until 100 step 5).firstOrNull { pct -> behind.all { contrast(blend(it, key, pct / 100f), text) >= enough } } ?: 100
        }

        fun resolve(context: Context, theme: ThemePick = ThemePick.current(context)): KeyboardPalette =
            plain(context, theme).dressed(BoxLook.ofKeys(context, theme), isPicked = theme.mode == ThemeSettings.THEME_OWN)
                .over(ScenePick.of(context, theme)).copy(shape = KeyShape.of(context, theme))

        /** The colors of the [theme], whatever the style. */
        fun plain(context: Context, theme: ThemePick = ThemePick.current(context)): KeyboardPalette {
            val night = theme.night ?: context.isNight()
            return when (theme.mode) {
                ThemeSettings.THEME_AMOLED -> amoled()
                ThemeSettings.THEME_LIGHT -> light()
                ThemeSettings.THEME_DARK -> dark()
                ThemeSettings.THEME_OWN -> OwnThemes.find(context, theme.own)?.let { it.palette(ThemePhotos.exists(context, it.photo)) } ?: dynamic(context, night)
                else -> dynamic(context, night)
            }
        }

        fun dark() = KeyboardPalette(
            background = Color.parseColor("#1B1C1F"),
            keyBg = Color.parseColor("#303236"),
            keyPressed = Color.parseColor("#46484D"),
            keyActionBg = Color.parseColor("#26282B"),
            keyActionPressed = Color.parseColor("#3A3C40"),
            keyEnterBg = Color.parseColor("#A8C7FA"),
            keyEnterPressed = Color.parseColor("#C2D7FB"),
            keyText = Color.parseColor("#E8EAED"),
            keyEnterText = Color.parseColor("#062E6F"),
            borderColor = Color.parseColor("#3C3E42"),
            popupBg = Color.parseColor("#3A3C40")
        )

        fun amoled() = KeyboardPalette(
            background = Color.parseColor("#000000"),
            keyBg = Color.parseColor("#141414"),
            keyPressed = Color.parseColor("#2A2A2A"),
            keyActionBg = Color.parseColor("#0D0D0D"),
            keyActionPressed = Color.parseColor("#222222"),
            keyEnterBg = Color.parseColor("#A8C7FA"),
            keyEnterPressed = Color.parseColor("#C2D7FB"),
            keyText = Color.parseColor("#F5F5F5"),
            keyEnterText = Color.parseColor("#062E6F"),
            borderColor = Color.parseColor("#262626"),
            popupBg = Color.parseColor("#1F1F1F")
        )

        fun light() = KeyboardPalette(
            background = Color.parseColor("#E8EAED"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#D2D5DA"),
            keyActionBg = Color.parseColor("#D3D7DD"),
            keyActionPressed = Color.parseColor("#BFC4CB"),
            keyEnterBg = Color.parseColor("#0B57D0"),
            keyEnterPressed = Color.parseColor("#0842A0"),
            keyText = Color.parseColor("#1F1F1F"),
            keyEnterText = Color.parseColor("#FFFFFF"),
            borderColor = Color.parseColor("#CBD2DF"),
            popupBg = Color.parseColor("#F8FAFC")
        )

        private fun dynamic(context: Context, night: Boolean): KeyboardPalette {
            return if (night) {
                KeyboardPalette(
                    background = context.getColor(android.R.color.system_neutral1_900),
                    keyBg = context.getColor(android.R.color.system_neutral1_800),
                    keyPressed = context.getColor(android.R.color.system_neutral1_700),
                    keyActionBg = context.getColor(android.R.color.system_accent2_800),
                    keyActionPressed = context.getColor(android.R.color.system_accent2_700),
                    keyEnterBg = context.getColor(android.R.color.system_accent1_200),
                    keyEnterPressed = context.getColor(android.R.color.system_accent1_100),
                    keyText = context.getColor(android.R.color.system_neutral1_50),
                    keyEnterText = context.getColor(android.R.color.system_accent1_900),
                    borderColor = context.getColor(android.R.color.system_neutral1_700),
                    popupBg = context.getColor(android.R.color.system_neutral1_700)
                )
            } else {
                KeyboardPalette(
                    background = context.getColor(android.R.color.system_neutral2_100),
                    keyBg = context.getColor(android.R.color.system_neutral1_10),
                    keyPressed = context.getColor(android.R.color.system_neutral1_200),
                    keyActionBg = context.getColor(android.R.color.system_accent2_100),
                    keyActionPressed = context.getColor(android.R.color.system_accent2_200),
                    keyEnterBg = context.getColor(android.R.color.system_accent1_600),
                    keyEnterPressed = context.getColor(android.R.color.system_accent1_700),
                    keyText = context.getColor(android.R.color.system_neutral1_900),
                    keyEnterText = context.getColor(android.R.color.system_neutral1_0),
                    borderColor = context.getColor(android.R.color.system_neutral1_300),
                    popupBg = context.getColor(android.R.color.system_neutral1_50)
                )
            }
        }
    }

    /** Little of the shadow, for what is in the middle of a wide box to look so. */
    private val shallowLook get() = look.copy(depthDp = minOf(look.depthDp, 2))

    /** What the tools lie in, for the styles that are not flat. */
    fun tray(radiusPx: Float): Drawable? =
        if (look.style == UiStyle.MATERIAL) null
        else {
            // The tools are in the color of what is written off the keys, which may not show on one.
            val fill = if (contrast(barText, opaque(keyBg)) >= 3f) keyFill(keyBg) else look.surface(blend(background, barText, 0.12f))
            styledBox(shallowLook, fill, radiusPx, radiusPx, barText, keyEnterBg, isSunken = true)
        }

    /** What floats over the keys, and is to be told [where][floatOver]. */
    fun popupBox(context: Context, radiusPx: Float): Drawable =
        styledBox(shallowLook, popupBg, radiusPx, radiusPx, keyText, keyEnterBg).apply {
            // The others have an edge of their own.
            if (look.style == UiStyle.MATERIAL) setStroke(context.dp(1), borderColor)
        }

    fun buildKeyBackground(
        normalColor: Int,
        pressedColor: Int,
        radiusPx: Float,
        borderWidthPx: Int
    ): Drawable {
        fun box(color: Int, isPressed: Boolean) = styledBox(look, keyFill(color), radiusPx, radiusPx, keyText, keyEnterBg, isPressed).apply {
            if (borderWidthPx > 0) setStroke(borderWidthPx, borderColor)
        }
        val pressed = box(pressedColor, isPressed = true)
        val normal = box(normalColor, isPressed = false)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
            // Press shows at once; release eases back instead of snapping.
            setExitFadeDuration(140)
        }
    }

    private fun keyFill(color: Int): Int {
        val isPressed = color == keyPressed || color == keyActionPressed
        return when {
            color == keyEnterBg || color == keyEnterPressed -> color
            // One of the user's, with letters made to be read on it.
            color != keyBg && color != keyActionBg && !isPressed -> color
            // Some of the photo, but not all of it: letters have to be read.
            look.style == UiStyle.OUTLINE && photo != null && !isPressed -> withAlpha(background, 0x66)
            else -> look.surface(color)
        }
    }
}
