package com.iannox.kibo.settings

import com.iannox.kibo.FakeContext
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.settings.AutoBackup.Result
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.words.PersonalWords
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutoBackupTest {

    @get:Rule
    val files = TemporaryFolder()

    private lateinit var context: FakeContext
    private val folder = FakeFolder()
    private val day = 24 * 60 * 60_000L
    private var now = 1_000 * day

    private class FakeFolder : BackupFolder {
        val files = linkedMapOf("mine.json" to "not Kibo's")
        var isThere = true
        var tooLarge: BackupKind? = null

        override fun write(name: String, type: String, content: (OutputStream) -> Unit): String? {
            if (!isThere) return null
            if (tooLarge?.madeAt(name) != null) throw OutOfMemoryError()
            files[name] = ByteArrayOutputStream().also(content).toString()
            return name
        }
        override fun has(copy: String) = isThere && copy in files
        override fun delete(copy: String) {
            files.remove(copy)
        }
    }

    @Before
    fun setUp() {
        context = FakeContext(files.newFolder())
        LearnedVocabulary.forgetAll(context)
        BackupSettings.AUTO_BACKUP_COPIES.set(context, 3)
    }

    private fun save(): Result {
        now += day
        return AutoBackup.save(context, folder, now)
    }

    private fun change(gap: Int) = KeyboardSettings.KEY_GAP_DP.set(context, gap)

    @Test
    fun onlyTheLastCopiesStayAndNoOtherFileIsTouched() {
        for (gap in 1..5) {
            change(gap)
            assertEquals(Result.SAVED, save())
        }
        assertEquals(4, folder.files.size)
        assertEquals("not Kibo's", folder.files["mine.json"])
        assertEquals(listOf(3, 4, 5), folder.files.values.drop(1).map { SettingsBackup.parseSettings(it)!!["key_gap_dp"] })
        BackupSettings.AUTO_BACKUP_COPIES.set(context, 1)
        assertEquals(Result.SAVED, save())
        assertEquals(2, folder.files.size)
    }

    @Test
    fun withNothingNewNoCopyPushesOutAnother() {
        assertEquals(Result.SAVED, save())
        assertEquals(Result.NOTHING_NEW, save())
        assertEquals(now, AutoBackup.doneAt(context))
        assertEquals(2, folder.files.size)
        folder.files.keys.removeAll { it != "mine.json" }
        assertEquals("the user deleted it", Result.SAVED, save())
    }

    @Test
    fun whatIsTooLargeIsToldAndLeavesTheRest() {
        BackupSettings.AUTO_BACKUP_STICKERS.set(context, true)
        File(Stickers.folder(context), "1.webp").writeText("sticker")
        folder.tooLarge = BackupKind.SETTINGS
        assertEquals(Result.NOT_MADE, save())
        assertTrue(AutoBackup.wasNotMade(context))
        assertFalse("the folder is fine", AutoBackup.hasFailed(context))
        assertNull(AutoBackup.doneAt(context))
        assertEquals("the stickers are there", 1, folder.files.keys.count { BackupKind.STICKERS.madeAt(it) != null })
        folder.tooLarge = null
        assertEquals(Result.SAVED, save())
        assertFalse(AutoBackup.wasNotMade(context))
    }

    @Test
    fun aFolderThatIsGoneIsToldAndTriedAgain() {
        assertNull(AutoBackup.doneAt(context))
        assertTrue(AutoBackup.isDue(context, now))
        folder.isThere = false
        assertEquals(Result.NO_FOLDER, save())
        assertEquals(Result.NO_FOLDER, AutoBackup.save(context, null, now))
        assertTrue(AutoBackup.hasFailed(context))
        assertFalse("not at each closing of the keyboard", AutoBackup.isDue(context, now + 60_000))
        assertTrue(AutoBackup.isDue(context, now + 61 * 60_000))
        folder.isThere = true
        save()
        assertFalse(AutoBackup.hasFailed(context))
        assertFalse(AutoBackup.isDue(context, now + 7 * day - 1))
        assertTrue(AutoBackup.isDue(context, now + 7 * day))
        assertTrue("the clock was put back", AutoBackup.isDue(context, now - 30 * day))
    }

    @Test
    fun aLockedCopyOpensWithThePasswordAndNoneIsMadeWithoutOne() {
        BackupSettings.BACKUP_LOCKED.set(context, true)
        assertEquals(Result.NO_PASSWORD, save())
        assertEquals(1, folder.files.size)
        AutoBackup.setKey(context, BackupLock.Key.of("long enough"))
        change(7)
        assertEquals(Result.SAVED, save())
        assertEquals(Result.NOTHING_NEW, save())
        val copy = folder.files.values.last()
        assertEquals("nobody has to write it here", BackupLock.of(copy)!!.open("long enough"), AutoBackup.open(context, BackupLock.of(copy)!!))
        assertNull(SettingsBackup.parseSettings(copy))
        assertEquals(7, SettingsBackup.parseSettings(BackupLock.of(copy)!!.open("long enough")!!)!!["key_gap_dp"])
        AutoBackup.setKey(context, BackupLock.Key.of("another one"))
        assertEquals("the old password would open the last copy", Result.SAVED, save())
        assertNull("one of before", AutoBackup.open(context, BackupLock.of(copy)!!))
    }

    private fun sticker(name: String, content: String) = File(Stickers.folder(context), name).writeText(content)

    private fun stickerCopies() = folder.files.filterKeys { it.startsWith("kibo_stickers_") }.values

    @Test
    fun stickersHaveCopiesOfTheirOwn() {
        sticker("a.webp", "first")
        save()
        assertEquals("not asked for", 0, stickerCopies().size)
        BackupSettings.AUTO_BACKUP_STICKERS.set(context, true)
        for (name in listOf("b.webp", "c.webp", "d.webp")) {
            sticker(name, name)
            assertEquals(Result.SAVED, save())
        }
        assertEquals(2, stickerCopies().size)
        assertTrue("d.webp" in stickerCopies().last())
        assertFalse("d.webp" in stickerCopies().first())
        assertEquals("not Kibo's", folder.files["mine.json"])
    }

    @Test
    fun stickersOfAFolderCanBeLeftOut() {
        BackupSettings.AUTO_BACKUP_STICKERS.set(context, true)
        sticker("a.webp", "first")
        sticker("b.webp", "second")
        val cat = StickerFolders.add(context, "🐱").id
        StickerFolders.move(context, listOf("a.webp"), cat)
        StickerFolders.leaveOutOf(context, StickerFolders.Backup.AUTOMATIC, setOf(cat))
        save()
        assertFalse("a.webp" in stickerCopies().last())
        assertTrue("b.webp" in stickerCopies().last())
        sticker("c.webp", "third")
        StickerFolders.move(context, listOf("c.webp"), cat)
        assertEquals("nothing of what goes in it", Result.NOTHING_NEW, save())
        assertEquals("a choice of its own", emptySet<Int>(), StickerFolders.leftOutOf(context, StickerFolders.Backup.SETTINGS))
    }

    @Test
    fun aStickerThatWasOnlyUsedIsNothingNew() {
        BackupSettings.AUTO_BACKUP_STICKERS.set(context, true)
        sticker("a.webp", "first")
        save()
        File(Stickers.folder(context), "a.webp").setLastModified(1_000_000)
        StickerFolders.recordUse(context, "a.webp")
        assertEquals(Result.NOTHING_NEW, save())
        StickerFolders.move(context, listOf("a.webp"), StickerFolders.add(context, "🐱").id)
        assertEquals("moved to a folder", Result.SAVED, save())
        File(Stickers.folder(context), "a.webp").delete()
        save()
        assertTrue("the last one is not replaced by one with none", "a.webp" in stickerCopies().last())
    }

    @Test
    fun aCopyIsKnownByItsName() {
        val time = LocalDateTime.of(2026, 12, 29, 20, 50)
        for (kind in BackupKind.entries) {
            assertEquals(time, kind.madeAt(kind.nameAt(time)))
            assertEquals(1, BackupKind.entries.count { it.madeAt(kind.nameAt(time)) != null })
        }
        assertEquals("a second of the same minute", time, BackupKind.SETTINGS.madeAt("kibo_backup_2026-12-29_20-50 (1).json"))
        for (other in listOf("kibo_settings.json", "kibo_backup_.json", "kibo_backup_2026-99-99_20-50.json", "kibo_backup_2026-12-29_20-50.txt")) {
            assertNull(other, BackupKind.SETTINGS.madeAt(other))
        }
    }

    @Test
    fun itCarriesWhatTheUserChose() {
        ClipboardHistory.keep(context, "the password")
        ClipboardHistory.chooseForBackup(context, setOf(ClipboardHistory.textClip(context, "the password")!!.id))
        save()
        assertFalse("the password" in folder.files.values.last())
        AutoBackup.setChoices(context, setOf(Part.CLIPS))
        assertEquals(setOf(Part.CLIPS), AutoBackup.choices(context))
        assertEquals(Result.SAVED, save())
        assertTrue("the password" in folder.files.values.last())
        for (own in listOf("auto_backup_", "personalWords")) assertFalse(own, own in folder.files.values.last().replace("auto_backup_copies", ""))
    }

    @Test
    fun whatIsLeftOutStaysOutOfEveryCopy() {
        BackupSettings.AUTO_BACKUP_STICKERS.set(context, true)
        for (word in listOf("Pippo", "Pluto")) PersonalWords.addOrUpdate(context, word)
        KeyboardSettings.KEY_GAP_DP.set(context, 1)
        sticker("a.webp", "first")
        sticker("b.webp", "second")
        AutoBackup.leaveOut(context, mapOf(
            Part.PERSONAL_WORDS to setOf(PersonalWords.idOf(PersonalWords.list(context).first { it.word == "Pippo" })), Part.SETTINGS to setOf(KeyboardSettings.KEY_GAP_DP.key),
            Part.STICKERS to setOf("a.webp"), Part.FONTS to emptySet()
        ))
        assertEquals("nothing is left out of the fonts", setOf(Part.PERSONAL_WORDS, Part.SETTINGS, Part.STICKERS), AutoBackup.leftOut(context).keys)
        save()
        val backup = folder.files.entries.last { BackupKind.SETTINGS.madeAt(it.key) != null }.value
        assertTrue("Pluto" in backup)
        assertFalse("Pippo" in backup)
        assertEquals("told to be left as it is", KeyboardSettings.KEY_GAP_DP.key, JSONObject(backup).getJSONArray("leftOut").join("").trim('"'))
        PersonalWords.addOrUpdate(context, "Pippo", setOf("IT"), "pp")
        save()
        assertFalse("changed, and still left out", "Pippo" in folder.files.entries.last { BackupKind.SETTINGS.madeAt(it.key) != null }.value)
        assertTrue("b.webp" in stickerCopies().last())
        assertFalse("a.webp" in stickerCopies().last())
        val copies = stickerCopies().size
        sticker("a.webp", "changed")
        save()
        assertEquals("nothing of what goes in it", copies, stickerCopies().size)
    }

    /** Written by a Kibo that had no pictures to choose. */
    @Test
    fun aPartThatCameLaterIsAsForWhoNeverChose() {
        assertEquals(setOf(Part.DICTIONARIES, Part.PICTURES, Part.FONTS), backupChoicesFrom("0100"))
        assertEquals(DEFAULT_BACKUP_CHOICES, backupChoicesFrom(""))
        assertEquals(setOf(Part.CLIPS), backupChoicesFrom(storedBackupChoices(setOf(Part.CLIPS))))
    }
}
