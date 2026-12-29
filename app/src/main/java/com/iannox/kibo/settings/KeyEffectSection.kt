package com.iannox.kibo.settings

import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyEffects
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.themes.lookColors
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection

/** What a key does when pressed, in every theme or in the one on show in [ThemeSection]. */
internal class KeyEffectSection(private val activity: SettingsActivity) {
    private val choices = activity.column()
    val view = activity.column {
        addView(choices)
        addView(activity.switchRow(R.string.key_effect_per_theme, R.string.key_effect_per_theme_desc, KeyboardSettings.KEY_EFFECT_PER_THEME) { build() })
    }

    init {
        build()
        activity.themeDependentRefreshers += ::build
        activity.changeables.addArranged(KeyEffects.KEY, SettingsGroup.APPEARANCE, R.string.key_effect) { activity.arrangedIf(KeyEffects.isChanged(activity)) }
    }

    private fun build(): Unit = with(activity) {
        choices.removeAllViews()
        val theme = shownThemeSlot.pick(this)
        val effect = KeyEffects.of(this, theme)
        val about = if (KeyboardSettings.KEY_EFFECT_PER_THEME.get(this)) getString(R.string.key_effect_of_theme, nameOf(theme)) else getString(R.string.key_effect_desc)
        val styles = listOf(
            KeyEffects.OFF to getString(R.string.key_effect_none),
            KeyEffects.RIPPLE to getString(R.string.key_effect_ripple),
            KeyEffects.BOUNCE to getString(R.string.key_effect_bounce),
            KeyEffects.PARTICLES to getString(R.string.key_effect_particles)
        )
        choices.addView(titledSection(
            R.string.key_effect, subsectionSubtitle(about),
            choiceButtons(styles, effect.style, radiusDp = 20) {
                KeyEffects.change(this, theme) { copy(style = it) }
                build()
            },
            topDp = 0, bottomDp = 10
        ))
        if (effect.style == KeyEffects.OFF) return@with
        if (effect.style != KeyEffects.BOUNCE) {
            choices.addView(lookColors(R.string.key_effect_color, R.string.key_light_color_desc, KeyEffects.COLOR.of(theme), ::build))
        }
        choices.addView(sliderRow(R.string.key_effect_strength, R.string.key_effect_strength_desc, KeyEffects.STRENGTH.of(theme), "%").apply {
            setPadding(0, dp(12), 0, 0)
        })
    }
}
