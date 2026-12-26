package com.iannox.kibo.fonts

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** A font packed for the web, whose outlines are taken apart to pack better: https://www.w3.org/TR/WOFF2. */
internal class Woff2(private val file: ByteArray, private val brotliDictionary: ByteArray) {
    private class Entry(val name: String, val isTakenApart: Boolean, val storedSize: Int)

    fun read(): FontFace {
        val data = ByteBuffer.wrap(file)
        val flavor = data.getInt(4)
        val packedSize = data.getInt(20)
        data.position(48)
        val entries = List(data.unsigned(12)) { readEntry(data) }
        val total = entries.fold(0) { sum, entry -> Math.addExact(sum, entry.storedSize) }
        if (total > FontFace.MAX_SIZE) throw IOException("Too large a font")
        val packedAt = data.position()
        val unpacked = ByteBuffer.wrap(Brotli(file, packedAt, Math.addExact(packedAt, packedSize), total, brotliDictionary).unpack())

        val tables = HashMap<String, ByteBuffer>()
        var at = 0
        for (entry in entries) {
            tables[entry.name] = unpacked.part(at, entry.storedSize)
            at += entry.storedSize
        }
        val takenApart = entries.filter { it.isTakenApart }.map { it.name }
        val outlines = if ("glyf" in takenApart) Outlines(tables.getValue("glyf")) else null
        if (outlines != null) {
            tables["glyf"] = outlines.table
            tables["loca"] = outlines.places
            // The places are written in the longer of the two ways.
            tables["head"] = ByteBuffer.wrap(tables.getValue("head").bytes()).putShort(50, 1)
        }
        if ("hmtx" in takenApart) {
            val lefts = outlines?.lefts ?: throw IOException("Not a font")
            tables["hmtx"] = widths(tables.getValue("hmtx"), tables.getValue("hhea").unsigned(34), lefts)
        }
        return FontFace(flavor, tables)
    }

    private fun readEntry(data: ByteBuffer): Entry {
        val flags = data.unsignedByte()
        val known = flags and 0x3F
        val name = if (known < KNOWN_TABLES.size) KNOWN_TABLES[known] else FontFace.nameOf(data.getInt())
        val way = flags shr 6
        // For these two it is the last way that leaves them as they are, for the others the first.
        val isTakenApart = if (name == "glyf" || name == "loca") way != 3 else way != 0
        val size = data.base128()
        return Entry(name, isTakenApart, if (isTakenApart) data.base128() else size)
    }

    private fun ByteBuffer.base128(): Int {
        var value = 0
        repeat(5) {
            val byte = unsignedByte()
            value = (value shl 7) or (byte and 0x7F)
            if (byte and 0x80 == 0) return if (value >= 0) value else throw IOException("Too large a font")
        }
        throw IOException("Not a font")
    }

    /** The space before each letter is left out where its outline already tells it. */
    private fun widths(data: ByteBuffer, count: Int, lefts: ShortArray): ByteBuffer {
        val flags = data.unsignedByte()
        val glyphs = lefts.size
        val widths = ShortArray(count) { data.getShort() }
        val table = ByteBuffer.allocate(4 * count + 2 * (glyphs - count))
        val befores = ShortArray(glyphs) { i ->
            val isLeftOut = flags and (if (i < count) 1 else 2) != 0
            if (isLeftOut) lefts[i] else data.getShort()
        }
        for (i in 0 until glyphs) {
            if (i < count) table.putShort(widths[i])
            table.putShort(befores[i])
        }
        return table
    }

    /** The outlines put back together, out of the seven streams their parts are kept in. */
    private class Outlines(data: ByteBuffer) {
        val lefts: ShortArray
        val table: ByteBuffer
        /** Where each one starts in [table], and the last one ends. */
        val places: ByteBuffer

        private val pointCounts: ByteBuffer
        private val flags: ByteBuffer
        private val moves: ByteBuffer
        private val parts: ByteBuffer
        private val boxes: ByteBuffer
        private val instructions: ByteBuffer
        private val overlaps: ByteBuffer?
        private val out = ByteArrayOutputStream()

        init {
            val glyphs = data.unsigned(4)
            var at = 36
            fun stream(i: Int): ByteBuffer {
                val size = data.getInt(8 + 4 * i)
                return data.part(at, size).also { at += size }
            }
            val contourCounts = stream(0)
            pointCounts = stream(1)
            flags = stream(2)
            moves = stream(3)
            parts = stream(4)
            boxes = stream(5)
            instructions = stream(6)
            overlaps = if (data.unsigned(2) and 1 != 0) data.part(at, (glyphs + 7) / 8) else null
            val hasBox = boxes.duplicate()
            boxes.position((glyphs + 31) / 32 * 4)

            lefts = ShortArray(glyphs)
            places = ByteBuffer.allocate(4 * (glyphs + 1))
            for (i in 0 until glyphs) {
                places.putInt(4 * i, out.size())
                val contours = contourCounts.getShort().toInt()
                if (contours == 0) continue
                val box = if (hasBox.isSet(i)) ShortArray(4) { boxes.getShort() } else null
                lefts[i] = if (contours < 0) writeParts(box) else writeOutline(contours, box, overlaps?.isSet(i) == true)
                while (out.size() % 4 != 0) out.write(0)
                if (out.size() > FontFace.MAX_SIZE) throw IOException("Too large a font")
            }
            places.putInt(4 * glyphs, out.size())
            table = ByteBuffer.wrap(out.toByteArray())
        }

