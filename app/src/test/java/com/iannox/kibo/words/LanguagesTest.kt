package com.iannox.kibo.words

import com.iannox.kibo.KrustBridge
import com.iannox.kibo.learning.LearnedWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {

    @Test
    fun languageBitsMatchTheEngine() {
        assertEquals(KrustBridge.LANG_MASK_IT, Languages.mask("IT"))
        assertEquals(KrustBridge.LANG_MASK_EN, Languages.mask("EN"))
        assertEquals(KrustBridge.LANG_MASK_ES, Languages.mask("ES"))
        assertEquals(KrustBridge.LANG_MASK_DE, Languages.mask("DE"))
        assertEquals(KrustBridge.LANG_MASK_FR, Languages.mask("FR"))
        assertEquals(KrustBridge.LANG_MASK_ALL, Languages.mask(Languages.ALL))
    }

    @Test
    fun aLanguageTakesAlongOnlyThoseItIsWrittenTogetherWith() {
        val together = Languages.mask(setOf("IT", "EN", "FR"))
        assertEquals(listOf("EN", "IT", "FR"), Languages.writtenWith("EN", together))
        assertEquals(listOf("DE"), Languages.writtenWith("DE", together))
        assertEquals(listOf("IT"), Languages.writtenWith("IT", 0))
    }

    @Test
    fun localesNameTheSupportedLanguages() {
        assertEquals("IT", Languages.supported("it"))
        assertEquals("EN", Languages.supported("en_US"))
        assertEquals("ES", Languages.supported("es-419"))
        assertNull(Languages.supported("pt_BR"))
        assertNull(Languages.supported(null))
    }

    @Test
    fun onlyInnerApostrophesBelongToALearnedWord() {
        assertTrue(LearnedWords.isWordSpelling("l'ho"))
        assertTrue(LearnedWords.isWordSpelling("perché"))
        assertFalse(LearnedWords.isWordSpelling("po'"))
        assertFalse(LearnedWords.isWordSpelling("'ciao"))
        assertFalse(LearnedWords.isWordSpelling("c3po"))
    }
}
