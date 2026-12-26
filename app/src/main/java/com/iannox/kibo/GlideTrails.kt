package com.iannox.kibo

import android.content.Context
import com.iannox.kibo.KiboPrefs.ENTRY_SEP
import com.iannox.kibo.KiboPrefs.SEP

/** What a swipe leaves behind the finger. */
internal data class GlideTrail(
    /** One of [GlideTrails]' styles. */
    val style: Int,
    /** An opaque color or [GlideTrails.RAINBOW]. Themes that set the accent put theirs in place of a color. */
    val color: Int
)

/** The [GlideTrail] of each theme, or the one they share. */
internal object GlideTrails {
    const val KEY = "glide_trails"

    const val TAPERED = 0
    const val SMOOTH = 1
    const val NEON = 2
    const val DOTS = 3
    const val SPARKS = 4

    // Not opaque, as every color picked is.
    const val RAINBOW = 1

    const val DEFAULT_COLOR = 0xFF4F8EF7.toInt()

    fun of(context: Context, theme: ThemePick): GlideTrail = own(context, theme) ?: shared(context)

    private fun own(context: Context, theme: ThemePick) =
        if (KiboPrefs.GLIDE_TRAIL_PER_THEME.get(context)) all(context)[theme.storedName] else null

    private fun shared(context: Context) = GlideTrail(KiboPrefs.GLIDE_TRAIL_STYLE.get(context), KiboPrefs.GLIDE_TRAIL_COLOR.get(context))

    fun change(context: Context, theme: ThemePick, edit: GlideTrail.() -> GlideTrail) {
        val trail = of(context, theme).edit()
        if (KiboPrefs.GLIDE_TRAIL_PER_THEME.get(context)) {
            store(context, all(context) + (theme.storedName to trail))
        } else {
            KiboPrefs.GLIDE_TRAIL_STYLE.set(context, trail.style)
            KiboPrefs.GLIDE_TRAIL_COLOR.set(context, trail.color)
        }
    }

    fun colorOf(theme: ThemePick) = object : KiboPrefs.IntValue {
        override val min = Int.MIN_VALUE
        override val max = Int.MAX_VALUE
        override val default = DEFAULT_COLOR
        override fun get(context: Context) = of(context, theme).color
        override fun set(context: Context, value: Int) = change(context, theme) { copy(color = value) }
    }

    /** The next theme made may get the number of the one deleted. */
    fun forgetOwnTheme(context: Context, id: Int) = store(context, all(context) - ThemePick(KiboPrefs.THEME_OWN, id).storedName)

    private fun all(context: Context): Map<String, GlideTrail> =
        KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            // It may come from a backup of a Kibo with more styles.
            val style = fields.getOrNull(1)?.toIntOrNull()?.takeIf { it in TAPERED..SPARKS } ?: return@mapNotNull null
            fields[0] to GlideTrail(style, fields.getOrNull(2)?.toIntOrNull() ?: DEFAULT_COLOR)
        }.toMap()

    private fun store(context: Context, trails: Map<String, GlideTrail>) = KiboPrefs.prefs(context).edit()
        .putString(KEY, trails.entries.joinToString(ENTRY_SEP) { (theme, trail) -> listOf(theme, trail.style, trail.color).joinToString(SEP) })
        .apply()
}
