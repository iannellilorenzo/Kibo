package com.iannox.kibo.qr

import com.iannox.kibo.pictures.Light
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Finds a QR code in a picture, of any encoder and at any angle, and tells what it says. */
internal object QrReader {
    private class Dots(val width: Int, val height: Int, val dark: BooleanArray) {
        fun isDark(x: Int, y: Int) = x in 0 until width && y in 0 until height && dark[y * width + x]
        fun inverted() = Dots(width, height, BooleanArray(dark.size) { !dark[it] })
    }

    /** One of the three large squares in the corners of a code. */
    private class Finder(var x: Float, var y: Float, var module: Float, var seen: Int = 1)

    private const val MIN_SIDE = 21
    private const val MAX_FINDERS = 12
    private const val MAX_TRIPLES = 15

    /** Null without a code in it, or with none that can be read. */
    fun read(light: Light): String? {
        if (minOf(light.width, light.height) < MIN_SIDE) return null
        // One threshold is enough for a screenshot; a photo has shades of its own.
        val whole = byThreshold(light)
        read(whole)?.let { return it }
        // Some are light on dark.
        read(whole.inverted())?.let { return it }
        val near = bySurroundings(light)
        read(near)?.let { return it }
        read(near.inverted())?.let { return it }
        if (minOf(light.width, light.height) < 600) return null
        val half = light.halved()
        return read(byThreshold(half)) ?: read(bySurroundings(half))
    }

    /** By the threshold that sets the two sides furthest apart (Otsu). */
    private fun byThreshold(light: Light): Dots {
        val counts = IntArray(256)
        for (i in light.pixels.indices) counts[light[i]]++
        val total = light.pixels.size.toDouble()
        val sum = counts.withIndex().sumOf { (value, count) -> value.toDouble() * count }
        var below = 0.0
        var sumBelow = 0.0
        var best = -1.0
        var threshold = 0
        for (value in 0 until 255) {
            below += counts[value]
            sumBelow += value.toDouble() * counts[value]
            if (below == 0.0 || below == total) continue
            val apart = sumBelow / below - (sum - sumBelow) / (total - below)
            val score = below * (total - below) * apart * apart
            if (score > best) {
                best = score
                threshold = value
            }
        }
        return Dots(light.width, light.height, BooleanArray(light.pixels.size) { light[it] <= threshold })
    }

