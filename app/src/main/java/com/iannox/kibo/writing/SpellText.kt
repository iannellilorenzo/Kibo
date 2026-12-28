package com.iannox.kibo.writing

/** Which words of a text the spell checker looks at: those a person spelled, not names of things. */
internal object SpellText {
    class Word(val start: Int, val text: String, val previous: String)

    private val TOKEN = Regex("\\S+")
    private val WORD = Regex("\\p{L}+(?:[${TextScan.APOSTROPHES}]\\p{L}+)*")
    private const val SHORTEST = 3
    private const val CONTEXT_CHARS = 64

    fun words(text: String): List<Word> = TOKEN.findAll(text).filter { isProse(it.value) }.flatMap { token ->
        WORD.findAll(token.value).filter { isChecked(it.value) && !isCutShort(token.value, it.range.last + 1) }.map {
            val start = token.range.first + it.range.first
            Word(start, it.value, TextScan.previousWord(text.substring(maxOf(0, start - CONTEXT_CHARS), start), 0))
        }
    }.toList()

    /** Not an address, a file, a code or a time. Letters with loose accents are not the engine's either. */
    private fun isProse(token: String): Boolean {
        val upToLastLetter = token.dropLastWhile { !it.isLetter() }
        return upToLastLetter.none { it in TextScan.TOKEN_JOINERS } &&
            token.none { it.isDigit() || it.category == CharCategory.NON_SPACING_MARK }
    }

    /** "po'" and "citta'" are whole only with their apostrophe, which may as well be a closing quote. */
    private fun isCutShort(token: String, end: Int) = token.getOrNull(end)?.let { it in TextScan.APOSTROPHES } == true

    /** Not an acronym, nor a name such as "iPhone"; "L'Aquila" is fine. */
    private fun isChecked(word: String): Boolean =
        word.count { it.isLetter() } >= SHORTEST &&
            word.indices.none { it > 0 && word[it].isUpperCase() && word[it - 1] !in TextScan.APOSTROPHES }
}
