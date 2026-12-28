package com.iannox.kibo.pictures

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenSeamTest {
    private val width = 360
    private val height = 800
    private val header = 90
    private val footer = 110

    /** Lines of text, no two alike, with room between them. */
    private fun page(length: Int, seed: Int) = Random(seed).let { random ->
        Array(length) { ByteArray(width) { -1 } }.also { rows ->
            for (line in 0 until length / 30) {
                val end = random.nextInt(80, width - 20)
                for (y in line * 30 + 6 until line * 30 + 22) for (x in 20 until end) if (random.nextBoolean()) rows[y][x] = 30
            }
        }
    }

    /** What a phone shows of a [page] scrolled by [scroll]: bars that stay, a clock that moves on and a button over it. */
    private fun screen(page: Array<ByteArray>, scroll: Int, clock: Int, button: Boolean = false) = ScreenSeam.Rows(
        Light(width, height, ByteArray(width * height).also { pixels ->
            for (y in 0 until height) for (x in 0 until width) pixels[y * width + x] = when {
                y in 10 until 24 && x in 10 until 40 -> (x * clock % 200).toByte()
                y < header -> if (y in 40 until 60 && x in 30 until 200 && (x / 5 + y / 5) % 2 == 0) 0 else 120
                y >= height - footer -> if (y in 720 until 760 && x in 40 until 300 && (x / 7 + y / 6) % 2 == 0) 10 else -56
                button && y in 620 until 670 && x in 300 until 350 -> 90
                else -> page[y - header + scroll][x]
            }
        })
    )

    @Test
    fun aScrolledPageGoesOnWhereItWasLeft() {
        val page = page(3000, 1)
        for (scroll in listOf(17, 150, 333, 480)) for (button in listOf(false, true)) {
            val seam = ScreenSeam.between(screen(page, 200, 3, button), screen(page, 200 + scroll, 7, button))
            assertNotNull("$scroll $button", seam)
            assertEquals(scroll, seam!!.end - seam.start)
            assertEquals("neither bar is in the middle", true, seam.end < height - footer && seam.start >= header)
        }
    }

    /** Messages over a background of small drawings, which stays as they move. */
    @Test
    fun chatsGoOnToo() {
        val random = Random(5)
        val behind = ByteArray(width * height) { if (random.nextInt(4) == 0) -60 else -26 }
        val page = page(3000, 9)
        val isMine = List(120) { random.nextInt(3) }
        fun chat(scroll: Int) = ScreenSeam.Rows(Light(width, height, ByteArray(width * height) { at ->
            val y = at / width - header
            val x = at % width
            val line = (y + scroll) / 30
            val isOver = (y + scroll) % 30 in 3 until 27 && when (isMine[line % 120]) {
                0 -> x < 200
                1 -> x > 150
                else -> false
            }
            when {
                y < 0 -> if (y in -60 until -40 && x in 30 until 200 && x / 5 % 2 == 0) 0 else 120
                isOver -> page[y + scroll][x]
                else -> behind[at]
            }
        }))
        for (scroll in listOf(90, 240, 400)) {
            val seam = ScreenSeam.between(chat(500), chat(500 + scroll))
            assertEquals(scroll, seam?.let { it.end - it.start })
        }
    }

    @Test
    fun screensWithNothingInCommonStayWhole() {
        assertNull("another page", ScreenSeam.between(screen(page(3000, 1), 0, 3), screen(page(3000, 2), 0, 3)))
        assertNull("too far down", ScreenSeam.between(screen(page(3000, 1), 0, 3), screen(page(3000, 1), 900, 3)))
        assertNull("the wrong way round", ScreenSeam.between(screen(page(3000, 1), 300, 3), screen(page(3000, 1), 0, 3)))
        assertNull("twice the same", ScreenSeam.between(screen(page(3000, 1), 300, 3), screen(page(3000, 1), 300, 3)))
        val blank = ScreenSeam.Rows(Light(width, height, ByteArray(width * height) { -1 }))
        assertNull("nothing on them", ScreenSeam.between(blank, blank))
    }

    private val screens = List(3) { PictureStrip.Size(1080, 2340) }

    @Test
    fun aColumnLeavesOutWhatRepeats() {
        val strip = PictureStrip(screens, isDown = true, listOf(ScreenSeam(1500, 700), null))
        assertEquals(1080, strip.width)
        assertEquals(1500 + 1640 + 2340, strip.height)
        assertEquals(PictureStrip.Part(700, 2340, 0, 1500, 1080, 3140), strip.parts[1])
    }

    @Test
    fun picturesTakeTheSizeOfTheLargest() {
        val sizes = listOf(PictureStrip.Size(1000, 500), PictureStrip.Size(500, 1000))
        PictureStrip(sizes, isDown = true, emptyList()).let {
            assertEquals(1000 to 2500, it.width to it.height)
        }
        PictureStrip(sizes, isDown = false, emptyList()).let {
            assertEquals(2500 to 1000, it.width to it.height)
            assertEquals(it.parts[0].right, it.parts[1].left)
        }
    }

    @Test
    fun aLongStripIsMadeSmaller() {
        val strip = PictureStrip(List(10) { PictureStrip.Size(1440, 3120) }, isDown = true, emptyList())
        assertEquals(true, strip.width.toLong() * strip.height <= PictureStrip.MAX_PIXELS)
        assertEquals(31200f / 1440, strip.height.toFloat() / strip.width, 0.02f)
    }
}
