package com.iannox.kibo.stickers

import android.media.AudioFormat
import com.iannox.kibo.stickers.design.StickerClip
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StickerSoundTest {
    @Test
    fun aSoundKeepsItsLengthAtAnyRate() {
        for (rate in listOf(8_000, 22_050, 48_000, 96_000)) {
            assertEquals("$rate", 44_100.0, StickerSound.resample(ShortArray(rate), 1, rate).size.toDouble(), 1.0)
        }
    }

    @Test
    fun moreChannelsBecomeTwoWithTheVoicesOfTheMiddleOne() {
        val four = ShortArray(4 * 3) { (it % 4).toShort() }
        assertArrayEquals(shortArrayOf(0, 1, 0, 1, 0, 1), StickerSound.resample(four, 4, 44_100))
        val six = shortArrayOf(1700, 0, 0, 9, 9, 9, 0, 0, 1700, 9, 9, 9)
        assertArrayEquals(shortArrayOf(1000, 0, 700, 700), StickerSound.resample(six, 6, 44_100))
    }

    @Test
    fun whatIsBetweenTwoSamplesIsBetweenTheirValues() =
        assertArrayEquals(shortArrayOf(0, 50, 100, 100), StickerSound.resample(shortArrayOf(0, 100), 1, 22_050))

    @Test
    fun backwardEachChannelStaysItself() {
        val sound = shortArrayOf(1, -1, 2, -2, 3, -3)
        assertArrayEquals(sound, StickerSound.inOrder(sound, 2, StickerClip(), 0))
        assertArrayEquals(shortArrayOf(3, -3, 2, -2, 1, -1), StickerSound.inOrder(sound, 2, StickerClip(order = StickerClip.Order.BACKWARD), 0))
    }

    @Test
    fun aSoundLastsAsLongAsThePictures() {
        val second = ShortArray(44_100) { 1 }
        val clip = StickerClip(order = StickerClip.Order.BACKWARD, stepMs = 100)
        // It ends half a second before them, so backward it starts after as much.
        val backward = StickerSound.inOrder(second, 1, clip, 1500)
        assertEquals(66_150, backward.size)
        assertEquals(22_050, backward.indexOfFirst { it > 0 })
        val bothWays = clip.copy(order = StickerClip.Order.BOTH_WAYS)
        assertEquals(bothWays.moments(1000).size * 4_410, StickerSound.inOrder(second, 1, bothWays, 1000).size)
        assertEquals(second.size, StickerSound.inOrder(second, 1, clip.copy(speedPct = 200), 2000).size)
    }

    @Test
    fun samplesOfAnySizeAreReadAsSixteenBits() = with(StickerSound) {
        fun bytes(size: Int, put: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(put)
        val sample = 0x1234.toShort()
        assertEquals(sample, bytes(4) { putShort(2, sample) }.sampleAt(1, AudioFormat.ENCODING_PCM_16BIT))
        assertEquals(sample, bytes(6) { putShort(4, sample) }.sampleAt(1, AudioFormat.ENCODING_PCM_24BIT_PACKED))
        assertEquals(sample, bytes(8) { putShort(6, sample) }.sampleAt(1, AudioFormat.ENCODING_PCM_32BIT))
        assertEquals(-Short.MAX_VALUE, bytes(8) { putFloat(4, -1.5f) }.sampleAt(1, AudioFormat.ENCODING_PCM_FLOAT).toInt())
    }

    private fun chunk(name: String, content: ByteArray) = name.toByteArray() +
        ByteArray(4) { (content.size shr (8 * it)).toByte() } + content + ByteArray(content.size and 1)

    private fun webp(vararg chunks: ByteArray) =
        "RIFF".toByteArray() + ByteArray(4) + "WEBP".toByteArray() + chunks.fold(ByteArray(0), ByteArray::plus)

    private val canvas = chunk("VP8X", byteArrayOf(2, 0, 0, 0, 99, 0, 0, 0x2B, 1, 0))

    private fun frame(durationMs: Int, flags: Int, picture: ByteArray) =
        chunk("ANMF", byteArrayOf(5, 0, 0, 3, 0, 0, 49, 0, 0, 39, 0, 0, durationMs.toByte(), 0, 0, flags.toByte()) + picture)

    @Test
    fun framesOfAWebpAreFoundByTheirTime() {
        val picture = chunk("VP8L", byteArrayOf(1, 2, 3))
        val webp = AnimatedWebp.read(webp(canvas, chunk("ANIM", ByteArray(6)), frame(100, 0, picture), frame(50, 3, picture)))!!
        assertEquals(listOf(100, 300, 150), listOf(webp.width, webp.height, webp.durationMs))
        assertEquals(listOf(0, 0, 1, 1), listOf(0, 99, 100, 149).map(webp::frameAt))
        with(webp.frames[1]) {
            assertEquals(listOf(10, 6, 50, 40), listOf(x, y, width, height))
            assertEquals(false to true, blends to vanishes)
            assertArrayEquals(picture, this.picture.copyOfRange(12, this.picture.size))
        }
    }

    @Test
    fun aFrameWithAlphaTellsOfIt() {
        val content = chunk("ALPH", byteArrayOf(1)) + chunk("VP8 ", byteArrayOf(2, 3))
        val picture = AnimatedWebp.read(webp(canvas, frame(100, 0, content)))!!.frames.single().picture
        assertArrayEquals(chunk("VP8X", byteArrayOf(0x10, 0, 0, 0, 49, 0, 0, 39, 0, 0)) + content, picture.copyOfRange(12, picture.size))
        assertEquals(picture.size - 8, picture[4].toInt())
    }

    @Test
    fun anythingElseIsNoAnimatedWebp() {
        assertNull(AnimatedWebp.read(ByteArray(0)))
        assertNull(AnimatedWebp.read(webp(chunk("VP8L", ByteArray(20)))))
        assertNull(AnimatedWebp.read(webp(canvas, frame(100, 0, ByteArray(9))).copyOf(60)))
    }

    @Test
    fun eachSceneIsHeardInItsTurn() {
        val one = StickerSound.Turn(ShortArray(44_100) { 100 }, channels = 1, lengthMs = 500)
        val silent = StickerSound.Turn(ShortArray(0), channels = 1, lengthMs = 1000)
        val other = StickerSound.Turn(ShortArray(2 * 4410) { if (it % 2 == 0) 7 else -7 }, channels = 2, lengthMs = 500)
        val whole = StickerSound.join(listOf(one, silent, other))
        assertEquals(2 * 2 * 44_100, whole.size)
        assertEquals("on both sides", listOf<Short>(100, 100), whole.slice(0..1))
        assertEquals("cut where it ends, and nothing after it", setOf<Short>(0), whole.slice(44_100 until 3 * 44_100).toSet())
        assertEquals(listOf<Short>(7, -7), whole.slice(3 * 44_100..3 * 44_100 + 1))
        assertEquals("shorter than its scene", 0.toShort(), whole.last())
    }
}
