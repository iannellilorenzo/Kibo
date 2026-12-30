package com.iannox.kibo.writing

import java.text.BreakIterator

/** Where words and lines end around the cursor, counted in chars from it. */
internal object TextScan {
    /** Ends a word and corrects it, as Space does: closing brackets and quotes too ("(cjao)"). */
    const val WORD_END_PUNCTUATION = ".,!?;:)]}\"»”…"

    /** Apostrophes that may sit inside a word ("l'ho"): the keyboard's and the typographic one. */
    const val APOSTROPHES = "'\u2019"

    /** Whether the straight quote that ends [before] opens what comes next, which then goes right against it. */
    fun endsWithOpeningQuote(before: String): Boolean {
        if (!before.endsWith('"')) return false
        val previous = before.getOrNull(before.length - 2) ?: return true
        return when {
            previous.isWhitespace() || previous in "([{<«“" -> true
            previous.isLetterOrDigit() -> false
            // Next to other signs only its place tells: the first of two opens.
            else -> before.substringAfterLast('\n').count { it == '"' } % 2 == 1
        }
    }

    /** What follows the apostrophe of an English contraction. */
    private val ENGLISH_ENDINGS = setOf("t", "s", "d", "m", "ll", "re", "ve")

    /** Beside a word or the end of a sentence, they are part of neither. */
    private const val QUOTES_AND_BRACKETS = "\"'\u201C\u201D\u2018\u2019«»()[]{}"

    /** Characters that join words into one token (URLs, emails, file names, paths). */
    const val TOKEN_JOINERS = "./@:_#\\"

    /**
     * The word [text] ends with: letters and the apostrophes in them ("l'ho", or "l'" while the
     * next letters are still to come). A leading apostrophe is a quote, not part of the word.
     */
    fun wordAtEnd(text: String): String =
        text.takeLastWhile { it.isLetter() || it in APOSTROPHES }.trimStart { it in APOSTROPHES }

    /**
     * Chars at the start of [after] that go on with the word the cursor is inside of: up to the end
     * of "don't", but only to the apostrophe of "dell'amico".
     */
    fun restOfWord(after: String): Int {
        val letters = after.takeWhile(Char::isLetter).length
        if (after.getOrNull(letters)?.let { it in APOSTROPHES } != true) return letters
        val ending = after.drop(letters + 1).takeWhile(Char::isLetter)
        return when {
            ending.isEmpty() -> letters
            ending.lowercase() in ENGLISH_ENDINGS -> letters + 1 + ending.length
            else -> letters + 1
        }
    }

    /** "www.kibo" or "mario@mail": the [word] ending [token] belongs to something longer and is left alone. */
    fun isInsideToken(word: String, token: String): Boolean =
        token.dropLast(word.length).any { it.isDigit() || it in TOKEN_JOINERS }

    /** The word [before] the cursor once its last [skip] chars are ignored; "" at a sentence start. */
    fun previousWord(before: String, skip: Int): String {
        val text = before.dropLast(skip).trimEnd(' ')
        if (text.isEmpty() || text.last() in ".!?\n") return ""
        return wordAtEnd(text).replace('\u2019', '\'').lowercase()
    }

    /**
     * The [previousWord], or "," where only a mark or a number is in between: there too a capital
     * is the user's ("Ciao, Marco"), while at a sentence start, "", it is the keyboard's.
     */
    fun wordContext(before: String, skip: Int): String = previousWord(before, skip).ifEmpty {
        val text = before.dropLast(skip).trimEnd { it == ' ' || it in QUOTES_AND_BRACKETS }
        if (text.isEmpty() || text.last() in ".!?…\n") "" else ","
    }

    /**
     * Whether [text] ends in an apostrophe that closes an Italian word ("po'", "perche'") and not
     * in one that joins it to the next ("l'", and "qu'" in French).
     */
    fun endsCutShort(text: String): Boolean {
        if (text.length < 2 || text.last() !in APOSTROPHES) return false
        val word = text.dropLast(1)
        return word.last() in "aeiouAEIOU" && !word.endsWith("qu", ignoreCase = true)
    }

    fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    /**
     * Chars from the end of [before] back to the start of its last word, the spaces after that
     * word included. A run of punctuation counts as one word, so "ciao!!" steps over "!!" first.
     */
    fun wordBack(before: CharSequence): Int {
        var i = before.length - 1
        while (i >= 0 && before[i].isWhitespace()) i--
        if (i >= 0) {
            if (isWordChar(before[i])) {
                while (i >= 0 && isWordChar(before[i])) i--
            } else {
                while (i >= 0 && !before[i].isWhitespace() && !before[i].isLetterOrDigit()) i--
            }
        }
        return before.length - 1 - i
    }

    /** Chars from the start of [after] past its first word, the spaces before that word included. */
    fun wordForward(after: CharSequence): Int {
        var i = 0
        while (i < after.length && after[i].isWhitespace()) i++
        if (i < after.length) {
            if (isWordChar(after[i])) {
                while (i < after.length && isWordChar(after[i])) i++
            } else {
                while (i < after.length && !after[i].isWhitespace() && !after[i].isLetterOrDigit()) i++
            }
        }
        return i
    }

    /** Chars in the first character of [after] as the user sees it: an emoji takes several. */
    fun characterForward(after: String): Int =
        if (after.isEmpty()) 0 else BreakIterator.getCharacterInstance().apply { setText(after) }.next()

    /** [text] in the characters the user sees. */
    fun characters(text: String): List<String> = buildList {
        var from = 0
        while (from < text.length) {
            val length = characterForward(text.substring(from))
            add(text.substring(from, from + length))
            from += length
        }
    }

    /** Chars in the last character of [before] as the user sees it. */
    fun characterBack(before: String): Int =
        if (before.isEmpty()) 0
        else BreakIterator.getCharacterInstance().run {
            setText(before)
            before.length - preceding(before.length)
        }

    /** Chars from the end of [before] back to the start of its line. */
    fun lineBack(before: CharSequence): Int {
        val newline = before.lastIndexOf('\n')
        return if (newline >= 0) before.length - 1 - newline else before.length
    }

    /** Chars from the start of [after] to the end of its line. */
    fun lineForward(after: CharSequence): Int {
        val newline = after.indexOf('\n')
        return if (newline >= 0) newline else after.length
    }

    /** The word chars right before the cursor and right after it, as two counts. */
    fun wordAround(before: CharSequence, after: CharSequence): Pair<Int, Int> {
        var left = 0
        while (left < before.length && isWordChar(before[before.length - 1 - left])) left++
        var right = 0
        while (right < after.length && isWordChar(after[right])) right++
        return left to right
    }

    /**
     * The text on the [forward] side of the selection end that moves, given the text [beside] the
     * selection on that side. When the moving end is the far one from that side, the text runs
     * through the [selected] text first, so a selection can shrink back toward its anchor.
     */
    fun besideFocus(beside: String, selected: String, focusAtEnd: Boolean, forward: Boolean): String = when {
        forward -> if (focusAtEnd) beside else selected + beside
        else -> if (focusAtEnd) beside + selected else beside
    }
}
