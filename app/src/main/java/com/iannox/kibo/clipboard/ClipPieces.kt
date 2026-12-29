package com.iannox.kibo.clipboard

import com.iannox.kibo.qr.QrCode
import com.iannox.kibo.ui.SearchQuery

/**
 * The parts of a copied message that are likely what it was copied for: a code, an address, a
 * number. Found by their shape alone, codes first.
 */
internal object ClipPieces {
    private const val MAX_PIECES = 6
    private const val MAX_CHARS_READ = 4_000

    enum class Kind { LINK, EMAIL, PHONE, OTHER }
    class Piece(val kind: Kind, val text: String)

    internal val LINK = Regex("(?:https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")
    private val IBAN = Regex("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]){11,30}\\b")
    private val DATE = Regex("\\b\\d{1,4}([./-])\\d{1,2}\\1\\d{1,4}\\b")
    private val TIME = Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b")
    private const val AMOUNT = "\\d{1,3}(?:[.' ]\\d{3})+(?:,\\d{2})?|\\d{1,3}(?:,\\d{3})+(?:\\.\\d{2})?|\\d+(?:[.,]\\d{2})?"
    private const val CURRENCY = "€|\\$|£|EUR\\b|USD\\b|GBP\\b|CHF\\b|euro?\\b"
    private val PRICE = Regex("(?<![\\d.,])(?:$AMOUNT)(?= ?(?:$CURRENCY))|(?<=[€$£] ?)(?:$AMOUNT)(?![\\d.,]*\\d)")
    private val DECIMAL = Regex("\\b\\d+[.,]\\d{1,2}\\b")
    private val PHONE = Regex("(?<![\\w-])(?:\\+|\\(?\\d)(?:[ .()-]{0,2}\\d){7,14}(?!\\w)")

    private val SAYS_CODE = Regex(
        "\\b(?:cod(?:e|es|ice|ici|igo)|código|kode|otp|pin|tan|token|passcode|verif\\w*|bestätig\\w*|einmal\\w*)\\b",
        RegexOption.IGNORE_CASE
    )
    private val SPLIT_CODE = Regex("\\b\\d{3}[ -]\\d{3}\\b")
    private val CODE = Regex("\\b(?:\\d{4,8}|(?=[A-Z]*\\d)(?=\\d*[A-Z])[A-Z0-9]{5,12})\\b")
    private val LONG_CODE = Regex("\\b(?:\\d{5,}|(?=[A-Z0-9]*[A-Z])(?=(?:[A-Z]*\\d){4})[A-Z0-9]{8,})\\b")

    private const val WIFI = "WIFI:"
    private val WIFI_FIELD = Regex("([A-Z]):((?:\\\\.|[^\\\\;])*);")

    /** The pieces of [text], none when it is nothing more than one of them. */
    fun of(text: String): List<String> {
        val whole = text.trim()
        return find(whole).map { it.text }.distinct().filter { it != whole }.take(MAX_PIECES)
    }

    /** All that [text] has in it, even if it is nothing more than that. */
    fun find(text: String): List<Piece> {
        val whole = text.trim()
        if (whole.startsWith(WIFI)) return ofWifi(whole).map { Piece(Kind.OTHER, it) }
        val left = StringBuilder(whole.take(MAX_CHARS_READ))
        val found = ArrayList<Pair<Int, Piece>>()

        /** Takes what [shape] matches out of the text, so that no part of it is found again as something else. */
        fun take(shape: Regex, kind: Kind = Kind.OTHER, keep: (String) -> String?) {
            for (match in shape.findAll(left.toString()).toList()) {
                val piece = keep(match.value) ?: continue
                if (piece.isNotEmpty()) found += match.range.first to Piece(kind, piece)
                for (i in match.range) left[i] = '\n'
            }
        }

        take(LINK, Kind.LINK, ::withoutSentenceEnd)
        take(EMAIL, Kind.EMAIL) { it }
        take(IBAN, keep = ::validIban)
        take(DATE) { "" }
        take(TIME) { "" }
        take(PRICE) { it }
        take(DECIMAL) { "" }
        val codes = ArrayList<String>()
        if (SAYS_CODE.containsMatchIn(left)) {
            for (shape in listOf(SPLIT_CODE, CODE)) take(shape) { code ->
                codes += code.filter(Char::isLetterOrDigit)
                ""
            }
        }
        take(PHONE, Kind.PHONE) { it.trim() }
        take(LONG_CODE) { it }

        return codes.map { Piece(Kind.OTHER, it) } + found.sortedBy { it.first }.map { it.second }
    }

    /** The password and the name in the code of a network, see [QrCode.wifi]. */
    private fun ofWifi(code: String): List<String> {
        val fields = WIFI_FIELD.findAll(code.drop(WIFI.length)).associate { it.groupValues[1] to it.groupValues[2] }
        return listOfNotNull(fields["P"], fields["S"]).map { it.replace(Regex("\\\\(.)"), "$1") }.filter { it.isNotBlank() }
    }

    internal fun withoutSentenceEnd(link: String): String {
        val bare = link.trimEnd('.', ',', ';', ':', '!', '?', '"', '\'', '»', '”', '>', ']')
        return if ('(' in bare) bare else bare.trimEnd(')')
    }

    /** [text] up to where its check digits agree: what follows an IBAN may look like more of it. */
    private fun validIban(text: String): String? {
        val end = (text.length downTo 15).firstOrNull { end ->
            val iban = text.take(end).filter { it != ' ' }
            iban.length >= 15 && text[end - 1] != ' ' && ibanRemainder(iban) == 1
        } ?: return null
        return text.take(end)
    }

    private fun ibanRemainder(iban: String): Int =
        (iban.drop(4) + iban.take(4)).fold(0) { rest, c ->
            if (c.isDigit()) (rest * 10 + c.digitToInt()) % 97 else (rest * 100 + (c - 'A' + 10)) % 97
        }
}

/** Finds clips by what is written in them, whatever its case and accents. */
internal object ClipSearch {
    private const val LEAD_CHARS = 12
    private const val EXCERPT_CHARS = 80
    private val LINE_BREAKS = Regex("\\s+")

    private fun words(query: String) = SearchQuery.fold(query).split(' ').filter { it.isNotEmpty() }

    /** The texts among [clips] with every word of [query] in them or in their names, and the pictures called so; all of the texts for an empty one. */
    fun find(clips: List<ClipboardHistory.Entry>, query: String): List<ClipboardHistory.Entry> {
        val words = words(query)
        return clips.filter { clip ->
            if (clip.isImage && clip.name == null) return@filter false
            SearchQuery.fold("${clip.name.orEmpty()} ${clip.text}").let { text -> words.all { it in text } }
        }
    }

    /** The part of [text] to show for [query]: its start, or what is around the first word found. */
    fun excerpt(text: String, query: String): String {
        val shown = text.trim().replace(LINE_BREAKS, " ")
        val folded = SearchQuery.fold(shown)
        // Folding a letter written as two characters would move all that follows.
        val found = if (folded.length != shown.length) 0 else words(query).map(folded::indexOf).filter { it >= 0 }.minOrNull() ?: 0
        if (found <= LEAD_CHARS) return shown.take(EXCERPT_CHARS)
        val start = shown.indexOf(' ', found - LEAD_CHARS).takeIf { it in 0 until found }?.plus(1) ?: found
        return "…" + shown.drop(start).take(EXCERPT_CHARS)
    }
}
