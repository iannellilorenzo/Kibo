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
    class Content(
        val theme: OwnTheme, val photo: ByteArray?, val font: FontReader.Family?, val motion: ByteArray?, val waiting: List<Waiting> = emptyList()
    )

    /** One of the photos that take turns with the first. */
    class Waiting(val photo: ByteArray, val motion: ByteArray?, val colors: ThemeColors, val place: PhotoPlace = PhotoPlace())

    fun write(
        theme: OwnTheme, photo: ByteArray?, font: FontReader.Family? = null, motion: ByteArray? = null, waiting: List<Waiting> = emptyList()
    ): String = JSONObject()
        .put("format", FORMAT)
        .put("version", 1)
        .put("name", theme.name)
        .put(theme.colors)
        .put("keyOpacity", theme.keyOpacity)
        .put("veil", theme.veil)
        .put("photoPosition", theme.place.percent)
        .put("photoPlace", write(theme.place))
        .put("photo", photo?.let(::encoded))
        .put("motion", motion?.let(::encoded))
        .put("morePhotos", if (waiting.isEmpty()) null else JSONArray(waiting.map { more ->
            JSONObject().put(more.colors).put("photo", encoded(more.photo)).put("motion", more.motion?.let(::encoded))
                .put("photoPlace", write(more.place))
        }))
        .put("hourly", theme.turns.isHourly.takeIf { it })
        .put("sameColors", true.takeIf { !theme.turns.hasOwnColors })
        .put("scene", Scene.of(theme.scene)?.name?.lowercase() ?: NO_SCENE.takeIf { theme.scene == Scene.NONE })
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

    private fun JSONObject.put(colors: ThemeColors) = put("background", hexOf(colors.background)).put("keys", hexOf(colors.keys))
        .put("letters", hexOf(colors.text)).put("accent", hexOf(colors.accent))

    private fun colorsIn(json: JSONObject): ThemeColors? {
        fun color(key: String) = colorIn(json, key)
        return ThemeColors(color("background") ?: return null, color("keys") ?: return null, color("letters") ?: return null, color("accent") ?: return null)
    }

    private fun colorIn(json: JSONObject, key: String) = json.optString(key).takeIf(HEX::matches)?.let { opaque(it.drop(1).toInt(16)) }

    private fun write(place: PhotoPlace) =
        JSONObject().put("x", place.x.toDouble()).put("y", place.y.toDouble()).put("zoom", place.zoom.toDouble())

    private fun placeIn(json: JSONObject) = json.optJSONObject("photoPlace")?.run { PhotoPlace.of(optDouble("x"), optDouble("y"), optDouble("zoom")) }

    private fun encoded(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun bytesIn(json: JSONObject, key: String): ByteArray? = try {
        json.optString(key).takeIf { it.isNotEmpty() }?.let(Base64.getDecoder()::decode)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun write(font: FontReader.Family): JSONObject =
        JSONObject().put("name", font.name).put("files", JSONArray(font.files.files.map(::encoded)))

    /** Null for what is not a theme. */
    fun read(json: String): Content? {
        val root = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return null
        }
        if (root.optString("format") != FORMAT) return null
        val colors = colorsIn(root) ?: return null
        fun value(key: String, of: OwnThemes.Field) = of.clamp(root.optInt(key, of.default))
        val place = placeIn(root) ?: PhotoPlace.at(root.optInt("photoPosition", 50))
        val theme = OwnTheme(
            id = 0,
            name = name(root),
            background = colors.background,
            keys = colors.keys,
            text = colors.text,
            accent = colors.accent,
            keyOpacity = value("keyOpacity", OwnThemes.KEY_OPACITY),
            veil = value("veil", OwnThemes.VEIL),
            place = place,
            font = root.optInt("androidFont").takeUnless(KeyFonts::isOwn) ?: KeyFonts.USUAL,
            sound = OwnThemes.soundOf(root.optInt("sound")),
            look = OwnThemes.lookOf(
                UiStyle.entries.find { it.name.lowercase() == root.optString("style") }, value("clear", OwnThemes.CLEAR), value("depth", OwnThemes.DEPTH),
                value("backdrop", OwnThemes.BACKDROP), colorIn(root, "second"), value("frost", OwnThemes.FROST), value("bend", OwnThemes.BEND)
            ),
            shape = if (root.has("corners")) KeyShape(value("corners", OwnThemes.RADIUS), value("gap", OwnThemes.GAP), root.optBoolean("borders")) else null,
            scene = root.optString("scene").let { name ->
                if (name == NO_SCENE) Scene.NONE else Scene.entries.find { it.name.lowercase() == name }?.number ?: OwnTheme.SCENE_AS_OTHERS
            },
            turns = PhotoTurns(isHourly = root.optBoolean("hourly"), hasOwnColors = !root.optBoolean("sameColors"))
        )
        return Content(theme, bytesIn(root, "photo"), root.optJSONObject("font")?.let(::readFont), bytesIn(root, "motion"), waitingIn(root, place))
    }

    private fun waitingIn(root: JSONObject, usual: PhotoPlace): List<Waiting> {
        val all = root.optJSONArray("morePhotos") ?: return emptyList()
        return (0 until minOf(all.length(), PhotoTurns.MOST - 1)).mapNotNull(all::optJSONObject).mapNotNull { more ->
            Waiting(
                bytesIn(more, "photo") ?: return@mapNotNull null, bytesIn(more, "motion"), colorsIn(more) ?: return@mapNotNull null,
                placeIn(more) ?: usual
            )
        }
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
            val photo = ThemePhotos.read(context, theme.photo)
            val motion = ThemePhotos.readMotion(context, theme.photo)
            val taken = (photo?.size ?: 0) + (motion?.size ?: 0) + (font?.files?.files?.sumOf { it.size } ?: 0)
            writeText(write(theme, photo, font, motion, waitingOf(context, theme, MAX_BYTES - taken)))
        }
    }

    /** All of them: those that move do as long as there is [room], and then stand still. */
    private fun waitingOf(context: Context, theme: OwnTheme, room: Int): List<Waiting> {
        val stills = theme.turns.waiting.mapNotNull { waiting -> ThemePhotos.read(context, waiting.photo)?.let { waiting to it } }
        var left = room - stills.sumOf { (_, photo) -> photo.size }
        return stills.map { (waiting, photo) ->
            val motion = ThemePhotos.readMotion(context, waiting.photo)?.takeIf { it.size <= left }
            left -= motion?.size ?: 0
            Waiting(photo, motion, waiting.colors, waiting.place)
        }
    }

    private val HEX = Regex("#[0-9A-Fa-f]{6}")

    // Line breaks, and the marks that turn the direction of the text around them.
    private val UNPRINTABLE = Regex("[\\p{Cc}\u200E\u200F\u2028-\u202E\u2066-\u2069]")
    private const val MAX_NAME = 40
    private const val NO_SCENE = "none"
    /** Of all that is in it, which takes a third more once written: Kibo reads back no more than 20 MB. */
    private const val MAX_BYTES = 14 * 1024 * 1024
    // Past it, few apps would take the file and Kibo would not read it back.
    private const val MAX_FONT_BYTES = 6 * 1024 * 1024
}

private const val SHARED_KEPT_MS = 24 * 60 * 60 * 1000L

/** For a file another app is let in to read, without the ones shared long ago. */
internal fun File.readyToShare() = apply {
    mkdirs()
    listFiles { file -> file.lastModified() < System.currentTimeMillis() - SHARED_KEPT_MS }?.forEach { it.delete() }
}
