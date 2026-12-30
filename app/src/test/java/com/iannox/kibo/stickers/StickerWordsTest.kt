package com.iannox.kibo.stickers

import com.iannox.kibo.FakeContext
import com.iannox.kibo.words.WordLists
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerWordsTest {
    private val context = FakeContext(File("unused"))

    private fun give(vararg words: Pair<String, String>) = StickerWords.set(context, words.associate { (sticker, list) -> sticker to StickerWords.parse(list) })
    private fun called(before: String) = StickerWords.calledBy(context, before)

    @Test
    fun aListIsReadAsItIsWritten() =
        assertEquals(listOf("ciao", "buona notte", "hey"), StickerWords.parse(" ciao, buona   notte ,,\u0301,Ciao;hey\n"))

    @Test
    fun aWholeWordCallsWhateverItsCaseAndAccents() {
        give("a" to "perché, ok")
        for (before in listOf("perché", "PERCHE", "e perché", "«perché", "ok ", "sì,ok")) assertEquals(before, listOf("a"), called(before))
        for (before in listOf("", " ", "perch", "superperché", "ok  ", "ok.", "2ok")) assertEquals(before, emptyList<String>(), called(before))
    }

    @Test
    fun aPhraseCallsOnceComplete() {
        give("a" to "buona notte", "b" to "notte")
        assertEquals(listOf("b"), called("la notte"))
        assertEquals(listOf("a", "b"), called("allora buona notte"))
        val longest = "x".repeat(WordLists.MAX_LENGTH)
        give("c" to longest)
        assertEquals(listOf("c"), called(longest))
        assertEquals(emptyList<String>(), called("x$longest"))
    }

    @Test
    fun onlyTheWordIsReplaced() {
        give("a" to "ciao")
        assertTrue(StickerWords.isOnly(context, "a", "Ciao "))
        assertFalse(StickerWords.isOnly(context, "a", "oh ciao"))
        assertFalse(StickerWords.isOnly(context, "b", "ciao"))
        assertFalse(StickerWords.isOnly(context, "a", ""))
    }

    @Test
    fun severalStickersChangeOnlyTheWordsTheyShare() {
        give("a" to "ciao, hey", "b" to "ciao, notte")
        assertEquals(listOf("ciao"), StickerWords.shared(context, listOf("a", "b")))
        StickerWords.replaceShared(context, listOf("a", "b"), listOf("salve"))
        assertEquals(listOf("hey", "salve"), StickerWords.of(context, "a"))
        assertEquals(listOf("notte", "salve"), StickerWords.of(context, "b"))
        StickerWords.replaceShared(context, listOf("a"), emptyList())
        assertEquals(emptyList<String>(), called("hey"))
    }

    @Test
    fun aSharedWordJoinsHoweverManyThereAre() {
        give("a" to (1..50).joinToString(",") { "word$it" }, "b" to "")
        StickerWords.replaceShared(context, listOf("a", "b"), listOf("hi"))
        assertEquals(listOf("a", "b"), called("hi").sorted())
        assertEquals(listOf("a"), called("word50"))
    }

    @Test
    fun aDeletedStickerIsNotCalled() {
        give("a" to "ciao", "b" to "ciao")
        StickerWords.forget(context, listOf("a"))
        assertEquals(listOf("b"), called("ciao"))
    }
}
