package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.themes.ThemeLooks

/** What a swipe leaves behind the finger. */
internal data class GlideTrail(
    /** One of [GlideTrails]' styles. */
    val style: Int,
    /** An opaque color or [ThemeLooks.RAINBOW]. Themes that set the accent put theirs in place of a color. */
    val color: Int
)

/** The [GlideTrail] of each theme, or the one they share, which is older and in settings of its own. */
internal object GlideTrails : ThemeLooks<GlideTrail>(GlideTrails.KEY, GlideTrail(GlideTrails.TAPERED, GlideTrails.DEFAULT_COLOR)) {
    const val KEY = "glide_trails"

    const val TAPERED = 0
    const val SMOOTH = 1
    const val NEON = 2
    const val DOTS = 3
    const val SPARKS = 4

    const val DEFAULT_COLOR = 0xFF4F8EF7.toInt()

    val COLOR = color(GlideTrail::color) { copy(color = it) }

    override val perTheme get() = GlideSettings.GLIDE_TRAIL_PER_THEME

    override fun shared(context: Context) = GlideTrail(GlideSettings.GLIDE_TRAIL_STYLE.get(context), GlideSettings.GLIDE_TRAIL_COLOR.get(context))

    override fun setShared(context: Context, look: GlideTrail) {
        GlideSettings.GLIDE_TRAIL_STYLE.set(context, look.style)
        GlideSettings.GLIDE_TRAIL_COLOR.set(context, look.color)
    }

    override fun reset(context: Context) {
        super.reset(context)
        setShared(context, GlideTrail(TAPERED, DEFAULT_COLOR))
    }

    override fun read(fields: List<String>): GlideTrail? {
        val style = fields.getOrNull(1)?.toIntOrNull()?.takeIf { it in TAPERED..SPARKS } ?: return null
        return GlideTrail(style, COLOR.readFrom(fields, 2))
    }

    override fun write(look: GlideTrail) = listOf(look.style, look.color)
}