        private fun ByteBuffer.isSet(i: Int) = get(i / 8).toInt() shr (7 - i % 8) and 1 == 1

        private fun write(value: Int) {
            out.write(value shr 8)
            out.write(value)
        }

        private fun copy(from: ByteBuffer, size: Int) = repeat(size) { out.write(from.get().toInt()) }

        /** A letter made of others, such as those with accents. */
        private fun writeParts(box: ShortArray?): Short {
            if (box == null) throw IOException("Not a font")
            write(-1)
            for (side in box) write(side.toInt())
            var hasInstructions = false
            do {
                val kind = parts.unsigned(parts.position())
                hasInstructions = hasInstructions || kind and 0x100 != 0
                val places = if (kind and 0x1 != 0) 4 else 2
                val scales = if (kind and 0x8 != 0) 2 else if (kind and 0x40 != 0) 4 else if (kind and 0x80 != 0) 8 else 0
                copy(parts, 4 + places + scales)
            } while (kind and 0x20 != 0)
            if (hasInstructions) writeInstructions()
            return box[0]
        }

        private fun writeInstructions() {
            val size = moves.shortNumber()
            write(size)
            copy(instructions, size)
        }

        private fun writeOutline(contours: Int, box: ShortArray?, overlaps: Boolean): Short {
            var points = 0
            val ends = IntArray(contours) {
                points += pointCounts.shortNumber()
                points - 1
            }
            // Their numbers are written in two bytes.
            if (points > minOf(flags.remaining(), 0x10000)) throw IOException("Not a font")
            val xs = IntArray(points)
            val ys = IntArray(points)
            val onCurve = BooleanArray(points)
            var x = 0
            var y = 0
            for (i in 0 until points) {
                val flag = flags.unsignedByte()
                onCurve[i] = flag and 0x80 == 0
                readMove(flag and 0x7F)
                x += moveX
                y += moveY
                xs[i] = x
                ys[i] = y
            }
            val sides = box ?: shortArrayOf(
                xs.minOrNull().orZero(), ys.minOrNull().orZero(), xs.maxOrNull().orZero(), ys.maxOrNull().orZero()
            )
            write(contours)
            for (side in sides) write(side.toInt())
            for (end in ends) write(end)
            writeInstructions()
            for (i in 0 until points) out.write((if (onCurve[i]) 1 else 0) or (if (overlaps && i == 0) 0x40 else 0))
            for (all in arrayOf(xs, ys)) for (i in 0 until points) write(all[i] - if (i == 0) 0 else all[i - 1])
            return sides[0]
        }

        private fun Int?.orZero() = (this ?: 0).toShort()

        private var moveX = 0
        private var moveY = 0

        /** How far the next point is, in as few bytes as its [flag] tells. */
        private fun readMove(flag: Int) {
            fun signed(flag: Int, size: Int) = if (flag and 1 != 0) size else -size
            fun byte() = moves.unsignedByte()
            when {
                flag < 10 -> {
                    moveX = 0
                    moveY = signed(flag, (flag and 14 shl 7) + byte())
                }
                flag < 20 -> {
                    moveX = signed(flag, (flag - 10 and 14 shl 7) + byte())
                    moveY = 0
                }
                flag < 84 -> {
                    val both = byte()
                    moveX = signed(flag, 1 + (flag - 20 and 0x30) + (both shr 4))
                    moveY = signed(flag shr 1, 1 + (flag - 20 and 0x0C shl 2) + (both and 0x0F))
                }
                flag < 120 -> {
                    moveX = signed(flag, 1 + ((flag - 84) / 12 shl 8) + byte())
                    moveY = signed(flag shr 1, 1 + ((flag - 84) % 12 shr 2 shl 8) + byte())
                }
                flag < 124 -> {
                    val first = byte()
                    val shared = byte()
                    moveX = signed(flag, (first shl 4) + (shared shr 4))
                    moveY = signed(flag shr 1, (shared and 0x0F shl 8) + byte())
                }
                else -> {
                    moveX = signed(flag, (byte() shl 8) + byte())
                    moveY = signed(flag shr 1, (byte() shl 8) + byte())
                }
            }
        }

        /** A number that takes one byte when small. */
        private fun ByteBuffer.shortNumber(): Int = when (val first = unsignedByte()) {
            253 -> getShort().toInt() and 0xFFFF
            254 -> unsignedByte() + 506
            255 -> unsignedByte() + 253
            else -> first
        }
    }

    private companion object {
        fun ByteBuffer.unsignedByte() = get().toInt() and 0xFF

        val KNOWN_TABLES = (
            "cmap head hhea hmtx maxp name OS/2 post cvt fpgm glyf loca prep CFF VORG EBDT EBLC gasp hdmx kern LTSH PCLT VDMX " +
                "vhea vmtx BASE GDEF GPOS GSUB EBSC JSTF MATH CBDT CBLC COLR CPAL SVG sbix acnt avar bdat bloc bsln cvar fdsc " +
                "feat fmtx fvar gvar hsty just lcar mort morx opbd prop trak Zapf Silf Glat Gloc Feat Sill"
            ).split(' ').map { it.padEnd(4) }
    }
}
