package com.iannox.kibo.fonts

import java.io.IOException

/**
 * Unpacks Brotli (RFC 7932), which WOFF2 fonts are packed with and Android has no way to read.
 * [dictionary] is the one the format comes with.
 */
internal class Brotli(private val packed: ByteArray, private var at: Int, private val end: Int, size: Int, private val dictionary: ByteArray) {
    private val out = ByteArray(size)
    private var written = 0

    private var held = 0L
    private var heldBits = 0

    private fun bits(count: Int): Int {
        while (heldBits < count) {
            if (at >= end) throw IOException("Brotli data ends too soon")
            held = held or ((packed[at++].toLong() and 0xFF) shl heldBits)
            heldBits += 8
        }
        val value = (held and ((1L shl count) - 1)).toInt()
        held = held ushr count
        heldBits -= count
        return value
    }

    private fun flag() = bits(1) == 1

    private fun toByteBoundary() {
        bits(heldBits % 8)
    }

    /** Codes of up to 15 bits for symbols of the given [lengths], 0 for the ones not in use. */
    private class PrefixCode(lengths: IntArray) {
        private val ofLength = IntArray(MAX_LENGTH + 1)
        private val symbols: IntArray
        /** The one symbol there is, which takes no bits. */
        private val only: Int

        init {
            for (length in lengths) if (length > 0) ofLength[length]++
            val next = IntArray(MAX_LENGTH + 2)
            for (length in 1..MAX_LENGTH) next[length + 1] = next[length] + ofLength[length]
            symbols = IntArray(next[MAX_LENGTH + 1])
            for ((symbol, length) in lengths.withIndex()) if (length > 0) symbols[next[length]++] = symbol
            only = if (symbols.size == 1) symbols[0] else -1
        }

        fun read(from: Brotli): Int {
            if (only >= 0) return only
            var code = 0
            var first = 0
            var index = 0
            for (length in 1..MAX_LENGTH) {
                code = code or from.bits(1)
                val count = ofLength[length]
                if (code - count < first) return symbols[index + code - first]
                index += count
                first = (first + count) shl 1
                code = code shl 1
            }
            throw IOException("No such Brotli code")
        }
    }

    private fun prefixCode(alphabet: Int): PrefixCode {
        val lengths = IntArray(alphabet)
        val skipped = bits(2)
        if (skipped != 1) {
            readLengths(lengths, skipped)
            return PrefixCode(lengths)
        }
        val symbolBits = 32 - Integer.numberOfLeadingZeros(alphabet - 1)
        val count = bits(2) + 1
        val symbols = IntArray(count) { bits(symbolBits) }
        if (symbols.any { it >= alphabet } || symbols.distinct().size < count) throw IOException("Not a Brotli code")
        val pattern = when (count) {
            1 -> intArrayOf(1)
            2 -> intArrayOf(1, 1)
            3 -> intArrayOf(1, 2, 2)
            else -> if (flag()) intArrayOf(1, 2, 3, 3) else intArrayOf(2, 2, 2, 2)
        }
        for ((i, symbol) in symbols.withIndex()) lengths[symbol] = pattern[i]
        return PrefixCode(lengths)
    }

    /** The lengths of a code, themselves written in a code whose lengths come first. */
    private fun readLengths(lengths: IntArray, skipped: Int) {
        val ofLengths = IntArray(18)
        var room = 32
        var used = 0
        for (i in skipped until 18) {
            if (room <= 0) break
            val length = lengthOfLength()
            if (length == 0) continue
            ofLengths[LENGTH_ORDER[i]] = length
            room -= 32 shr length
            used++
        }
        if (used != 1 && room != 0) throw IOException("Not a Brotli code")
        val code = PrefixCode(ofLengths)

        var symbol = 0
        var previous = 8
        var repeated = 0
        var repeating = 0
        var left = 1 shl MAX_LENGTH
        while (symbol < lengths.size && left > 0) {
            val length = code.read(this)
            if (length < 16) {
                repeated = 0
                lengths[symbol++] = length
                if (length != 0) {
                    previous = length
                    left -= (1 shl MAX_LENGTH) shr length
                }
                continue
            }
            val extraBits = length - 14
            val value = if (length == 16) previous else 0
            if (repeating != value) {
                repeated = 0
                repeating = value
            }
            val before = repeated
            if (repeated > 0) repeated = (repeated - 2) shl extraBits
            repeated += bits(extraBits) + 3
            val more = repeated - before
            if (more > lengths.size - symbol) throw IOException("Not a Brotli code")
            lengths.fill(value, symbol, symbol + more)
            symbol += more
            if (value != 0) left -= more shl (MAX_LENGTH - value)
        }
        if (left != 0) throw IOException("Not a Brotli code")
    }

