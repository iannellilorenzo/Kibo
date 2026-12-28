package com.iannox.kibo.keyboard

import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.themes.ThemeLooks

/** How the keys light up when one is pressed. */
internal data class KeyLight(
    /** One of [KeyLights]' styles. */
    val style: Int = KeyLights.OFF,
    /** An opaque color, or [ThemeLooks.THEME_COLOR] or [ThemeLooks.RAINBOW]. */
    val color: Int = ThemeLooks.THEME_COLOR,
    val strength: Int = 60,
    val speed: Int = 100,
    /** How far it goes, of the keyboard's width. */
    val reach: Int = 60
)

/** The [KeyLight] of each theme, or the one they share. */
internal object KeyLights : ThemeLooks<KeyLight>(KeyLights.KEY, KeyLight()) {
    const val KEY = "key_lights"

    const val OFF = 0
    /** Only the key pressed. */
    const val GLOW = 1
    /** A ring that spreads from it. */
    const val WAVE = 2
    /** Its row and its column. */
    const val CROSS = 3

    val STRENGTH = Field(20..100, KeyLight::strength) { copy(strength = it) }
    val SPEED = Field(50..200, KeyLight::speed) { copy(speed = it) }
    val REACH = Field(20..100, KeyLight::reach) { copy(reach = it) }
    val COLOR = color(KeyLight::color) { copy(color = it) }

    override val perTheme get() = KiboPrefs.KEY_LIGHT_PER_THEME

    override fun read(fields: List<String>): KeyLight? {
        val style = fields.getOrNull(1)?.toIntOrNull()?.takeIf { it in OFF..CROSS } ?: return null
        return KeyLight(style, COLOR.readFrom(fields, 2), STRENGTH.readFrom(fields, 3), SPEED.readFrom(fields, 4), REACH.readFrom(fields, 5))
    }

    override fun write(look: KeyLight) = look.run { listOf(style, color, strength, speed, reach) }
}
