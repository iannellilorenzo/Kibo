package com.iannox.kibo.stickers

import com.iannox.kibo.FakeContext
import com.iannox.kibo.KiboPrefs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class StickerFoldersTest {
    private val context = FakeContext(File("unused"))
    private val day = 24 * 60 * 60 * 1000L
    private val today = 20_000 * day

    /** All last used today. */
    private fun sorted(vararg names: String, folder: Int = StickerFolders.NONE) =
        StickerFolders.sorted(context, names.associateWith { today }, folder)

    private fun use(name: String, times: Int, on: Long) = repeat(times) { StickerFolders.recordUse(context, name, on) }

    @Test
    fun theMostUsedComeFirst() {
        use("a", 2, today)
        use("b", 5, today)
        use("c", 3, today)
        assertEquals(listOf("b", "c", "a"), sorted("a", "b", "c"))
    }

    @Test
    fun oldUsesCountLess() {
        use("once loved", 8, today - 90 * day)
        use("now", 2, today)
        assertEquals(listOf("now", "once loved"), sorted("once loved", "now"))
        use("last week", 8, today - 7 * day)
        assertEquals("last week", sorted("now", "last week")[0])
    }

    @Test
    fun oneNeverUsedCountsAsUsedWhenItWasAdded() {
        use("old", 1, today - 60 * day)
        assertEquals(listOf("new", "old"), sorted("old", "new"))
        use("often", 4, today)
        assertEquals(listOf("often", "new", "old"), sorted("old", "new", "often"))
    }

    @Test
    fun theOrderCanBeOfTheLastUsed() {
        use("a", 9, today)
        KiboPrefs.STICKER_ORDER.set(context, KiboPrefs.STICKERS_LAST_USED)
        assertEquals(listOf("b", "a"), StickerFolders.sorted(context, mapOf("a" to 1L, "b" to 2L), StickerFolders.NONE))
    }

    @Test
    fun aStickerIsInOneFolderAndAmongAll() {
        val cats = StickerFolders.add(context, "🐱")
        val love = StickerFolders.add(context, "❤️")
        assertEquals(listOf(cats, love), StickerFolders.all(context))
        StickerFolders.move(context, listOf("a", "b"), cats.id)
        StickerFolders.move(context, listOf("b"), love.id)
        assertEquals(listOf("a"), sorted("a", "b", "c", folder = cats.id))
        assertEquals(listOf("b"), sorted("a", "b", "c", folder = love.id))
        assertEquals(setOf("a", "b", "c"), sorted("a", "b", "c").toSet())
        use("b", 3, today)
        assertEquals("a use leaves it where it is", listOf("b"), sorted("a", "b", folder = love.id))
    }

    @Test
    fun aFolderGoesAndItsStickersStay() {
        val cats = StickerFolders.add(context, "🐱")
        StickerFolders.move(context, listOf("a"), cats.id)
        StickerFolders.rename(context, cats.id, "🐶")
        assertEquals("🐶", StickerFolders.find(context, cats.id)?.emoji)
        StickerFolders.delete(context, cats.id)
        assertEquals(emptyList<StickerFolder>(), StickerFolders.all(context))
        assertEquals(listOf("a"), sorted("a"))
        val next = StickerFolders.add(context, "🎉")
        assertEquals("not in the one that got its number", emptyList<String>(), sorted("a", folder = next.id))
    }

    @Test
    fun movingOneIsNotAUse() {
        use("new", 1, today)
        val cats = StickerFolders.add(context, "🐱")
        StickerFolders.move(context, listOf("old"), cats.id)
        val lastUsed = mapOf("old" to today - 60 * day, "new" to today)
        assertEquals(listOf("new", "old"), StickerFolders.sorted(context, lastUsed, StickerFolders.NONE))
    }

    @Test
    fun picturesForAFolderDeletedMeanwhileGoInNone() {
        val cats = StickerFolders.add(context, "🐱")
        StickerFolders.delete(context, cats.id)
        StickerFolders.move(context, listOf("a"), cats.id)
        val next = StickerFolders.add(context, "🎉")
        assertEquals(emptyList<String>(), sorted("a", folder = next.id))
    }

    @Test
    fun aClockGoneBackDoesNotKeepOneFirstForever() {
        use("a", 1, today)
        use("a", 1, 0)
        use("b", 3, today)
        assertEquals(listOf("b", "a"), sorted("a", "b"))
    }
}
