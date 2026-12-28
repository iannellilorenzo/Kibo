package com.iannox.kibo.answers

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Works out the sum a text ends with, in the notation it is written in: "12,50*3" is "37,50". */
internal object Sums {
    /**
     * [written] ends the text and comes to [result]. A sum that already has its "=" lacks only the
     * [result]; the others can also be kept, followed by [equation].
     */
    class Sum(val written: String, val result: String, val equation: String?)

    private const val DIGITS_AND_SEPARATORS = "0123456789.,"
    private const val SIGNS = "+-−*x×/÷%()"
    private const val MAX_DIGITS = 15
    private const val MAX_RESULT_CHARS = 20

    // "25/12" and "2026-12-26" are dates, "10-20" is a range and "333-1234567" a phone number.
    private val DATE = Regex("\\d{1,4}([/-])\\d{1,2}\\1\\d{1,4}")
    private val DAY_AND_MONTH = Regex("(\\d{1,2})/(\\d{1,2})")
    private val RANGE = Regex("\\d+-\\d+")

    /** Whether typing [ch] may complete a sum. */
    fun mayEndWith(ch: Char) = ch.isAsciiDigit() || ch in "%)="

    /** [commaDecimals]: how a lone separator before three digits reads, "1.250" being a thousand and more or not. */
    fun endOf(text: String, commaDecimals: Boolean): Sum? {
        val untilEquals = text.trimEnd(' ')
        val hasEquals = untilEquals.endsWith('=')
        if (!hasEquals && text.lastOrNull()?.let(::mayEndWith) != true) return null
        val untilSign = if (hasEquals) untilEquals.dropLast(1) else text
        val sum = untilSign.trimEnd(' ')

        val from = sum.length - sum.takeLastWhile { it in DIGITS_AND_SEPARATORS || it in SIGNS || it == ' ' }.length
        for (start in from until sum.length) {
            // Not from the middle of a word, a link or a number.
            if (sum[start] == ' ' || start > 0 && !sum[start - 1].isWhitespace() && sum[start - 1] !in "([{\"“«'") continue
            val written = sum.substring(start)
            val (value, notation) = Parser(written, commaDecimals).read() ?: continue
            if (!hasEquals && !isMeantAsSum(written, value)) return null
            val result = notation.write(value) ?: return null
            if (hasEquals) {
                val lacksSpace = untilSign.endsWith(' ') && text.endsWith('=')
                return Sum("", if (lacksSpace) " $result" else result, equation = null)
            }
            val equals = if (value.isRounded) "≈" else "="
            return Sum(written, result, if (' ' in written) " $equals $result" else "$equals$result")
        }
        return null
    }

    /** [written], a number, after [change], as it would be written beside it. Null for anything else. */
    fun changed(written: String, commaDecimals: Boolean, change: (BigDecimal) -> BigDecimal): String? {
        val (value, notation) = Parser(written, commaDecimals).readNumber() ?: return null
        return notation.write(Value(change(value.number)))
    }

