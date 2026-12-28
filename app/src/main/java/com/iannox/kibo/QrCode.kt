package com.iannox.kibo

import kotlin.math.abs

/** A text as a QR code (ISO/IEC 18004), as small as it fits in. Always bytes in UTF-8. */
internal class QrCode private constructor(private val version: Int, private val mending: Mending, codewords: ByteArray) {
    /** How much of a code reads even if it is covered or blurred. For each version, from 1: the correction in each block, and the blocks. */
    enum class Mending(val bits: Int, val perBlock: IntArray, val blocks: IntArray) {
        /** 15% of it. */
        SOME(
            0,
            intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28),
            intArrayOf(1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21)
        ),
        /** 30% of it, in about half the room. */
        MOST(
            2,
            intArrayOf(17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30),
            intArrayOf(1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35)
        )
    }

    /** How many modules, its little squares, are on a side. */
    val size = 17 + 4 * version
    private val dark = BooleanArray(size * size)
    /** Finders, timing and the like: they are in every code, and no mask changes them. */
    private val fixed = BooleanArray(size * size)
    /** The codeword each module is a bit of, or -1. */
    private val codewordAt = IntArray(size * size) { -1 }

    init {
        drawPatterns()
        drawCodewords(codewords)
        val mask = (0 until MASKS).minBy { mask ->
            apply(mask)
            penalty().also { applyMask(mask) }
        }
        apply(mask)
    }

    fun isDark(x: Int, y: Int) = dark[y * size + x]

    /** How many modules a side of what covers its middle can take, for a reader to still have a third of the mending left. */
    val coverable: Int by lazy(LazyThreadSafetyMode.NONE) {
        (size / 3 downTo 1).firstOrNull { (size - it) % 2 == 0 && lostUnder(it) * 3 <= mending.perBlock[version - 1] / 2 * 2 } ?: 0
    }

    /** The codewords that go in the block that loses most of them. */
    private fun lostUnder(side: Int): Int {
        val from = (size - side) / 2
        val lost = HashSet<Int>()
        for (y in from until from + side) for (x in from until from + side) codewordAt[y * size + x].let { if (it != -1) lost += it }
        return lost.groupingBy(::blockOf).eachCount().values.maxOrNull() ?: 0
    }

    /** They are woven together: one of each block in turn. */
    private fun blockOf(codeword: Int): Int {
        val blocks = mending.blocks[version - 1]
        val data = dataCodewords(version, mending)
        val inAll = data / blocks * blocks
        return when {
            codeword < inAll -> codeword % blocks
            codeword < data -> blocks - data % blocks + codeword - inAll
            else -> (codeword - data) % blocks
        }
    }

    private fun setFixed(x: Int, y: Int, isDark: Boolean) {
        dark[y * size + x] = isDark
        fixed[y * size + x] = true
    }

    private fun drawPatterns() {
        for (i in 0 until size) {
            setFixed(6, i, i % 2 == 0)
            setFixed(i, 6, i % 2 == 0)
        }
        for ((middleX, middleY) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
            for (y in -4..4) for (x in -4..4) if (middleX + x in 0 until size && middleY + y in 0 until size) {
                val ring = maxOf(abs(x), abs(y))
                setFixed(middleX + x, middleY + y, ring != 2 && ring != 4)
            }
        }
        val places = alignments()
        for (middleY in places) for (middleX in places) {
            // Three corners have a finder there.
            if (middleX == 6 && (middleY == 6 || middleY == size - 7) || middleX == size - 7 && middleY == 6) continue
            for (y in -2..2) for (x in -2..2) setFixed(middleX + x, middleY + y, maxOf(abs(x), abs(y)) != 1)
        }
        // Keeps its place; what it says depends on the mask.
        drawFormat(0)
        if (version >= 7) {
            val bits = version shl 12 or remainder(version, 0x1F25, 12)
            for (i in 0 until 18) {
                val far = size - 11 + i % 3
                setFixed(far, i / 3, bits shr i and 1 == 1)
                setFixed(i / 3, far, bits shr i and 1 == 1)
            }
        }
    }

    private fun alignments(): List<Int> {
        if (version == 1) return emptyList()
        val count = version / 7 + 2
        val step = (version * 4 + count * 2 + 1) / (count * 2 - 2) * 2
        return listOf(6) + List(count - 1) { size - 7 - it * step }
    }

    private fun drawFormat(mask: Int) {
        val format = mending.bits shl 3 or mask
        val bits = (format shl 10 or remainder(format, 0x537, 10)) xor 0x5412
        for (i in 0 until 15) {
            val isDark = bits shr i and 1 == 1
            when {
                i < 6 -> setFixed(8, i, isDark)
                i < 8 -> setFixed(8, i + 1, isDark)
                i == 8 -> setFixed(7, 8, isDark)
                else -> setFixed(14 - i, 8, isDark)
            }
            if (i < 8) setFixed(size - 1 - i, 8, isDark) else setFixed(8, size - 15 + i, isDark)
        }
        setFixed(8, size - 8, true)
    }

    /** Up and down in columns of two, from the right. */
    private fun drawCodewords(codewords: ByteArray) {
        var bit = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) for (x in right downTo right - 1) {
                val y = if ((right + 1) and 2 == 0) size - 1 - step else step
                if (fixed[y * size + x] || bit >= codewords.size * 8) continue
                codewordAt[y * size + x] = bit shr 3
                dark[y * size + x] = codewords[bit shr 3].toInt() shr (7 - (bit and 7)) and 1 == 1
                bit++
            }
            right -= 2
        }
    }

    private fun apply(mask: Int) {
        drawFormat(mask)
        applyMask(mask)
    }

    /** Done twice, it is as before. */
    private fun applyMask(mask: Int) {
        for (y in 0 until size) for (x in 0 until size) {
            val flips = when (mask) {
                0 -> (x + y) % 2
                1 -> y % 2
                2 -> x % 3
                3 -> (x + y) % 3
                4 -> (x / 3 + y / 2) % 2
                5 -> x * y % 2 + x * y % 3
                6 -> (x * y % 2 + x * y % 3) % 2
                else -> ((x + y) % 2 + x * y % 3) % 2
            } == 0
            if (flips && !fixed[y * size + x]) dark[y * size + x] = !dark[y * size + x]
        }
    }

    /** How much of it may confuse a reader: long runs, blocks, what looks like a finder, too much of one color. */
    private fun penalty(): Int {
        var penalty = 0
        for (down in listOf(false, true)) for (line in 0 until size) {
            var run = 0
            var last = 0
            for (i in 0 until size) {
                val isDark = if (down) isDark(line, i) else isDark(i, line)
                run = if (i > 0 && isDark == (last and 1 == 1)) run + 1 else 1
                if (run == 5) penalty += 3 else if (run > 5) penalty++
                last = (last shl 1 or if (isDark) 1 else 0) and 0x7FF
                if (i >= 10 && (last == 0b10111010000 || last == 0b00001011101)) penalty += 40
            }
        }
        for (y in 1 until size) for (x in 1 until size) {
            val isDark = isDark(x, y)
            if (isDark == isDark(x - 1, y) && isDark == isDark(x, y - 1) && isDark == isDark(x - 1, y - 1)) penalty += 3
        }
        return penalty + abs(dark.count { it } * 20 - dark.size * 10) / dark.size * 10
    }

    companion object {
        private const val MASKS = 8
        /** Those after it, up to 40, are too thick for the camera of many phones. */
        private const val MAX_VERSION = 25

        /** Null for a [text] too long to be read. */
        fun of(text: String, mending: Mending = Mending.SOME): QrCode? {
            val bytes = text.toByteArray()
            val version = (1..MAX_VERSION).find { bytes.size <= room(it, mending) } ?: return null
            return QrCode(version, mending, withCorrection(version, mending, dataOf(bytes, version, mending)))
        }

        private fun codewords(version: Int): Int {
            var modules = (16 * version + 128) * version + 64
            if (version >= 2) {
                val alignments = version / 7 + 2
                modules -= (25 * alignments - 10) * alignments - 55
                if (version >= 7) modules -= 36
            }
            return modules / 8
        }

        private fun dataCodewords(version: Int, mending: Mending) =
            codewords(version) - mending.perBlock[version - 1] * mending.blocks[version - 1]

        private fun countBits(version: Int) = if (version < 10) 8 else 16

        /** How many bytes of text fit. */
        private fun room(version: Int, mending: Mending) = (dataCodewords(version, mending) * 8 - 4 - countBits(version)) / 8

        private fun dataOf(text: ByteArray, version: Int, mending: Mending): ByteArray {
            val data = ByteArray(dataCodewords(version, mending))
            var at = 0
            fun put(value: Int, bits: Int) {
                for (bit in bits - 1 downTo 0) {
                    if (value shr bit and 1 == 1) data[at shr 3] = (data[at shr 3].toInt() or (0x80 shr (at and 7))).toByte()
                    at++
                }
            }
            put(0b0100, 4)
            put(text.size, countBits(version))
            for (byte in text) put(byte.toInt() and 0xFF, 8)
            // The end takes four bits, and the text left just as many before a whole byte.
            for ((i, byte) in ((at + 4) / 8 until data.size).withIndex()) data[byte] = (if (i % 2 == 0) 0xEC else 0x11).toByte()
            return data
        }

        /** [data] in blocks, each followed by what mends it, all of them woven together. */
        private fun withCorrection(version: Int, mending: Mending, data: ByteArray): ByteArray {
            val blocks = mending.blocks[version - 1]
            val correction = mending.perBlock[version - 1]
            val short = data.size / blocks
            // The last ones have a codeword more.
            val longOnes = data.size % blocks
            var from = 0
            val parts = List(blocks) {
                val length = short + if (it >= blocks - longOnes) 1 else 0
                data.copyOfRange(from, from + length).also { from += length }
            }
            val divisor = divisor(correction)
            val mends = parts.map { remainder(it, divisor) }
            val woven = ArrayList<Byte>(codewords(version))
            for (i in 0..short) for (part in parts) if (i < part.size) woven += part[i]
            for (i in 0 until correction) for (mend in mends) woven += mend[i]
            return woven.toByteArray()
        }

        /** The product of (x - 2^i) for each i below [degree], without its first 1. */
        private fun divisor(degree: Int): IntArray {
            val divisor = IntArray(degree).also { it[degree - 1] = 1 }
            var root = 1
            repeat(degree) {
                for (i in 0 until degree) divisor[i] = times(divisor[i], root) xor if (i + 1 < degree) divisor[i + 1] else 0
                root = times(root, 2)
            }
            return divisor
        }

        private fun remainder(data: ByteArray, divisor: IntArray): ByteArray {
            val left = IntArray(divisor.size)
            for (byte in data) {
                val factor = byte.toInt() and 0xFF xor left[0]
                left.copyInto(left, 0, 1)
                left[left.size - 1] = 0
                for (i in left.indices) left[i] = left[i] xor times(divisor[i], factor)
            }
            return ByteArray(left.size) { left[it].toByte() }
        }

        /** In the field of 256 numbers these codes count with. */
        private fun times(a: Int, b: Int): Int {
            var product = 0
            for (bit in 7 downTo 0) {
                product = product shl 1 xor (product shr 7) * 0x11D
                product = product xor (b shr bit and 1) * a
            }
            return product
        }

        /** The [bits] that mend [value] in the format and the version. */
        private fun remainder(value: Int, divisor: Int, bits: Int): Int {
            var left = value
            repeat(bits) { left = left shl 1 xor (left shr (bits - 1)) * divisor }
            return left
        }

        /** What a phone that reads it takes as a network to join; one without a [password] is open. */
        fun wifi(name: String, password: String): String {
            fun escaped(text: String) = text.replace(Regex("""[\\;,":]""")) { "\\" + it.value }
            return if (password.isEmpty()) "WIFI:T:nopass;S:${escaped(name)};;"
            else "WIFI:T:WPA;S:${escaped(name)};P:${escaped(password)};;"
        }
    }
}
