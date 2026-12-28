package com.iannox.kibo.qr

import kotlin.math.abs

/** A text as a QR code (ISO/IEC 18004), as small as it fits in. Always bytes in UTF-8. */
internal class QrCode private constructor(private val layout: QrLayout, private val mending: QrMending, codewords: ByteArray) {
    /** How many modules, its little squares, are on a side. */
    val size = layout.size
    private val dark = layout.pattern.copyOf()

    init {
        for ((bit, place) in layout.path.withIndex()) dark[place] = codewords[bit shr 3].toInt() shr (7 - (bit and 7)) and 1 == 1
        val mask = (0 until QrLayout.MASKS).minBy { mask ->
            apply(mask)
            penalty().also { applyMask(mask) }
        }
        apply(mask)
    }

    fun isDark(x: Int, y: Int) = dark[y * size + x]

    /** How many modules a side of what covers its middle can take, for a reader to still have a third of the mending left. */
    val coverable: Int by lazy(LazyThreadSafetyMode.NONE) {
        val codewordAt = IntArray(size * size) { -1 }
        for ((bit, place) in layout.path.withIndex()) codewordAt[place] = bit shr 3
        (size / 3 downTo 1).firstOrNull { side ->
            (size - side) % 2 == 0 && lostUnder(side, codewordAt) * 3 <= mending.correction(layout.version) / 2 * 2
        } ?: 0
    }

    /** The codewords that go in the block that loses most of them. */
    private fun lostUnder(side: Int, codewordAt: IntArray): Int {
        val from = (size - side) / 2
        val lost = HashSet<Int>()
        for (y in from until from + side) for (x in from until from + side) codewordAt[y * size + x].let { if (it != -1) lost += it }
        return lost.groupingBy { mending.blockOf(it, layout.version) }.eachCount().values.maxOrNull() ?: 0
    }

    private fun apply(mask: Int) {
        val format = QrLayout.format(mending, mask)
        for (bit in 0 until QrLayout.FORMAT_BITS) for (place in layout.formatPlaces(bit)) dark[place] = format shr bit and 1 == 1
        applyMask(mask)
    }

    /** Done twice, it is as before. */
    private fun applyMask(mask: Int) {
        for (y in 0 until size) for (x in 0 until size) {
            val at = y * size + x
            if (!layout.fixed[at] && QrLayout.isFlipped(mask, x, y)) dark[at] = !dark[at]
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
        /** Those after it, up to 40, are too thick for the camera of many phones. */
        private const val MAX_VERSION = 25

        /** Null for a [text] too long to be read. */
        fun of(text: String, mending: QrMending = QrMending.SOME): QrCode? {
            val bytes = text.toByteArray()
            val version = (1..MAX_VERSION).find { bytes.size <= room(it, mending) } ?: return null
            return QrCode(QrLayout(version), mending, withCorrection(version, mending, dataOf(bytes, version, mending)))
        }

        private fun countBits(version: Int) = if (version < 10) 8 else 16

        /** How many bytes of text fit. */
        private fun room(version: Int, mending: QrMending) = (mending.dataCodewords(version) * 8 - 4 - countBits(version)) / 8

        private fun dataOf(text: ByteArray, version: Int, mending: QrMending): ByteArray {
            val data = ByteArray(mending.dataCodewords(version))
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
        private fun withCorrection(version: Int, mending: QrMending, data: ByteArray): ByteArray {
            val blocks = mending.blocks(version)
            val correction = mending.correction(version)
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
            val woven = ArrayList<Byte>(QrLayout.codewords(version))
            for (i in 0..short) for (part in parts) if (i < part.size) woven += part[i]
            for (i in 0 until correction) for (mend in mends) woven += mend[i]
            return woven.toByteArray()
        }

        /** The product of (x - 2^i) for each i below [degree], without its first 1. */
        private fun divisor(degree: Int): IntArray {
            val divisor = IntArray(degree).also { it[degree - 1] = 1 }
            for (root in 0 until degree) for (i in 0 until degree) {
                divisor[i] = QrField.times(divisor[i], QrField.power(root)) xor if (i + 1 < degree) divisor[i + 1] else 0
            }
            return divisor
        }

        private fun remainder(data: ByteArray, divisor: IntArray): ByteArray {
            val left = IntArray(divisor.size)
            for (byte in data) {
                val factor = byte.toInt() and 0xFF xor left[0]
                left.copyInto(left, 0, 1)
                left[left.size - 1] = 0
                for (i in left.indices) left[i] = left[i] xor QrField.times(divisor[i], factor)
            }
            return ByteArray(left.size) { left[it].toByte() }
        }

        /** What a phone that reads it takes as a network to join; one without a [password] is open. */
        fun wifi(name: String, password: String): String {
            fun escaped(text: String) = text.replace(Regex("""[\\;,":]""")) { "\\" + it.value }
            return if (password.isEmpty()) "WIFI:T:nopass;S:${escaped(name)};;"
            else "WIFI:T:WPA;S:${escaped(name)};P:${escaped(password)};;"
        }
    }
}
