package com.iannox.kibo.keyboard

import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.themes.ThemeLooks

/** What a key does under the finger that presses it. */
internal data class KeyEffect(
    /** One of [KeyEffects]' styles. */
    val style: Int = KeyEffects.OFF,
    /** An opaque color, or [ThemeLooks.THEME_COLOR] or [ThemeLooks.RAINBOW]. */
    val color: Int = ThemeLooks.THEME_COLOR,
    val strength: Int = 60
)

/** The [KeyEffect] of each theme, or the one they share. */
internal object KeyEffects : ThemeLooks<KeyEffect>(KeyEffects.KEY, KeyEffect()) {
    const val KEY = "key_effects"

    const val OFF = 0
    /** A circle that spreads from the finger. */
    const val RIPPLE = 1
    /** The key sinks and springs back. */
    const val BOUNCE = 2
    /** Specks that fly off and fall. */
    const val PARTICLES = 3

    val STRENGTH = Field(20..100, KeyEffect::strength) { copy(strength = it) }
    val COLOR = color(KeyEffect::color) { copy(color = it) }

    override val perTheme get() = KiboPrefs.KEY_EFFECT_PER_THEME

    override fun read(fields: List<String>): KeyEffect? {
        val style = fields.getOrNull(1)?.toIntOrNull()?.takeIf { it in OFF..PARTICLES } ?: return null
        return KeyEffect(style, COLOR.readFrom(fields, 2), STRENGTH.readFrom(fields, 3))
    }

    override fun write(look: KeyEffect) = look.run { listOf(style, color, strength) }
}
