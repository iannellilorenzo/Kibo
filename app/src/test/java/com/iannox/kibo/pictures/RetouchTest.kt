package com.iannox.kibo.pictures

import com.iannox.kibo.stickers.design.Brush
import com.iannox.kibo.stickers.design.Stroke
import com.iannox.kibo.stickers.design.toJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetouchTest {
    private val crop = Retouch.Crop(100f, 200f, 500f, 800f)

    private fun dragged(x: Float, y: Float, dx: Float, dy: Float) = crop.dragged(crop.gripAt(x, y, 20f)!!, dx, dy, 1000, 2000)

    @Test
    fun aFingerDragsWhatItIsOn() {
        assertEquals("a corner", Retouch.Crop(130f, 240f, 500f, 800f), dragged(95f, 210f, 30f, 40f))
        assertEquals("a side", Retouch.Crop(100f, 200f, 470f, 800f), dragged(505f, 400f, -30f, 40f))
        assertEquals("all of it", Retouch.Crop(130f, 240f, 530f, 840f), dragged(300f, 400f, 30f, 40f))
        assertNull(crop.gripAt(50f, 400f, 20f))
    }

    @Test
    fun whatStaysIsInsideThePictureAndCanBeSeen() {
        assertEquals(Retouch.Crop(0f, 0f, 400f, 600f), dragged(300f, 400f, -900f, -900f))
        assertEquals(Retouch.Crop(100f, 200f, 1000f, 2000f), dragged(500f, 800f, 5000f, 5000f))
        assertEquals(Retouch.Crop(460f, 760f, 500f, 800f), dragged(100f, 200f, 5000f, 5000f))
    }

    private val words = Retouch.Words("qui\nsotto", 10f, 20f, 30f, 7)
    private val line = Retouch.Line(Stroke(5, 3f, Brush.HIGHLIGHTER).apply { add(1f, 2f); add(3.5f, 4f) })
    private val whole = Retouch(1000, 2000, crop, listOf(Retouch.Cover(1f, 2f, 3f, 4f, 5), words, Retouch.Arrow(9f, 8f, 7f, 6f, 5, 4f), line))

    @Test
    fun whatIsLeftHalfwayGoesOnAsItWas() {
        val read = RetouchDrafts.read(RetouchDrafts.write(whole))
        assertEquals(whole.copy(marks = whole.marks.dropLast(1)), read.copy(marks = read.marks.dropLast(1)))
        val stroke = (read.marks.last() as Retouch.Line).stroke
        assertEquals(line.stroke.toJson().toString(), stroke.toJson().toString())
    }

    @Test
    fun eachThingDoneCanBeUndoneAgain() {
        val past = whole.past()
        assertEquals(listOf(0, 0, 1, 2, 3), past.map { it.marks.size })
        assertEquals("the last to go is the crop", Retouch(1000, 2000), past.first())
        assertEquals(List(4) { crop }, past.drop(1).map { it.crop })
        assertEquals(listOf(Retouch(1000, 2000)), Retouch(1000, 2000, marks = listOf(words)).past())
        assertEquals(emptyList<Retouch>(), Retouch(1000, 2000).past())
    }

    @Test
    fun aNarrowOneCanStillBeMadeWider() {
        val narrow = Retouch.Crop(100f, 100f, 130f, 900f)
        assertTrue(narrow.gripAt(128f, 500f, 20f)!!.right)
        assertTrue(narrow.gripAt(102f, 500f, 20f)!!.left)
    }
}
