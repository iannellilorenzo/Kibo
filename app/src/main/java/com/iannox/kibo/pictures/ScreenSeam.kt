package com.iannox.kibo.pictures

import kotlin.math.abs

/** Where two screens of the same page, scrolled on from the [upper][end] to the lower one, go on from each other: the first up to its row [end], then the second from its row [start]. */
internal class ScreenSeam(val end: Int, val start: Int) {
    /** A picture as few cells for each of its rows: it is compared at every distance it may have been scrolled by. */
    class Rows(light: Light) {
        val width = light.width
        val height = light.height
        private val cells = ByteArray(height * CELLS)
        /** For each row, a bit for each cell that is not of the color behind them. */
        val drawn = IntArray(height)

        init {
            val row = IntArray(CELLS)
            for (y in 0 until height) {
                for (cell in 0 until CELLS) {
                    val from = cell * width / CELLS
                    val to = maxOf(from + 1, (cell + 1) * width / CELLS)
                    row[cell] = (from until minOf(to, width)).sumOf { light[y * width + it] } / (to - from)
                    cells[y * CELLS + cell] = row[cell].toByte()
                }
                val behind = row.sortedArray()[CELLS / 2]
                for (cell in 0 until CELLS) if (abs(row[cell] - behind) > ALIKE) drawn[y] = drawn[y] or (1 shl cell)
            }
        }

        /** Of the cells in [among], those that differ from the ones of another picture. */
        fun differing(y: Int, other: Rows, otherY: Int, among: Int): Int {
            var differing = 0
            var left = among
            while (left != 0) {
                val cell = Integer.numberOfTrailingZeros(left)
                left = left and left - 1
                if (abs((cells[y * CELLS + cell].toInt() and 0xFF) - (other.cells[otherY * CELLS + cell].toInt() and 0xFF)) > ALIKE) {
                    differing = differing or (1 shl cell)
                }
            }
            return differing
        }
    }

    companion object {
        private const val CELLS = 32
        /** Apps may draw the same with a slightly different shade. */
        private const val ALIKE = 8
        private const val MIN_ROWS = 40
        /** About two short lines of text. */
        private const val MIN_CELLS = 400

        /** Null when they do not go on from each other. */
        fun between(upper: Rows, lower: Rows): ScreenSeam? {
            if (upper.width != lower.width) return null
            val shared = minOf(upper.height, lower.height)
            val top = barRows(shared / 4) { y -> Row(upper, y, lower, y) }
            val bottom = barRows(shared / 2) { y -> Row(upper, upper.height - 1 - y, lower, lower.height - 1 - y) }
            // What stays in its place as the page moves, like a button over it, is of neither.
            val still = IntArray(shared) { y ->
                val drawn = upper.drawn[y] and lower.drawn[y]
                drawn and upper.differing(y, lower, y, drawn).inv()
            }

            var best = 0
            var bestScroll = 0
            for (scroll in 0..upper.height - bottom - top - MIN_ROWS) {
                val rows = top until minOf(lower.height - bottom, upper.height - bottom - scroll)
                var alike = 0
                var wrong = 0
                for (y in rows) {
                    val compared = comparedAt(upper, lower, still, y, scroll)
                    if (compared == 0) continue
                    val differing = Integer.bitCount(upper.differing(y + scroll, lower, y, compared))
                    wrong += differing
                    alike += Integer.bitCount(compared) - differing
                    if (wrong > MIN_CELLS && wrong > alike) break
                }
                val score = alike - 4 * wrong
                if (alike >= MIN_CELLS && score > best) {
                    best = score
                    bestScroll = scroll
                }
            }
            // The same screen twice.
            if (bestScroll == 0) return null

            // Halfway through what they share, far from what only one of them has over the page.
            val rows = top until minOf(lower.height - bottom, upper.height - bottom - bestScroll)
            val shares = rows.map { Integer.bitCount(comparedAt(upper, lower, still, it, bestScroll)) }
            var left = shares.sum() / 2
            val start = rows.first + shares.indexOfFirst { left -= it; left <= 0 }
            return ScreenSeam(start + bestScroll, start)
        }

        private fun comparedAt(upper: Rows, lower: Rows, still: IntArray, y: Int, scroll: Int): Int {
            fun stillAt(row: Int) = if (row < still.size) still[row] else 0
            return (upper.drawn[y + scroll] or lower.drawn[y]) and (stillAt(y + scroll) or stillAt(y)).inv()
        }

        private class Row(val upper: Rows, val upperY: Int, val lower: Rows, val lowerY: Int) {
            val differing get() = Integer.bitCount(upper.differing(upperY, lower, lowerY, -1))
            val drawn get() = Integer.bitCount(upper.drawn[upperY] and lower.drawn[lowerY])
        }

        /** How many rows at an edge are a bar, the same in both but for some of it, like the clock. */
        private fun barRows(most: Int, row: (Int) -> Row): Int {
            var same = 0
            var bar = 0
            for (y in 0 until most) with(row(y)) {
                val isSame = differing <= CELLS / 8
                if (isSame) same++
                // Its edge is often empty, past what is written on it.
                if (isSame && (drawn > 0 || y == bar) && same >= (y + 1) * 0.85f) bar = y + 1
            }
            return bar
        }
    }
}
