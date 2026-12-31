package com.iannox.kibo.themes

import android.content.Context
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.prefs.BoolSetting
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.IntValue
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection

/** A look every theme can have its own of, or all share, kept in the setting [key]. */
internal abstract class ThemeLooks<T : Any>(private val key: String, protected val default: T) {
    protected abstract val perTheme: BoolSetting

    /** The look in the fields [write] stored, the first one being whose it is. Null if there is none: it may come from a newer Kibo's backup. */
    protected abstract fun read(fields: List<String>): T?
    protected abstract fun write(look: T): List<Int>

    protected open fun shared(context: Context): T = all(context)[SHARED] ?: default
    protected open fun setShared(context: Context, look: T) = store(context, all(context) + (SHARED to look))

    /** A theme that never had one of its own starts from the one they share. */
    fun of(context: Context, theme: ThemePick): T =
        (if (perTheme.get(context)) all(context)[theme.storedName] else null) ?: shared(context)

    fun change(context: Context, theme: ThemePick, edit: T.() -> T) {
        val look = of(context, theme).edit()
        if (perTheme.get(context)) store(context, all(context) + (theme.storedName to look)) else setShared(context, look)
    }

    /** Whether some look that shows is not the one from the start. */
    fun isChanged(context: Context): Boolean =
        shared(context) != default || perTheme.get(context) && (all(context) - SHARED).values.any { it != default }

    open fun reset(context: Context) = KiboPrefs.prefs(context).edit().remove(key).apply()

    /** The next theme made may get the number of the one deleted. Returns what gives its look back to a theme, by its number. */
    fun forgetOwnTheme(context: Context, id: Int): (Int) -> Unit {
        val name = ThemePick(ThemeSettings.THEME_OWN, id).storedName
        val look = all(context)[name] ?: return {}
        store(context, all(context) - name)
        return { back -> store(context, all(context) + (ThemePick(ThemeSettings.THEME_OWN, back).storedName to look)) }
    }

    /** Has the theme of the user's numbered [to] look as the one it is a copy of. */
    fun copyOwnTheme(context: Context, from: Int, to: Int) {
        val looks = all(context)
        val look = looks[ThemePick(ThemeSettings.THEME_OWN, from).storedName] ?: return
        store(context, looks + (ThemePick(ThemeSettings.THEME_OWN, to).storedName to look))
    }

    private fun all(context: Context): Map<String, T> =
        KiboPrefs.prefs(context).getString(key, null).orEmpty().split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            read(fields)?.let { fields[0] to it }
        }.toMap()

    private fun store(context: Context, looks: Map<String, T>) = KiboPrefs.prefs(context).edit()
        .putString(key, looks.entries.joinToString(ENTRY_SEP) { (owner, look) -> (listOf(owner) + write(look)).joinToString(SEP) })
        .apply()

    /** A number of the look, for a slider or a color picker. */
    inner class Field(private val range: IntRange, private val read: (T) -> Int, private val write: T.(Int) -> T) {
        private val default = read(this@ThemeLooks.default)

        /** The one stored [at] a place in the fields. */
        fun readFrom(fields: List<String>, at: Int) = (fields.getOrNull(at)?.toIntOrNull() ?: default).coerceIn(range)

        fun of(theme: ThemePick) = object : IntValue {
            override val min = range.first
            override val max = range.last
            override val default = this@Field.default
            override fun get(context: Context) = read(of(context, theme))
            override fun set(context: Context, value: Int) = change(context, theme) { write(value.coerceIn(range)) }
        }
    }

    protected fun color(read: (T) -> Int, write: T.(Int) -> T) = Field(Int.MIN_VALUE..Int.MAX_VALUE, read, write)

    companion object {
        // Neither is opaque, as every color picked is.
        const val THEME_COLOR = 0
        const val RAINBOW = 1

        private const val SHARED = "all"
    }
}

/** The color of a look: the theme's, all of them, or one of the user's own. */
internal fun SettingsActivity.lookColors(title: Int, about: Int, color: IntValue, onPick: () -> Unit): View = column {
    val current = color.get(context)
    val pickedByHand = current != ThemeLooks.THEME_COLOR && current != ThemeLooks.RAINBOW
    val colors = listOf(
        ThemeLooks.THEME_COLOR to getString(R.string.key_light_theme_color),
        ThemeLooks.RAINBOW to getString(R.string.key_light_rainbow),
        (if (pickedByHand) current else SuggestionSettings.DEFAULT_SUGGESTION_ACCENT_COLOR) to getString(R.string.key_light_one_color)
    )
    addView(titledSection(
        title, subsectionSubtitle(getString(about)),
        choiceButtons(colors, current, radiusDp = 20) {
            color.set(context, it)
            onPick()
        },
        topDp = 0, bottomDp = 10
    ))
    if (pickedByHand) addView(colorSwatches(title, color))
}