    private fun isMeantAsSum(written: String, value: Value): Boolean {
        if (DATE.matches(written) || RANGE.matches(written)) return false
        val (day, month) = DAY_AND_MONTH.matchEntire(written)?.destructured ?: return true
        return day.toInt() > 31 || month.toInt() > 12 || value.number.stripTrailingZeros().scale() <= 0
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    /** [isPercent] is what "+ 10%" takes from the number before it. */
    private class Value(val number: BigDecimal, val isRounded: Boolean = false, val isPercent: Boolean = false)

    private class Notation(val commaDecimals: Boolean, val grouped: Boolean, val cents: Boolean) {
        fun write(value: Value): String? {
            var number = value.number
            // Kept whole when short: only what never ends, or goes on too long to read, is cut.
            if (number.stripTrailingZeros().scale() > MAX_DECIMALS || value.isRounded) {
                number = if (number.abs() < BigDecimal.ONE) number.round(MathContext(3)) else number.setScale(2, RoundingMode.HALF_UP)
            }
            number = number.stripTrailingZeros()
            number = number.setScale(if (cents && number.scale() == 1) 2 else maxOf(0, number.scale()))
            val (whole, decimals) = number.abs().toPlainString().split('.').let { it[0] to it.getOrNull(1) }
            val shown = if (grouped) whole.reversed().chunked(3).joinToString(if (commaDecimals) "." else ",").reversed() else whole
            return buildString {
                if (number.signum() < 0) append('-')
                append(shown)
                if (decimals != null) append(if (commaDecimals) ',' else '.').append(decimals)
            }.takeIf { it.length <= MAX_RESULT_CHARS }
        }

        private companion object {
            const val MAX_DECIMALS = 6
        }
    }

    /** Reads the whole of [text] as one sum of two numbers or more; null when it is anything else. */
    private class Parser(private val text: String, private val commaIsLikelier: Boolean) {
        private var at = 0
        private var operations = 0
        private var commaDecimals: Boolean? = null
        private var grouped = false
        private var cents = false

        fun read(): Pair<Value, Notation>? {
            val value = sum() ?: return null
            if (at < text.length || operations == 0) return null
            return value to Notation(commaDecimals ?: commaIsLikelier, grouped, cents)
        }

        fun readNumber(): Pair<Value, Notation>? {
            val value = factor() ?: return null
            return if (at < text.length) null else value to Notation(commaDecimals ?: commaIsLikelier, grouped, cents = false)
        }

        /** Steps past the next character, spaces aside, if it is one of [signs]; else stays where it is. */
        private fun next(signs: String): Char? {
            val start = at
            skipSpaces()
            val sign = text.getOrNull(at)?.takeIf { it in signs }
            if (sign == null) at = start else at++
            return sign
        }

        private fun skipSpaces() {
            while (text.getOrNull(at) == ' ') at++
        }

        private fun sum(): Value? {
            var left = product() ?: return null
            while (true) {
                val sign = next("+-−") ?: return left
                val right = product() ?: return null
                operations++
                val change = if (right.isPercent) left.number * right.number else right.number
                left = Value(
                    if (sign == '+') left.number + change else left.number - change,
                    isRounded = left.isRounded || right.isRounded
                )
            }
        }

        private fun product(): Value? {
            var left = factor() ?: return null
            while (true) {
                val sign = next("*x×/÷") ?: return left
                val right = factor() ?: return null
                operations++
                var rounded = left.isRounded || right.isRounded
                val number = if (sign in "/÷") {
                    if (right.number.signum() == 0) return null
                    val quotient = left.number.divide(right.number, MathContext.DECIMAL64)
                    if ((quotient * right.number).compareTo(left.number) != 0) rounded = true
                    quotient
                } else {
                    left.number * right.number
                }
                left = Value(number, rounded)
            }
        }

        private fun factor(): Value? {
            skipSpaces()
            if (text.getOrNull(at)?.let { it in "-−" } == true) {
                at++
                // "- 3" opens a line of a list.
                if (text.getOrNull(at) == ' ') return null
                return factor()?.let { Value(it.number.negate(), it.isRounded, it.isPercent) }
            }
            val value = if (text.getOrNull(at) == '(') {
                at++
                val inside = sum() ?: return null
                if (next(")") == null) return null
                Value(inside.number, inside.isRounded)
            } else {
                Value(number() ?: return null)
            }
            if (text.getOrNull(at) != '%') return value
            at++
            return Value(value.number.movePointLeft(2), value.isRounded, isPercent = true)
        }

        private fun number(): BigDecimal? {
            val written = text.substring(at).takeWhile { it in DIGITS_AND_SEPARATORS }
            if (written.isEmpty() || !written.first().isAsciiDigit() || !written.last().isAsciiDigit()) return null
            at += written.length
            val separator = written.indexOfLast { !it.isAsciiDigit() }
            // "05" is a day or a code.
            if (written.length > 1 && written[0] == '0' && written[1].isAsciiDigit()) return null
            if (written.count { it.isAsciiDigit() } > MAX_DIGITS) return null
            if (separator == -1) return written.toBigDecimal()

            val mark = written[separator]
            val groups = written.split('.', ',')
            val isGrouped = groups.first().length <= 3 && groups.first() != "0" && groups.drop(1).all { it.length == 3 }
            val sameMarks = written.count { it == mark }
            val decimals = when {
                written.any { it != mark && !it.isAsciiDigit() } -> true
                sameMarks > 1 -> false
                !isGrouped -> true
                else -> (mark == ',') == (commaDecimals ?: commaIsLikelier)
            }
            val wholeGroups = if (decimals) groups.dropLast(1) else groups
            if (decimals && sameMarks > 1) return null
            if (wholeGroups.size > 1) {
                if (wholeGroups.first().length > 3 || wholeGroups.drop(1).any { it.length != 3 }) return null
                grouped = true
            }
            val comma = (mark == ',') == decimals
            // Both ways in one sum would be a guess.
            if (commaDecimals != null && commaDecimals != comma) return null
            commaDecimals = comma
            if (decimals && groups.last().length == 2) cents = true
            return (wholeGroups.joinToString("") + if (decimals) "." + groups.last() else "").toBigDecimal()
        }
    }
}