    /** Each pixel next to the mean of those around it. */
    private fun bySurroundings(light: Light): Dots {
        val width = light.width
        val height = light.height
        val sums = IntArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var row = 0
            for (x in 0 until width) {
                row += light[y * width + x]
                sums[(y + 1) * (width + 1) + x + 1] = sums[y * (width + 1) + x + 1] + row
            }
        }
        val reach = minOf(width, height) / 10 + 1
        val dark = BooleanArray(width * height)
        for (y in 0 until height) {
            val top = maxOf(0, y - reach) * (width + 1)
            val bottom = minOf(height, y + reach + 1) * (width + 1)
            val rows = (bottom - top) / (width + 1)
            for (x in 0 until width) {
                val left = maxOf(0, x - reach)
                val right = minOf(width, x + reach + 1)
                val mean = (sums[bottom + right] - sums[bottom + left] - sums[top + right] + sums[top + left]) / (rows * (right - left))
                dark[y * width + x] = light[y * width + x] < mean - 6
            }
        }
        return Dots(width, height, dark)
    }

    private fun read(dots: Dots): String? {
        val finders = finders(dots)
        if (finders.size < 3) return null
        val triples = ArrayList<Pair<Float, List<Finder>>>()
        for (a in finders.indices) for (b in a + 1 until finders.size) for (c in b + 1 until finders.size) {
            val triple = listOf(finders[a], finders[b], finders[c])
            misfit(triple)?.let { triples += it to triple }
        }
        return triples.sortedBy { it.first }.take(MAX_TRIPLES).firstNotNullOfOrNull { read(dots, it.second) }
    }

    /** A finder is dark, light, dark, light and dark for 1, 1, 3, 1 and 1 modules, whatever line goes through its middle. */
    private fun finders(dots: Dots): List<Finder> {
        val found = ArrayList<Finder>()
        val runs = IntArray(5)
        for (y in 0 until dots.height step if (dots.height > 1000) 2 else 1) {
            runs.fill(0)
            var run = 0
            var last = false
            for (x in 0..dots.width) {
                // Past the edge, whatever is still open ends.
                val isDark = if (x == dots.width) !last else dots.dark[y * dots.width + x]
                if (isDark == last) {
                    run++
                    continue
                }
                runs.copyInto(runs, 0, 1)
                runs[4] = run
                if (last && isFinder(runs)) add(dots, found, x - runs[4] - runs[3] - runs[2] / 2f, y)
                run = 1
                last = isDark
            }
        }
        // Those seen by one line alone are most often something else.
        val sure = found.filter { it.seen > 1 }
        return (if (sure.size >= 3) sure else found).sortedByDescending { it.seen }.take(MAX_FINDERS)
    }

    private fun isFinder(runs: IntArray): Boolean {
        val total = runs.sum()
        if (total < 7 || runs.any { it == 0 }) return false
        val module = total / 7f
        return runs.withIndex().all { (i, run) -> if (i == 2) abs(run - 3 * module) < 1.5f * module else abs(run - module) < 0.6f * module + 0.5f }
    }

    private fun add(dots: Dots, found: ArrayList<Finder>, lineX: Float, line: Int) {
        val (y, _) = middle(dots, lineX.toInt(), line, down = true) ?: return
        val (x, module) = middle(dots, lineX.toInt(), y.toInt(), down = false) ?: return
        val known = found.find { abs(it.x - x) < 2 * module && abs(it.y - y) < 2 * module }
        if (known == null) {
            found += Finder(x, y, module)
            return
        }
        known.x = (known.x * known.seen + x) / (known.seen + 1)
        known.y = (known.y * known.seen + y) / (known.seen + 1)
        known.module = (known.module * known.seen + module) / (known.seen + 1)
        known.seen++
    }

    /** Where the finder that [x] and [y] are in has its middle, and its module, along one direction. */
    private fun middle(dots: Dots, x: Int, y: Int, down: Boolean): Pair<Float, Float>? {
        if (!dots.isDark(x, y)) return null
        val end = if (down) dots.height else dots.width
        fun isDark(at: Int) = if (down) dots.isDark(x, at) else dots.isDark(at, y)
        val runs = IntArray(5)
        var at = if (down) y else x
        fun count(run: Int, dark: Boolean, step: Int) {
            while (at in 0 until end && isDark(at) == dark) {
                runs[run]++
                at += step
            }
        }
        count(2, dark = true, step = -1)
        count(1, dark = false, step = -1)
        count(0, dark = true, step = -1)
        val start = at + 1
        at = (if (down) y else x) + 1
        count(2, dark = true, step = 1)
        count(3, dark = false, step = 1)
        count(4, dark = true, step = 1)
        return if (isFinder(runs)) start + runs[0] + runs[1] + runs[2] / 2f to runs.sum() / 7f else null
    }

    /** How far three finders are from the corners of a square; null if they can not be of the same code. */
    private fun misfit(finders: List<Finder>): Float? {
        val module = finders.sumOf { it.module.toDouble() }.toFloat() / 3
        if (finders.any { it.module > module * 1.6f || it.module < module / 1.6f }) return null
        val (short, middle, long) = listOf(0 to 1, 1 to 2, 0 to 2).map { (a, b) -> distance(finders[a], finders[b]) }.sorted()
        if (short < 9 * module) return null
        val uneven = (middle - short) / middle
        val slanted = abs(long * long / (short * short + middle * middle) - 1)
        return if (uneven > 0.4f || slanted > 0.4f) null else uneven + slanted
    }

    private fun distance(a: Finder, b: Finder) = hypot(a.x - b.x, a.y - b.y)

    private fun read(dots: Dots, finders: List<Finder>): String? {
        // The longest side is the one across from the top left.
        val top = finders.maxBy { one -> finders.filter { it !== one }.let { (a, b) -> distance(a, b) } }
        val (one, other) = finders.filter { it !== top }
        val clockwise = (one.x - top.x) * (other.y - top.y) - (one.y - top.y) * (other.x - top.x) > 0
        val right = if (clockwise) one else other
        val bottom = if (clockwise) other else one
        val across = module(dots, top, right)
        val down = module(dots, top, bottom)
        if (across <= 0 || down <= 0) return null
        val modules = (distance(top, right) / across + distance(top, bottom) / down) / 2 + 7
        val version = ((modules - 17) / 4).roundToInt()
        return listOf(0, 1, -1, 2, -2).map { version + it }.filter { it in 1..QrLayout.VERSIONS }
            .firstNotNullOfOrNull { read(dots, QrLayout(it), top, right, bottom) }
    }

    /** Measured along the line between the two, or a turned code would seem to have larger ones. */
    private fun module(dots: Dots, from: Finder, to: Finder): Float {
        val measured = listOf(edge(dots, from, to), edge(dots, to, from)).filter { it > 0 }
        return if (measured.isEmpty()) 0f else measured.sum() / measured.size / 3.5f
    }

    /** How far the outer edge of [from] is from its middle, towards [to]. */
    private fun edge(dots: Dots, from: Finder, to: Finder): Float {
        val length = distance(from, to)
        var changes = 0
        var last = true
        var far = 0f
        while (far < length) {
            val isDark = dots.isDark((from.x + (to.x - from.x) * far / length).toInt(), (from.y + (to.y - from.y) * far / length).toInt())
            if (isDark != last && ++changes == 3) return far
            last = isDark
            far += 0.5f
        }
        return 0f
    }

    private fun read(dots: Dots, layout: QrLayout, top: Finder, right: Finder, bottom: Finder): String? {
        val size = layout.size
        val span = size - 7f
        val acrossX = (right.x - top.x) / span
        val acrossY = (right.y - top.y) / span
        val downX = (bottom.x - top.x) / span
        val downY = (bottom.y - top.y) / span
        fun placed(cornerX: Float, cornerY: Float, corner: Float) = Placement.of(
            floatArrayOf(3.5f, 3.5f, size - 3.5f, 3.5f, 3.5f, size - 3.5f, corner, corner),
            floatArrayOf(top.x, top.y, right.x, right.y, bottom.x, bottom.y, cornerX, cornerY)
        )
        val flat = placed(right.x + bottom.x - top.x, right.y + bottom.y - top.y, size - 3.5f)
        // Seen from a side, the fourth corner is not where the other three tell. There is a small square near it.
        val slanted = if (layout.version == 1) null else {
            val far = size - 10f
            corner(dots, top.x + (acrossX + downX) * far, top.y + (acrossY + downY) * far, acrossX, acrossY, downX, downY, reach = 3 + size / 12)
                ?.let { (x, y) -> placed(x, y, size - 6.5f) }
        }
        return listOfNotNull(slanted, flat).firstNotNullOfOrNull { place ->
            val modules = BooleanArray(size * size)
            val point = FloatArray(2)
            for (y in 0 until size) for (x in 0 until size) {
                place.at(x + 0.5f, y + 0.5f, point)
                modules[y * size + x] = dots.isDark(point[0].toInt(), point[1].toInt())
            }
            read(layout, modules)
        }
    }

    /** The middle of the small square nearest to [x] and [y], up to [reach] modules away. */
    private fun corner(
        dots: Dots, x: Float, y: Float, acrossX: Float, acrossY: Float, downX: Float, downY: Float, reach: Int
    ): Pair<Float, Float>? {
        var best = 21
        var bestAway = Float.MAX_VALUE
        var found: Pair<Float, Float>? = null
        for (stepsDown in -reach * 3..reach * 3) for (stepsAcross in -reach * 3..reach * 3) {
            val across = stepsAcross / 3f
            val down = stepsDown / 3f
            val middleX = x + acrossX * across + downX * down
            val middleY = y + acrossY * across + downY * down
            var right = 0
            for (j in -2..2) for (i in -2..2) {
                val isDark = dots.isDark((middleX + acrossX * i + downX * j).toInt(), (middleY + acrossY * i + downY * j).toInt())
                if (isDark == (maxOf(abs(i), abs(j)) != 1)) right++
            }
            val away = hypot(across, down)
            if (right > best || right == best && found != null && away < bestAway) {
                best = right
                bestAway = away
                found = middleX to middleY
            }
        }
        return found
    }

    /** Where the modules of a flat code are in a picture that sees it from any side. */
    private class Placement(private val terms: DoubleArray) {
        fun at(x: Float, y: Float, into: FloatArray) {
            val depth = terms[6] * x + terms[7] * y + 1
            into[0] = ((terms[0] * x + terms[1] * y + terms[2]) / depth).toFloat()
            into[1] = ((terms[3] * x + terms[4] * y + terms[5]) / depth).toFloat()
        }

        companion object {
            /** The one that takes four points, [from], where they are seen, [to]. */
            fun of(from: FloatArray, to: FloatArray): Placement? {
                val rows = Array(8) { row ->
                    val x = from[row / 2 * 2].toDouble()
                    val y = from[row / 2 * 2 + 1].toDouble()
                    val seen = to[row].toDouble()
                    if (row % 2 == 0) doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * seen, -y * seen, seen)
                    else doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * seen, -y * seen, seen)
                }
                for (column in 0 until 8) {
                    val pivot = (column until 8).maxBy { abs(rows[it][column]) }
                    if (abs(rows[pivot][column]) < 1e-9) return null
                    rows[column] = rows[pivot].also { rows[pivot] = rows[column] }
                    for (row in 0 until 8) if (row != column) {
                        val factor = rows[row][column] / rows[column][column]
                        for (i in column..8) rows[row][i] -= factor * rows[column][i]
                    }
                }
                return Placement(DoubleArray(8) { rows[it][8] / rows[it][it] })
            }
        }
    }

    /** What the [modules] of a code say, dark ones true; null if they are too far from any. */
    fun read(layout: QrLayout, modules: BooleanArray): String? {
        val size = layout.size
        // The line that alternates between two corners tells a wrong size apart at once.
        val alternating = (8 until size - 8).count { modules[6 * size + it] == (it % 2 == 0) } + (8 until size - 8).count { modules[it * size + 6] == (it % 2 == 0) }
        if (alternating < (size - 16) * 2 * 0.7f) return null
        val formats = (0..1).map { copy ->
            (0 until QrLayout.FORMAT_BITS).fold(0) { bits, bit -> if (modules[layout.formatPlaces(bit)[copy]]) bits or (1 shl bit) else bits }
        }
        val (mending, mask) = QrMending.entries.flatMap { mending -> List(QrLayout.MASKS) { mending to it } }
            .minBy { (mending, mask) -> formats.minOf { Integer.bitCount(it xor QrLayout.format(mending, mask)) } }
        val codewords = IntArray(QrLayout.codewords(layout.version))
        for ((bit, place) in layout.path.withIndex()) {
            val isDark = modules[place] != QrLayout.isFlipped(mask, place % size, place / size)
            if (isDark) codewords[bit shr 3] = codewords[bit shr 3] or (0x80 shr (bit and 7))
        }
        val blocks = Array(mending.blocks(layout.version)) { ArrayList<Int>() }
        for ((i, codeword) in codewords.withIndex()) blocks[mending.blockOf(i, layout.version)] += codeword
        val data = ArrayList<Int>()
        val correction = mending.correction(layout.version)
        for (block in blocks) {
            val mended = mend(block.toIntArray(), correction) ?: return null
            for (i in 0 until mended.size - correction) data += mended[i]
        }
        return QrText.of(data.toIntArray(), layout.version)
    }

    /** [block] without its mistakes, or null with more than its [correction] can mend (Reed-Solomon). */
    private fun mend(block: IntArray, correction: Int): IntArray? {
        fun signs(of: IntArray) = IntArray(correction) { i -> of.fold(0) { sum, codeword -> QrField.times(sum, QrField.power(i)) xor codeword } }
        val signs = signs(block)
        if (signs.all { it == 0 }) return block

        // Which polynomial has its roots where the mistakes are (Berlekamp-Massey), from its last term.
        var places = intArrayOf(1)
        var before = intArrayOf(1)
        var wrong = 0
        var since = 1
        var lastOff = 1
        for (i in 0 until correction) {
            var off = signs[i]
            for (j in 1..minOf(wrong, places.size - 1)) off = off xor QrField.times(places[j], signs[i - j])
            if (off == 0) {
                since++
                continue
            }
            val factor = QrField.over(off, lastOff)
            val next = IntArray(maxOf(places.size, before.size + since)) { places.getOrElse(it) { 0 } }
            for (j in before.indices) next[j + since] = next[j + since] xor QrField.times(factor, before[j])
            if (2 * wrong <= i) {
                wrong = i + 1 - wrong
                before = places
                lastOff = off
                since = 1
            } else {
                since++
            }
            places = next
        }
        if (wrong * 2 > correction) return null

        fun valueAt(terms: IntArray, x: Int) = terms.foldRight(0) { term, sum -> QrField.times(sum, x) xor term }
        val mistakes = block.indices.filter { valueAt(places, QrField.power((255 - (block.size - 1 - it) % 255) % 255)) == 0 }
        if (mistakes.size != wrong) return null

        // And by how much each is wrong (Forney).
        val amounts = IntArray(correction) { i ->
            (0..minOf(i, places.size - 1)).fold(0) { sum, j -> sum xor QrField.times(places[j], signs[i - j]) }
        }
        val slope = IntArray(maxOf(1, places.size - 1)) { if (it % 2 == 0) places.getOrElse(it + 1) { 0 } else 0 }
        val mended = block.copyOf()
        for (at in mistakes) {
            val exponent = block.size - 1 - at
            val inverse = QrField.power((255 - exponent % 255) % 255)
            val under = valueAt(slope, inverse)
            if (under == 0) return null
            mended[at] = mended[at] xor QrField.times(QrField.power(exponent % 255), QrField.over(valueAt(amounts, inverse), under))
        }
        return mended.takeIf { signs(it).all { sign -> sign == 0 } }
    }
}

