package com.iannox.kibo.writing

import com.iannox.kibo.writing.TextFormat.Style
import com.iannox.kibo.writing.TextFormat.Style.BOLD
import com.iannox.kibo.writing.TextFormat.Style.ITALIC
import com.iannox.kibo.writing.TextFormat.Style.STRIKETHROUGH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TextFormatTest {
    private val editor = CursorEditor {}

    /** Presses the buttons for [styles] in turn on the selection of [text]. */
    private fun becomes(expected: String, text: String, vararg styles: Style, app: String = "com.whatsapp") {
        val field = FakeTextField(text).apply { extracts = true }
        for (style in styles) editor.format(field, TextFormat.marksOf(app)!!, style)
        assertEquals(expected, field.toString())
    }

    @Test
    fun eachAppGetsItsOwnMarks() {
        becomes("say [*hi*] now", "say [hi] now", BOLD)
        becomes("say [**hi**] now", "say [hi] now", BOLD, app = "org.telegram.messenger")
        becomes("[_hi_]", "[hi]", ITALIC)
        becomes("[__hi__]", "[hi]", ITALIC, app = "org.telegram.messenger")
        becomes("[*hi*]", "[hi]", ITALIC, app = "com.discord")
        becomes("[~~hi~~]", "[hi]", STRIKETHROUGH, app = "com.discord")
        assertNull(TextFormat.marksOf("com.example"))
        assertNull(TextFormat.marksOf(null))
    }

    @Test
    fun theSameButtonTwiceTakesTheStyleAway() {
        for (style in Style.entries) {
            becomes("a [word] here", "a [word] here", style, style)
            becomes("a [word] here", "a [word] here", style, style, app = "org.telegram.messenger")
        }
    }

    @Test
    fun marksOutsideTheSelectionCountToo() {
        becomes("a [word] here", "a *[word]* here", BOLD)
        becomes("a [_word_] here", "a _*[word]*_ here", BOLD)
        becomes("a [~*word*~] here", "a *[word]* here", STRIKETHROUGH)
        becomes("[*word*]", "***[word]***", BOLD, app = "com.discord")
    }

    @Test
    fun stylesAddUpAndComeOffInAnyOrder() {
        becomes("[~_*word*_~]", "[word]", BOLD, ITALIC, STRIKETHROUGH)
        becomes("[~*word*~]", "[word]", BOLD, ITALIC, STRIKETHROUGH, ITALIC)
        becomes("[***word***]", "[word]", BOLD, ITALIC, app = "com.discord")
        becomes("[*word*]", "[word]", BOLD, ITALIC, BOLD, app = "com.discord")
    }

    @Test
    fun spacesAndLinesStayOutOfTheMarks() {
        becomes("a[ *word* ]here", "a[ word ]here", BOLD)
        becomes("[*one*\n\n*two*]", "[one\n\ntwo]", BOLD)
    }

    @Test
    fun twoWordsInBoldAreNotOneSentence() {
        becomes("[_*one* and *two*_]", "[*one* and *two*]", ITALIC)
    }

    @Test
    fun nothingSelectedChangesNothing() {
        val field = FakeTextField("a |word")
        assertFalse(editor.format(field, TextFormat.marksOf("com.whatsapp")!!, BOLD))
        assertEquals("a |word", field.toString())
        becomes("a[ ]word", "a[ ]word", BOLD)
    }
}
