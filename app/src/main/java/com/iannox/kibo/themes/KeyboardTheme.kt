package com.iannox.kibo.themes

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import com.iannox.kibo.KiboPrefs

data class KeyboardPalette(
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
    val photo: Photo? = null
) {
    /** One of [ThemePhotos] under a [veil], a color that lets some of it through. */
    data class Photo(val number: Long, val veil: Int, val position: Float)

    /** What a strip over the keyboard is filled with, for the photo to show through. */
    val strip: Int get() = if (photo == null) background else Color.TRANSPARENT

    /** In the place of the [current] one, which stays if the photo is the same: one that moves would start over. */
    fun backdrop(context: Context, current: Drawable?): Drawable {
        if (photo != null && current is PhotoBackdrop && current.look.number == photo.number) return current.apply { change(photo) }
        val picture = photo?.let { ThemePhotos.load(context, it.number) } ?: return ColorDrawable(background)
        return PhotoBackdrop(context.applicationContext, picture, photo)
    }

    companion object {
        fun resolve(context: Context, theme: ThemePick = ThemePick.current(context)): KeyboardPalette {
            val night = theme.night ?: context.isNight()
            return when (theme.mode) {
                KiboPrefs.THEME_AMOLED -> amoled()
                KiboPrefs.THEME_LIGHT -> light()
                KiboPrefs.THEME_DARK -> dark()
                KiboPrefs.THEME_OWN -> OwnThemes.find(context, theme.own)?.let { it.palette(ThemePhotos.exists(context, it.photo)) } ?: dynamic(context, night)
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

    fun buildKeyBackground(
        normalColor: Int,
        pressedColor: Int,
        radiusPx: Float,
        borderWidthPx: Int
    ): Drawable {
        val pressed = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(pressedColor)
            if (borderWidthPx > 0) setStroke(borderWidthPx, borderColor)
        }
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(normalColor)
            if (borderWidthPx > 0) setStroke(borderWidthPx, borderColor)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
            // Press shows at once; release eases back instead of snapping.
            setExitFadeDuration(140)
        }
    }
}