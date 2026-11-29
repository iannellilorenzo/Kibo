package com.iannox.kibo

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build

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
    val popupBg: Int
) {
    companion object {
        fun resolve(context: Context, mode: Int): KeyboardPalette {
            return when (mode) {
                KiboPrefs.THEME_AMOLED -> amoled()
                KiboPrefs.THEME_LIGHT -> light()
                KiboPrefs.THEME_DYNAMIC -> dynamic(context)
                else -> dark()
            }
        }

        fun dark() = KeyboardPalette(
            background = Color.parseColor("#141619"),
            keyBg = Color.parseColor("#252930"),
            keyPressed = Color.parseColor("#383E49"),
            keyActionBg = Color.parseColor("#1D2026"),
            keyActionPressed = Color.parseColor("#313640"),
            keyEnterBg = Color.parseColor("#4C8DF6"),
            keyEnterPressed = Color.parseColor("#3A78DC"),
            keyText = Color.parseColor("#F1F3F5"),
            keyEnterText = Color.parseColor("#FFFFFF"),
            borderColor = Color.parseColor("#343942"),
            popupBg = Color.parseColor("#2E333C")
        )

        fun amoled() = KeyboardPalette(
            background = Color.parseColor("#000000"),
            keyBg = Color.parseColor("#141414"),
            keyPressed = Color.parseColor("#2A2A2A"),
            keyActionBg = Color.parseColor("#0D0D0D"),
            keyActionPressed = Color.parseColor("#222222"),
            keyEnterBg = Color.parseColor("#4C8DF6"),
            keyEnterPressed = Color.parseColor("#3A78DC"),
            keyText = Color.parseColor("#F5F5F5"),
            keyEnterText = Color.parseColor("#FFFFFF"),
            borderColor = Color.parseColor("#262626"),
            popupBg = Color.parseColor("#1F1F1F")
        )

        fun light() = KeyboardPalette(
            background = Color.parseColor("#E6E9EF"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#D4D9E2"),
            keyActionBg = Color.parseColor("#D5DAE3"),
            keyActionPressed = Color.parseColor("#C1C8D4"),
            keyEnterBg = Color.parseColor("#2563EB"),
            keyEnterPressed = Color.parseColor("#1D4ED8"),
            keyText = Color.parseColor("#111827"),
            keyEnterText = Color.parseColor("#FFFFFF"),
            borderColor = Color.parseColor("#CBD2DF"),
            popupBg = Color.parseColor("#F8FAFC")
        )

        private fun dynamic(context: Context): KeyboardPalette {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                return dark()
            }
            val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES

            return if (isNight) {
                KeyboardPalette(
                    background = context.getColor(android.R.color.system_neutral1_900),
                    keyBg = context.getColor(android.R.color.system_neutral1_800),
                    keyPressed = context.getColor(android.R.color.system_neutral1_700),
                    keyActionBg = context.getColor(android.R.color.system_neutral2_800),
                    keyActionPressed = context.getColor(android.R.color.system_neutral2_700),
                    keyEnterBg = context.getColor(android.R.color.system_accent1_300),
                    keyEnterPressed = context.getColor(android.R.color.system_accent1_200),
                    keyText = context.getColor(android.R.color.system_neutral1_100),
                    keyEnterText = context.getColor(android.R.color.system_neutral1_900),
                    borderColor = context.getColor(android.R.color.system_neutral1_700),
                    popupBg = context.getColor(android.R.color.system_neutral1_700)
                )
            } else {
                KeyboardPalette(
                    background = context.getColor(android.R.color.system_neutral1_100),
                    keyBg = context.getColor(android.R.color.system_neutral1_0),
                    keyPressed = context.getColor(android.R.color.system_neutral1_200),
                    keyActionBg = context.getColor(android.R.color.system_neutral2_200),
                    keyActionPressed = context.getColor(android.R.color.system_neutral2_300),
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
        }
    }
}