/** The text in the codewords of a code, which may come in several ways of writing one after the other. */
private class QrText(private val data: IntArray, private val version: Int) {
    private var at = 0
    private val left get() = data.size * 8 - at
    private val text = StringBuilder()
    private var charset: Charset? = null

    private fun take(bits: Int): Int {
        if (bits > left) throw IllegalArgumentException("Cut short")
        var value = 0
        repeat(bits) {
            value = value shl 1 or (data[at shr 3] shr (7 - (at and 7)) and 1)
            at++
        }
        return value
    }

    /** How many characters follow, in a field that is wider in larger codes. */
    private fun count(small: Int, medium: Int, large: Int) = take(if (version < 10) small else if (version < 27) medium else large)

    private fun read(): String {
        while (left >= 4) when (take(4)) {
            0 -> break
            1 -> digits(count(10, 12, 14))
            2 -> signs(count(9, 11, 13))
            4 -> bytes(count(8, 16, 16))
            7 -> charset = charsetOf(if (take(1) == 0) take(7) else if (take(1) == 0) take(14) else take(22))
            8 -> kanji(count(8, 10, 12))
            // One of several that make a text together, which tells which one and of how many.
            3 -> take(16)
            // As used on goods, whose numbers read as they are.
            5 -> Unit
            9 -> take(8)
            else -> throw IllegalArgumentException("Unknown mode")
        }
        return text.toString()
    }

