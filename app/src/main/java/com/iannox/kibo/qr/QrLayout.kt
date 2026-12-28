package com.iannox.kibo.qr

import kotlin.math.abs

/** What all the codes of a [version] share, for [QrCode] to fill in and for [QrReader] to tell apart from what is written. */
internal class QrLayout(val version: Int) {
    /** How many modules, the little squares of a code, are on a side. */
    val size = 17 + 4 * version
    /** Finders, timing and the like: they are in every code, and no mask changes them. */
    val fixed = BooleanArray(size * size)
    /** The dark ones among the [fixed]; what tells the format is left light. */
    val pattern = BooleanArray(size * size)
    /** The place of each bit of the codewords, up and down in columns of two from the right. */
    val path: IntArray

    init {
        for (i in 0 until size) {
            set(6, i, i % 2 == 0)
            set(i, 6, i % 2 == 0)
        }
        for ((middleX, middleY) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
            for (y in -4..4) for (x in -4..4) if (middleX + x in 0 until size && middleY + y in 0 until size) {
                val ring = maxOf(abs(x), abs(y))
                set(middleX + x, middleY + y, ring != 2 && ring != 4)
            }
        }
        val places = alignments()
        for (middleY in places) for (middleX in places) {
            // Three corners have a finder there.
            if (middleX == 6 && (middleY == 6 || middleY == size - 7) || middleX == size - 7 && middleY == 6) continue
            for (y in -2..2) for (x in -2..2) set(middleX + x, middleY + y, maxOf(abs(x), abs(y)) != 1)
        }
        for (bit in 0 until FORMAT_BITS) for (place in formatPlaces(bit)) set(place % size, place / size, false)
        set(8, size - 8, true)
        if (version >= 7) {
            val bits = version shl 12 or remainder(version, 0x1F25, 12)
            for (i in 0 until 18) {
                val far = size - 11 + i % 3
                set(far, i / 3, bits shr i and 1 == 1)
                set(i / 3, far, bits shr i and 1 == 1)
            }
        }
        path = findPath()
    }

    private fun set(x: Int, y: Int, isDark: Boolean) {
        pattern[y * size + x] = isDark
        fixed[y * size + x] = true
    }

    private fun alignments(): List<Int> {
        if (version == 1) return emptyList()
        val count = version / 7 + 2
        val step = (version * 8 + count * 3 + 5) / (count * 4 - 4) * 2
        return listOf(6) + List(count - 1) { size - 7 - it * step }
    }

    /** Both of the places a [bit] of the format is written in. */
    fun formatPlaces(bit: Int): IntArray {
        fun at(x: Int, y: Int) = y * size + x
        return intArrayOf(
            when {
                bit < 6 -> at(8, bit)
                bit < 8 -> at(8, bit + 1)
                bit == 8 -> at(7, 8)
                else -> at(14 - bit, 8)
            },
            if (bit < 8) at(size - 1 - bit, 8) else at(8, size - 15 + bit)
        )
    }

    private fun findPath(): IntArray {
        val path = IntArray(codewords(version) * 8)
        var bit = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) for (x in right downTo right - 1) {
                val y = if ((right + 1) and 2 == 0) size - 1 - step else step
                if (!fixed[y * size + x] && bit < path.size) path[bit++] = y * size + x
            }
            right -= 2
        }
        return path
    }

    companion object {
        const val VERSIONS = 40
        const val MASKS = 8
        const val FORMAT_BITS = 15

        fun codewords(version: Int): Int {
            var modules = (16 * version + 128) * version + 64
            if (version >= 2) {
                val alignments = version / 7 + 2
                modules -= (25 * alignments - 10) * alignments - 55
                if (version >= 7) modules -= 36
            }
            return modules / 8
        }

        fun isFlipped(mask: Int, x: Int, y: Int) = when (mask) {
            0 -> (x + y) % 2
            1 -> y % 2
            2 -> x % 3
            3 -> (x + y) % 3
            4 -> (x / 3 + y / 2) % 2
            5 -> x * y % 2 + x * y % 3
            6 -> (x * y % 2 + x * y % 3) % 2
            else -> ((x + y) % 2 + x * y % 3) % 2
        } == 0

        fun format(mending: QrMending, mask: Int): Int {
            val format = mending.bits shl 3 or mask
            return (format shl 10 or remainder(format, 0x537, 10)) xor 0x5412
        }

        /** The [bits] that mend [value] in the format and the version. */
        private fun remainder(value: Int, divisor: Int, bits: Int): Int {
            var left = value
            repeat(bits) { left = left shl 1 xor (left shr (bits - 1)) * divisor }
            return left
        }
    }
}

/** How much of a code reads even if it is covered or blurred. For each version, from 1: the correction in each block, and the blocks. */
internal enum class QrMending(val bits: Int, private val perBlock: IntArray, private val blocks: IntArray) {
    /** 7% of it. */
    LEAST(
        1,
        intArrayOf(
            7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30,
            30, 30, 30, 30, 30, 30
        ),
        intArrayOf(
            1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25
        )
    ),
    /** 15% of it. */
    SOME(
        0,
        intArrayOf(
            10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28,
            28, 28, 28, 28, 28, 28
        ),
        intArrayOf(
            1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43,
            45, 47, 49
        )
    ),
    /** 25% of it. */
    MORE(
        3,
        intArrayOf(
            13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30,
            30, 30, 30, 30, 30, 30
        ),
        intArrayOf(
            1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59,
            62, 65, 68
        )
    ),
    /** 30% of it, in less than half the room of the first. */
    MOST(
        2,
        intArrayOf(
            17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30,
            30, 30, 30, 30, 30, 30
        ),
        intArrayOf(
            1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66,
            70, 74, 77, 81
        )
    );

    fun correction(version: Int) = perBlock[version - 1]
    fun blocks(version: Int) = blocks[version - 1]
    fun dataCodewords(version: Int) = QrLayout.codewords(version) - correction(version) * blocks(version)

    /** They are woven together, one of each block in turn; the last blocks have one of data more. */
    fun blockOf(codeword: Int, version: Int): Int {
        val blocks = blocks(version)
        val data = dataCodewords(version)
        val inAll = data / blocks * blocks
        return when {
            codeword < inAll -> codeword % blocks
            codeword < data -> blocks - data % blocks + codeword - inAll
            else -> (codeword - data) % blocks
        }
    }
}

/** The field of 256 numbers the correction of a code counts with. */
internal object QrField {
    private val powers = IntArray(510)
    private val logs = IntArray(256)

    init {
        var power = 1
        for (i in 0 until 255) {
            powers[i] = power
            powers[i + 255] = power
            logs[power] = i
            power = power shl 1 xor (power shr 7) * 0x11D
        }
    }

    /** 2 to the [exponent], which may be up to 509. */
    fun power(exponent: Int) = powers[exponent]
    fun times(a: Int, b: Int) = if (a == 0 || b == 0) 0 else powers[logs[a] + logs[b]]
    fun over(a: Int, b: Int) = if (a == 0) 0 else powers[logs[a] + 255 - logs[b]]
}
