package com.iannox.kibo.writing

import org.junit.Assert.assertEquals
import org.junit.Test

class SpellTextTest {

    private fun words(text: String) = SpellText.words(text).onEach {
        assertEquals("where it says it is", it.text, text.substring(it.start, it.start + it.text.length))
    }.map { it.text }

    @Test
    fun wordsComeWithoutTheirPunctuation() {
        assertEquals(listOf("Ciao", "Marco", "come", "stai"), words("Ciao, Marco: «come» (stai)?"))
        assertEquals(listOf("social", "democratico"), words("social-democratico"))
        assertEquals(listOf("dell'acqua", "L’Aquila"), words("dell'acqua a L’Aquila"))
    }

    @Test
    fun addressesFilesAndCodesAreNotWords() {
        assertEquals(listOf("scrivi"), words("scrivi mario@mail.com www.kibo.it note.txt snake_case #natale C:\\temp e/o"))
        assertEquals(emptyList<String>(), words("h2o 12:30 3pm covid19"))
        assertEquals("a full stop ends a sentence", listOf("Basta", "Davvero"), words("Basta. Davvero..."))
    }

    @Test
    fun namesWrittenTheirOwnWayAreLeftAlone() {
        assertEquals(listOf("del"), words("iPhone NASA GitHub del PC"))
        assertEquals(emptyList<String>(), words("ho un po' di citta' e\u0301cole"))
    }

    @Test
    fun eachWordKnowsTheOneBefore() {
        val before = SpellText.words("Vado a casa. Domani torno").map { it.text to it.previous }
        assertEquals(listOf("Vado" to "", "casa" to "a", "Domani" to "", "torno" to "domani"), before)
    }

    @Test
    fun longTextIsReadToTheEnd() {
        assertEquals(500, words("parola ".repeat(500)).size)
    }
}
