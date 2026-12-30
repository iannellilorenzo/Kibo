package com.iannox.kibo.themes

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.graphics.text.TextRunShaper
import android.text.TextPaint
import com.iannox.kibo.R
import com.iannox.kibo.fonts.FontFiles
import com.iannox.kibo.fonts.FontReader
import java.io.File
import java.io.IOException

/** A font in the weights the keyboard writes with: [text] for the words over the keys. */
internal class KeyFont(val text: Typeface) {
    val letters: Typeface = Typeface.create(text, FontReader.LETTERS_WEIGHT, false)
    val labels: Typeface = Typeface.create(text, FontReader.LABELS_WEIGHT, false)
}

/** The fonts for the keys: those that come with Android, and the user's own by a number past [FIRST_OWN]. */
internal object KeyFonts {
    /** For a theme: the one picked for the whole keyboard. */
    const val USUAL = 0
    const val KIBO = 1

    // Pixel phones ship Google Sans Text as a system font family, as Gboard uses; elsewhere
    // the lookup falls back to the default sans-serif.
    private val SYSTEM = listOf(
        Triple(KIBO, "google-sans-text", R.string.font_kibo),
        Triple(2, "monospace", R.string.font_monospace),
        Triple(3, "serif", R.string.font_serif),
        Triple(4, "sans-serif-condensed", R.string.font_condensed),
        Triple(5, "casual", R.string.font_casual),
        Triple(6, "cursive", R.string.font_cursive)
    )
    private const val FIRST_OWN = 100
    private const val NAME = "name"
    private const val VARIABLE = "variable"
    private val WEIGHTS = listOf(FontReader.LETTERS_WEIGHT, FontReader.LABELS_WEIGHT)

    private val loaded = HashMap<Int, KeyFont>()

    // Not the lock of the others: the keyboard must not wait for a large font to be written.
    private val adding = Any()

