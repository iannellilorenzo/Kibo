package com.iannox.kibo.keyboard

import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup


/** Writing by swiping over the keys, and the trail it leaves. */
internal object GlideSettings : SettingsArea() {
    val GLIDE_TRAIL_WIDTH_PCT = int("glide_trail_width_pct", 100, 40..250, SettingsGroup.GLIDE)

    val GLIDE_TYPING_ENABLED = bool("glide_typing_enabled", true, SettingsGroup.GLIDE)

    /** Whether a swipe drawn again where its word was just deleted reads as another one. */
    val SWIPE_AGAIN = bool("swipe_again", true, SettingsGroup.GLIDE)

    /** Whether the word after a swiped one may show that it was read wrong, and put it right. */
    val REVISE_GLIDE = bool("revise_glide", true, SettingsGroup.GLIDE)

    val GLIDE_TRAIL_ENABLED = bool("glide_trail_enabled", true, SettingsGroup.GLIDE)

    // The one every theme shares: see [GlideTrails].
    val GLIDE_TRAIL_STYLE = int("glide_trail_style", GlideTrails.TAPERED, GlideTrails.TAPERED..GlideTrails.SPARKS, SettingsGroup.GLIDE)
    val GLIDE_TRAIL_COLOR = int("glide_trail_color", GlideTrails.DEFAULT_COLOR, group = SettingsGroup.GLIDE)

    /** Whether each theme has a [GlideTrail] of its own. */
    val GLIDE_TRAIL_PER_THEME = bool("glide_trail_per_theme", false, SettingsGroup.GLIDE)

    init {
        kept(GlideTrails.KEY, SettingsGroup.GLIDE)
    }
}
