package com.iannox.kibo.settings

import com.iannox.kibo.FakeContext
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.settings.AutoBackup.Result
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

    private class FakeFolder : AutoBackup.Folder {
        val files = linkedMapOf("mine.json" to "not Kibo's")
        var isThere = true

        override fun write(name: String, text: String): String? {
            if (!isThere) return null
            files[name] = text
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
        assertNull(SettingsBackup.parseSettings(copy))
        assertEquals(7, SettingsBackup.parseSettings(BackupLock.of(copy)!!.open("long enough")!!)!!["key_gap_dp"])
        AutoBackup.setKey(context, BackupLock.Key.of("another one"))
        assertEquals("the old password would open the last copy", Result.SAVED, save())
    }

    @Test
    fun itCarriesWhatTheUserChose() {
        ClipboardHistory.keep(context, "the password")
        ClipboardHistory.chooseForBackup(context, setOf(ClipboardHistory.textClip(context, "the password")!!.id))
        save()
        assertFalse("the password" in folder.files.values.last())
        AutoBackup.setChoices(context, booleanArrayOf(false, false, false, true))
        assertEquals(listOf(false, false, false, true), AutoBackup.choices(context).toList())
        assertEquals(Result.SAVED, save())
        assertTrue("the password" in folder.files.values.last())
        for (own in listOf("auto_backup_", "personalWords")) assertFalse(own, own in folder.files.values.last().replace("auto_backup_copies", ""))
    }
}
