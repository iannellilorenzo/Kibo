package com.iannox.kibo.writing

/** Finds some words in a text, and what to put in their place. */
internal object TextFind {
    /** [exact] minds capitals, [whole] leaves out what is only a part of a longer word. */
    data class Options(val exact: Boolean = false, val whole: Boolean = false)

    /** Where each of the [words] starts in [text], none over the one before. */
    fun places(text: String, words: String, options: Options): List<Int> {
        if (words.isEmpty()) return emptyList()
        val places = ArrayList<Int>()
        var from = 0
        while (true) {
            val at = text.indexOf(words, from, ignoreCase = !options.exact)
            if (at == -1) return places
            val fits = !options.whole || isEdge(text, at) && isEdge(text, at + words.length)
            if (fits) places += at
            from = at + if (fits) words.length else 1
        }
    }

    /** Whether no word goes on through [at]. */
    private fun isEdge(text: String, at: Int) =
        at == 0 || at == text.length || !text[at - 1].isLetterOrDigit() || !text[at].isLetterOrDigit()

    /** [replacement] with the capitals of the [found] words it takes the place of, unless they were to be minded. */
    fun fitting(found: String, replacement: String, options: Options): String {
        val letters = found.filter(Char::isLetter)
        return when {
            options.exact || letters.isEmpty() || replacement.any(Char::isUpperCase) -> replacement
            letters.length > 1 && letters.all(Char::isUpperCase) -> replacement.uppercase()
            found[0].isUpperCase() -> replacement.replaceFirstChar(Char::uppercaseChar)
            else -> replacement
        }
    }

    /** What is between the first and the last of the [places], with the [replacement] in each. */
    fun replaced(text: String, places: List<Int>, length: Int, replacement: String, options: Options): String = buildString {
        var from = places.first()
        for (at in places) {
            append(text, from, at)
            append(fitting(text.substring(at, at + length), replacement, options))
            from = at + length
        }
    }
}
