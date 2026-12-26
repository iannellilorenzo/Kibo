package com.iannox.kibo

import android.view.View

/** How the keys light up, in every theme or in the one on show in [ThemeSection]. */
internal class KeyLightSection(private val activity: SettingsActivity) {
    private val choices = activity.column()
    // Not among what is made anew, as the row below it: they stay bound to the page.
    private val alongGlides = activity.switchRow(R.string.key_light_glide, R.string.key_light_glide_desc, KiboPrefs.KEY_LIGHT_GLIDE)
    val view = activity.column {
        addView(choices)
        addView(alongGlides)
        addView(activity.switchRow(R.string.key_light_per_theme, R.string.key_light_per_theme_desc, KiboPrefs.KEY_LIGHT_PER_THEME) { build() })
    }

    init {
        build()
        activity.themeDependentRefreshers += ::build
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

        val about = if (KiboPrefs.KEY_LIGHT_PER_THEME.get(this)) getString(R.string.key_light_of_theme, nameOf(theme)) else getString(R.string.key_light_desc)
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

        val pickedByHand = light.color != KeyLights.THEME_COLOR && light.color != KeyLights.RAINBOW
        val colors = listOf(
            KeyLights.THEME_COLOR to getString(R.string.key_light_theme_color),
            KeyLights.RAINBOW to getString(R.string.key_light_rainbow),
            (if (pickedByHand) light.color else KiboPrefs.DEFAULT_SUGGESTION_ACCENT_COLOR) to getString(R.string.key_light_one_color)
        )
        choices.addView(titledSection(
            R.string.key_light_color, subsectionSubtitle(getString(R.string.key_light_color_desc)),
            choiceButtons(colors, light.color, radiusDp = 20) { change { copy(color = it) } },
            topDp = 0, bottomDp = 10
        ))
        if (pickedByHand) choices.addView(colorSwatches(R.string.key_light_color, KeyLights.COLOR.of(theme)))
        fun slider(title: Int, about: Int, field: KeyLights.Field): View =
            sliderRow(title, about, field.of(theme), "%").apply { setPadding(0, dp(12), 0, 0) }
        choices.addView(slider(R.string.key_light_strength, R.string.key_light_strength_desc, KeyLights.STRENGTH))
        choices.addView(slider(R.string.key_light_speed, R.string.key_light_speed_desc, KeyLights.SPEED))
        if (light.style != KeyLights.GLOW) choices.addView(slider(R.string.key_light_reach, R.string.key_light_reach_desc, KeyLights.REACH))
    }

    private fun nameOf(theme: ThemePick): String =
        activity.builtInThemes().find { it.first == theme.mode }?.second ?: OwnThemes.find(activity, theme.own)?.name.orEmpty()
}
