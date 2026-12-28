package com.iannox.kibo.stickers.design

import com.iannox.kibo.stickers.design.StickerCut.Area
import com.iannox.kibo.stickers.design.StickerCut.Frame
import com.iannox.kibo.stickers.design.StickerCut.FrameShape
import com.iannox.kibo.stickers.design.StickerCut.Outline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StickerCutTest {
    private val width = 400
    private val height = 200

    private fun Frame.moved(dx: Float = 0f, dy: Float = 0f, scale: Float = 1f) = moved(dx, dy, scale, width, height)

    @Test
    fun aWholePictureFits() = assertEquals(Area(200f, 100f, 400f, 200f), StickerCut.Whole.area(width, height))

    @Test
    fun aFrameStartsAsLargeAsItCanInTheMiddle() = assertEquals(Area(200f, 100f, 200f, 200f), Frame(FrameShape.SQUARE).area(width, height))

    @Test
    fun draggingThePictureRightShowsWhatIsOnItsLeft() =
        assertEquals(Area(150f, 100f, 200f, 200f), Frame(FrameShape.ROUND).moved(dx = 0.25f).area(width, height))

    @Test
    fun aFrameNeverLeavesThePicture() {
        assertEquals(Area(100f, 100f, 200f, 200f), Frame(FrameShape.ROUND).moved(dx = 3f, dy = 3f).area(width, height))
        assertEquals(Area(300f, 100f, 200f, 200f), Frame(FrameShape.ROUND).moved(dx = -3f, dy = -3f).area(width, height))
        val corner = Frame(FrameShape.ROUND).moved(scale = 2f).moved(dx = 9f, dy = 9f)
        assertEquals(Area(50f, 50f, 100f, 100f), corner.area(width, height))
        assertEquals("grown again, it comes back inside", Area(100f, 100f, 200f, 200f), corner.moved(scale = 0.5f).area(width, height))
    }

    @Test
    fun aFrameStaysInsideAsTheZoomGoesDown() {
        val corner = Frame(FrameShape.STAR).moved(scale = 2f).moved(dx = 9f, dy = 9f)
        assertEquals(Area(100f, 100f, 200f, 200f), corner.zoomed(1f).area(width, height))
        assertEquals("from where it is seen", Area(150f, 100f, 200f, 200f), corner.zoomed(1f).moved(dx = -0.25f).area(width, height))
    }

    @Test
    fun turningThePictureKeepsTheSamePart() {
        val outline = Outline.of(floatArrayOf(0f, 0.25f, 0f), floatArrayOf(0f, 0.5f, 0.5f))!!
        for (cut in listOf(Frame(FrameShape.HEART, x = 0.375f, y = 0.625f, zoom = 4f), outline)) {
            val part = cut.area(width, height)
            assertEquals(Area(height - part.centerY, part.centerX, part.height, part.width), cut.rotated().area(height, width))
            assertEquals(Area(width - part.centerX, part.centerY, part.width, part.height), cut.flipped().area(width, height))
        }
    }

    @Test
    fun turnsAddUpAsTheyAreSeen() {
        assertEquals(StickerTurn(), StickerTurn().rotated().rotated().rotated().rotated())
        // In a mirror, clockwise is the other way.
        assertEquals(StickerTurn(), StickerTurn().rotated().flipped().rotated().flipped())
        assertEquals(200 to 400, StickerTurn(quarters = 1).run { width(width, height) to height(width, height) })
    }

    @Test
    fun zoomHasLimits() {
        assertEquals(1f, Frame(FrameShape.SQUARE).moved(scale = 0.1f).zoom, 0f)
        assertEquals(5f, Frame(FrameShape.SQUARE).moved(scale = 100f).zoom, 0f)
    }

    @Test
    fun anOutlineIsKeptAsLargeAsItIs() {
        val outline = Outline.of(floatArrayOf(0.5f, 0.75f, 0.5f), floatArrayOf(0f, 0.5f, 0.5f))!!
        assertEquals(Area(250f, 50f, 100f, 100f), outline.area(width, height))
        assertEquals("the same part of a larger copy", Area(500f, 100f, 200f, 200f), outline.area(width * 2, height * 2))
    }

    @Test
    fun anOutlineStopsWhereThePictureDoes() {
        val outline = Outline.of(floatArrayOf(-0.3f, 0.5f, 0.5f), floatArrayOf(0f, 0f, 1.4f))!!
        assertEquals(Area(100f, 100f, 200f, 200f), outline.area(width, height))
    }

    @Test
    fun aTapOrALineIsNoOutline() {
        assertNull(Outline.of(floatArrayOf(0.5f, 0.5f), floatArrayOf(0.1f, 0.9f)))
        assertNull(Outline.of(floatArrayOf(0.5f, 0.51f, 0.5f), floatArrayOf(0.1f, 0.5f, 0.9f)))
        assertNull("all of it off the picture", Outline.of(floatArrayOf(1.1f, 1.5f, 1.2f), floatArrayOf(0.1f, 0.5f, 0.9f)))
        assertNotNull(Outline.of(floatArrayOf(0.2f, 0.4f, 0.3f), floatArrayOf(0.1f, 0.1f, 0.3f)))
    }
}
