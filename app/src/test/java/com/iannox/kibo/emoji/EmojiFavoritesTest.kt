package com.iannox.kibo.emoji

import com.iannox.kibo.FakeContext
import com.iannox.kibo.writing.TextScan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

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
    fun theWordsOfSeveralInARowGoWithThem() {
        fun words() = EmojiWords.written(context)
        for (emoji in listOf("😀", "🎉🥳🎂")) EmojiFavorites.put(context, emoji)
        EmojiWords.set(context, mapOf("😀" to listOf("ah"), "🎉🥳🎂" to listOf("festa")))
        EmojiFavorites.put(context, "🎉🥳", old = "🎉🥳🎂")
        assertEquals(mapOf("😀" to listOf("ah"), "🎉🥳" to listOf("festa")), words())
        EmojiFavorites.put(context, "👍", old = "😀")
        assertEquals("one alone keeps its own", listOf("ah"), words()["😀"])
        assertEquals(listOf("🎉🥳"), EmojiWords.calledBy(context, "che festa"))
        EmojiSettings.recordRecentEmoji(context, "🎉🥳")
        EmojiSettings.recordRecentEmoji(context, "👍")
        assertEquals("no cell of the grid holds two", listOf("👍"), EmojiSettings.getRecentEmoji(context))
    }

    @Test
    fun aRowOfEmojiComesApart() {
        assertEquals(listOf("🎉", "🥳", "🎂"), TextScan.characters("🎉🥳🎂"))
        assertEquals(emptyList<String>(), TextScan.characters(""))
    }
}
