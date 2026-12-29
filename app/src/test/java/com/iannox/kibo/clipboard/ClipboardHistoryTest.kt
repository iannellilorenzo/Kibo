package com.iannox.kibo.clipboard

import com.iannox.kibo.FakeContext
import com.iannox.kibo.clipboard.ClipboardHistory.Entry
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardHistoryTest {

    @Test
    fun screensAreKeptWholeAndPhotosHalved() {
        fun sample(width: Int, height: Int) = ClipboardHistory.sampleSize(width, height, ClipboardHistory::isKeptWhole)
        assertEquals(1, sample(1080, 2340))
        assertEquals(1, sample(1644, 3840))
        assertEquals(2, sample(4000, 3000))
        assertEquals(4, sample(8000, 6000))
    }

    private val minute = 60_000L
    private val now = 1_000L * minute

    private fun text(id: Long, text: String, ageMin: Long, pinned: Boolean = false) =
        Entry(id, text, pinned = pinned, createdAtMs = now - ageMin * minute)

    private fun image(id: Long, fingerprint: String, ageMin: Long) =
        Entry(id, "", "clip_$id.png", fingerprint, pinned = false, createdAtMs = now - ageMin * minute)

    private fun normalize(entries: List<Entry>, maxItems: Int = 20, forever: Set<Int> = emptySet()) =
        ClipboardHistory.normalize(entries, now, unpinnedTtlMs = 10 * minute, pinnedTtlMs = 120 * minute, maxItems = maxItems, forever = forever)

    @Test
    fun encodeThenDecodeKeepsEveryField() {
        val entries = listOf(
            text(1, "hello\nworld", 2, pinned = true), image(2, "abc123", 3),
            text(3, "in a folder", 2, pinned = true).copy(folder = 12), image(4, "def", 3).copy(pinned = true, folder = 3),
            image(5, "ghi", 3).copy(code = "BEGIN:VCARD\nN:Rossi${SEP}"),
            text(6, "for a day", 2, pinned = true).copy(lasts = 24 * 60), text(7, "forever", 2, pinned = true).copy(lasts = ClipboardHistory.FOREVER, inBackup = true)
        )
        val decoded = ClipboardHistory.encode(entries).split(ENTRY_SEP)
            .map { ClipboardHistory.decodeEntry(it) { true } }
        assertEquals(entries, decoded)
    }

    @Test
    fun decodeDropsMalformedChunksAndMissingImages() {
        assertNull(ClipboardHistory.decodeEntry("1${SEP}0") { true })
        assertNull(ClipboardHistory.decodeEntry(ClipboardHistory.encode(listOf(text(1, "x", 0))).replaceFirst("1", "x")) { true })
        assertNull(ClipboardHistory.decodeEntry(ClipboardHistory.encode(listOf(image(2, "f", 0)))) { false })
    }

    @Test
    fun whatIsPinnedFromTheBarCanBePutBackAsItWas() {
        val context = FakeContext(File("build/tmp/clips"))
        fun clip(text: String) = ClipboardHistory.textClip(context, text)
        ClipboardHistory.recordText(context, "call 333 1234567")
        val undoWhole = ClipboardHistory.keep(context, "call 333 1234567", folder = 2)!!
        assertEquals(2, clip("call 333 1234567")!!.folder)
        val undoPart = ClipboardHistory.keep(context, "333 1234567")!!
        assertTrue(clip("333 1234567")!!.pinned)
        undoPart()
        assertNull("it was no clip before", clip("333 1234567"))
        assertEquals("nor one to bring back", 0, ClipboardHistory.restorable)
        undoWhole()
        assertEquals(false to ClipFolders.NONE, clip("call 333 1234567")!!.let { it.pinned to it.folder })
        assertNull(ClipboardHistory.keep(context, " "))
    }

    @Test
    fun aNameStaysWithItsClip() {
        val picture = Entry(1, "", "clip_1.png", "ab12", pinned = true, createdAtMs = 5, code = "https://example.com", name = "Map | home")
        val encoded = ClipboardHistory.encode(listOf(picture))
        assertEquals(picture, ClipboardHistory.decodeEntry(encoded) { true })

        val context = FakeContext(File("build/tmp/clips"))
        ClipboardHistory.keep(context, "Via Roma 12")
        val id = ClipboardHistory.entries(context).single().id
        ClipboardHistory.rename(context, id, "  Home\n ")
        assertEquals("Home", ClipboardHistory.entries(context).single().name)
        ClipboardHistory.recordText(context, "Via Roma 12", System.currentTimeMillis() + minute)
        assertEquals("copied again", "Home", ClipboardHistory.entries(context).single().name)
        ClipboardHistory.rename(context, ClipboardHistory.entries(context).single().id, " ")
        assertNull(ClipboardHistory.entries(context).single().name)
    }

    @Test
    fun aCorrectedPinKeepsAllButItsText() {
        val start = System.currentTimeMillis() - 5_000
        for ((i, text) in listOf("Via Roma 12", "two", "Via Roma 14").withIndex()) ClipboardHistory.recordText(context, text, start + i)
        val folder = ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "Home", 7)).id
        val id = ClipboardHistory.textClip(context, "Via Roma 12")!!.id
        assertFalse("not pinned", ClipboardHistory.correct(context, id, "x"))
        ClipboardHistory.move(context, id, folder)
        ClipboardHistory.rename(context, id, "Address")
        ClipboardHistory.keepFor(context, id, ClipboardHistory.FOREVER)
        ClipboardHistory.chooseForBackup(context, setOf(id))
        ClipboardHistory.keep(context, "two")
        val before = saved().first { it.id == id }
        assertFalse(ClipboardHistory.correct(context, id, "  "))
        assertTrue(ClipboardHistory.correct(context, id, "Via Roma 14"))
        assertEquals("in its place, and the only one to say so", listOf("two", "Via Roma 14"), texts())
        assertEquals(before.copy(text = "Via Roma 14"), saved()[1])
        ClipboardHistory.recordText(context, "Via Roma 12", start)
        assertEquals("what the system clipboard still has does not come back", listOf("two", "Via Roma 14"), texts())
        ClipboardHistory.recordText(context, "Via Roma 12", System.currentTimeMillis() + 5)
        assertEquals("unless copied again", listOf("two", "Via Roma 14", "Via Roma 12"), texts())
    }

    @Test
    fun whatGoesInBackupsIsRememberedWhileItIsPinned() {
        val chosen = Entry(1, "text", pinned = true, createdAtMs = 5, inBackup = true)
        assertEquals(chosen, ClipboardHistory.decodeEntry(ClipboardHistory.encode(listOf(chosen))) { true })

        val context = FakeContext(File("build/tmp/clips"))
        ClipboardHistory.keep(context, "code")
        ClipboardHistory.chooseForBackup(context, setOf(ClipboardHistory.entries(context).single().id))
        ClipboardHistory.recordText(context, "code", System.currentTimeMillis() + minute)
        assertTrue("copied again", ClipboardHistory.entries(context).single().inBackup)
        ClipboardHistory.togglePin(context, ClipboardHistory.entries(context).single().id)
        ClipboardHistory.togglePin(context, ClipboardHistory.entries(context).single().id)
        assertFalse("pinned anew", ClipboardHistory.entries(context).single().inBackup)
    }

    @Test
    fun clipsMovedTogetherKeepTheOrderTheyWerePickedIn() {
        val context = FakeContext(File("build/tmp/clips"))
        for (text in listOf("a", "b", "c")) ClipboardHistory.recordText(context, text)
        fun id(text: String) = ClipboardHistory.textClip(context, text)!!.id
        ClipboardHistory.moveAll(context, listOf(id("b"), id("a")), folder = 3)
        assertEquals(listOf("b" to 3, "a" to 3, "c" to 0), ClipboardHistory.entries(context).map { it.text to it.folder })
    }

    @Test
    fun foldersKeepTheOrderTheyAreDraggedInAndTheFirstCanOpenTheClipboard() {
        val context = FakeContext(File("build/tmp/clips"))
        val (work, home, notes) = listOf("work", "home", "notes").map { ClipFolders.save(context, ClipFolder(ClipFolders.NONE, it, 0)).id }
        ClipFolders.arrange(context, listOf(notes, work))
        assertEquals("one it is not told of comes last", listOf(notes, work, home), ClipFolders.all(context).map { it.id })
        assertEquals(ClipFolders.NONE, ClipFolders.first(context))
        ClipboardSettings.CLIP_OPENS.set(context, ClipboardSettings.OPENS_FIRST_FOLDER)
        assertEquals(notes, ClipFolders.first(context))
        ClipboardSettings.CLIP_OPENS.set(context, ClipboardSettings.OPENS_LAST)
        ClipFolders.onOpened(context, home)
        assertEquals(home, ClipFolders.first(context))
        ClipFolders.delete(context, home)
        assertEquals(ClipFolders.NONE, ClipFolders.first(context))
    }

    @Test
    fun pinnedClipsStayWhereTheUserPutsThem() {
        val context = FakeContext(File("build/tmp/clips"))
        fun texts() = ClipboardHistory.entries(context).map { it.text }
        fun ids(vararg texts: String) = texts.map { ClipboardHistory.textClip(context, it)!!.id }
        val longAgo = System.currentTimeMillis() - minute
        for (text in listOf("c", "b", "a")) ClipboardHistory.keep(context, text)
        ClipboardHistory.recordText(context, "copied", longAgo)
        assertEquals(listOf("a", "b", "c", "copied"), texts())
        ClipboardHistory.arrange(context, ids("c", "a", "b"))
        assertEquals(listOf("c", "a", "b", "copied"), texts())
        ClipboardHistory.recordText(context, "b", System.currentTimeMillis() + minute)
        assertEquals("copied again", listOf("c", "a", "b", "copied"), texts())
        ClipboardHistory.arrange(context, ids("b", "c") + 12345L)
        assertEquals("one is gone, one is new", listOf("b", "a", "c", "copied"), texts())
    }

    @Test
    fun pinsKeptForeverNeitherExpireNorCountUntilTheyNoLongerAre() {
        val entries = listOf(text(1, "old", 5000, pinned = true), text(2, "older", 9000, pinned = true), text(3, "copied", 5000))
        val kept = ClipboardHistory.normalize(entries, now, 10 * minute, 120 * minute, maxItems = 1, pinnedForever = true)
        assertEquals(listOf(1L, 2L), kept.map { it.id })

        val context = FakeContext(File("build/tmp/clips"))
        ClipboardSettings.CLIP_PINNED_FOREVER.set(context, true)
        val old = Entry(1, "old", pinned = true, createdAtMs = System.currentTimeMillis() - 5000 * minute)
        KiboPrefs.prefs(context).edit().putString("clipboard_history_v4", ClipboardHistory.encode(listOf(old))).apply()
        assertNull(ClipboardHistory.expiresAt(context, ClipboardHistory.entries(context).single()))
        ClipboardHistory.keepPinnedForever(context, false)
        assertTrue("it has all its time again", ClipboardHistory.expiresAt(context, ClipboardHistory.entries(context).single())!! > System.currentTimeMillis())
    }

    @Test
    fun aDurationOfItsOwnWinsOverFolderSettingsAndLimit() {
        fun lasting(id: Long, minutes: Int, ageMin: Long, folder: Int = 0) = text(id, "clip $id", ageMin, pinned = true).copy(lasts = minutes, folder = folder)
        val entries = listOf(
            lasting(1, ClipboardHistory.FOREVER, 100_000), lasting(2, 24 * 60, 1439), lasting(3, 24 * 60, 1440),
            lasting(4, 60, 60, folder = 1), lasting(5, 60, 59, folder = 1), lasting(6, ClipboardHistory.LIKE_OTHERS, 100_000, folder = 1),
            text(7, "like the others", 1, pinned = true), text(8, "past the limit", 1, pinned = true)
        )
        assertEquals(listOf(1L, 2L, 5L, 6L, 7L), normalize(entries, maxItems = 1, forever = setOf(1)).map { it.id })
        assertEquals(
            "what is pinned stays, but for how long it was told",
            listOf(1L, 2L, 5L, 6L, 7L, 8L),
            ClipboardHistory.normalize(entries, now, 10 * minute, 120 * minute, maxItems = 1, pinnedForever = true).map { it.id }
        )
    }

    @Test
    fun aDurationStaysWithItsClipWhileItIsPinned() {
        fun clip() = ClipboardHistory.textClip(context, "one")!!
        fun hoursLeft() = ClipboardHistory.expiresAt(context, clip())?.let { (it - System.currentTimeMillis() + 60_000) / 3_600_000 }
        ClipboardHistory.recordText(context, "one", System.currentTimeMillis() - 5_000)
        ClipboardHistory.keepFor(context, clip().id, ClipboardHistory.FOREVER)
        assertEquals("only what is pinned has one", ClipboardHistory.LIKE_OTHERS, clip().lasts)
        ClipboardHistory.keep(context, "two")
        ClipboardHistory.keep(context, "one")
        ClipboardHistory.keep(context, "three")
        ClipboardHistory.keepFor(context, clip().id, ClipboardHistory.FOREVER)
        assertEquals("it stays where it was", listOf("three", "one", "two"), texts())
        assertNull(hoursLeft())
        assertTrue(ClipboardHistory.isForever(context, clip()))
        ClipboardHistory.keepFor(context, clip().id, 24 * 60)
        ClipboardHistory.recordText(context, "one", System.currentTimeMillis() + 5)
        ClipboardHistory.keepPinnedForever(context, true)
        assertEquals(24L, hoursLeft())
        val until = ClipboardHistory.expiresAt(context, clip())
        ClipboardHistory.keepPinnedForever(context, false)
        assertEquals("its own time goes on", until, ClipboardHistory.expiresAt(context, clip()))
        ClipboardHistory.togglePin(context, clip().id)
        ClipboardHistory.togglePin(context, clip().id)
        assertEquals(2L, hoursLeft())
    }

    @Test
    fun expiredEntriesGoEachByItsOwnTimer() {
        val kept = normalize(listOf(text(1, "fresh", 9), text(2, "stale", 10), text(3, "pinned", 90, pinned = true)))
        assertEquals(listOf(3L, 1L), kept.map { it.id })
    }

    @Test
    fun aPinnedDuplicateWinsInTheFirstCopysPlace() {
        val kept = normalize(listOf(text(1, "same", 1), text(2, "other", 1), text(3, "same", 2, pinned = true)))
        assertEquals(listOf(3L, 2L), kept.map { it.id })
    }

    @Test
    fun imagesDeduplicateByFingerprint() {
        val kept = normalize(listOf(image(1, "abc", 1), image(2, "abc", 2), image(3, "def", 3)))
        assertEquals(listOf(1L, 3L), kept.map { it.id })
    }

    @Test
    fun pinnedEntriesComeFirstAndCountTowardTheLimit() {
        val kept = normalize(
            listOf(text(1, "a", 1), text(2, "b", 1, pinned = true), text(3, "c", 1), text(4, "d", 1, pinned = true)),
            maxItems = 3
        )
        assertEquals(listOf(2L, 4L, 1L), kept.map { it.id })
    }

    @Test
    fun theLastCopyIsKeptEvenWhenPinnedClipsFillTheHistory() {
        val kept = normalize(
            listOf(text(1, "new", 0), text(2, "old", 1), text(3, "a", 1, pinned = true), text(4, "b", 1, pinned = true)),
            maxItems = 2
        )
        assertEquals(listOf(3L, 4L, 1L), kept.map { it.id })
    }

    @Test
    fun aFolderKeptForeverIsPastTimersAndLimits() {
        val old = (1L..5L).map { text(it, "kept $it", ageMin = 100_000, pinned = true).copy(folder = 1) }
        val entries = old + text(6, "elsewhere", 121, pinned = true).copy(folder = 2) + text(7, "pinned", 1, pinned = true) + text(8, "new", 0) + text(9, "older", 1)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 7L, 8L), normalize(entries, maxItems = 2, forever = setOf(1)).map { it.id })
        assertEquals(listOf(7L, 8L), normalize(entries, maxItems = 2).map { it.id })
    }

    @Test
    fun aPictureLeftHalfwayIsPastThemToo() {
        val entries = listOf(text(1, "new", 0), image(2, "a", 1), image(3, "b", 500), image(4, "c", 500).copy(pinned = true))
        fun kept(unfinished: Set<String>) =
            ClipboardHistory.normalize(entries, now, 10 * minute, 120 * minute, maxItems = 1, unfinished = unfinished).map { it.id }
        assertEquals(listOf(1L), kept(emptySet()))
        assertEquals(listOf(4L, 1L, 3L), kept(setOf("clip_3.png", "clip_4.png")))
    }

    private val context = FakeContext(File("build/tmp/clips"))

    private fun saved() = ClipboardHistory.entries(context)

    @Test
    fun aClipCopiedAgainStaysInItsFolder() {
        val folder = ClipFolders.save(context, ClipFolder(ClipFolders.NONE, " Bank\u001F ", 7, keepsForever = true))
        assertEquals(ClipFolder(1, "Bank", 7, keepsForever = true), ClipFolders.find(context, folder.id))
        val copied = System.currentTimeMillis() - 5_000
        ClipboardHistory.recordText(context, "IT60X", copied)
        ClipboardHistory.move(context, saved().single().id, folder.id)
        assertNull(ClipboardHistory.expiresAt(context, saved().single()))
        assertNull(ClipboardHistory.expiryAt(context, saved()))
        ClipboardHistory.recordText(context, "IT60X", System.currentTimeMillis() + 1)
        assertEquals(folder.id, saved().single().folder)
        ClipboardHistory.clearUnpinned(context)
        assertEquals("IT60X", saved().single().text)
    }

    private fun texts() = saved().map { it.text }

    @Test
    fun whatIsDeletedComesBackInItsPlace() {
        val start = System.currentTimeMillis() - 5_000
        for ((i, text) in listOf("d", "c", "b", "a").withIndex()) ClipboardHistory.recordText(context, text, start + i)
        ClipboardHistory.togglePin(context, saved().first { it.text == "c" }.id)
        assertEquals(listOf("c", "a", "b", "d"), texts())
        ClipboardHistory.delete(context, saved()[1].id)
        ClipboardHistory.clearUnpinned(context)
        assertEquals(listOf("c"), texts())
        assertEquals(3, ClipboardHistory.restorable)
        ClipboardHistory.restoreDeleted(context)
        assertEquals(listOf("c", "a", "b", "d"), texts())
        assertEquals(0, ClipboardHistory.restorable)
    }

    @Test
    fun theTextsPinnedAreThoseOfNow() {
        ClipboardHistory.recordText(context, "Via Roma 12")
        assertEquals(emptyList<String>(), ClipboardHistory.pinnedClips(context).map { it.text })
        ClipboardHistory.togglePin(context, saved().single().id)
        ClipboardHistory.recordText(context, "other")
        assertEquals(listOf("Via Roma 12"), ClipboardHistory.pinnedClips(context).map { it.text })
        val old = Entry(1, "gone", pinned = true, createdAtMs = 1_000)
        KiboPrefs.prefs(context).edit().putString("clipboard_history_v4", ClipboardHistory.encode(listOf(old))).apply()
        assertEquals("its time is up", emptyList<String>(), ClipboardHistory.pinnedClips(context).map { it.text })
    }

    @Test
    fun whatIsForgottenOrCopiedAgainDoesNotComeBack() {
        ClipboardHistory.recordText(context, "old")
        ClipboardHistory.delete(context, saved().single().id)
        ClipboardHistory.forgetDeleted(context)
        ClipboardHistory.restoreDeleted(context)
        assertEquals(emptyList<String>(), texts())
        ClipboardHistory.recordText(context, "new", System.currentTimeMillis() - 5)
        ClipboardHistory.delete(context, saved().single().id)
        ClipboardHistory.recordText(context, "new", System.currentTimeMillis() + 5)
        ClipboardHistory.restoreDeleted(context)
        assertEquals(listOf("new"), texts())
        ClipboardSettings.CLIP_UNDO_SECONDS.set(context, 0)
        ClipboardHistory.delete(context, saved().single().id)
        assertEquals(0, ClipboardHistory.restorable)
    }

    @Test
    fun whatAFolderKeptGetsItsTimeAnewOnceItNoLongerDoes() {
        val folder = ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "Bank", 7, keepsForever = true))
        val old = Entry(1, "IT60X", pinned = true, createdAtMs = 1_000, folder = folder.id)
        KiboPrefs.prefs(context).edit().putString("clipboard_history_v4", ClipboardHistory.encode(listOf(old))).apply()
        assertEquals(listOf(old), saved())
        ClipFolders.save(context, folder.copy(keepsForever = false))
        assertEquals(folder.id, saved().single().folder)
        ClipFolders.delete(context, folder.id)
        assertEquals(ClipFolders.NONE, saved().single().folder)
        assertTrue(saved().single().pinned)
        assertEquals(emptyList<ClipFolder>(), ClipFolders.all(context))
    }
}