    private fun lengthOfLength(): Int = when (bits(2)) {
        0 -> 0
        1 -> 4
        2 -> 3
        else -> when {
            !flag() -> 2
            !flag() -> 1
            else -> 5
        }
    }

    /** A number of kinds, 1 to 256. */
    private fun kinds(): Int {
        if (!flag()) return 1
        val extra = bits(3)
        return bits(extra) + (1 shl extra) + 1
    }

    /** The runs that literals, commands or distances of one kind come in. */
    private inner class Blocks {
        val kinds = kinds()
        var kind = 0
            private set
        private var before = 1
        private val kindCode = if (kinds > 1) prefixCode(kinds + 2) else null
        private val lengthCode = if (kinds > 1) prefixCode(BLOCK_BASE.size) else null
        private var left = if (kinds > 1) length() else Int.MAX_VALUE

        private fun length(): Int {
            val code = lengthCode!!.read(this@Brotli)
            return BLOCK_BASE[code] + bits(BLOCK_BITS[code])
        }

        fun next() {
            if (left == 0) {
                val code = kindCode!!.read(this@Brotli)
                val next = when (code) {
                    0 -> before
                    1 -> (kind + 1) % kinds
                    else -> code - 2
                }
                before = kind
                kind = next
                left = length()
            }
            left--
        }
    }

    /** Which of [codes] each of [size] contexts uses. */
    private fun contextMap(size: Int, codes: Int): IntArray {
        val longestRun = if (flag()) bits(4) + 1 else 0
        val code = prefixCode(codes + longestRun)
        val map = IntArray(size)
        var i = 0
        while (i < size) {
            val value = code.read(this)
            if (value > longestRun) map[i++] = value - longestRun
            else if (value == 0) i++
            else i += (1 shl value) + bits(value)
        }
        if (i > size) throw IOException("Not a Brotli context map")
        if (flag()) {
            // Each was written as its place among those used last.
            val recent = IntArray(256) { it }
            for (k in map.indices) {
                val place = map[k]
                val value = recent[place]
                recent.copyInto(recent, 1, 0, place)
                recent[0] = value
                map[k] = value
            }
        }
        return map
    }

    private val lastDistances = intArrayOf(16, 15, 11, 4)
    private var lastDistance = 3

    fun unpack(): ByteArray {
        val window = (1 shl windowBits()) - 16
        do {
            val isLast = flag()
            if (isLast && flag()) break
            val nibbles = bits(2) + 4
            if (nibbles == 7) {
                skipMetadata()
                continue
            }
            val length = bits(4 * nibbles) + 1
            if (length > out.size - written) throw IOException("More Brotli data than expected")
            if (!isLast && flag()) copyPlain(length) else unpackBlock(written + length, window)
        } while (!isLast)
        if (written != out.size) throw IOException("Less Brotli data than expected")
        return out
    }

    private fun windowBits(): Int {
        if (!flag()) return 16
        val large = bits(3)
        if (large != 0) return 17 + large
        return when (val small = bits(3)) {
            0 -> 17
            1 -> throw IOException("Unknown kind of Brotli")
            else -> 8 + small
        }
    }

    private fun skipMetadata() {
        if (flag()) throw IOException("Unknown kind of Brotli")
        val bytes = bits(2)
        val length = if (bytes == 0) 0 else bits(8 * bytes) + 1
        toByteBoundary()
        repeat(length) { bits(8) }
    }

    private fun copyPlain(length: Int) {
        toByteBoundary()
        repeat(length) { out[written++] = bits(8).toByte() }
    }

