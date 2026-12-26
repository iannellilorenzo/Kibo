package com.iannox.kibo

import android.content.Context
import com.iannox.kibo.KiboPrefs.ENTRY_SEP
import com.iannox.kibo.KiboPrefs.SEP

/** How the keys light up when one is pressed. */
internal data class KeyLight(
    /** One of [KeyLights]' styles. */
    val style: Int = KeyLights.OFF,
    /** An opaque color, or [KeyLights.THEME_COLOR] or [KeyLights.RAINBOW]. */
    val color: Int = KeyLights.THEME_COLOR,
    val strength: Int = KeyLights.STRENGTH.default,
    val speed: Int = KeyLights.SPEED.default,
    /** How far it goes, of the keyboard's width. */
    val reach: Int = KeyLights.REACH.default
)

/** The [KeyLight] of each theme, or the one they share. */
internal object KeyLights {
    const val KEY = "key_lights"

    const val OFF = 0
    /** Only the key pressed. */
    const val GLOW = 1
    /** A ring that spreads from it. */
    const val WAVE = 2
    /** Its row and its column. */
    const val CROSS = 3

    // Neither is opaque, as every color picked is.
    const val THEME_COLOR = 0
    const val RAINBOW = 1

    private const val SHARED = "all"

    val STRENGTH = Field(20..100, 60, KeyLight::strength) { copy(strength = it) }
    val SPEED = Field(50..200, 100, KeyLight::speed) { copy(speed = it) }
    val REACH = Field(20..100, 60, KeyLight::reach) { copy(reach = it) }
    val COLOR = Field(Int.MIN_VALUE..Int.MAX_VALUE, THEME_COLOR, KeyLight::color) { copy(color = it) }

    /** A number every light has. */
    class Field(
        private val range: IntRange,
        val default: Int,
        private val read: (KeyLight) -> Int,
        private val write: KeyLight.(Int) -> KeyLight
    ) {
        fun clamp(value: Int?) = (value ?: default).coerceIn(range)

        fun of(theme: ThemePick) = object : KiboPrefs.IntValue {
            override val min = range.first
            override val max = range.last
            override val default = this@Field.default
            override fun get(context: Context) = read(of(context, theme))
            override fun set(context: Context, value: Int) = change(context, theme) { write(clamp(value)) }
        }
    }

    /** A theme that never had one of its own starts from the one they share. */
    fun of(context: Context, theme: ThemePick): KeyLight = all(context).let { it[ownerOf(context, theme)] ?: it[SHARED] ?: KeyLight() }

    fun change(context: Context, theme: ThemePick, edit: KeyLight.() -> KeyLight) =
        store(context, all(context) + (ownerOf(context, theme) to of(context, theme).edit()))

    /** The next theme made may get the number of the one deleted. */
    fun forgetOwnTheme(context: Context, id: Int) = store(context, all(context) - nameOf(ThemePick(KiboPrefs.THEME_OWN, id)))

    private fun ownerOf(context: Context, theme: ThemePick) = if (KiboPrefs.KEY_LIGHT_PER_THEME.get(context)) nameOf(theme) else SHARED

    private fun nameOf(theme: ThemePick) = if (theme.mode == KiboPrefs.THEME_OWN) "own${theme.own}" else "${theme.mode}"

    private fun all(context: Context): Map<String, KeyLight> =
        KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            fun number(at: Int) = fields.getOrNull(at)?.toIntOrNull()
            // It may come from a backup of a Kibo with more styles.
            val style = number(1)?.takeIf { it in OFF..CROSS } ?: return@mapNotNull null
            fields[0] to KeyLight(style, COLOR.clamp(number(2)), STRENGTH.clamp(number(3)), SPEED.clamp(number(4)), REACH.clamp(number(5)))
        }.toMap()

    private fun store(context: Context, lights: Map<String, KeyLight>) = KiboPrefs.prefs(context).edit()
        .putString(KEY, lights.entries.joinToString(ENTRY_SEP) { (owner, light) ->
            light.run { listOf(owner, style, color, strength, speed, reach) }.joinToString(SEP)
        })
        .apply()
}
