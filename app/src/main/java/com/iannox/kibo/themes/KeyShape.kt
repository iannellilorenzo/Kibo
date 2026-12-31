package com.iannox.kibo.themes

import android.content.Context
import com.iannox.kibo.keyboard.KeyboardSettings

/** How round the keys are, how far from each other, and whether a line goes around them. */
data class KeyShape(val radiusDp: Int, val gapDp: Int, val hasBorders: Boolean) {
    companion object {
        /** That of a [theme] of the user's, or else the one all themes share. */
        fun of(context: Context, theme: ThemePick): KeyShape {
            val ofTheme = if (theme.mode == ThemeSettings.THEME_OWN) OwnThemes.find(context, theme.own)?.shape else null
            return ofTheme ?: ofAll(context)
        }

        fun ofAll(context: Context) = KeyShape(
            KeyboardSettings.KEY_CORNER_RADIUS_DP.get(context),
            KeyboardSettings.KEY_GAP_DP.get(context),
            KeyboardSettings.KEY_BORDERS.get(context)
        )
    }
}