    private fun digits(count: Int) {
        var rest = count
        while (rest > 0) {
            val some = minOf(rest, 3)
            text.append(take(1 + 3 * some).toString().padStart(some, '0'))
            rest -= some
        }
    }

    private fun signs(count: Int) {
        repeat(count / 2) {
            val two = take(11)
            text.append(SIGNS[two / SIGNS.length]).append(SIGNS[two % SIGNS.length])
        }
        if (count % 2 == 1) text.append(SIGNS[take(6)])
    }

    private fun bytes(count: Int) {
        val bytes = ByteArray(count) { take(8).toByte() }
        text.append(charset?.let { String(bytes, it) } ?: try {
            // Few codes say it, and most are in this one.
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1)
        })
    }

    private fun kanji(count: Int) {
        val bytes = ByteArray(count * 2)
        for (i in 0 until count) {
            val packed = take(13)
            val both = (packed / 0xC0 shl 8 or packed % 0xC0).let { it + if (it < 0x1F00) 0x8140 else 0xC140 }
            bytes[i * 2] = (both shr 8).toByte()
            bytes[i * 2 + 1] = both.toByte()
        }
        text.append(String(bytes, charset("Shift_JIS")))
    }

    private fun charsetOf(number: Int): Charset? = when (number) {
        1, 3 -> Charsets.ISO_8859_1
        20 -> charset("Shift_JIS")
        25 -> Charsets.UTF_16BE
        26 -> Charsets.UTF_8
        else -> null
    }

    companion object {
        private const val SIGNS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

        /** Null for one that makes no sense. */
        fun of(data: IntArray, version: Int): String? = try {
            QrText(data, version).read().ifBlank { null }
        } catch (_: RuntimeException) {
            null
        }
    }
}
