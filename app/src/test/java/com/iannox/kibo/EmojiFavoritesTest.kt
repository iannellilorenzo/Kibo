package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class EmojiFavoritesTest {
    private val context = FakeContext(File("unused"))

    @Test
    fun theyStayInTheOrderTheUserGives() {
        for (emoji in listOf("😀", "🎉🥳🎂", "❤️")) EmojiFavorites.put(context, emoji)
        EmojiFavorites.moveEarlier(context, "❤️")
        EmojiFavorites.moveEarlier(context, "😀")
        assertEquals(listOf("😀", "❤️", "🎉🥳🎂"), EmojiFavorites.all(context))
        EmojiFavorites.put(context, "🎉🥳", old = "🎉🥳🎂")
        EmojiFavorites.put(context, "👍", old = "😀")
        assertEquals(listOf("👍", "❤️", "🎉🥳"), EmojiFavorites.all(context))
        EmojiFavorites.put(context, "❤️", old = "👍")
        assertEquals("one is not there twice", listOf("❤️", "🎉🥳"), EmojiFavorites.all(context))
        EmojiFavorites.remove(context, "❤️")
        assertEquals(listOf("🎉🥳"), EmojiFavorites.all(context))
    }

    @Test
    fun aRowOfEmojiComesApart() {
        assertEquals(listOf("🎉", "🥳", "🎂"), TextScan.characters("🎉🥳🎂"))
        assertEquals(emptyList<String>(), TextScan.characters(""))
    }
}
