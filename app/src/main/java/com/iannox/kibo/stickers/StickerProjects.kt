package com.iannox.kibo.stickers

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.media.openMedia
import com.iannox.kibo.media.writeWhole
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerCut
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerEffect
import com.iannox.kibo.stickers.design.StickerFrame
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.stickers.design.StickerPhoto
import com.iannox.kibo.stickers.design.StickerShade
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.stickers.design.StickerTone
import com.iannox.kibo.stickers.design.StickerTurn
import com.iannox.kibo.stickers.design.Stroke
import com.iannox.kibo.stickers.design.TextBend
import com.iannox.kibo.stickers.design.TextFill
import com.iannox.kibo.stickers.design.Travel
import com.iannox.kibo.stickers.design.float
import com.iannox.kibo.stickers.design.floats
import com.iannox.kibo.stickers.design.strokeIn
import com.iannox.kibo.stickers.design.toJson
import com.iannox.kibo.stickers.editor.StickerDraft
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/** What a sticker was made with. Its picture is apart, as [StickerProjects.source]. */
internal class StickerProject(
    val design: StickerDesign,
    /** Null for a still one. */
    val clip: StickerClip?,
    /** What was already written on the picture. */
    val caption: String
) {
    /** Into [folder], with the pictures of its layers. */
    fun write(folder: File) = write { name, bytes -> File(folder, name).writeBytes(bytes) }

    /** A file at a time, the one that tells of the others last. */
    fun write(put: (name: String, bytes: ByteArray) -> Unit) {
        val layers = design.layers.mapIndexed { i, layer ->
            val picture = "layer$i"
            layer.content.picture?.let { put(picture, it.file) }
            write(layer, picture)
        }
        put(FILE, write(design).put("clip", clip?.let(::write)).put("caption", caption).put("layers", JSONArray(layers)).toString().toByteArray())
    }

    /** Whether it makes nothing of a picture. */
    val isEmpty get() = design.changesNothing && clip == null

    val hasPhotos get() = design.layers.any { it.content.picture != null }

    fun withoutPhotos() = StickerProject(design.withoutPictures(), clip, caption)

    /** Whether all of it is as the editor could leave it: someone else may have written its file, for Kibo to stop at it. */
    val isSound get() = isSound(design) && design.layers.size <= StickerDraft.MAX_LAYERS && design.layers.all(::isSound) && clip?.let(::isSound) != false

    companion object {
        const val FILE = "project.json"

        /** What [write] left in [folder]; null if it is not all there. */
        fun read(folder: File, typeface: (font: Int) -> Typeface): StickerProject? = orNull {
            val root = JSONObject(File(folder, FILE).readText())
            val layers = root.getJSONArray("layers")
            StickerProject(
                readDesign(root).copy(layers = List(layers.length()) { readLayer(layers.getJSONObject(it), folder, typeface) }),
                root.optJSONObject("clip")?.let(::readClip),
                root.optString("caption")
            )
        }

        private fun write(design: StickerDesign): JSONObject = JSONObject()
            .put("cut", write(design.cut))
            .put("quarters", design.turn.quarters).put("mirrored", design.turn.mirrored)
            .put("filter", design.tone.filter.name).put("brightness", design.tone.brightness)
            .put("contrast", design.tone.contrast).put("saturation", design.tone.saturation)
            .put("borderPct", design.borderPct).put("borderColor", design.borderColor).put("background", design.background)
            .put("frameKind", design.frame?.kind?.name).put("frameColor", design.frame?.color).put("framePct", design.frame?.sizePct)
            .put("mask", if (design.mask.isEmpty) null else write(design.mask)).put("effect", design.effect?.let(::write))
            .put("shade", design.shade?.let(::write))

        private fun write(shade: StickerShade) = JSONObject()
            .put("kind", shade.kind.name).put("color", shade.color).put("degrees", shade.degrees)
            .put("distancePct", shade.distancePct).put("softPct", shade.softPct).put("strengthPct", shade.strengthPct)

        private fun readShade(of: JSONObject) = StickerShade(
            StickerShade.Kind.valueOf(of.getString("kind")), of.getInt("color"), of.getInt("degrees"),
            of.getInt("distancePct"), of.getInt("softPct"), of.getInt("strengthPct")
        )

        private fun write(mask: StickerMask) = JSONObject().put("trims", mask.trims).put("rubs", JSONArray(mask.rubs.map {
            JSONObject().put("stroke", it.stroke.toJson()).put("restores", it.restores).put("softPct", it.softPct)
        }))

        private fun readMask(of: JSONObject): StickerMask {
            val rubs = of.getJSONArray("rubs")
            return StickerMask(List(rubs.length()) {
                rubs.getJSONObject(it).run { StickerMask.Rub(strokeIn(getJSONObject("stroke")), getBoolean("restores"), getInt("softPct")) }
            }, of.getBoolean("trims"))
        }

        private fun write(effect: StickerEffect) = JSONObject()
            .put("kind", effect.kind.name).put("colors", JSONArray(effect.colors)).put("amount", effect.amount).put("speedPct", effect.speedPct)
            .put("sizePct", effect.sizePct).put("emoji", effect.emoji).put("overLayers", effect.overLayers).put("inside", effect.inside)

        private fun readEffect(of: JSONObject) = StickerEffect(
            StickerEffect.Kind.valueOf(of.getString("kind")), of.ints("colors"), of.getInt("amount"), of.getInt("speedPct"),
            of.getInt("sizePct"), of.getString("emoji"), of.getBoolean("overLayers"), of.getBoolean("inside")
        )

        private fun readDesign(of: JSONObject) = StickerDesign(
            cut = readCut(of.getJSONObject("cut")),
            turn = StickerTurn(of.getInt("quarters"), of.getBoolean("mirrored")),
            tone = StickerTone(
                StickerTone.Filter.valueOf(of.getString("filter")), of.getInt("brightness"), of.getInt("contrast"), of.getInt("saturation")
            ),
            borderPct = of.getInt("borderPct"),
            borderColor = of.getInt("borderColor"),
            background = of.getInt("background"),
            frame = if (of.has("frameKind")) StickerFrame(StickerFrame.Kind.valueOf(of.getString("frameKind")), of.getInt("frameColor"), of.getInt("framePct")) else null,
            // Neither was there until 0.71.0.
            mask = of.optJSONObject("mask")?.let(::readMask) ?: StickerMask(),
            effect = of.optJSONObject("effect")?.let(::readEffect),
            // Nor this until 0.72.0.
            shade = of.optJSONObject("shade")?.let(::readShade)
        )

        private fun write(cut: StickerCut) = when (cut) {
            StickerCut.Whole -> JSONObject()
            is StickerCut.Frame -> JSONObject().put("frame", cut.shape.name).put("x", cut.x).put("y", cut.y).put("zoom", cut.zoom)
            is StickerCut.Outline -> JSONObject().put("xs", JSONArray(cut.xs.toList())).put("ys", JSONArray(cut.ys.toList()))
        }

        private fun readCut(of: JSONObject) = when {
            of.has("frame") -> StickerCut.Frame(StickerCut.FrameShape.valueOf(of.getString("frame")), of.float("x"), of.float("y"), of.float("zoom"))
            of.has("xs") -> StickerCut.Outline(of.floats("xs"), of.floats("ys"))
            else -> StickerCut.Whole
        }

        private fun write(clip: StickerClip) = JSONObject()
            .put("fromMs", clip.fromMs).put("lengthMs", clip.lengthMs).put("withSound", clip.withSound)
            .put("speedPct", clip.speedPct).put("order", clip.order.name).put("stepMs", clip.stepMs)
            .put("tune", clip.tune.write().ifEmpty { null })

        private fun readClip(of: JSONObject) = StickerClip(
            of.getInt("fromMs"), of.getInt("lengthMs"), of.getBoolean("withSound"),
            of.getInt("speedPct"), StickerClip.Order.valueOf(of.getString("order")), of.getInt("stepMs"),
            SoundTune.read(of.optString("tune"))
        )

        private fun write(layer: StickerLayer, picture: String) = JSONObject()
            .put("x", layer.x).put("y", layer.y).put("sizePct", layer.sizePct).put("angle", layer.angle).put("opacityPct", layer.opacityPct)
            .put("fromPct", layer.timing.fromPct).put("lengthPct", layer.timing.lengthPct)
            .put("entrance", layer.timing.entrance.name).put("leavesToo", layer.timing.leavesToo).put("entranceMs", layer.timing.entranceMs)
            .put("travel", layer.travel?.let(::write)).put("shade", layer.shade?.let(::write))
            .apply {
                when (val content = layer.content) {
                    is StickerText -> put("written", content.written).put("isEmoji", content.isEmoji).put("font", content.look.font)
                        .put("color", content.look.color).put("style", content.look.style.name).put("edge", content.look.edge).put("caps", content.look.caps)
                        .put("curve", content.curve.name).put("bendPct", content.bendPct).put("fill", write(content.look.fill, picture))
                        .put("edgePct", content.look.edgePct).put("rings", JSONArray(content.look.rings.map { JSONObject().put("color", it.color).put("pct", it.pct) }))
                    is StickerPhoto ->
                        put("picture", picture).put("kind", content.kind.name).put("speedPct", content.speedPct).put("design", write(content.design))
                    is StickerDrawing -> put("strokes", JSONArray(content.strokes.map(Stroke::toJson))).put("middleX", content.middleX).put("middleY", content.middleY)
                }
            }

        private fun write(fill: TextFill, picture: String) = when (fill) {
            TextFill.Plain -> null
            is TextFill.Gradient -> JSONObject().put("colors", JSONArray(fill.colors)).put("angle", fill.angle)
            is TextFill.Pattern -> JSONObject().put("pattern", fill.kind.name).put("ink", fill.ink).put("sizePct", fill.sizePct)
            is TextFill.Photo -> JSONObject().put("photo", picture).put("x", fill.x).put("y", fill.y).put("zoom", fill.zoom)
        }

        private fun readFill(of: JSONObject, folder: File) = when {
            of.has("colors") -> TextFill.Gradient(of.ints("colors"), of.getInt("angle"))
            of.has("pattern") -> TextFill.Pattern(TextFill.Pattern.Kind.valueOf(of.getString("pattern")), of.getInt("ink"), of.getInt("sizePct"))
            else -> TextFill.Photo(readPicture(of.getString("photo"), folder), of.float("x"), of.float("y"), of.float("zoom"))
        }

        private fun write(travel: Travel) = JSONObject()
            .put("x", travel.x).put("y", travel.y).put("way", travel.way.name).put("bendPct", travel.bendPct)
            .put("bounces", travel.bounces).put("takesPct", travel.takesPct).put("returns", travel.returns)

        private fun readTravel(of: JSONObject) = Travel(
            of.float("x"), of.float("y"), Travel.Way.valueOf(of.getString("way")), of.getInt("bendPct"),
            of.getInt("bounces"), of.getInt("takesPct"), of.getBoolean("returns")
        )

        private fun readDrawing(of: JSONObject) = StickerDrawing(
            of.getJSONArray("strokes").let { strokes -> List(strokes.length()) { strokeIn(strokes.getJSONObject(it)) } }, of.float("middleX"), of.float("middleY")
        )

        private fun readLayer(of: JSONObject, folder: File, typeface: (font: Int) -> Typeface) = StickerLayer(
            content = when {
                of.has("picture") -> readPhoto(of, folder)
                of.has("strokes") -> readDrawing(of)
                else -> readText(of, folder, typeface)
            },
            x = of.float("x"), y = of.float("y"), sizePct = of.getInt("sizePct"), angle = of.float("angle"), opacityPct = of.getInt("opacityPct"),
            timing = readTiming(of), travel = of.optJSONObject("travel")?.let(::readTravel),
            shade = of.optJSONObject("shade")?.let(::readShade)
        )

        private fun readTiming(of: JSONObject): StickerLayer.Timing {
            val entrance = StickerLayer.Entrance.valueOf(of.getString("entrance"))
            // Until 0.67.0 they all took the same.
            val entranceMs = of.optInt("entranceMs", entrance.usualMs)
            return StickerLayer.Timing(of.getInt("fromPct"), of.getInt("lengthPct"), entrance, of.getBoolean("leavesToo"), entranceMs)
        }

        // Only its name: in a file someone else made, it may be a path to what Kibo keeps elsewhere.
        private fun readPicture(name: String, folder: File) = LayerPicture(File(folder, File(name).name).readBytes())

        private fun readPhoto(of: JSONObject, folder: File) = StickerPhoto(
            readPicture(of.getString("picture"), folder), readKind(of), readDesign(of.getJSONObject("design")), of.getInt("speedPct")
        )

        // Until 0.66.0 it only told whether it was a sticker.
        private fun readKind(of: JSONObject) =
            if (of.optBoolean("isSticker")) StickerPhoto.Kind.STICKER else StickerPhoto.Kind.valueOf(of.optString("kind", StickerPhoto.Kind.PHOTO.name))

        private fun readText(of: JSONObject, folder: File, typeface: (font: Int) -> Typeface): StickerText {
            val font = of.getInt("font")
            // Until 0.70.0 they were of a single color, with an outline at most.
            val rings = of.optJSONArray("rings") ?: JSONArray()
            val look = StickerText.Look(
                font, typeface(font), of.getInt("color"), StickerText.Style.valueOf(of.getString("style")), of.getInt("edge"), of.getBoolean("caps"),
                of.optJSONObject("fill")?.let { readFill(it, folder) } ?: TextFill.Plain, of.optInt("edgePct", StickerText.USUAL_RING_PCT),
                List(rings.length()) { rings.getJSONObject(it).run { StickerText.Ring(getInt("color"), getInt("pct")) } }
            )
            // Until 0.69.0 they were all straight.
            val curve = TextBend.Curve.valueOf(of.optString("curve", TextBend.Curve.NONE.name))
            return StickerText(of.getString("written"), look, of.getBoolean("isEmoji"), curve, of.optInt("bendPct", 50))
        }

        private fun isSound(design: StickerDesign): Boolean = design.borderPct in StickerDesign.BORDERS_PCT &&
            design.frame?.let { it.sizePct in StickerFrame.SIZES_PCT } != false && design.effect?.let(::isSound) != false &&
            design.shade?.let(::isSound) != false &&
            design.mask.rubs.all { it.softPct in StickerMask.SOFT_PCT && isSound(it.stroke) } && design.turn.quarters in 0..3 &&
            design.tone.run { listOf(brightness, contrast, saturation) }.all { it in -100..100 } && when (val cut = design.cut) {
                StickerCut.Whole -> true
                is StickerCut.Frame -> cut.x in 0f..1f && cut.y in 0f..1f && cut.zoom in 1f..StickerCut.MAX_ZOOM
                is StickerCut.Outline -> cut.xs.size == cut.ys.size && (cut.xs + cut.ys).all { it in 0f..1f } && StickerCut.Outline.of(cut.xs, cut.ys) != null
            }

        private fun isSound(effect: StickerEffect) = effect.colors.size in StickerEffect.COLORS && effect.amount in StickerEffect.AMOUNTS &&
            effect.speedPct in StickerEffect.SPEEDS_PCT && effect.sizePct in StickerEffect.SIZES_PCT && effect.emoji.length <= Stroke.MAX_EMOJI_LENGTH

        private fun isSound(shade: StickerShade) = shade.degrees in 0..360 && shade.distancePct in StickerShade.DISTANCES_PCT &&
            shade.softPct in StickerShade.SOFT_PCT && shade.strengthPct in StickerShade.STRENGTHS_PCT

        private fun isSound(layer: StickerLayer) = layer.shade?.let(::isSound) != false && layer.sizePct in StickerLayer.SIZES_PCT && layer.opacityPct in 0..100 &&
            // A drawing may have its middle past the edges.
            layer.x in -10f..10f && layer.y in -10f..10f && layer.angle in -360f..360f &&
            layer.timing.run { fromPct in 0..100 && lengthPct in 1..100 && entranceMs in 1..StickerClip.MAX_MS } &&
            layer.travel?.run { x in -10f..10f && y in -10f..10f && bendPct in -100..100 && bounces in Travel.BOUNCES && takesPct in 1..100 } != false &&
            when (val content = layer.content) {
                is StickerText -> content.written.length <= StickerText.MAX_LENGTH && content.bendPct in -100..100 &&
                    (content.curve != TextBend.Curve.RING || abs(content.bendPct) >= TextBend.MIN_RING_PCT) && isSound(content.look)
                is StickerPhoto -> content.speedPct in 0..200 && isSound(content.design)
                is StickerDrawing -> isNear(content.middleX) && isNear(content.middleY) && content.strokes.all(::isSound)
            }

        private fun isSound(look: StickerText.Look) = look.edgePct in StickerText.RINGS_PCT &&
            look.rings.size <= StickerText.MAX_RINGS && look.rings.all { it.pct in StickerText.RINGS_PCT } && when (val fill = look.fill) {
                TextFill.Plain -> true
                is TextFill.Gradient -> fill.colors.size in TextFill.Gradient.COLORS
                is TextFill.Pattern -> fill.sizePct in TextFill.Pattern.SIZES_PCT
                is TextFill.Photo -> fill.x in 0f..1f && fill.y in 0f..1f && fill.zoom in 1f..TextFill.Photo.MAX_ZOOM
            }

        private fun isSound(stroke: Stroke) = stroke.tip.gapPct in Stroke.GAPS_PCT && stroke.tip.emoji.length <= Stroke.MAX_EMOJI_LENGTH &&
            stroke.xs.size > 0 && stroke.width > 0 && isNear(stroke.width) && (0 until stroke.xs.size).all { isNear(stroke.xs[it]) && isNear(stroke.ys[it]) }

        /** In the units of a drawing: the smallest layer has the furthest points, some thousands off. */
        private fun isNear(units: Float) = units in -50_000f..50_000f

        private fun isSound(clip: StickerClip) =
            clip.fromMs >= 0 && clip.lengthMs in 1..2 * StickerClip.MAX_MS && clip.speedPct in 10..400 && clip.stepMs in 20..500

        private fun JSONObject.ints(name: String) = getJSONArray(name).let { array -> List(array.length(), array::getInt) }
    }
}

