package com.iannox.kibo.media

import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** Writes [Frames] as a GIF that never stops. */
internal object GifWriter {
    private const val TRANSPARENT = 255
    /** Between two frames, a pixel that changes less than this is only noise: left as it was, it takes no room. */
    private const val NOISE = 18

    // Spreads what 32 levels lose over nearby pixels, always the same way: moving, it would flicker.
    private val DITHER = intArrayOf(-4, 0, -3, 1, 2, -2, 3, -1, -3, 1, -4, 0, 3, -1, 2, -2)

    fun write(frames: Frames): ByteArray {
        val palette = Palette.of(frames.pixels)
        val out = ByteArrayOutputStream()
        out.writeHeader(frames, palette)
        val shown = IntArray(frames.width * frames.height)
        val indices = ByteArray(shown.size)
        val lzw = GifLzw()
        for ((n, pixels) in frames.pixels.withIndex()) {
            pickColors(pixels, shown, indices, frames.width, palette)
            // Each frame is drawn over the one before, which goes away first if there is to be nothing in some place.
            val next = frames.pixels[(n + 1) % frames.pixels.size]
            val clears = shown.indices.any { isSeen(shown[it]) && !isSeen(next[it]) }
            if (clears) shown.fill(0)
            out.writeFrameHeader(frames, clears)
            lzw.write(indices, out)
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeHeader(frames: Frames, palette: Palette) {
        write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShort(frames.width)
        writeShort(frames.height)
        // One palette of 256 colors for all the frames, of 8 bits each.
        write(0xF7)
        write(0)
        write(0)
        for (color in palette.colors) {
            write(color shr 16)
            write(color shr 8)
            write(color)
        }
        write(byteArrayOf(0x21, 0xFF.toByte(), 11))
        write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        write(byteArrayOf(3, 1, 0, 0, 0))
    }

    private fun ByteArrayOutputStream.writeFrameHeader(frames: Frames, clears: Boolean) {
        write(byteArrayOf(0x21, 0xF9.toByte(), 4, if (clears) 0x09 else 0x05))
        writeShort(frames.stepMs / 10)
        write(TRANSPARENT)
        write(0)
        write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(frames.width)
        writeShort(frames.height)
        write(0)
    }

    /** Puts in [indices] what [pixels] change of what is [shown], and in that what they do. */
    private fun pickColors(pixels: IntArray, shown: IntArray, indices: ByteArray, width: Int, palette: Palette) {
        for (i in pixels.indices) {
            val color = pixels[i]
            if (!isSeen(color) || isSeen(shown[i]) && isNoise(color, shown[i])) {
                indices[i] = TRANSPARENT.toByte()
            } else {
                shown[i] = color
                indices[i] = palette.nearest(color, DITHER[(i / width and 3) * 4 + (i % width and 3)]).toByte()
            }
        }
    }

    private fun isSeen(color: Int) = color ushr 24 >= 128

    private fun isNoise(a: Int, b: Int): Boolean {
        fun gap(shift: Int) = abs((a shr shift and 0xFF) - (b shr shift and 0xFF))
        return gap(16) + gap(8) + gap(0) < NOISE
    }

    private fun ByteArrayOutputStream.writeShort(value: Int) {
        write(value)
        write(value shr 8)
    }

    /** The 255 colors that stand for all the others, found by halving again and again the box that holds the most. */
    private class Palette(boxes: List<Box>) {
        val colors = IntArray(256).also { for ((i, box) in boxes.withIndex()) it[i] = box.average() }
        private val count = boxes.size
        /** By color in 15 bits; -1 until first asked for. */
        private val nearest = ShortArray(1 shl 15) { -1 }

        fun nearest(color: Int, dither: Int): Int {
            fun level(shift: Int) = ((color shr shift and 0xFF) + dither).coerceIn(0, 255) shr 3
            val key = level(16) shl 10 or (level(8) shl 5) or level(0)
            if (nearest[key] < 0) nearest[key] = search(key).toShort()
            return nearest[key].toInt()
        }

        private fun search(key: Int): Int {
            var best = 0
            var bestGap = Int.MAX_VALUE
            for (i in 0 until count) {
                var gap = 0
                for (channel in 0..2) {
                    val d = full(level(key, channel)) - (colors[i] shr (16 - 8 * channel) and 0xFF)
                    gap += d * d
                }
                if (gap < bestGap) {
                    bestGap = gap
                    best = i
                }
            }
            return best
        }

        companion object {
            fun of(frames: List<IntArray>): Palette {
                val counts = IntArray(1 shl 15)
                // The true colors, not the levels they fall in: a plain background would come out of another shade.
                val sums = LongArray(3 shl 15)
                for (pixels in frames) for (i in pixels.indices step 3) {
                    val color = pixels[i]
                    if (!isSeen(color)) continue
                    val key = (color shr 9 and 0x7C00) or (color shr 6 and 0x3E0) or (color shr 3 and 0x1F)
                    counts[key]++
                    for (channel in 0..2) sums[key * 3 + channel] += (color shr (16 - 8 * channel) and 0xFF).toLong()
                }
                val used = counts.indices.filter { counts[it] > 0 }
                if (used.isEmpty()) return Palette(emptyList())
                val boxes = arrayListOf(Box(used, counts, sums))
                while (boxes.size < TRANSPARENT) {
                    val widest = boxes.filter { it.colors.size > 1 }.maxByOrNull { it.total * it.width } ?: break
                    boxes.remove(widest)
                    boxes += widest.halves()
                }
                return Palette(boxes)
            }
        }
    }

    private class Box(val colors: List<Int>, private val counts: IntArray, private val sums: LongArray) {
        val total = colors.sumOf { counts[it].toLong() }
        private val channel: Int
        val width: Int

        init {
            val widths = (0..2).map { channel -> colors.maxOf { level(it, channel) } - colors.minOf { level(it, channel) } }
            width = widths.max()
            channel = widths.indexOf(width)
        }

        fun halves(): List<Box> {
            val sorted = colors.sortedBy { level(it, channel) }
            var seen = 0L
            val middle = sorted.indexOfFirst {
                seen += counts[it]
                seen * 2 >= total
            }.coerceIn(0, sorted.size - 2) + 1
            return listOf(Box(sorted.subList(0, middle), counts, sums), Box(sorted.subList(middle, sorted.size), counts, sums))
        }

        fun average(): Int = (0..2).fold(0) { color, channel ->
            color shl 8 or (colors.sumOf { sums[it * 3 + channel] } / total).toInt()
        }
    }

    private fun level(key: Int, channel: Int) = key shr (10 - 5 * channel) and 0x1F

    /** One of 32 levels as one of 256. */
    private fun full(level: Int) = level shl 3 or (level shr 2)
}

/** The compression of GIFs, for pictures of 256 colors. */
private class GifLzw {
    // Open addressing: a sequence known and the color after it, and the code they have together.
    private val keys = IntArray(1 shl 13)
    private val codes = ShortArray(1 shl 13)
    private val block = ByteArray(255)
    private var blockSize = 0
    private var bits = 0
    private var bitCount = 0

    fun write(indices: ByteArray, out: ByteArrayOutputStream) {
        out.write(8)
        keys.fill(-1)
        var next = FIRST
        var width = 9
        put(CLEAR, width, out)
        var prefix = indices[0].toInt() and 0xFF
        for (i in 1 until indices.size) {
            val color = indices[i].toInt() and 0xFF
            val key = prefix shl 8 or color
            var slot = (key * -0x61c88647) ushr 19
            while (keys[slot] != -1 && keys[slot] != key) slot = (slot + 1) and (keys.size - 1)
            if (keys[slot] == key) {
                prefix = codes[slot].toInt()
                continue
            }
            put(prefix, width, out)
            if (next < 4096) {
                if (next == 1 shl width) width++
                keys[slot] = key
                codes[slot] = next++.toShort()
            } else {
                put(CLEAR, width, out)
                keys.fill(-1)
                next = FIRST
                width = 9
            }
            prefix = color
        }
        put(prefix, width, out)
        // The reader learns one more code after that one, which may need another bit.
        if (next == 1 shl width && width < 12) width++
        put(END, width, out)
        if (bitCount > 0) putByte(bits, out)
        flush(out)
        out.write(0)
        bits = 0
        bitCount = 0
    }

    private fun put(code: Int, width: Int, out: ByteArrayOutputStream) {
        bits = bits or (code shl bitCount)
        bitCount += width
        while (bitCount >= 8) {
            putByte(bits, out)
            bits = bits ushr 8
            bitCount -= 8
        }
    }

    private fun putByte(value: Int, out: ByteArrayOutputStream) {
        block[blockSize++] = value.toByte()
        if (blockSize == block.size) flush(out)
    }

    private fun flush(out: ByteArrayOutputStream) {
        if (blockSize == 0) return
        out.write(blockSize)
        out.write(block, 0, blockSize)
        blockSize = 0
    }

    private companion object {
        const val CLEAR = 256
        const val END = 257
        const val FIRST = 258
    }
}
