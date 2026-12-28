package com.iannox.kibo.clipboard

import com.iannox.kibo.qr.QrCode
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipPiecesTest {
    private fun pieces(text: String, vararg expected: String) = assertEquals(text, expected.toList(), ClipPieces.of(text))

    @Test
    fun aCodeComesOutOfTheMessageAroundIt() {
        pieces("Il tuo codice di verifica è 482913. Non condividerlo con nessuno.", "482913")
        pieces("G-482913 is your Google verification code.", "482913")
        pieces("Your code: 482 913", "482913")
        pieces("Codice PIN 0427, valido fino alle 18:30 del 26/12/2026", "0427")
        pieces("Use token AB12CD to sign in", "AB12CD")
        pieces("Dein Bestätigungscode lautet 99123", "99123")
    }

    @Test
    fun aCodeComesBeforeWhateverElseTheMessageHas() {
        pieces("Vai su https://banca.it/accedi e usa il codice 123456", "123456", "https://banca.it/accedi")
    }

    @Test
    fun linksAndAddressesLoseTheEndOfTheSentence() {
        pieces("Guarda qui: https://kibo.app/a?b=1&c=2, poi dimmi.", "https://kibo.app/a?b=1&c=2")
        pieces("(vedi www.kibo.app)", "www.kibo.app")
        pieces("https://it.wikipedia.org/wiki/Kibo_(modulo) è lui", "https://it.wikipedia.org/wiki/Kibo_(modulo)")
        pieces("Scrivi a mario.rossi+casa@posta.example.it.", "mario.rossi+casa@posta.example.it")
    }

    @Test
    fun phoneNumbersKeepTheWayTheyAreWritten() {
        pieces("Chiamami al +39 333 123 4567 dopo le 18:30", "+39 333 123 4567")
        pieces("Studio: 02 1234 5678.", "02 1234 5678")
        pieces("tel (555) 123-4567 ok", "(555) 123-4567")
    }

    @Test
    fun anIbanEndsWhereItsCheckDigitsSay() {
        pieces("IBAN IT60 X054 2811 1010 0000 0123 456 intestato a Mario", "IT60 X054 2811 1010 0000 0123 456")
        pieces("Bonifico su IT60X0542811101000000123456 OGGI per 1.250,00 €", "IT60X0542811101000000123456", "1.250,00")
        pieces("IT61X0542811101000000123456 sbagliato", "IT61X0542811101000000123456")
    }

    @Test
    fun amountsComeWithoutTheirCurrency() {
        pieces("Sono 45,90 € a testa", "45,90")
        pieces("Total: $1,234.50 due", "1,234.50")
    }

    @Test
    fun trackingAndOrderNumbersNeedNoCodeWord() {
        pieces("Il pacco 1Z999AA10123456784 è partito", "1Z999AA10123456784")
        pieces("Ordine #1234567 spedito", "1234567")
    }

    @Test
    fun whatIsOnlyTextHasNoPieces() {
        pieces("Ci vediamo il 26/12/2026 alle 18:30, siamo in 12")
        pieces("Nel 2026 ho pagato 3,50 in meno")
        pieces("ciao")
        pieces("")
    }

    @Test
    fun aClipThatIsAllOnePieceNeedsNoButtonForIt() {
        pieces("https://kibo.app")
        pieces(" 482913 ")
        pieces("+39 333 123 4567")
    }

    @Test
    fun aLongTextIsReadOnlyAtItsStart() {
        pieces("parola ".repeat(3_000) + "https://kibo.app")
        assertEquals(6, ClipPieces.of((10_001..10_020).joinToString(" e ")).size)
    }

    private fun clip(text: String, image: String? = null) =
        ClipboardHistory.Entry(text.hashCode().toLong(), text, image, pinned = false, createdAtMs = 0)

    @Test
    fun aSearchFindsEveryWordWhateverItsCaseAndAccents() {
        val clips = listOf(clip("Perché no?\nVediamoci lunedì"), clip("Codice 1234"), clip("", image = "a.png"))
        fun found(query: String) = ClipSearch.find(clips, query).map { it.text.take(6) }
        assertEquals(listOf("Perché", "Codice"), found(""))
        assertEquals(listOf("Perché"), found("LUNEDI perche"))
        assertEquals(listOf("Codice"), found("123"))
        assertEquals(emptyList<String>(), found("perché 1234"))
    }

    @Test
    fun anExcerptShowsWhatWasFound() {
        assertEquals("Codice 1234", ClipSearch.excerpt("  Codice\n1234 ", "12"))
        assertEquals("…vediamoci lunedì sera", ClipSearch.excerpt("Allora d'accordo, vediamoci lunedì sera", "lunedi"))
        assertEquals("…lunedìsera", ClipSearch.excerpt("aaaaaaaaaaaaaaaaaaaaaaaa lunedìsera", "sera"))
    }

    @Test
    fun theCodeOfANetworkHasItsPasswordAndName() {
        assertEquals(listOf("pa;ss:1", "Casa"), ClipPieces.of(QrCode.wifi("Casa", "pa;ss:1")))
        assertEquals(listOf("Bar"), ClipPieces.of(QrCode.wifi("Bar", "")))
    }
}