    private fun unpackBlock(until: Int, window: Int) {
        val literals = Blocks()
        val commands = Blocks()
        val distances = Blocks()
        val postfixBits = bits(2)
        val direct = bits(4) shl postfixBits
        val modes = IntArray(literals.kinds) { bits(2) }
        val literalCount = kinds()
        val literalMap = if (literalCount > 1) contextMap(64 * literals.kinds, literalCount) else IntArray(64 * literals.kinds)
        val distanceCount = kinds()
        val distanceMap = if (distanceCount > 1) contextMap(4 * distances.kinds, distanceCount) else IntArray(4 * distances.kinds)
        val literalCodes = Array(literalCount) { prefixCode(256) }
        val commandCodes = Array(commands.kinds) { prefixCode(704) }
        val distanceCodes = Array(distanceCount) { prefixCode(16 + direct + (48 shl postfixBits)) }

        while (written < until) {
            commands.next()
            val command = commandCodes[commands.kind].read(this)
            val cell = command shr 6
            val insertCode = INSERT_CELL[cell] * 8 + (command shr 3 and 7)
            val copyCode = COPY_CELL[cell] * 8 + (command and 7)
            val insert = INSERT_BASE[insertCode] + bits(INSERT_BITS[insertCode])
            val copy = COPY_BASE[copyCode] + bits(COPY_BITS[copyCode])

            if (insert > until - written) throw IOException("More Brotli data than expected")
            repeat(insert) {
                literals.next()
                val context = context(modes[literals.kind])
                out[written++] = literalCodes[literalMap[64 * literals.kind + context]].read(this).toByte()
            }
            if (written == until) return

            var code = 0
            if (command >= 128) {
                distances.next()
                code = distanceCodes[distanceMap[4 * distances.kind + minOf(copy - 2, 3)]].read(this)
            }
            val distance = distance(code, direct, postfixBits)
            val reach = minOf(window, written)
            if (distance > reach) {
                copyWord(distance - reach - 1, copy, until)
                continue
            }
            if (code != 0) {
                lastDistance = (lastDistance + 1) % 4
                lastDistances[lastDistance] = distance
            }
            if (copy > until - written) throw IOException("More Brotli data than expected")
            repeat(copy) {
                out[written] = out[written - distance]
                written++
            }
        }
    }

    private fun byteBefore(back: Int) = if (written >= back) out[written - back].toInt() and 0xFF else 0

    private fun context(mode: Int): Int {
        val last = byteBefore(1)
        return when (mode) {
            0 -> last and 0x3F
            1 -> last shr 2
            2 -> kindOfLast(last) or kindOfOneBefore(byteBefore(2))
            else -> (size(last) shl 3) or size(byteBefore(2))
        }
    }

    private fun kindOfLast(byte: Int) = when {
        byte >= 192 -> 2 or (byte and 1)
        byte >= 128 -> byte and 1
        else -> (TEXT_KINDS[byte] - 'A') * 4
    }

    private fun kindOfOneBefore(byte: Int) = when (byte.toChar()) {
        in 'a'..'z' -> 3
        in 'A'..'Z', in '0'..'9' -> 2
        in ' '..'~' -> 1
        else -> if (byte >= 192) 2 else 0
    }

    private fun size(byte: Int) = when {
        byte == 0 -> 0
        byte < 16 -> 1
        byte < 64 -> 2
        byte < 128 -> 3
        byte < 192 -> 4
        byte < 240 -> 5
        byte < 255 -> 6
        else -> 7
    }

    private fun distance(code: Int, direct: Int, postfixBits: Int): Int {
        if (code < 16) {
            val back = if (code < 4) code else if (code < 10) 0 else 1
            val change = if (code < 4) 0 else NEAR[(code - 4) % 6]
            val distance = lastDistances[(lastDistance - back + 4) % 4] + change
            if (distance <= 0) throw IOException("No such Brotli distance")
            return distance
        }
        val far = code - 16 - direct
        if (far < 0) return code - 15
        val extraBits = 1 + (far shr (postfixBits + 1))
        val offset = ((2 + (far shr postfixBits and 1)) shl extraBits) - 4
        return ((offset + bits(extraBits)) shl postfixBits) + (far and ((1 shl postfixBits) - 1)) + direct + 1
    }

    /** A word of the dictionary, changed one of 121 ways. */
    private fun copyWord(id: Int, length: Int, until: Int) {
        if (length !in 4..24) throw IOException("No such Brotli word")
        val bits = WORD_BITS[length - 4]
        val change = id shr bits
        if (change * 3 >= CHANGES.length) throw IOException("No such Brotli word")
        var from = 0
        for (shorter in 4 until length) from += shorter shl WORD_BITS[shorter - 4]
        from += length * (id and ((1 shl bits) - 1))
        val word = dictionary.copyOfRange(from, from + length)

        var first = 0
        var last = length
        when (val kind = CHANGES[change * 3 + 1] - '#') {
            in 1..9 -> last = maxOf(0, length - kind)
            10 -> capitalize(word, 0)
            11 -> {
                var i = 0
                while (i < length) i += capitalize(word, i)
            }
            in 12..20 -> first = minOf(length, kind - 11)
        }
        write(AFFIXES[CHANGES[change * 3] - '#'])
        write(word, first, last)
        write(AFFIXES[CHANGES[change * 3 + 2] - '#'])
        if (written > until) throw IOException("More Brotli data than expected")
    }

