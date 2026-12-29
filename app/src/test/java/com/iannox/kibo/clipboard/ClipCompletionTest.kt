package com.iannox.kibo.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipCompletionTest {
    private val clips = listOf("Via Roma 12, 20121 Milano", "via Verdi 3", "nome@example.com", " IT60 X054 ")

    private fun clip(text: String, name: String? = null) = ClipboardHistory.Entry(1, text, pinned = true, createdAtMs = 1, name = name)

    private fun found(before: String, least: Int = 3) = ClipCompletion.of(before, clips.map(::clip), least).map { it.text to it.typed }

    @Test
    fun aNameTypedOffersWhatItCalls() {
        val named = listOf(clip("Via Roma 12", "Casa"), clip("RSSMRA80A01H501U", "CF"))
        fun called(before: String, byName: Boolean = true) = ClipCompletion.of(before, named, least = 3, byName)
        assertEquals(listOf("Via Roma 12"), called("ci vediamo a cas").map { it.text })
        val whole = called("casa").single()
        assertEquals(4, whole.typed)
        assertTrue(whole.follows("CASA"))
        assertFalse(whole.follows("cosa"))
        assertEquals("a short one by all of it", 2, called("il cf").single().typed)
        assertEquals(emptyList<Any>(), called("il c"))
        assertEquals(emptyList<Any>(), called("casa", byName = false))
    }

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
        assertEquals("spaces do not count", emptyList<Any>(), ClipCompletion.of("a b", listOf(clip("a b c")), least = 3))
        assertEquals(emptyList<Any>(), found("ovvia"))
        assertEquals(emptyList<Any>(), found("via Garibaldi"))
        assertEquals(emptyList<Any>(), found(""))
    }

    @Test
    fun whatIsAllWrittenIsNotOffered() {
        assertEquals(emptyList<Any>(), found("via Verdi 3"))
        assertEquals(emptyList<Any>(), ClipCompletion.of("ciao ciao", listOf(clip("ciao ciao")), least = 3))
    }
}
