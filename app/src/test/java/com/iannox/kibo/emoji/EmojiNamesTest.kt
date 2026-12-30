package com.iannox.kibo.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private val english = EmojiNames.read(
        sequenceOf(
            "💙\tblue heart\tblue|heart",
            "❤️\tred heart\theart|love",
            "🏠\thouse\tcasa|home",
            "👍\tthumbs up\t+1|good"
        ),
        drawable = { true }
    )

    private fun complete(query: String, used: List<String> = emptyList(), languages: List<EmojiNames> = listOf(names)) =
        EmojiNames.complete(languages, query, used)

    @Test
    fun aWordNamesAnEmojiByItsNameOrAKeyword() {
        assertEquals("💘", names.of("Cupido"))
        assertEquals("the one people use most", "❤️", names.of("amore"))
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
        assertEquals("those people use most first", listOf("❤️", "😍", "💙", "💘"), complete("cuo"))
        assertEquals("before them the user's own", listOf("💘", "❤️", "😍", "💙"), complete("cuo", listOf("💘")))
        assertEquals("then the shortest name", listOf("🐈", "😸"), complete("gat"))
        assertEquals("not for a later word", listOf("💙", "💘"), complete("blu", listOf("💘")) + complete("frec", listOf("💙")))
    }

    @Test
    fun anEmojiIsFoundByItsNameInAnyOfTheLanguages() {
        val both = listOf(names, english)
        assertEquals("in English alone", listOf("❤️", "💙"), complete("hea", languages = both))
        assertEquals("in one after the other", listOf("💙"), complete("blue", languages = both))
        assertEquals("a whole name before the start of one", listOf("💙"), complete("blu", listOf("❤️"), both))
        assertEquals("one emoji once", complete("cuo"), complete("cuo", languages = both))
        assertEquals("a name of more words written as one", listOf("👍"), complete("thumbsu", languages = both))
        assertEquals(listOf("❤️"), complete("cuorer", languages = both))
    }

    @Test
    fun aWholeNameComesBeforeTheEmojiPeopleUse() {
        val faces = EmojiNames.read(sequenceOf("😂\tcarino\t", "🚗\tauto\tcar"), drawable = { true })
        assertEquals(listOf("🚗", "😂"), complete("car", languages = listOf(faces)))
    }

    @Test
    fun ofManyWithAKeywordThePlainestIsFirst() {
        val italian = EmojiNames.read(sequenceOf("🚓\tmacchina della polizia\t", "🚗\tauto\tmacchina"), drawable = { true })
        val cars = EmojiNames.read(sequenceOf("🚓\tpolice car\tcar", "🚗\tautomobile\tcar"), drawable = { true })
        assertEquals("known by any name", listOf("🚗", "🚓"), complete("car", languages = listOf(cars, italian)))
    }

    @Test
    fun whatWasChosenForANameComesFirst() {
        val named = listOf("cuore" to "💙", "gat" to "😸", "cuo" to "😍", "cu" to "💙")
        assertEquals("for the same name first", listOf("😍", "💙"), EmojiNames.chosenFor("cuo", named))
        assertEquals("more of the name", listOf("💙", "😍"), EmojiNames.chosenFor("cuor", named))
        assertEquals(emptyList<String>(), EmojiNames.chosenFor("tre", named))
        assertEquals(listOf("💙", "❤️", "😍", "💘"), EmojiNames.complete(listOf(names), "cuo", emptyList(), listOf("💙", "😸")))
    }

    @Test
    fun theUsersOwnWordsGoFirst() {
        val own = EmojiNames.given(mapOf("😘" to listOf("Cuoricino", "un bacio"), "💙" to listOf("cuo")))
        assertEquals("the very word, whatever was picked before", listOf("💙", "😍", "😘"), EmojiNames.first("cuo", own, listOf("😍")))
        assertEquals("the start of one", listOf("😍", "😘"), EmojiNames.first("cuor", own, listOf("😍")))
        assertEquals("a phrase, all in one after a colon", "😘", own.of("unbacio"))
        assertEquals(listOf("💙", "😘"), EmojiNames.complete(listOf(names, own), "cuo", emptyList(), EmojiNames.first("cuo", own, emptyList())).take(2))
    }

    @Test
    fun aColonAndLettersAskForAnEmoji() {
        assertEquals("cuo", EmojiNames.askedAtEnd("ciao :cuo"))
        assertEquals("cuo", EmojiNames.askedAtEnd(":cuo"))
        assertEquals("cuo", EmojiNames.askedAtEnd("❤️:cuo"))
        for (text in listOf(":D", "nota:cuore", "alle 10:ma", "http://cuo", "a ::cuo", "ciao: cuo", "cuo", ":", "")) {
            assertNull(text, EmojiNames.askedAtEnd(text))
        }
        assertTrue(EmojiNames.isAsking("ciao :"))
        assertFalse(EmojiNames.isAsking("ciao:"))
        assertFalse(EmojiNames.isAsking("ciao: "))
    }
}
