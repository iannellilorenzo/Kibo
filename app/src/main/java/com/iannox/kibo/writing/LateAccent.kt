package com.iannox.kibo.writing

import com.iannox.kibo.words.Languages

/**
 * The accent of an Italian word typed without it that only what comes after gives away: "lei e" may
 * go on with "suo fratello", "lei e stata" may not, and nothing but "sì" goes before "grazie".
 * Measured on everyday sentences: words that also follow the bare one ("nata e morta", "si è", "la
 * che") are left out.
 */
internal object LateAccent {
    private val ACCENTED = mapOf("e" to "è", "si" to "sì", "la" to "là", "li" to "lì", "ne" to "né")

    /** Languages that write "si", "la", "li" or "ne" too, before the same words. */
    private val ALSO_WRITE_THEM = setOf("ES", "FR")

    /** After "e" whatever comes before: also at the start of a sentence ("E stato bello"). */
    private val AFTER_ANY = setOf("stato", "stata")

    /** After any word but another participle, which "e" may join them to. */
    private val PARTICIPLES = listOf(
        "andat", "venut", "mort", "nat", "partit", "arrivat", "tornat", "uscit", "entrat", "rimast", "diventat",
        "piaciut", "finit", "cadut", "riuscit", "success"
    ).flatMapTo(HashSet()) { listOf(it + "o", it + "a") }
    private val PARTICIPLE_ENDINGS = listOf("to", "ta", "ti", "te", "so", "sa", "si", "se", "ro", "ra", "ri", "re")

    private val THINGS = setOf("questo", "questa", "quello", "quella")
    private val SUBJECTS = THINGS + setOf("lui", "lei", "ciò")
    private val AFTER_SUBJECTS = setOf(
        "sempre", "già", "ancora", "troppo", "davvero", "veramente", "abbastanza", "soltanto", "d'accordo",
        "importante", "vero", "difficile", "facile", "possibile", "impossibile", "inutile", "giusto", "giusta",
        "bello", "bella", "brutto", "brutta", "buono", "buona", "grande", "meglio"
    )
    private val AFTER_THINGS = setOf("un", "una", "uno")

    /** The pronoun "si" takes a verb in the third person; none of these is one. */
    private val AFTER_YES = setOf(
        "che", "lo", "la", "li", "gli", "le", "mi", "ti", "ci", "vi", "ne", "il", "i", "un", "una", "uno",
        "io", "tu", "lui", "lei", "noi", "voi", "loro", "ma", "però", "o", "no", "non", "se", "perché", "quando",
        "in", "con", "per", "di", "del", "della", "al", "alla", "anche", "ancora", "c'è", "c'era",
        "ho", "hai", "abbiamo", "avete", "so", "sai", "sei", "siamo", "siete", "ero", "voglio", "posso", "devo",
        "penso", "credo", "certo", "certamente", "infatti", "ok", "okay", "esatto", "esattamente", "ovvio",
        "ovviamente", "davvero", "giusto", "vero", "magari", "abbastanza", "invece", "adesso", "ora", "oggi",
        "domani", "grazie", "dai", "beh", "vabbè", "questo", "questa", "quello", "quella",
        "signore", "signora", "signori", "capo", "amore", "tesoro", "caro", "cara", "dottore", "papà", "mamma"
    )

    /** The article "la" and the pronouns "la" and "li" take a noun or a verb. */
    private val AFTER_PLACES = setOf(
        "fuori", "dentro", "sotto", "sopra", "dietro", "davanti", "in", "con", "per", "dove", "c'è", "c'era"
    )
    private val AFTER_THERE = AFTER_PLACES + setOf(
        "a", "al", "alla", "da", "tra", "che", "ci", "il", "un", "una", "non", "fino", "finché", "e", "è"
    )

    /** The pronoun "ne" takes a verb: "ne da" may well be "ne dà", so it is not here. */
    private val AFTER_NOR = setOf(
        "di", "del", "della", "un", "una", "uno", "i", "il", "la", "lo", "le", "gli", "io", "tu", "lui", "lei",
        "noi", "voi", "in", "a", "al", "per", "con", "nessun", "nessuno", "più", "meno", "mai",
        "l'altro", "l'altra", "l'uno", "l'una"
    )

    /** Before the pronoun "ne", which no "né" follows: "me ne". */
    private val BEFORE_PRONOUN = setOf("me", "te", "se", "ce", "ve")

    /** Marks no article or pronoun comes before. */
    private const val MARKS = ".,!?;:…"

    /**
     * The end of [before], as "e " with its space, if [word] after it shows that it lacks its accent
     * where [languages] are written; else null.
     */
    fun lacking(before: String, word: String, languages: List<String>): String? {
        if (!before.endsWith(' ')) return null
        val bare = TextScan.wordAtEnd(before.dropLast(1))
        val earlier = before.dropLast(bare.length + 1)
        if (!isBare(bare, earlier, languages)) return null
        val previous = TextScan.previousWord(earlier, skip = 0)
        val next = word.lowercase().replace('\u2019', '\'')
        val meant = when (bare.lowercase()) {
            "e" -> isVerb(previous, next)
            "si" -> next in AFTER_YES
            "la" -> next in AFTER_PLACES
            "li" -> next in AFTER_THERE
            else -> next in AFTER_NOR && previous !in BEFORE_PRONOUN
        }
        return if (meant) "$bare " else null
    }

    /** Whether [word], which ends [before], lacks its accent if [mark] comes next: "è li." */
    fun lacksBefore(mark: String, word: String, before: String, languages: List<String>): Boolean {
        val earlier = before.dropLast(word.length)
        if (mark.isEmpty() || mark !in MARKS || !isBare(word, earlier, languages)) return false
        val previous = TextScan.previousWord(earlier, skip = 0)
        return when (word.lowercase()) {
            "si", "li" -> true
            // One sung, or a note, has no word before it, or another of them.
            "la" -> previous.isNotEmpty() && previous != "la"
            // Other marks may cut a sentence short after "and".
            "e" -> previous.isNotEmpty() && mark == "?"
            else -> false
        }
    }

    private fun isBare(word: String, earlier: String, languages: List<String>): Boolean {
        val bare = word.lowercase()
        return bare in ACCENTED && "IT" in languages && (bare == "e" || languages.none(ALSO_WRITE_THEM::contains)) &&
            (earlier.isEmpty() || earlier.last().isWhitespace())
    }

    private fun isVerb(subject: String, next: String): Boolean = when (next) {
        in AFTER_ANY -> true
        in PARTICIPLES -> subject in SUBJECTS || subject.isNotEmpty() && PARTICIPLE_ENDINGS.none(subject::endsWith)
        in AFTER_SUBJECTS -> subject in SUBJECTS
        in AFTER_THINGS -> subject in THINGS
        else -> false
    }

    /** The bare word that [rec] gave its accent, on its own or with the word after it, if it did. */
    fun givenIn(rec: AutoCorrections.Record): String? {
        val bare = rec.original.substringBefore(' ').lowercase()
        return bare.takeIf { rec.replacement.substringBefore(' ').equals(ACCENTED[it], ignoreCase = true) }
    }

    /** [bare], alone or with its space, with its accent. */
    fun accented(bare: String): String {
        val word = bare.trimEnd()
        val accented = ACCENTED.getValue(word.lowercase())
        val cased = when {
            word.length > 1 && word.all(Char::isUpperCase) -> accented.uppercase()
            word.first().isUpperCase() -> accented.replaceFirstChar(Char::uppercaseChar)
            else -> accented
        }
        return cased + bare.drop(word.length)
    }
}
