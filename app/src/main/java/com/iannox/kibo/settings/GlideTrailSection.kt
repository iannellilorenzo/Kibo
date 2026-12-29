package com.iannox.kibo.settings

import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.keyboard.GlideTrail
import com.iannox.kibo.keyboard.GlideTrails
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.themes.ThemeLooks
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.setTreeEnabled
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection

/** The trail of a swipe, in every theme or in the one the keyboard wears. */
internal class GlideTrailSection(private val activity: SettingsActivity) {
    private val show = activity.switchRow(R.string.show_glide_trail, R.string.show_glide_trail_desc, GlideSettings.GLIDE_TRAIL_ENABLED) { refresh() }
    private val choices = activity.column()
    private val perTheme = activity.switchRow(R.string.glide_trail_per_theme, R.string.glide_trail_per_theme_desc, GlideSettings.GLIDE_TRAIL_PER_THEME) { build() }
    private val widthRow = activity.sliderRow(R.string.glide_trail_width, R.string.glide_trail_width_desc, GlideSettings.GLIDE_TRAIL_WIDTH_PCT, "%")
    val view = activity.column {
        addView(show)
        addView(choices)
        addView(widthRow)
        addView(perTheme)
    }

    init {
        build()
        activity.themeDependentRefreshers += ::build
        activity.changeables.addArranged(GlideTrails.KEY, SettingsGroup.GLIDE.name, activity.getString(R.string.glide_trail_style), {
            activity.arrangedIf(GlideTrails.isChanged(activity))
        }) { GlideTrails.reset(activity) }
    }

    /** What is off has nothing to choose. */
    fun refresh() {
        val glideOn = GlideSettings.GLIDE_TYPING_ENABLED.get(activity)
        val trailOn = glideOn && GlideSettings.GLIDE_TRAIL_ENABLED.get(activity)
        show.setTreeEnabled(glideOn)
        choices.setTreeEnabled(trailOn)
        widthRow.setTreeEnabled(trailOn)
        perTheme.setTreeEnabled(trailOn)
    }

    private fun build(): Unit = with(activity) {
        choices.removeAllViews()
        val theme = ThemeSlot.current(this).pick(this)
        val trail = GlideTrails.of(this, theme)
        fun change(edit: GlideTrail.() -> GlideTrail) {
            GlideTrails.change(this, theme, edit)
            build()
        }

        val isPerTheme = GlideSettings.GLIDE_TRAIL_PER_THEME.get(this)
        val about = if (isPerTheme) getString(R.string.glide_trail_of_theme, nameOf(theme)) else getString(R.string.glide_trail_style_desc)
        val styles = listOf(
            GlideTrails.TAPERED to R.string.tapered,
            GlideTrails.SMOOTH to R.string.smooth,
            GlideTrails.NEON to R.string.glide_trail_neon,
            GlideTrails.DOTS to R.string.glide_trail_dots,
            GlideTrails.SPARKS to R.string.glide_trail_sparks
        ).map { (style, name) -> choiceButton(getString(name), style == trail.style) { change { copy(style = style) } } }
        choices.addView(titledSection(
            R.string.glide_trail_style, subsectionSubtitle(about), column { evenRows(styles).forEach(::addView) }, bottomDp = 6
        ))

        val isRainbow = trail.color == ThemeLooks.RAINBOW
        val setsAccent = if (isPerTheme) theme.setsAccent else ThemeSettings.everyThemeSetsAccent(this)
        val plain = if (isRainbow) GlideTrails.DEFAULT_COLOR else trail.color
        val colors = listOf(
            plain to getString(if (setsAccent) R.string.key_light_theme_color else R.string.key_light_one_color),
            ThemeLooks.RAINBOW to getString(R.string.key_light_rainbow)
        )
        val hint = when {
            isRainbow -> R.string.glide_trail_rainbow_desc
            setsAccent -> R.string.color_from_theme
            else -> R.string.trail_color_desc
        }
        choices.addView(titledSection(
            R.string.glide_trail_color, subsectionSubtitle(getString(hint)),
            choiceButtons(colors, trail.color, radiusDp = 20) { change { copy(color = it) } },
            bottomDp = 10
        ))
        if (!isRainbow && !setsAccent) choices.addView(colorSwatches(R.string.trail_color, GlideTrails.COLOR.of(theme)))
        refresh()
    }
}
