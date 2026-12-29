package com.iannox.kibo.settings

import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyLight
import com.iannox.kibo.keyboard.KeyLights
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemeLooks
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.lookColors
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection

/** How the keys light up, in every theme or in the one on show in [ThemeSection]. */
internal class KeyLightSection(private val activity: SettingsActivity) {
    private val choices = activity.column()
    // Not among what is made anew, as the row below it: they stay bound to the page.
    private val alongGlides = activity.switchRow(R.string.key_light_glide, R.string.key_light_glide_desc, KeyboardSettings.KEY_LIGHT_GLIDE)
    val view = activity.column {
        addView(choices)
        addView(alongGlides)
        addView(activity.switchRow(R.string.key_light_per_theme, R.string.key_light_per_theme_desc, KeyboardSettings.KEY_LIGHT_PER_THEME) { build() })
    }

    init {
        build()
        activity.themeDependentRefreshers += ::build
        activity.changeables.addArranged(KeyLights.KEY, SettingsGroup.APPEARANCE, R.string.key_light) { activity.arrangedIf(KeyLights.isChanged(activity)) }
    }

    private fun build(): Unit = with(activity) {
        choices.removeAllViews()
        val theme = shownThemeSlot.pick(this)
        val light = KeyLights.of(this, theme)
        alongGlides.isVisible = light.style != KeyLights.OFF
        fun change(edit: KeyLight.() -> KeyLight) {
            KeyLights.change(this, theme, edit)
            build()
        }

        val about = if (KeyboardSettings.KEY_LIGHT_PER_THEME.get(this)) getString(R.string.key_light_of_theme, nameOf(theme)) else getString(R.string.key_light_desc)
        val styles = listOf(
            KeyLights.OFF to getString(R.string.key_light_off),
            KeyLights.GLOW to getString(R.string.key_light_glow),
            KeyLights.WAVE to getString(R.string.key_light_wave),
            KeyLights.CROSS to getString(R.string.key_light_cross)
        )
        choices.addView(titledSection(
            R.string.key_light, subsectionSubtitle(about),
            choiceButtons(styles, light.style, radiusDp = 20) { change { copy(style = it) } },
            topDp = 0, bottomDp = 10
        ))
        if (light.style == KeyLights.OFF) return@with

        choices.addView(lookColors(R.string.key_light_color, R.string.key_light_color_desc, KeyLights.COLOR.of(theme), ::build))
        fun slider(title: Int, about: Int, field: ThemeLooks<KeyLight>.Field): View =
            sliderRow(title, about, field.of(theme), "%").apply { setPadding(0, dp(12), 0, 0) }
        choices.addView(slider(R.string.key_light_strength, R.string.key_light_strength_desc, KeyLights.STRENGTH))
        choices.addView(slider(R.string.key_light_speed, R.string.key_light_speed_desc, KeyLights.SPEED))
        if (light.style != KeyLights.GLOW) choices.addView(slider(R.string.key_light_reach, R.string.key_light_reach_desc, KeyLights.REACH))
    }
}

internal fun SettingsActivity.nameOf(theme: ThemePick): String =
    builtInThemes().find { it.first == theme.mode }?.second ?: OwnThemes.find(this, theme.own)?.name.orEmpty()
