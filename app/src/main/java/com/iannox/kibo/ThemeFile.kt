package com.iannox.kibo

import android.content.Context
import java.io.File
import java.util.Base64
import org.json.JSONException
import org.json.JSONObject

/** One of [OwnThemes] as a file to pass around, photo included. */
internal object ThemeFile {
    // JSON, which messaging apps hand back to Kibo: a type of its own they would call unknown.
    const val MIME = "application/json"
    private const val FORMAT = "kibo-theme"

    /** What a file holds: a theme with no number nor photo of this phone yet, and its picture. */
    class Content(val theme: OwnTheme, val photo: ByteArray?)

    fun write(theme: OwnTheme, photo: ByteArray?): String = JSONObject()
        .put("format", FORMAT)
        .put("version", 1)
        .put("name", theme.name)
        .put("background", hexOf(theme.background))
        .put("keys", hexOf(theme.keys))
        .put("letters", hexOf(theme.text))
        .put("accent", hexOf(theme.accent))
        .put("keyOpacity", theme.keyOpacity)
        .put("veil", theme.veil)
        .put("photoPosition", theme.photoPosition)
        .put("photo", photo?.let(Base64.getEncoder()::encodeToString))
        .toString(2)

    /** Null for what is not a theme. */
    fun read(json: String): Content? {
        val root = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return null
        }
        if (root.optString("format") != FORMAT) return null
        fun color(key: String) = root.optString(key).takeIf(HEX::matches)?.let { opaque(it.drop(1).toInt(16)) }
        fun value(key: String, of: KiboPrefs.IntValue) = root.optInt(key, of.default).coerceIn(of.min, of.max)
        val theme = OwnTheme(
            id = 0,
            name = KiboPrefs.cleanEntryField(root.optString("name").replace(UNPRINTABLE, "")).take(MAX_NAME),
            background = color("background") ?: return null,
            keys = color("keys") ?: return null,
            text = color("letters") ?: return null,
            accent = color("accent") ?: return null,
            keyOpacity = value("keyOpacity", OwnThemes.KEY_OPACITY),
            veil = value("veil", OwnThemes.VEIL),
            photoPosition = value("photoPosition", OwnThemes.PHOTO_POSITION)
        )
        val photo = try {
            root.optString("photo").takeIf { it.isNotEmpty() }?.let(Base64.getDecoder()::decode)
        } catch (_: IllegalArgumentException) {
            null
        }
        return Content(theme, photo)
    }

    fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "shared_themes")

    /** Leaves [theme] where another app can be let in to read it, which one that is offline does later. */
    fun prepare(context: Context, theme: OwnTheme): File {
        val folder = folder(context)
        folder.mkdirs()
        folder.listFiles { file -> file.lastModified() < System.currentTimeMillis() - KEPT_MS }?.forEach { it.delete() }
        val name = theme.name.take(MAX_NAME).map { if (it.isLetterOrDigit() || it in " -_") it else '_' }.joinToString("").trim()
        return File(folder, "${name.ifEmpty { "Kibo" }}.kibo-theme.json").apply {
            writeText(write(theme, ThemePhotos.read(context, theme.photo)))
        }
    }

    private val HEX = Regex("#[0-9A-Fa-f]{6}")

    // Line breaks, and the marks that turn the direction of the text around them.
    private val UNPRINTABLE = Regex("[\\p{Cc}\u200E\u200F\u2028-\u202E\u2066-\u2069]")
    private const val MAX_NAME = 40
    private const val KEPT_MS = 24 * 60 * 60 * 1000L
}
