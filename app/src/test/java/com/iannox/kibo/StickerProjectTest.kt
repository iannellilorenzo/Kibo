package com.iannox.kibo

import java.io.File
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
            borderPct = 4, borderColor = 0xFF112233.toInt(), background = 0xFFFFFFFF.toInt()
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
        val timing = StickerLayer.Timing(10, 60, StickerLayer.Entrance.SPIN, leavesToo = true)
        val photo = StickerPhoto(LayerPicture(byteArrayOf(1, 2, 3)), isSticker = true, StickerDesign(borderPct = 2), speedPct = 50)
        val layer = StickerLayer(photo, 0.2f, 0.8f, 170, -30f, 55, timing)
        val again = reopened(StickerDesign(layers = listOf(layer))).design.layers.single()
        val content = again.content as StickerPhoto
        assertArrayEquals(photo.picture.file, content.picture.file)
        assertEquals(layer, again.copy(content = content.copy(picture = photo.picture)))
    }

    @Test
    fun halfAProjectIsNone() {
        assertNull(read())
        reopened(StickerDesign(layers = listOf(StickerLayer(StickerPhoto(LayerPicture(byteArrayOf(1)), isSticker = false)))))
        File(files.root, "layer0").delete()
        assertNull(read())
    }
}
