package com.iannox.kibo.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiNamesTest {
    private val names = EmojiNames.read(
        sequenceOf(
            "😍\tfaccina con occhi a cuore\tamore|cuori",
            "💘\tcuore con freccia\tamore|cuore|cupido",
            "❤️\tcuore rosso\tamore|cuore",
            "💙\tcuore blu\tblu",
            "🃏\tcuori\tcarte",
            "😸\tgatto che sorride\t",
            "🐈\tgatto\t",
            "🏽\tcarnagione olivastra\t"
        ),
        drawable = { it != "🏽" && it != "🃏" }
    )

    @Test
    fun aWordNamesAnEmojiByItsNameOrAKeyword() {
        assertEquals("💘", names.of("Cupido"))
        assertEquals("😍", names.of("amore"))
        assertNull("only the start", names.of("cuo"))
        assertNull("not in the font", names.of("carte"))
        assertEquals("carnagione olivastra", names.names["🏽"])
    }

    @Test
    fun theSearchPutsExactMatchesFirst() {
        assertEquals(listOf("💘", "❤️", "💙", "😍"), names.search("cuore"))
        assertEquals(emptyList<String>(), names.search("treno"))
        assertEquals("a later word of the name", listOf("❤️"), names.search("rosso"))
    }

    @Test
    fun aStartedNameIsCompletedByUse() {
        assertEquals("those people use most first", listOf("❤️", "😍", "💙", "💘"), names.complete("cuo", used = emptyList()))
        assertEquals("before them the user's own", listOf("💘", "❤️", "😍", "💙"), names.complete("cuo", listOf("💘")))
        assertEquals("then the shortest name", listOf("🐈", "😸"), names.complete("gat", emptyList()))
        assertEquals("not for a later word", listOf("💙", "💘"), names.complete("blu", listOf("💘")) + names.complete("frec", listOf("💙")))
    }

    @Test
    fun aColonAndLettersAskForAnEmoji() {
        assertEquals("cuo", EmojiNames.askedAtEnd("ciao :cuo"))
        assertEquals("cuo", EmojiNames.askedAtEnd(":cuo"))
        assertEquals("cuo", EmojiNames.askedAtEnd("❤️:cuo"))
        for (text in listOf(":D", "nota:cuore", "alle 10:ma", "http://cuo", "a ::cuo", "ciao: cuo", "cuo", ":", "")) {
            assertNull(text, EmojiNames.askedAtEnd(text))
        }
    }
}
