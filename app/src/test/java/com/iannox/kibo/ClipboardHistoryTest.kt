package com.iannox.kibo

import com.iannox.kibo.ClipboardHistory.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private fun normalize(entries: List<Entry>, maxItems: Int = 20) =
        ClipboardHistory.normalize(entries, now, unpinnedTtlMs = 10 * minute, pinnedTtlMs = 120 * minute, maxItems = maxItems)

    @Test
    fun encodeThenDecodeKeepsEveryField() {
        val entries = listOf(text(1, "hello\nworld", 2, pinned = true), image(2, "abc123", 3))
        val decoded = ClipboardHistory.encode(entries).split(KiboPrefs.ENTRY_SEP)
            .map { ClipboardHistory.decodeEntry(it) { true } }
        assertEquals(entries, decoded)
    }

    @Test
    fun decodeDropsMalformedChunksAndMissingImages() {
        assertNull(ClipboardHistory.decodeEntry("1${KiboPrefs.SEP}0") { true })
        assertNull(ClipboardHistory.decodeEntry(ClipboardHistory.encode(listOf(text(1, "x", 0))).replaceFirst("1", "x")) { true })
        assertNull(ClipboardHistory.decodeEntry(ClipboardHistory.encode(listOf(image(2, "f", 0)))) { false })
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
}
