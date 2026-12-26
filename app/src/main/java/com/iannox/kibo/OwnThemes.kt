package com.iannox.kibo

import android.content.Context
import com.iannox.kibo.KiboPrefs.ENTRY_SEP
import com.iannox.kibo.KiboPrefs.SEP

/** A theme the user made: four opaque colors the others come from, and maybe a photo under the keys. */
internal data class OwnTheme(
    val id: Int,
    val name: String,
    val background: Int,
    val keys: Int,
    val text: Int,
    val accent: Int,
    /** Which of [ThemePhotos], 0 for none. */
    val photo: Long = 0,
    val keyOpacity: Int = OwnThemes.KEY_OPACITY.default,
    /** How much of [background] covers the photo. */
    val veil: Int = OwnThemes.VEIL.default,
    /** Which part of the photo shows, from its top or left to its other end. */
    val photoPosition: Int = OwnThemes.PHOTO_POSITION.default
) {
    fun palette(hasPhoto: Boolean) = KeyboardPalette(
        background = background,
        keyBg = overPhoto(keys, hasPhoto),
        keyPressed = blend(keys, text, 0.16f),
        keyActionBg = overPhoto(blend(keys, text, 0.1f), hasPhoto),
        keyActionPressed = blend(keys, text, 0.24f),
        keyEnterBg = accent,
        keyEnterPressed = blend(accent, readableOn(accent), 0.16f),
        keyText = text,
        keyEnterText = readableOn(accent),
        borderColor = blend(keys, text, 0.2f),
        popupBg = blend(keys, text, 0.06f),
        // Letters picked for the keys may not show on what is behind them.
        barText = if (contrast(text, background) >= READABLE) text else readableOn(background),
        fadesSpace = false,
        photo = if (hasPhoto) KeyboardPalette.Photo(photo, withAlpha(background, veil * 255 / 100), photoPosition / 100f) else null
    )

    private fun overPhoto(color: Int, hasPhoto: Boolean) = if (hasPhoto) withAlpha(color, keyOpacity * 255 / 100) else color

    val isReadable get() = contrast(text, keys) >= READABLE

    companion object {
        /** The least WCAG asks between large text and what is under it. */
        private const val READABLE = 3f
    }
}

/** The themes the user made, of which [KiboPrefs.OWN_THEME] is on while the theme is [KiboPrefs.THEME_OWN]. */
internal object OwnThemes {
    const val KEY = "own_themes"

    val KEY_OPACITY = field(20..100, 80, OwnTheme::keyOpacity) { copy(keyOpacity = it) }
    val VEIL = field(0..90, 40, OwnTheme::veil) { copy(veil = it) }
    val PHOTO_POSITION = field(0..100, 50, OwnTheme::photoPosition) { copy(photoPosition = it) }

    /** A number of the theme that is on. */
    private fun field(range: IntRange, default: Int, read: (OwnTheme) -> Int, write: OwnTheme.(Int) -> OwnTheme) =
        object : KiboPrefs.IntValue {
            override val min = range.first
            override val max = range.last
            override val default = default
            override fun get(context: Context) = active(context)?.let(read) ?: default
            override fun set(context: Context, value: Int) = change(context) { write(value.coerceIn(range)) }
        }

    fun all(context: Context): List<OwnTheme> =
        KiboPrefs.prefs(context).getString(KEY, null)?.split(ENTRY_SEP)?.mapNotNull(::parse).orEmpty()

    fun active(context: Context): OwnTheme? {
        if (KiboPrefs.THEME_MODE.get(context) != KiboPrefs.THEME_OWN) return null
        val id = KiboPrefs.OWN_THEME.get(context)
        return all(context).find { it.id == id }
    }

    fun select(context: Context, theme: OwnTheme) {
        KiboPrefs.OWN_THEME.set(context, theme.id)
        KiboPrefs.THEME_MODE.set(context, KiboPrefs.THEME_OWN)
    }

    /** A new theme that looks like [palette], turned on. */
    fun add(context: Context, name: String, palette: KeyboardPalette) {
        add(context, OwnTheme(
            id = 0,
            name = KiboPrefs.cleanEntryField(name),
            background = palette.background,
            keys = opaque(palette.keyBg),
            text = palette.keyText,
            accent = palette.keyEnterBg
        ))
    }

    /** Adds [theme] under a number of its own, and turns it on. */
    fun add(context: Context, theme: OwnTheme) {
        val themes = all(context)
        val added = theme.copy(id = (themes.maxOfOrNull { it.id } ?: 0) + 1)
        store(context, themes + added)
        select(context, added)
    }

    /** Changes the theme that is on. */
    fun change(context: Context, edit: OwnTheme.() -> OwnTheme) {
        val old = active(context) ?: return
        val new = old.edit()
        store(context, all(context).map { if (it.id == old.id) new.copy(name = KiboPrefs.cleanEntryField(new.name)) else it })
        if (new.photo != old.photo) dropUnusedPhotos(context)
    }

    fun deleteActive(context: Context) {
        val theme = active(context) ?: return
        store(context, all(context).filter { it.id != theme.id })
        KiboPrefs.THEME_MODE.set(context, KiboPrefs.THEME_MODE.default)
        dropUnusedPhotos(context)
    }

    /** Also those of themes an imported backup replaced, or picked as Settings closed. */
    fun dropUnusedPhotos(context: Context) = ThemePhotos.keepOnly(context, all(context).map { it.photo })

    private fun store(context: Context, themes: List<OwnTheme>) =
        KiboPrefs.prefs(context).edit().putString(KEY, themes.joinToString(ENTRY_SEP, transform = ::serialize)).apply()

    private fun serialize(theme: OwnTheme) = theme.run {
        listOf(id, name, background, keys, text, accent, photo, keyOpacity, veil, photoPosition).joinToString(SEP)
    }

    /** Null for what is not a theme: it may come from a backup edited by hand. */
    private fun parse(entry: String): OwnTheme? {
        val fields = entry.split(SEP)
        if (fields.size != 10) return null
        fun number(at: Int) = fields[at].toIntOrNull()
        fun color(at: Int) = number(at)?.let(::opaque)
        fun value(at: Int, of: KiboPrefs.IntValue) = (number(at) ?: of.default).coerceIn(of.min, of.max)
        return OwnTheme(
            id = number(0) ?: return null,
            name = fields[1],
            background = color(2) ?: return null,
            keys = color(3) ?: return null,
            text = color(4) ?: return null,
            accent = color(5) ?: return null,
            photo = fields[6].toLongOrNull() ?: 0,
            keyOpacity = value(7, KEY_OPACITY),
            veil = value(8, VEIL),
            photoPosition = value(9, PHOTO_POSITION)
        )
    }
}