    private fun write(bytes: ByteArray, from: Int = 0, to: Int = bytes.size) {
        if (to - from > out.size - written) throw IOException("More Brotli data than expected")
        bytes.copyInto(out, written, from, to)
        written += to - from
    }

    /** How the format has it, right for ASCII only. Returns the bytes of the letter. */
    private fun capitalize(word: ByteArray, at: Int): Int {
        fun flip(offset: Int, mask: Int) {
            if (at + offset < word.size) word[at + offset] = (word[at + offset].toInt() xor mask).toByte()
        }
        val byte = word[at].toInt() and 0xFF
        return when {
            byte < 192 -> 1.also { if (byte.toChar() in 'a'..'z') flip(0, 32) }
            byte < 224 -> 2.also { flip(1, 32) }
            else -> 3.also { flip(2, 5) }
        }
    }

    private companion object {
        const val MAX_LENGTH = 15
        val LENGTH_ORDER = intArrayOf(1, 2, 3, 4, 0, 5, 17, 6, 16, 7, 8, 9, 10, 11, 12, 13, 14, 15)

        val BLOCK_BASE = intArrayOf(
            1, 5, 9, 13, 17, 25, 33, 41, 49, 65, 81, 97, 113, 145, 177, 209, 241, 305, 369, 497, 753, 1265, 2289, 4337, 8433, 16625
        )
        val BLOCK_BITS = intArrayOf(2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 7, 8, 9, 10, 11, 12, 13, 24)

        val INSERT_CELL = intArrayOf(0, 0, 0, 0, 1, 1, 0, 2, 1, 2, 2)
        val COPY_CELL = intArrayOf(0, 1, 0, 1, 0, 1, 2, 0, 2, 1, 2)
        val INSERT_BASE = intArrayOf(0, 1, 2, 3, 4, 5, 6, 8, 10, 14, 18, 26, 34, 50, 66, 98, 130, 194, 322, 578, 1090, 2114, 6210, 22594)
        val INSERT_BITS = intArrayOf(0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 12, 14, 24)
        val COPY_BASE = intArrayOf(2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 14, 18, 22, 30, 38, 54, 70, 102, 134, 198, 326, 582, 1094, 2118)
        val COPY_BITS = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 24)

        val NEAR = intArrayOf(-1, 1, -2, 2, -3, 3)

        /** What each ASCII character tells of the next one, A to P. */
        const val TEXT_KINDS =
            "AAAAAAAAABBAABAAAAAAAAAAAAAAAAAA" + "CDEDDFDEGHDDIDJDLLLLLLLLLLIIGKHD" +
                "DMNNNMNNNMNNNNNMNNNNNMNNNNNGDHDD" + "DOPPPOPPPOPPPPPOPPPPPOPPPPPGDHDA"

        /** How many words there are of each length, from 4 on, as a power of two. */
        val WORD_BITS = intArrayOf(10, 10, 11, 11, 10, 10, 10, 10, 10, 9, 9, 8, 7, 7, 8, 7, 7, 6, 6, 5, 5)

        val AFFIXES = (" |, | of the | of |s |.| and | in |\"| to |\">|\n|. |]| for | a | that |'| with | from | by |(|. The | on | as | is |ing |" +
            "\n\t|:|ed |=\"| at |ly |,|='|.com/|. This | not |er |al |ful |ive |less |est |ize |\u00C2\u00A0|ous | the |e |")
            .split('|').map { it.toByteArray(Charsets.ISO_8859_1) }

        /** What goes before the word, how it changes and what goes after, three characters each from '#' on. */
        const val CHANGES =
            "T#TT#####T/TT-#T#R##T'##T#&T-TT#)T0TT\$T\$##T#\$#-#T#*T#,S##T#+T#(T#-T#.T&TT#0T#1T1TT%TT#2T#3#-TT#/(" +
                "#T##\$T2TT#5T#4T#6T#7T3TT4TR#TT'TT#9T.TT#:T#;T#<T*TT\$=T#>T#?##/T#@T7TT5TT)TT#8T-\$T+TT#BT#CR#&T(TT," +
                "T#-\$T-+(#8T.#T--T#A##(F#TR#%T-4T#GT#D(##T-8T-(T#H##AT#I#.#T#J#.TT#ET.+T-/##8T#K#-/T#LT#MT.4T#N#-(T." +
                "-##ET-DT#OT.(P#T##DT-AT.AT#QT.\$T-E#-D#.A#.\$T.DT.8T./#.(T.E#./#-A#.E#-E"
    }
}