    private fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "key_fonts")

    private fun folder(context: Context, id: Int) = File(folder(context), "$id")

    fun isOwn(id: Int) = id >= FIRST_OWN

    fun own(context: Context): List<Int> =
        folder(context).list().orEmpty().mapNotNull { it.toIntOrNull() }.filter(::isOwn).sorted()

    /** Every font there is, by its number, with its name. */
    fun all(context: Context): List<Pair<Int, String>> {
        val system = SYSTEM.filter { (id, family, _) -> id == KIBO || Typeface.create(family, Typeface.NORMAL) != Typeface.DEFAULT }
        return system.map { (id, _, name) -> id to context.getString(name) } + own(context).mapNotNull { id -> nameOf(context, id)?.let { id to it } }
    }

    fun nameOf(context: Context, id: Int) = File(folder(context, id), NAME).takeIf { it.isFile }?.readText()

    /** The font of [theme], or else the one for the whole keyboard. */
    fun of(context: Context, theme: ThemePick): KeyFont {
        val ofTheme = if (theme.mode == ThemeSettings.THEME_OWN) OwnThemes.find(context, theme.own)?.font else null
        // A backup from another phone may name one that is not here.
        return listOf(ofTheme ?: USUAL, ThemeSettings.KEY_FONT.get(context), KIBO).firstNotNullOf { find(context, it) }
    }

    @Synchronized
    fun find(context: Context, id: Int): KeyFont? {
        loaded[id]?.let { return it }
        val typeface = if (isOwn(id)) {
            try {
                load(folder(context, id))
            } catch (_: IOException) {
                return null
            }
        } else {
            Typeface.create(SYSTEM.find { it.first == id }?.second ?: return null, Typeface.NORMAL)
        }
        return KeyFont(typeface).also { loaded[id] = it }
    }

    private fun load(folder: File): Typeface {
        val variable = File(folder, VARIABLE)
        val fonts = if (variable.exists()) {
            WEIGHTS.map { font(variable, it, "'wght' $it") }
        } else {
            WEIGHTS.map { File(folder, "$it") to it }.filterIndexed { i, (file, _) -> i == 0 || file.exists() }
                .map { (file, weight) -> font(file, weight) }
        }
        val family = FontFamily.Builder(fonts[0]).apply { fonts.drop(1).forEach(::addFont) }.build()
        return Typeface.CustomFallbackBuilder(family).setSystemFallback("sans-serif").build()
    }

    /** Whatever the file says of itself, it is the one for [weight]: Android would thicken or slant it on its own. */
    private fun font(file: File, weight: Int, variation: String? = null): Font = try {
        Font.Builder(file).setWeight(weight).setSlant(FontStyle.FONT_SLANT_UPRIGHT).setFontVariationSettings(variation).build()
    } catch (e: IllegalArgumentException) {
        // What Android has for a file whose outlines it cannot read.
        throw IOException("Not a font for Android", e)
    }

    /** Keeps [font] where the keyboard reads it even before the phone is unlocked. Returns its number, null if it has no letters. */
    fun add(context: Context, font: FontReader.Family): Int? = synchronized(adding) {
        own(context).find { nameOf(context, it) == font.name && files(context, it)?.sameAs(font.files) == true }?.let { return it }
        // Numbered by the clock: a theme brought here from another phone must not find another font under its number.
        val id = maxOf((System.currentTimeMillis() / 1000).toInt(), (own(context).lastOrNull() ?: 0) + 1)
        return if (keep(context, id, font)) id else null
    }

    /** One that came with a backup, whose themes know it by its [id]. Returns whether it is one more. */
    fun restore(context: Context, id: Int, font: FontReader.Family): Boolean = synchronized(adding) {
        !folder(context, id).exists() && keep(context, id, font)
    }

    /** Returns false for one without letters. */
    private fun keep(context: Context, id: Int, font: FontReader.Family): Boolean {
        val unfinished = File(folder(context), "new")
        // Kibo may have been closed halfway through the last one.
        unfinished.deleteRecursively()
        unfinished.mkdirs()
        try {
            val names = if (font.files.isVariable) listOf(VARIABLE) else WEIGHTS.map { "$it" }
            for ((name, bytes) in names.zip(font.files.files)) File(unfinished, name).writeBytes(bytes)
            File(unfinished, NAME).writeText(font.name)
            if (!hasLetters(unfinished)) return false
            if (!unfinished.renameTo(folder(context, id))) throw IOException("Font not kept")
            return true
        } finally {
            unfinished.deleteRecursively()
        }
    }

    /** Fonts of icons alone would leave the keys as they are. */
    private fun hasLetters(folder: File): Boolean {
        val paint = TextPaint().apply { typeface = load(folder) }
        val letter = TextRunShaper.shapeTextRun("a", 0, 1, 0, 1, 0f, 0f, false, paint)
        return letter.glyphCount() > 0 && letter.getFont(0).file?.parentFile == folder
    }

    /** One of the user's own as it is kept, for a theme to take along. */
    fun export(context: Context, id: Int): FontReader.Family? =
        if (isOwn(id)) nameOf(context, id)?.let { name -> files(context, id)?.let { FontReader.Family(name, it) } } else null

    fun bytesOf(context: Context, id: Int): Long = folder(context, id).listFiles().orEmpty().sumOf { it.length() }

    private fun files(context: Context, id: Int): FontFiles? {
        val folder = folder(context, id)
        val variable = File(folder, VARIABLE)
        val isVariable = variable.exists()
        val files = if (isVariable) listOf(variable) else WEIGHTS.map { File(folder, "$it") }.filter { it.exists() }
        return if (files.isEmpty()) null else FontFiles(files.map { it.readBytes() }, isVariable)
    }

    private fun FontFiles.sameAs(other: FontFiles) =
        files.size == other.files.size && files.zip(other.files).all { (here, there) -> here.contentEquals(there) }

    @Synchronized
    fun delete(context: Context, id: Int) {
        for (theme in OwnThemes.all(context)) if (theme.font == id) OwnThemes.change(context, theme.id) { copy(font = USUAL) }
        if (ThemeSettings.KEY_FONT.get(context) == id) ThemeSettings.KEY_FONT.set(context, KIBO)
        loaded.remove(id)
        folder(context, id).deleteRecursively()
    }
}
