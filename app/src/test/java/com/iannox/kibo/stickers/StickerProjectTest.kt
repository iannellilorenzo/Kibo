package com.iannox.kibo.stickers

import android.graphics.Typeface
import com.iannox.kibo.stickers.design.Brush
import com.iannox.kibo.stickers.design.Hues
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
import com.iannox.kibo.stickers.design.TextFill
import com.iannox.kibo.stickers.design.Travel
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StickerProjectTest {
    @get:Rule
    val files = TemporaryFolder()

    private fun read() = StickerProject.read(files.root) { throw AssertionError("No text here") }

    private fun reopened(design: StickerDesign, clip: StickerClip? = null): StickerProject {
        StickerProject(design, clip, "hello").write(files.root)
        return read()!!
    }

    @Test
    fun aDesignComesBackAsItWas() {
        val design = StickerDesign(
            cut = StickerCut.Frame(StickerCut.FrameShape.HEART, 0.3f, 0.7f, 2.5f),
            turn = StickerTurn(3, mirrored = true),
            tone = StickerTone(StickerTone.Filter.SEPIA, 10, -20, 30),
            borderPct = 4, borderColor = 0xFF112233.toInt(), background = 0xFFFFFFFF.toInt(),
            frame = StickerFrame(StickerFrame.Kind.STAMP, 0xFF445566.toInt(), 8),
            shade = StickerShade(StickerShade.Kind.RELIEF, 0xFF778899.toInt(), 300, 12, 0, 45)
        )
        val project = reopened(design)
        assertEquals(design, project.design)
        assertEquals("hello", project.caption)
        assertNull(project.clip)
    }

    @Test
    fun soDoesAClip() {
        val clip = StickerClip(1200, 3400, withSound = false, speedPct = 150, order = StickerClip.Order.BOTH_WAYS, stepMs = 50)
        assertEquals(clip, reopened(StickerDesign.PLAIN, clip).clip)
    }

    @Test
    fun soDoesAnOutline() {
        val xs = floatArrayOf(0.1f, 0.9f, 0.5f)
        val ys = floatArrayOf(0.2f, 0.3f, 0.8f)
        val cut = reopened(StickerDesign(cut = StickerCut.Outline(xs, ys))).design.cut as StickerCut.Outline
        assertArrayEquals(xs, cut.xs, 0f)
        assertArrayEquals(ys, cut.ys, 0f)
    }

    @Test
    fun soDoALayerAndItsPicture() {
        val timing = StickerLayer.Timing(10, 60, StickerLayer.Entrance.SPIN, leavesToo = true, entranceMs = 1400)
        val photo = StickerPhoto(LayerPicture(byteArrayOf(1, 2, 3)), StickerPhoto.Kind.VIDEO, StickerDesign(borderPct = 2), speedPct = 50)
        val travel = Travel(0.7f, 0.1f, Travel.Way.BOUNCING, bendPct = -20, bounces = 5, takesPct = 60, returns = true)
        val layer = StickerLayer(photo, 0.2f, 0.8f, 170, -30f, 55, timing, travel, StickerShade(StickerShade.Kind.GLOW))
        val again = reopened(StickerDesign(layers = listOf(layer))).design.layers.single()
        val content = again.content as StickerPhoto
        assertArrayEquals(photo.picture.file, content.picture.file)
        assertEquals(layer, again.copy(content = content.copy(picture = photo.picture)))
    }

    @Test
    fun soDoWhatWasRubbedOutAndTheEffect() {
        val stroke = Stroke(0, 40f).apply {
            add(100f, 200.5f)
            add(300f, 250f)
        }
        val effect = StickerEffect(StickerEffect.Kind.EMOJI, listOf(1, 2), 30, 150, 80, "🎉", overLayers = false, inside = true)
        val design = StickerDesign(mask = StickerMask(trims = false) + StickerMask.everything() + StickerMask.Rub(stroke, restores = true, softPct = 45), effect = effect)
        val again = reopened(design).design
        assertEquals(effect, again.effect)
        assertEquals(false, again.mask.trims)
        assertEquals(listOf(false to 0, true to 45), again.mask.rubs.map { it.restores to it.softPct })
        val line = again.mask.rubs[1].stroke
        assertEquals(stroke.width, line.width)
        assertArrayEquals(stroke.xs.toFloatArray(), line.xs.toFloatArray(), 0f)
        assertArrayEquals(stroke.ys.toFloatArray(), line.ys.toFloatArray(), 0f)
        assertEquals(true, reopened(StickerDesign.PLAIN).design.mask.isEmpty)
    }

    @Test
    fun aMaskOrAnEffectOutOfReachIsNotSound() {
        fun sound(design: StickerDesign) = StickerProject(design, null, "").isSound
        val snow = StickerEffect(StickerEffect.Kind.SNOW)
        assertEquals(true, sound(StickerDesign(mask = StickerMask() + StickerMask.everything(), effect = snow)))
        assertEquals(false, sound(StickerDesign(mask = StickerMask(listOf(StickerMask.Rub(Stroke(0, 5f), false, 0))))))
        assertEquals("millions of them", false, sound(StickerDesign(effect = snow.copy(amount = 5_000_000))))
        assertEquals("of no color", false, sound(StickerDesign(effect = snow.copy(colors = emptyList()))))
        assertEquals(false, sound(StickerDesign(effect = snow.copy(speedPct = 0))))
        assertEquals(false, sound(StickerDesign(shade = StickerShade(StickerShade.Kind.SHADOW, softPct = 4_000))))
    }

    @Test
    fun soDoesADrawing() {
        val stroke = Stroke(0xFF00FF00.toInt(), 12.5f, Brush.STAMP, Stroke.Tip(140, Hues.SEA, "🎉")).apply {
            add(-20.5f, 30f)
            add(40f, 1.25f)
        }
        val layer = StickerLayer(StickerDrawing(listOf(stroke), 10f, 15f), 0.4f, 0.6f)
        val again = reopened(StickerDesign(layers = listOf(layer))).design.layers.single()
        val drawing = again.content as StickerDrawing
        val line = drawing.strokes.single()
        assertEquals(listOf(stroke.color, stroke.width, stroke.brush, stroke.tip), listOf(line.color, line.width, line.brush, line.tip))
        assertArrayEquals(stroke.xs.toFloatArray(), line.xs.toFloatArray(), 0f)
        assertArrayEquals(stroke.ys.toFloatArray(), line.ys.toFloatArray(), 0f)
        assertEquals(layer, again.copy(content = drawing.copy(strokes = listOf(stroke))))
    }

    @Test
    fun aStickerLayerOfTheFirstProjectsIsStillOne() {
        reopened(StickerDesign(layers = listOf(StickerLayer(StickerPhoto(LayerPicture(byteArrayOf(1)), StickerPhoto.Kind.PHOTO)))))
        val file = File(files.root, StickerProject.FILE)
        val new = file.readText()
        fun kindIn(text: String): StickerPhoto.Kind {
            file.writeText(text)
            return (read()!!.design.layers.single().content as StickerPhoto).kind
        }
        assertEquals(StickerPhoto.Kind.STICKER, kindIn(new.replace("\"kind\":\"PHOTO\"", "\"isSticker\":true")))
        assertEquals(StickerPhoto.Kind.PHOTO, kindIn(new.replace("\"kind\":\"PHOTO\"", "\"isSticker\":false")))
    }

    @Test
    fun anEntranceOfTheFirstProjectsTakesTheUsualTime() {
        reopened(StickerDesign(layers = listOf(StickerLayer(StickerDrawing(), timing = StickerLayer.Timing(entrance = StickerLayer.Entrance.GROW, entranceMs = 3000)))))
        val file = File(files.root, StickerProject.FILE)
        val new = file.readText()
        file.writeText(new.replace(Regex(",?\"entranceMs\":3000"), ""))
        assertEquals(StickerLayer.Entrance.GROW.usualMs, read()!!.design.layers.single().timing.entranceMs)
    }

    @Test
    fun onlyWhatTheEditorCouldLeaveIsSound() {
        fun sound(design: StickerDesign, clip: StickerClip? = null) = StickerProject(design, clip, "").isSound
        fun sound(content: StickerLayer.Content, change: StickerLayer.() -> StickerLayer = { this }) =
            sound(StickerDesign(layers = listOf(StickerLayer(content).change())))
        val line = Stroke(0, 10f).apply { add(1f, 1f) }
        val photo = StickerPhoto(LayerPicture(byteArrayOf(1)), StickerPhoto.Kind.PHOTO)
        assertEquals(true, sound(StickerDesign(StickerCut.Frame(StickerCut.FrameShape.STAR), borderPct = 10), StickerClip(lengthMs = 80)))
        assertEquals(true, sound(StickerDrawing(listOf(line))) { copy(sizePct = 400, x = -0.1f) })
        assertEquals(true, sound(photo))
        assertEquals("a stroke without points", false, sound(StickerDrawing(listOf(Stroke(0, 10f)))))
        assertEquals("ink nowhere", false, sound(StickerDrawing(listOf(Stroke(0, 10f).apply { add(Float.NaN, 0f) }))))
        assertEquals(false, sound(StickerDrawing()) { copy(sizePct = 100_000) })
        assertEquals(false, sound(StickerDrawing()) { copy(x = Float.NaN) })
        assertEquals(false, sound(StickerDrawing()) { copy(travel = Travel(0f, 0f, takesPct = 0)) })
        assertEquals(false, sound(StickerDrawing()) { copy(travel = Travel(0f, 0f, bounces = 1_000_000)) })
        assertEquals(false, sound(photo.copy(design = StickerDesign(borderPct = 5000))))
        assertEquals(false, sound(photo.copy(design = StickerDesign(frame = StickerFrame(StickerFrame.Kind.FILM, sizePct = 0)))))
        assertEquals(false, sound(StickerDesign(layers = List(11) { StickerLayer(StickerDrawing()) })))
        assertEquals(false, sound(StickerDesign(StickerCut.Outline(floatArrayOf(), floatArrayOf()))))
        val farOutline = StickerCut.Outline(floatArrayOf(0f, 1f, Float.NaN), floatArrayOf(0f, 1e9f, 1f))
        assertEquals("around nothing in the picture", false, sound(photo.copy(design = StickerDesign(farOutline))))
        assertEquals("it would never end", false, sound(StickerDesign(), StickerClip(stepMs = 0)))
    }

    @Test
    fun halfAProjectIsNone() {
        assertNull(read())
        reopened(StickerDesign(layers = listOf(StickerLayer(StickerPhoto(LayerPicture(byteArrayOf(1)), StickerPhoto.Kind.PHOTO)))))
        File(files.root, "layer0").delete()
        assertNull(read())
    }

    /** The Android that tests run on has none ready, and this one is not even equal to itself: texts are compared as they are written. */
    private val typeface = Typeface::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()

    private fun text(change: StickerText.Look.() -> StickerText.Look = { this }) =
        StickerText("hello", StickerText.Look(0, typeface, 1, StickerText.Style.OUTLINE, 0, caps = true).change())

    private fun reopenedText(text: StickerText): StickerText {
        StickerProject(StickerDesign(layers = listOf(StickerLayer(text))), null, "").write(files.root)
        return StickerProject.read(files.root) { typeface }!!.design.layers.single().content as StickerText
    }

    @Test
    fun soDoWhatFillsATextAndItsOutlines() {
        val rings = listOf(StickerText.Ring(5, 10), StickerText.Ring(6, 20))
        for (fill in listOf(TextFill.Plain, TextFill.Gradient(listOf(1, 2, 3), 45), TextFill.Pattern(TextFill.Pattern.Kind.STARS, 9, 150))) {
            val text = text { copy(fill = fill, edgePct = 12, rings = rings) }
            assertEquals(text.toString(), reopenedText(text).toString())
        }
        val photo = TextFill.Photo(LayerPicture(byteArrayOf(4, 5)), 0.2f, 0.9f, 3f)
        val again = reopenedText(text { copy(fill = photo) }).look.fill as TextFill.Photo
        assertArrayEquals(photo.picture.file, again.picture.file)
        assertEquals(photo, again.copy(picture = photo.picture))
    }

    @Test
    fun aTextStaysWithoutItsPhoto() {
        val project = StickerProject(StickerDesign(layers = listOf(
            StickerLayer(text { copy(fill = TextFill.Photo(LayerPicture(byteArrayOf(1)))) }), StickerLayer(StickerPhoto(LayerPicture(byteArrayOf(1)), StickerPhoto.Kind.PHOTO))
        )), null, "")
        assertEquals(true, project.hasPhotos)
        assertEquals(listOf(text().toString()), project.withoutPhotos().design.layers.map { it.content.toString() })
    }

    @Test
    fun aTextOfBeforeFillsIsStillRead() {
        reopenedText(text())
        val file = File(files.root, StickerProject.FILE)
        val root = JSONObject(file.readText())
        root.getJSONArray("layers").getJSONObject(0).run { for (name in listOf("fill", "edgePct", "rings")) remove(name) }
        file.writeText(root.toString())
        assertEquals(text().toString(), StickerProject.read(files.root) { typeface }!!.design.layers.single().content.toString())
    }

    @Test
    fun neitherFillsNorOutlinesNorTipsAreOutOfReach() {
        fun sound(content: StickerLayer.Content) = StickerProject(StickerDesign(layers = listOf(StickerLayer(content))), null, "").isSound
        assertEquals(true, sound(text { copy(fill = TextFill.Gradient(Hues.RAINBOW.colors)) }))
        assertEquals("Android asks for two", false, sound(text { copy(fill = TextFill.Gradient(listOf(1))) }))
        assertEquals(false, sound(text { copy(fill = TextFill.Pattern(TextFill.Pattern.Kind.DOTS, 0, 0)) }))
        assertEquals(false, sound(text { copy(rings = List(4) { StickerText.Ring(0) }) }))
        assertEquals(false, sound(text { copy(edgePct = 5000) }))
        assertEquals(false, sound(StickerDrawing(listOf(Stroke(0, 10f, Brush.STAMP, Stroke.Tip(gapPct = 0)).apply { add(1f, 1f) }))))
    }
}
