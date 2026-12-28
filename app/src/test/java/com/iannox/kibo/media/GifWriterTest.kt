package com.iannox.kibo.media

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GifWriterTest {
    private fun rgb(r: Int, g: Int, b: Int) = 0xFF shl 24 or (r shl 16) or (g shl 8) or b

    private fun assertLike(wanted: Frames, tolerance: Int) {
        val read = GifReader(GifWriter.write(wanted)).read()
        assertEquals(wanted.width to wanted.height, read.width to read.height)
        assertEquals(wanted.stepMs, read.stepMs)
        assertEquals(wanted.pixels.size, read.pixels.size)
        for ((n, pixels) in wanted.pixels.withIndex()) {
            assertEquals("see-through in frame $n", pixels.map { it ushr 24 >= 128 }, read.pixels[n].map { it != 0 })
            val off = pixels.indices.filter { pixels[it] ushr 24 >= 128 }.sumOf { i ->
                listOf(16, 8, 0).sumOf { abs((pixels[i] shr it and 0xFF) - (read.pixels[n][i] shr it and 0xFF)).toLong() }
            } / (3.0 * pixels.size)
            assertTrue("frame $n is off by $off", off <= tolerance)
        }
    }

    @Test
    fun aMovingShapeIsReadBack() = assertLike(Frames(48, 32, 80, List(12) { n ->
        IntArray(48 * 32) { i -> if (abs(i % 48 - n * 4) < 5) rgb(230, 30, 40) else rgb(20, 60, 200) }
    }), tolerance = 1)

    @Test
    fun aSmoothPictureStaysClose() = assertLike(Frames(128, 96, 80, List(3) { n ->
        IntArray(128 * 96) { i -> rgb(i % 128 * 2, i / 128 * 2, n * 60) }
    }), tolerance = 6)

    @Test
    fun moreSequencesThanCodesAreReadBack() {
        val random = Random(7)
        val colors = List(200) { rgb(random.nextInt(32) * 8, random.nextInt(32) * 8, random.nextInt(32) * 8) }
        assertLike(Frames(160, 160, 100, List(2) { IntArray(160 * 160) { colors.random(random) } }), tolerance = 6)
    }

    @Test
    fun oneColorAndOnePixelAreEnough() {
        assertLike(Frames(16, 16, 80, listOf(IntArray(256) { rgb(255, 255, 255) })), tolerance = 1)
        assertLike(Frames(1, 1, 80, listOf(intArrayOf(rgb(0, 0, 0)))), tolerance = 1)
    }

    @Test
    fun whatIsSeeThroughStaysSo() {
        // It moves over nothing, half of it faded, and is gone for a frame.
        assertLike(Frames(48, 32, 80, List(12) { n ->
            IntArray(48 * 32) { i ->
                val gap = abs(i % 48 - n * 4)
                if (n == 6 || gap > 8) 0 else if (gap > 5) rgb(230, 30, 40) and 0x60FFFFFF else rgb(230, 30, 40)
            }
        }), tolerance = 1)
        assertLike(Frames(8, 8, 80, listOf(IntArray(64))), tolerance = 0)
    }

    @Test
    fun whatStandsStillTakesNoRoom() {
        val random = Random(3)
        val picture = IntArray(100 * 100) { random.nextInt() or (0xFF shl 24) }
        val one = GifWriter.write(Frames(100, 100, 80, listOf(picture))).size
        val twenty = GifWriter.write(Frames(100, 100, 80, List(20) { picture })).size
        assertTrue("$one, then $twenty", twenty < one * 1.5)
    }

    /** Reads what [GifWriter] writes, as the rules of GIF tell and not as the writer does. */
    private class GifReader(private val bytes: ByteArray) {
        private var at = 0
        private fun byte() = bytes[at++].toInt() and 0xFF
        private fun short() = byte() or (byte() shl 8)

        fun read(): Frames {
            assertEquals("GIF89a", String(bytes, 0, 6))
            at = 6
            val width = short()
            val height = short()
            assertEquals(0xF7, byte())
            at += 2
            val palette = IntArray(256) { 0xFF shl 24 or (byte() shl 16) or (byte() shl 8) or byte() }
            var screen = IntArray(width * height)
            val frames = ArrayList<IntArray>()
            var transparent = -1
            var delay = 0
            var clears = false
            while (true) when (val kind = byte()) {
                0x21 -> if (byte() == 0xF9) {
                    assertEquals(4, byte())
                    clears = byte() shr 2 and 7 == 2
                    delay = short()
                    transparent = byte()
                    assertEquals(0, byte())
                } else {
                    blocks()
                }
                0x2C -> {
                    assertEquals(listOf(0, 0, width, height), List(4) { short() })
                    assertEquals(0, byte())
                    val indices = unpack(byte(), blocks())
                    assertEquals(screen.size, indices.size)
                    screen = IntArray(screen.size) { if (indices[it] == transparent) screen[it] else palette[indices[it]] }
                    frames += screen
                    if (clears) screen = IntArray(screen.size)
                }
                0x3B -> return Frames(width, height, delay * 10, frames)
                else -> error("block $kind at $at")
            }
        }

        private fun blocks() = ByteArrayOutputStream().also { out ->
            while (true) {
                val size = byte()
                if (size == 0) break
                out.write(bytes, at, size)
                at += size
            }
        }.toByteArray()

        private fun unpack(minimum: Int, data: ByteArray): List<Int> {
            val clear = 1 shl minimum
            val out = ArrayList<Int>()
            var table = ArrayList<List<Int>>()
            fun reset() {
                table = ArrayList(List(clear) { listOf(it) } + List(2) { emptyList() })
            }
            reset()
            var width = minimum + 1
            var last: List<Int>? = null
            var bit = 0
            while (true) {
                var code = 0
                for (i in 0 until width) {
                    code = code or ((data[bit / 8].toInt() shr (bit % 8) and 1) shl i)
                    bit++
                }
                if (code == clear) {
                    reset()
                    width = minimum + 1
                    last = null
                    continue
                }
                if (code == clear + 1) return out
                val before = last
                val entry = if (code < table.size) table[code] else before!! + before.first()
                out += entry
                if (before != null && table.size < 4096) table += before + entry.first()
                if (table.size == 1 shl width && width < 12) width++
                last = entry
            }
        }
    }
}
