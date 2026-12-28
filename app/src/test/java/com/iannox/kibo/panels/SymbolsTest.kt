package com.iannox.kibo.panels

import com.iannox.kibo.FakeContext
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolsTest {
    private val context = FakeContext(File("unused"))

    @Test
    fun noSectionHasASignTwiceOrAnEmptyOne() {
        for (section in Symbols.SECTIONS) {
            assertEquals(section.icon, section.signs.distinct(), section.signs)
            assertTrue(section.icon, section.signs.none { it.isBlank() })
        }
    }

    @Test
    fun aSignIsKeptAndLetGo() {
        assertEquals(emptyList<String>(), Symbols.favorites(context))
        assertTrue(Symbols.toggleFavorite(context, "→"))
        assertTrue(Symbols.toggleFavorite(context, "¯\\_(ツ)_/¯"))
        assertEquals(listOf("→", "¯\\_(ツ)_/¯"), Symbols.favorites(context))
        assertFalse(Symbols.toggleFavorite(context, "→"))
        assertEquals(listOf("¯\\_(ツ)_/¯"), Symbols.favorites(context))
    }
}
