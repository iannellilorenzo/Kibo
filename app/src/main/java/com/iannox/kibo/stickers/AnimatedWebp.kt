package com.iannox.kibo.stickers

import java.io.ByteArrayOutputStream
import kotlin.experimental.or

/** A frame of an [AnimatedWebp], whose [picture] is a WebP by itself. */
internal class WebpFrame(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val durationMs: Int,
    /** Over what is there, instead of in its place. */
    val blends: Boolean,
    /** Its place is empty again once its time is over. */
    val vanishes: Boolean,
    val picture: ByteArray
) {
    fun lasting(ms: Int) = WebpFrame(x, y, width, height, ms, blends, vanishes, picture)
}

/** The frames of a WebP that moves, which Android only plays: it can neither tell them apart nor put them together. */
internal class AnimatedWebp private constructor(val width: Int, val height: Int, val frames: List<WebpFrame>) {
    private val ends = IntArray(frames.size).also { ends ->
        var end = 0
        for ((i, frame) in frames.withIndex()) {
            // Read as browsers do: a time too short to be meant.
            end += if (frame.durationMs <= 10) 100 else frame.durationMs
            ends[i] = end
        }
    }
    val durationMs = ends.last()

    fun frameAt(ms: Int) = ends.indexOfFirst { ms < it }.let { if (it == -1) ends.lastIndex else it }

    companion object {
        private const val MOVES: Byte = 0x02
        private const val HAS_ALPHA: Byte = 0x10
        private val PIXELS = setOf("ALPH", "VP8 ", "VP8L")

        /** Null if it is anything else. */
        fun read(bytes: ByteArray): AnimatedWebp? {
            if (bytes.size < 12 || bytes.name(0) != "RIFF" || bytes.name(8) != "WEBP") return null
            var width = 0
            var height = 0
            val frames = ArrayList<WebpFrame>()
            bytes.forEachChunk(12, bytes.size) { name, start, end ->
                if (name == "VP8X" && end - start >= 10) {
                    width = bytes.number(start + 4) + 1
                    height = bytes.number(start + 7) + 1
                } else if (name == "ANMF" && end - start > 16) {
                    val flags = bytes[start + 15].toInt()
                    val frameWidth = bytes.number(start + 6) + 1
                    val frameHeight = bytes.number(start + 9) + 1
                    frames += WebpFrame(
                        bytes.number(start) * 2, bytes.number(start + 3) * 2, frameWidth, frameHeight, bytes.number(start + 12),
                        blends = flags and 2 == 0, vanishes = flags and 1 != 0,
                        picture = pictureOf(bytes, start + 16, end, frameWidth, frameHeight)
                    )
                }
            }
            return if (width == 0 || frames.isEmpty()) null else AnimatedWebp(width, height, frames)
        }

        /** One of [frames], over and over. */
        fun write(width: Int, height: Int, frames: List<WebpFrame>): ByteArray {
            val content = ByteArrayOutputStream()
            fun chunk(name: String, vararg parts: ByteArray) {
                val size = parts.sumOf { it.size }
                content.write(name.toByteArray() + littleEndian(size, 4))
                parts.forEach(content::write)
                if (size and 1 != 0) content.write(0)
            }
            content.write("WEBP".toByteArray())
            chunk("VP8X", byteArrayOf(MOVES or HAS_ALPHA, 0, 0, 0), littleEndian(width - 1, 3), littleEndian(height - 1, 3))
            // On nothing, and without an end.
            chunk("ANIM", ByteArray(6))
            for (frame in frames) with(frame) {
                val how = (if (blends) 0 else 2) or (if (vanishes) 1 else 0)
                chunk(
                    "ANMF", littleEndian(x / 2, 3), littleEndian(y / 2, 3), littleEndian(this.width - 1, 3), littleEndian(this.height - 1, 3),
                    littleEndian(durationMs, 3), byteArrayOf(how.toByte()), contentOf(picture)
                )
            }
            return "RIFF".toByteArray() + littleEndian(content.size(), 4) + content.toByteArray()
        }

        /** What a WebP that does not move has to say about its pixels, without the rest. */
        private fun contentOf(picture: ByteArray): ByteArray {
            val kept = ByteArrayOutputStream()
            picture.forEachChunk(12, picture.size) { name, start, end ->
                // Another program may have left out the byte that makes a size even.
                if (name in PIXELS) kept.write(picture.copyOfRange(start - 8, end + (end - start and 1)))
            }
            return kept.toByteArray()
        }

        /** What a frame holds, between [start] and [end], as a file of its own. */
        private fun pictureOf(bytes: ByteArray, start: Int, end: Int, width: Int, height: Int): ByteArray {
            var hasAlpha = false
            bytes.forEachChunk(start, end) { name, _, _ -> if (name == "ALPH") hasAlpha = true }
            // Kept apart from the colors, the alpha is only read if the header tells of it.
            val header = if (!hasAlpha) ByteArray(0) else
                "VP8X".toByteArray() + littleEndian(10, 4) + byteArrayOf(HAS_ALPHA, 0, 0, 0) + littleEndian(width - 1, 3) + littleEndian(height - 1, 3)
            return "RIFF".toByteArray() + littleEndian(4 + header.size + end - start, 4) + "WEBP".toByteArray() + header + bytes.copyOfRange(start, end)
        }

        private inline fun ByteArray.forEachChunk(from: Int, to: Int, action: (name: String, start: Int, end: Int) -> Unit) {
            var at = from
            while (at + 8 <= to) {
                val size = number(at + 4) or (this[at + 7].toInt() shl 24)
                if (size < 0 || size > to - at - 8) return
                action(name(at), at + 8, at + 8 + size)
                at += 8 + size + (size and 1)
            }
        }

        private fun ByteArray.name(at: Int) = String(this, at, 4, Charsets.US_ASCII)

        /** Of three bytes, the smallest first. */
        private fun ByteArray.number(at: Int) = (0..2).sumOf { (this[at + it].toInt() and 0xFF) shl (8 * it) }

        private fun littleEndian(value: Int, bytes: Int) = ByteArray(bytes) { (value shr (8 * it)).toByte() }
    }
}
