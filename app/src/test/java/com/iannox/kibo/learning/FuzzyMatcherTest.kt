package com.iannox.kibo.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FuzzyMatcherTest {

    private fun score(query: String, word: String) =
        FuzzyMatcher.score(FuzzyMatcher.Key(query), FuzzyMatcher.Key(word))

    private fun rank(query: String, vararg words: String) =
        FuzzyMatcher.rank(query, words.toList()) { FuzzyMatcher.Key(it) }

    @Test
    fun ignoresCaseAccentsAndPunctuation() {
        assertEquals(1000, score("perche", "Perché"))
        assertEquals(1000, score("PIU", "più"))
        assertEquals(1000, score("lacqua", "l'acqua"))
        assertEquals(1000, score("strasse", "Straße"))
        assertEquals(1000, score("елка", "Ёлка"))
        assertEquals(1000, score("ευχαριστω", "Ευχαριστώ"))
        assertEquals(1000, score("fiore", "ﬁore"))
    }

    @Test
    fun ordersExactThenPrefixThenSubstring() {
        assertEquals(listOf("casa", "casale", "casalinga", "accasato"), rank("casa", "accasato", "casalinga", "casale", "casa"))
    }

    @Test
    fun toleratesTyposInsertionsAndSwaps() {
        assertNotNull(score("perhce", "perché"))
        assertNotNull(score("acqa", "acquario"))
        assertNotNull(score("ciaoo", "ciao"))
        assertNotNull(score("domani", "dopodomani"))
        assertNull(score("xyzw", "ciao"))
    }

    @Test
    fun shortQueriesDoNotMatchByTypo() {
        assertNull(score("ca", "ok"))
        assertNotNull(score("ok", "okay"))
    }

    @Test
    fun skippedLettersFindTheWord() {
        assertNotNull(score("prch", "perché"))
        assertEquals(setOf("perché", "parchi"), rank("prch", "parchi", "perché").toSet())
    }

    @Test
    fun worksForNonLatinScripts() {
        assertEquals(listOf("привет", "приветствие"), rank("привет", "приветствие", "привет"))
        assertNotNull(score("שלום", "שָׁלוֹם"))
        assertNotNull(score("東京", "東京タワー"))
        assertNotNull(score("नमस्ते", "नमस्ते"))
    }

    @Test
    fun emptyQueryMatchesEverything() {
        assertEquals(listOf("b", "a"), rank("", "b", "a"))
    }
}
