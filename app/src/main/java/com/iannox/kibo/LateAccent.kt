package com.iannox.kibo

/**
 * The accent of an Italian "è" typed as "e" that only the word after it gives away: "lei e" may go
 * on with "suo fratello", "lei e stata" may not. Measured on everyday sentences: words that also
 * follow a true "e" ("nata e morta", "lei e il") are left out.
 */
internal object LateAccent {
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

    /** The end of [before], "e " and all, if [word] after it shows that "è" was meant; else null. */
    fun lacking(before: String, word: String): String? {
        val bare = before.takeLast(2)
        if (!bare.equals("e ", ignoreCase = true)) return null
        val earlier = before.dropLast(2)
        if (earlier.isNotEmpty() && !earlier.last().isWhitespace()) return null
        val subject = TextScan.previousWord(earlier, skip = 0)
        val meant = when (word.lowercase().replace('\u2019', '\'')) {
            in AFTER_ANY -> true
            in PARTICIPLES -> subject in SUBJECTS || subject.isNotEmpty() && PARTICIPLE_ENDINGS.none(subject::endsWith)
            in AFTER_SUBJECTS -> subject in SUBJECTS
            in AFTER_THINGS -> subject in THINGS
            else -> false
        }
        return bare.takeIf { meant }
    }

    /** Whether [rec] gave an "e" its accent, on its own or with the word after it. */
    fun isIn(rec: AutoCorrections.Record): Boolean =
        rec.original.substringBefore(' ').equals("e", ignoreCase = true) && rec.replacement.startsWith("è", ignoreCase = true)

    /** [bare], as [lacking] found it, with its accent. */
    fun accented(bare: String): String = if (bare.first() == 'E') "È " else "è "
}
