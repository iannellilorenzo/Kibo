package com.iannox.kibo.stickers.design

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerDrawingTest {
    private val width = 800f
    private val height = 500f

    private fun StickerLayer.sheet() = StickerDrawing.Sheet(this, width, height)

    private fun StickerLayer.drawnWith(brush: Brush = Brush.PEN, vararg touches: Pair<Float, Float>): StickerLayer {
        val sheet = sheet()
        val stroke = Stroke(0, 10f, brush)
        for ((x, y) in touches) sheet.add(stroke, x, y)
        return sheet.holding((content as StickerDrawing).strokes + stroke)
    }

    /** Where the [n]th point of the first stroke is seen. */
    private fun StickerLayer.seen(n: Int): Pair<Float, Float> {
        val drawing = content as StickerDrawing
        val stroke = drawing.strokes[0]
        val turned = angle * PI.toFloat() / 180
        val dx = (stroke.xs[n] - drawing.middleX) * sheet().scale
        val dy = (stroke.ys[n] - drawing.middleY) * sheet().scale
        return x * width + dx * cos(turned) - dy * sin(turned) to y * height + dx * sin(turned) + dy * cos(turned)
    }

    private fun assertSeen(x: Float, y: Float, seen: Pair<Float, Float>) {
        assertEquals(x, seen.first, 0.01f)
        assertEquals(y, seen.second, 0.01f)
    }

    @Test
    fun inkIsWhereTheFingerWas() {
        val layer = StickerLayer(StickerDrawing()).drawnWith(touches = arrayOf(100f to 50f, 300f to 250f))
        assertSeen(100f, 50f, layer.seen(0))
        assertSeen(300f, 250f, layer.seen(1))
        // In the middle of the ink.
        assertSeen(200f, 150f, layer.center(width, height))
        assertTrue(layer.isUnder(110f, 60f, width, height, slack = 0f))
        assertFalse(layer.isUnder(500f, 400f, width, height, slack = 0f))
    }

    @Test
    fun moreInkLeavesTheRestWhereItIs() {
        val first = StickerLayer(StickerDrawing()).drawnWith(touches = arrayOf(100f to 50f, 300f to 250f))
            .turned(30f).resized(170f).moved(60f, -20f, width, height)
        val before = first.seen(0)
        val second = first.drawnWith(touches = arrayOf(700f to 400f))
        assertSeen(before.first, before.second, second.seen(0))
        val undone = second.sheet().holding((second.content as StickerDrawing).strokes.dropLast(1))
        assertSeen(before.first, before.second, undone.seen(0))
        assertEquals(first.x, undone.x, 0.001f)
        assertEquals(first.y, undone.y, 0.001f)
    }

    @Test
    fun anEraserIsNoInk() {
        val layer = StickerLayer(StickerDrawing()).drawnWith(Brush.ERASER, 100f to 50f)
        assertTrue((layer.content as StickerDrawing).isBlank)
        assertEquals(StickerLayer(StickerDrawing()).x, layer.x, 0f)
        val drawn = layer.drawnWith(touches = arrayOf(100f to 50f))
        assertFalse((drawn.content as StickerDrawing).isBlank)
    }

    private fun line(length: Float, brush: Brush = Brush.PEN) = Stroke(0, 10f, brush).apply {
        add(0f, 0f)
        add(length, 0f)
    }

    @Test
    fun strokesAreTracedOneAfterTheOther() {
        // With their width, which even a dot takes: 40, 10 and 50.
        val strokes = listOf(line(30f), line(0f), line(40f))
        assertEquals(listOf(0f, 0f, 0f), strokes.partsAt(0f))
        assertEquals(listOf(0.5f, 0f, 0f), strokes.partsAt(0.2f))
        assertEquals(listOf(1f, 0.5f, 0f), strokes.partsAt(0.45f))
        assertEquals(listOf(1f, 1f, 0.5f), strokes.partsAt(0.75f))
        assertEquals(listOf(1f, 1f, 1f), strokes.partsAt(1f))
    }

    @Test
    fun whatAnEraserTookIsNeverTraced() {
        val strokes = listOf(line(90f), line(500f, Brush.ERASER), line(90f))
        assertEquals("it takes no time", listOf(1f, 1f, 0f), strokes.partsAt(0.5f))
        assertEquals(listOf(0.5f, 1f, 0f), strokes.partsAt(0.25f))
    }

    @Test
    fun aFingerGoesOnWithoutTheCopy() {
        val stroke = Stroke(0, 10f).apply { add(1f, 2f) }
        val copy = stroke.copy()
        stroke.add(3f, 4f)
        assertEquals(1, copy.xs.size)
        assertEquals(2f, copy.ys[0], 0f)
    }
}