/**
 * The [StickerProject] of each of the [Stickers] made in Kibo, with the picture or the video it is of, to open it again
 * and change only a part of it. They never leave the phone: what was cut out of a picture is still there.
 */
internal object StickerProjects {
    /** Before its ending, the name of what a sticker is made of. */
    private const val SOURCE = "source"
    private const val SOUND = "sound.mp4"
    /** Its presence tells that the user gave the sticker another sound, or none. In it is the [SoundFit]: nothing, until there was one. */
    private const val SOUND_CHANGED = "sound_changed"
    private const val SOUND_TUNE = "sound_tune"
    // About half a minute, as phones record them: longer ones would soon fill the phone.
    private const val MAX_SOURCE_BYTES = 64L * 1024 * 1024
    private const val SOURCE_PX = 2048
    private const val UNFINISHED_KEPT_MS = 24 * 60 * 60 * 1000L

    /** The sound a sticker is made with: null for none. One [isAdded] by the user goes on under it, whatever becomes of what moves. */
    data class Sound(
        val file: File?,
        val isAdded: Boolean,
        /** Of one that is not added, only how loud it is. */
        val fit: SoundFit = SoundFit(),
        /** 0 until it is known. */
        val lengthMs: Int = 0
    )

    fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "sticker_projects")

    private fun folder(context: Context, sticker: String) = File(folder(context), sticker)

    /** The picture or the video [sticker] was made of, if it is still here. */
    fun source(context: Context, sticker: String): File? {
        val folder = folder(context, sticker)
        return if (File(folder, StickerProject.FILE).exists()) sourceIn(folder) else null
    }

    /** What [copySource] put in [folder]. */
    fun sourceIn(folder: File): File? = folder.listFiles()?.find { it.nameWithoutExtension == SOURCE }

    fun read(context: Context, sticker: String) = StickerProject.read(folder(context, sticker)) { StickerText.typeface(context, it) }

    /** Null to go by what [source] has. */
    fun sound(context: Context, sticker: String): Sound? {
        val folder = folder(context, sticker)
        val own = File(folder, SOUND)
        val changed = File(folder, SOUND_CHANGED)
        return when {
            // The one kept apart is as it was added: beside the sticker, it lasts as long as that.
            changed.exists() -> Sound(
                listOf(own, StickerSounds.of(File(Stickers.folder(context), sticker))).find(File::exists), isAdded = true, SoundFit.read(changed.readText())
            )
            own.exists() -> Sound(own, isAdded = false, SoundFit(tune = SoundTune.read(File(folder, SOUND_TUNE).takeIf(File::exists)?.readText().orEmpty())))
            else -> null
        }
    }

    /** To another [sound], if it is known apart from the sticker. One that has to be [kept] is, even for a sticker with nothing else here. */
    fun soundChanged(context: Context, sticker: String, sound: File? = null, fit: SoundFit = SoundFit(), kept: Boolean = false) {
        val folder = folder(context, sticker)
        if (!folder.exists() && !(kept && Stickers.file(context, sticker).exists() && folder.mkdirs())) return
        val own = File(folder, SOUND)
        if (sound == null) own.delete() else Stickers.write(context, own) { sound.copyTo(it, overwrite = true) }
        File(folder, SOUND_CHANGED).writeText(fit.write())
    }

    /** What a sticker sounded like until its video had it as [fit] says. */
    fun soundKept(context: Context, sticker: String, sound: StickerSound.Heard, fit: SoundFit) {
        // Deleted from the keyboard meanwhile, nothing would ever clear this away.
        if (!Stickers.file(context, sticker).exists()) return
        val folder = folder(context, sticker).apply { mkdirs() }
        Stickers.write(context, File(folder, SOUND)) { StickerSound.write(it, sound) }
        File(folder, SOUND_CHANGED).writeText(fit.write())
    }

    /** The one added goes as [fit] says now. */
    fun soundRefit(context: Context, sticker: String, fit: SoundFit) = File(folder(context, sticker), SOUND_CHANGED).writeText(fit.write())

    /** What it sounds like by itself goes as [tune] says now. */
    fun soundTuned(context: Context, sticker: String, tune: SoundTune) {
        val folder = folder(context, sticker)
        if (File(folder, SOUND).exists()) File(folder, SOUND_TUNE).writeText(tune.write())
        val file = File(folder, StickerProject.FILE)
        val root = JSONObject(file.readText())
        val clip = root.optJSONObject("clip") ?: return
        clip.put("tune", tune.write().ifEmpty { null })
        file.writeWhole { it.write(root.toString().toByteArray()) }
    }

    /**
     * Puts apart what a sticker is being made of, for [keep] once it is there: by then the right to read [picture]
     * may be gone. Null if it is not to be kept, or can not be.
     */
    fun prepare(context: Context, picture: Uri, movesAs: String?, project: StickerProject, sound: Sound?): File? {
        dropLost(context)
        if (!StickerSettings.STICKER_PROJECTS.get(context)) return null
        val folder = folder(context, "${System.nanoTime()}")
        return try {
            if (!folder.mkdirs()) throw IOException("No folder")
            copySource(context, picture, movesAs, folder)
            if (sound?.isAdded == true) File(folder, SOUND_CHANGED).writeText(sound.fit.write())
            else if (sound != null) File(folder, SOUND_TUNE).writeText(sound.fit.tune.write())
            // Android may have cleared it away: the picture is worth keeping without.
            sound?.file?.takeIf(File::exists)?.copyTo(File(folder, SOUND))
            project.write(folder)
            folder
        } catch (failure: Throwable) {
            // The sticker can do without it, even if it was the memory to end.
            Log.w("Kibo", "Project not kept", failure)
            folder.deleteRecursively()
            null
        }
    }

    /** A still [picture] smaller, if it is large. */
    fun copySource(context: Context, picture: Uri, movesAs: String?, folder: File) {
        val isVideo = Stickers.isVideo(context, picture)
        val isCollage = Collage.isOne(context, picture)
        val ending = when {
            isVideo -> "mp4"
            isCollage -> Collage.ENDING
            movesAs == Stickers.GIF -> "gif"
            else -> "webp"
        }
        val source = File(folder, "$SOURCE.$ending")
        // Saved anew each time, a picture would lose some quality each time.
        if (!isVideo && !isCollage && movesAs == null && !KiboClipboardProvider.isFrom(context, picture)) {
            return source.writeBytes(Stickers.webp(Stickers.preview(context, picture, SOURCE_PX).bitmap))
        }
        context.openMedia(picture).use { file ->
            file.createInputStream().use { input ->
                source.outputStream().use { output ->
                    val chunk = ByteArray(64 * 1024)
                    var left = MAX_SOURCE_BYTES
                    // Counted as it goes: not every app tells how large a file is.
                    while (true) {
                        val count = input.read(chunk)
                        if (count == -1) break
                        left -= count
                        if (left < 0) throw IOException("Too large")
                        output.write(chunk, 0, count)
                    }
                }
            }
        }
    }

    fun keep(context: Context, prepared: File, sticker: String) {
        prepared.renameTo(folder(context, sticker))
    }

    fun forget(context: Context, stickers: Collection<String>) = stickers.forEach { folder(context, it).deleteRecursively() }

    fun bytes(context: Context) = folder(context).walk().filter(File::isFile).sumOf(File::length)

    fun deleteAll(context: Context) = folder(context).deleteRecursively()

    /** Those of a work cut short, as when Android closes Kibo. */
    private fun dropLost(context: Context) {
        val old = System.currentTimeMillis() - UNFINISHED_KEPT_MS
        folder(context).listFiles { folder -> '.' !in folder.name && folder.lastModified() < old }?.forEach { it.deleteRecursively() }
    }
}
