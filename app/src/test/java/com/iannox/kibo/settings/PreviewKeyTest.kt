package com.iannox.kibo.settings

import com.iannox.kibo.FakeContext
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.words.LanguageSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewKeyTest {
    private val context = FakeContext(File("."))
    private fun rows() = PreviewKey.rows(context)
    private fun labels() = rows().map { row -> row.filterNot { it.spec.isSpacer }.joinToString(" ") { it.label } }

    @Test
    fun itShowsTheKeysOfTheSettings() {
        KeyboardSettings.NUMBER_ROW.set(context, false)
        KeyboardSettings.EMOJI_KEY_PLACEMENT.set(context, KeyboardSettings.EMOJI_KEY_OWN)
        val space = KeyboardLayouts.spaceLabel(LanguageSettings.getWritingLanguages(context))
        assertEquals(listOf("q w e r t y u i o p", "a s d f g h j k l", "⇧ z x c v b n m ⌫", "?123 ☺ , $space . ⏎"), labels())
        KeyboardSettings.NUMBER_ROW.set(context, true)
        assertEquals("1 2 3 4 5 6 7 8 9 0", labels()[0])
    }

    @Test
    fun onlyLettersHaveAHintAndOnlyIfTheyAreOn() {
        KeyboardSettings.KEY_HINTS.set(context, true)
        val hinted = rows().flatten().filter { it.hint != null }
        assertEquals("1", hinted.first { it.char == 'q' }.hint)
        assertTrue(hinted.all { it.char?.isLetter() == true })
        KeyboardSettings.KEY_HINTS.set(context, false)
        assertTrue(rows().flatten().none { it.hint != null })
    }
}
