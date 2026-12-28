package com.iannox.kibo.stickers.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawingTest {
    private val drawing = Drawing()

    private fun line(vararg points: Pair<Float, Float>, width: Float = 10f) {
        drawing.start(points[0].first, points[0].second, color = 0, width)
        for ((x, y) in points.drop(1)) drawing.lineTo(x, y)
    }

    @Test
    fun aStickerTakesAllTheInkAndItsBorder() {
        line(100f to 50f, 200f to 70f)
        assertEquals(StickerCut.Area(150f, 60f, 110f, 110f), drawing.area(border = 0f))
        assertEquals(StickerCut.Area(150f, 60f, 118f, 118f), drawing.area(border = 4f))
    }

    @Test
    fun aDotIsADrawing() {
        line(30f to 40f)
        assertEquals(StickerCut.Area(30f, 40f, 10f, 10f), drawing.area(border = 0f))
    }

    @Test
    fun undoTakesBackOneStroke() {
        line(0f to 0f, 10f to 0f)
        line(500f to 500f, width = 40f)
        drawing.undo()
        assertEquals(StickerCut.Area(5f, 0f, 20f, 20f), drawing.area(border = 0f))
        drawing.undo()
        assertTrue(drawing.isEmpty)
        drawing.undo()
        drawing.lineTo(1f, 1f)
        assertTrue("nothing goes on from a stroke taken back", drawing.isEmpty)
    }
}
