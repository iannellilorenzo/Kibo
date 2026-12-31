package com.iannox.kibo.themes

import android.content.Context
import com.iannox.kibo.fonts.FontFace
import com.iannox.kibo.fonts.FontFiles
import com.iannox.kibo.fonts.FontReader
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.hexOf
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.orNull
import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One of [OwnThemes] as a file to pass around, photo and font included. */
internal object ThemeFile {
    // JSON, which messaging apps hand back to Kibo: a type of its own they would call unknown.
    const val MIME = "application/json"
    private const val FORMAT = "kibo-theme"

    /** What a file holds: a theme with no number, photo nor [KeyFonts.isOwn] font of this phone yet, its picture and its font. */
    class Content(val theme: OwnTheme, val photo: ByteArray?, val font: FontReader.Family?, val motion: ByteArray?)

    fun write(theme: OwnTheme, photo: ByteArray?, font: FontReader.Family? = null, motion: ByteArray? = null): String = JSONObject()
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
        .put("motion", motion?.let(Base64.getEncoder()::encodeToString))
        .put("sound", theme.sound)
        .put("style", theme.look?.run { style.name.lowercase() })
        .put("clear", theme.look?.clearPct)
        .put("depth", theme.look?.depthDp)
        .put("backdrop", theme.look?.backdropPct)
        .put("second", theme.look?.second?.takeIf { it != BoxLook.AS_ACCENT }?.let(::hexOf))
        .put("frost", theme.look?.frostPct)
        .put("bend", theme.look?.bendPct)
        .put("corners", theme.shape?.radiusDp)
        .put("gap", theme.shape?.gapDp)
        .put("borders", theme.shape?.hasBorders)
        .put("androidFont", theme.font.takeUnless(KeyFonts::isOwn))
        .put("font", font?.let(::write))
        .toString(2)

    fun write(font: FontReader.Family): JSONObject =
        JSONObject().put("name", font.name).put("files", JSONArray(font.files.files.map(Base64.getEncoder()::encodeToString)))

    /** Null for what is not a theme. */
    fun read(json: String): Content? {
        val root = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return null
        }
        if (root.optString("format") != FORMAT) return null
        fun color(key: String) = root.optString(key).takeIf(HEX::matches)?.let { opaque(it.drop(1).toInt(16)) }
        fun value(key: String, of: OwnThemes.Field) = of.clamp(root.optInt(key, of.default))
        val theme = OwnTheme(
            id = 0,
            name = name(root),
            background = color("background") ?: return null,
            keys = color("keys") ?: return null,
            text = color("letters") ?: return null,
            accent = color("accent") ?: return null,
            keyOpacity = value("keyOpacity", OwnThemes.KEY_OPACITY),
            veil = value("veil", OwnThemes.VEIL),
            photoPosition = value("photoPosition", OwnThemes.PHOTO_POSITION),
            font = root.optInt("androidFont").takeUnless(KeyFonts::isOwn) ?: KeyFonts.USUAL,
            sound = OwnThemes.soundOf(root.optInt("sound")),
            look = OwnThemes.lookOf(
                UiStyle.entries.find { it.name.lowercase() == root.optString("style") }, value("clear", OwnThemes.CLEAR), value("depth", OwnThemes.DEPTH),
                value("backdrop", OwnThemes.BACKDROP), color("second"), value("frost", OwnThemes.FROST), value("bend", OwnThemes.BEND)
            ),
            shape = if (root.has("corners")) KeyShape(value("corners", OwnThemes.RADIUS), value("gap", OwnThemes.GAP), root.optBoolean("borders")) else null
        )
        fun bytes(key: String) = try {
            root.optString(key).takeIf { it.isNotEmpty() }?.let(Base64.getDecoder()::decode)
        } catch (_: IllegalArgumentException) {
            null
        }
        return Content(theme, bytes("photo"), root.optJSONObject("font")?.let(::readFont), bytes("motion"))
    }

    private fun name(of: JSONObject, longest: Int = MAX_NAME) = cleanEntryField(of.optString("name").replace(UNPRINTABLE, "")).take(longest)

    fun readFont(font: JSONObject): FontReader.Family? = orNull {
        // Broken in any way a file can be: the theme or the backup does without it.
        val files = font.getJSONArray("files")
        // A font takes no more than two: any others would only fill the memory.
        val faces = List(minOf(files.length(), 2)) { FontFace.read(Base64.getDecoder().decode(files.getString(it))).single() }
        FontReader.Family(name(font, FontFace.MAX_NAME).ifEmpty { faces[0].fullName }, FontFiles(faces.map { it.toFile() }, faces[0].isVariable))
    }

    fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "shared_themes")

    /** Leaves [theme] where another app can be let in to read it, which one that is offline does later. */
    fun prepare(context: Context, theme: OwnTheme): File {
        val folder = folder(context).readyToShare()
        val name = theme.name.take(MAX_NAME).map { if (it.isLetterOrDigit() || it in " -_") it else '_' }.joinToString("").trim()
        return File(folder, "${name.ifEmpty { "Kibo" }}.kibo-theme.json").apply {
            val font = KeyFonts.export(context, theme.font)?.takeIf { font -> font.files.files.sumOf { it.size } <= MAX_FONT_BYTES }
            writeText(write(theme, ThemePhotos.read(context, theme.photo), font, ThemePhotos.readMotion(context, theme.photo)))
        }
    }

    private val HEX = Regex("#[0-9A-Fa-f]{6}")

    // Line breaks, and the marks that turn the direction of the text around them.
    private val UNPRINTABLE = Regex("[\\p{Cc}\u200E\u200F\u2028-\u202E\u2066-\u2069]")
    private const val MAX_NAME = 40
    // Past it, few apps would take the file and Kibo would not read it back.
    private const val MAX_FONT_BYTES = 6 * 1024 * 1024
}

private const val SHARED_KEPT_MS = 24 * 60 * 60 * 1000L

/** For a file another app is let in to read, without the ones shared long ago. */
internal fun File.readyToShare() = apply {
    mkdirs()
    listFiles { file -> file.lastModified() < System.currentTimeMillis() - SHARED_KEPT_MS }?.forEach { it.delete() }
}
