package com.iannox.kibo.clipboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipCompletionTest {
    private val clips = listOf("Via Roma 12, 20121 Milano", "via Verdi 3", "nome@example.com", " IT60 X054 ")

    private fun found(before: String, least: Int = 3) = ClipCompletion.of(before, clips, least).map { it.text to it.typed }

    @Test
    fun theStartOfAClipOffersAllOfIt() {
        assertEquals(listOf("nome@example.com" to 3), found("scrivimi a nom"))
        assertEquals("both start so", listOf(clips[0] to 3, clips[1] to 3), found("abito in VIA"))
        assertEquals("the space is part of it", listOf(clips[1] to 5), found("via v"))
        assertEquals(listOf("IT60 X054" to 4), found("it60"))
    }

    @Test
    fun tooLittleOrTheMiddleOfAWordOffersNothing() {
        assertEquals(emptyList<Any>(), found("vi"))
        assertEquals(2, found("vi", least = 2).size)
        assertEquals("spaces do not count", emptyList<Any>(), ClipCompletion.of("a b", listOf("a b c"), least = 3))
        assertEquals(emptyList<Any>(), found("ovvia"))
        assertEquals(emptyList<Any>(), found("via Garibaldi"))
        assertEquals(emptyList<Any>(), found(""))
    }

    @Test
    fun whatIsAllWrittenIsNotOffered() {
        assertEquals(emptyList<Any>(), found("via Verdi 3"))
        assertEquals(emptyList<Any>(), ClipCompletion.of("ciao ciao", listOf("ciao ciao"), least = 3))
    }
}
