package com.iannox.kibo.clipboard

import com.iannox.kibo.clipboard.ClipAction.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipActionTest {
    private fun of(text: String) = ClipAction.of(text).map { it.kind to it.target }

    @Test
    fun aClipCanBeOpenedCalledOrWrittenTo() {
        assertEquals(listOf(Kind.OPEN to "https://example.org/a"), of("https://example.org/a"))
        assertEquals(listOf(Kind.CALL to "+39 333 123 4567"), of(" +39 333 123 4567 "))
        assertEquals(listOf(Kind.WRITE to "info@example.org", Kind.CALL to "02 1234 5678"), of("Scrivi a info@example.org o chiama lo 02 1234 5678"))
        assertEquals(emptyList<Any>(), of("ciao, a dopo"))
        assertEquals("a code is no number to call", emptyList<Any>(), of("Il tuo codice è 482913"))
        assertEquals("nor is a date", emptyList<Any>(), of("2026-12-28"))
    }

    @Test
    fun aLinkSaysWhereItReallyGoes() {
        fun shown(link: String) = ClipAction(Kind.OPEN, link).shown
        assertEquals("example.org", shown("https://www.example.org/a?b"))
        assertEquals("evil.org", shown("https://bank.com@evil.org:8080/bank.com"))
    }

    @Test
    fun aTimerSaysHowLongItIs() {
        assertEquals("20 min", ClipAction.lengthOf(20 * 60))
        assertEquals("1 h 30 min", ClipAction.lengthOf(90 * 60))
        assertEquals("2 h 5 s", ClipAction.lengthOf(2 * 3600 + 5))
    }

    @Test
    fun findsAddresses() {
        fun finds(address: String, text: String = address) = assertEquals(text, address, Addresses.find(text))
        finds("Via Roma 12", "ci vediamo in Via Roma 12 alle 8")
        finds("via Giuseppe Verdi, 3/b, 20121 Milano (MI)")
        finds("Piazza del Duomo, Milano", "Piazza del Duomo, Milano.".dropLast(1))
        finds("Corso Vittorio Emanuele II 5, Torino", "Sede: Corso Vittorio Emanuele II 5, Torino")
        finds("viale dell'Industria 40")
        finds("Via Roma 12, S. Donato Milanese", "Via Roma 12, S. Donato Milanese. Vieni")
        finds("Via 25 Aprile 7")
        finds("Via Roma 1 00100 Roma", "Via Roma 1\n00100 Roma")
        finds("10 Downing Street, London", "Come to 10 Downing Street, London")
        finds("350 5th Ave, New York", "350 5th Ave, New York")
        for (text in listOf("te lo mando via Mario", "via mail 3 file", "via libera", "Corso di yoga", "3 Good Ways", "strada facendo")) assertNull(text, Addresses.find(text))
    }
}
