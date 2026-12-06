package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {

    @Test
    fun languageBitsMatchTheEngine() {
        assertEquals(KrustBridge.LANG_MASK_IT, KiboPrefs.languageToMask("IT"))
        assertEquals(KrustBridge.LANG_MASK_EN, KiboPrefs.languageToMask("EN"))
        assertEquals(KrustBridge.LANG_MASK_ES, KiboPrefs.languageToMask("ES"))
        assertEquals(KrustBridge.LANG_MASK_DE, KiboPrefs.languageToMask("DE"))
        assertEquals(KrustBridge.LANG_MASK_FR, KiboPrefs.languageToMask("FR"))
        assertEquals(KrustBridge.LANG_MASK_ALL, KiboPrefs.languagesToMask(KiboPrefs.ALL_LANGUAGES))
    }

    @Test
    fun localesNameTheSupportedLanguages() {
        assertEquals("IT", KiboPrefs.supportedLanguageOf("it"))
        assertEquals("EN", KiboPrefs.supportedLanguageOf("en_US"))
        assertEquals("ES", KiboPrefs.supportedLanguageOf("es-419"))
        assertNull(KiboPrefs.supportedLanguageOf("pt_BR"))
        assertNull(KiboPrefs.supportedLanguageOf(null))
    }

    @Test
    fun onlyInnerApostrophesBelongToALearnedWord() {
        assertTrue(KiboPrefs.isWordSpelling("l'ho"))
        assertTrue(KiboPrefs.isWordSpelling("perché"))
        assertFalse(KiboPrefs.isWordSpelling("po'"))
        assertFalse(KiboPrefs.isWordSpelling("'ciao"))
        assertFalse(KiboPrefs.isWordSpelling("c3po"))
    }
}
