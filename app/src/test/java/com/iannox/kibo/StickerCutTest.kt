package com.iannox.kibo

import com.iannox.kibo.StickerCut.Area
import com.iannox.kibo.StickerCut.Frame
import com.iannox.kibo.StickerCut.Outline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StickerCutTest {
    private val width = 400
    private val height = 200

    private fun Frame.moved(dx: Float = 0f, dy: Float = 0f, scale: Float = 1f) = moved(dx, dy, scale, width, height)

    @Test
    fun aWholePictureFits() = assertEquals(Area(200f, 100f, 400f), StickerCut.Whole.area(width, height))

    @Test
    fun aFrameStartsAsLargeAsItCanInTheMiddle() = assertEquals(Area(200f, 100f, 200f), Frame(round = false).area(width, height))

    @Test
    fun draggingThePictureRightShowsWhatIsOnItsLeft() =
        assertEquals(Area(150f, 100f, 200f), Frame(round = true).moved(dx = 0.25f).area(width, height))

    @Test
    fun aFrameNeverLeavesThePicture() {
        assertEquals(Area(100f, 100f, 200f), Frame(round = true).moved(dx = 3f, dy = 3f).area(width, height))
        assertEquals(Area(300f, 100f, 200f), Frame(round = true).moved(dx = -3f, dy = -3f).area(width, height))
        val corner = Frame(round = true).moved(scale = 2f).moved(dx = 9f, dy = 9f)
        assertEquals(Area(50f, 50f, 100f), corner.area(width, height))
        assertEquals("grown again, it comes back inside", Area(100f, 100f, 200f), corner.moved(scale = 0.5f).area(width, height))
    }

    @Test
    fun zoomHasLimits() {
        assertEquals(1f, Frame(round = false).moved(scale = 0.1f).zoom, 0f)
        assertEquals(5f, Frame(round = false).moved(scale = 100f).zoom, 0f)
    }

    @Test
    fun anOutlineIsKeptAsLargeAsItIs() {
        val outline = Outline.of(floatArrayOf(0.5f, 0.75f, 0.5f), floatArrayOf(0f, 0.5f, 0.5f))!!
        assertEquals(Area(250f, 50f, 100f), outline.area(width, height))
        assertEquals("the same part of a larger copy", Area(500f, 100f, 200f), outline.area(width * 2, height * 2))
    }

    @Test
    fun anOutlineStopsWhereThePictureDoes() {
        val outline = Outline.of(floatArrayOf(-0.3f, 0.5f, 0.5f), floatArrayOf(0f, 0f, 1.4f))!!
        assertEquals(Area(100f, 100f, 200f), outline.area(width, height))
    }

    @Test
    fun aTapOrALineIsNoOutline() {
        assertNull(Outline.of(floatArrayOf(0.5f, 0.5f), floatArrayOf(0.1f, 0.9f)))
        assertNull(Outline.of(floatArrayOf(0.5f, 0.51f, 0.5f), floatArrayOf(0.1f, 0.5f, 0.9f)))
        assertNull("all of it off the picture", Outline.of(floatArrayOf(1.1f, 1.5f, 1.2f), floatArrayOf(0.1f, 0.5f, 0.9f)))
        assertNotNull(Outline.of(floatArrayOf(0.2f, 0.4f, 0.3f), floatArrayOf(0.1f, 0.1f, 0.3f)))
    }
}
