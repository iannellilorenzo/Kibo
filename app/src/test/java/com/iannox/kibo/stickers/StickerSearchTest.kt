package com.iannox.kibo.stickers

import com.iannox.kibo.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StickerSearchTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun caseAndAccentsDoNotMatter() {
        assertTrue(StickerSearch.matches("perche", listOf("PERCHÉ NO?")))
        assertTrue(StickerSearch.matches("È", listOf("e allora")))
    }

    @Test
    fun aPartOfAWordIsEnough() = assertTrue(StickerSearch.matches("not", listOf("buonanotte")))

    @Test
    fun everyWordHasToBeSomewhere() {
        val texts = listOf("gatto", "Buon lunedì")
        assertTrue(StickerSearch.matches("lun gat", texts))
        assertTrue(StickerSearch.matches("  gatto ", texts))
        assertFalse(StickerSearch.matches("gatto nero", texts))
    }

    @Test
    fun captionsAreKeptUntilTheStickerGoes() = with(FakeContext(files.root)) {
        StickerCaptions.set(this, mapOf("1.webp" to "Buon\nlunedì  a tutti", "2.webp" to "ciao", "3.webp" to " "))
        assertEquals(mapOf("1.webp" to "Buon lunedì a tutti", "2.webp" to "ciao"), StickerCaptions.all(this))
        StickerCaptions.forget(this, listOf("2.webp"))
        assertEquals("", StickerCaptions.of(this, "2.webp"))
        assertEquals("Buon lunedì a tutti", StickerCaptions.of(this, "1.webp"))
    }
}
