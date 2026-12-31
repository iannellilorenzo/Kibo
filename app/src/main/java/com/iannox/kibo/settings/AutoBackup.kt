package com.iannox.kibo.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.stickers.StickerArchive
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.ui.offMainThread
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.words.PersonalWords
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * Backups Kibo makes by itself in a folder of the user's, as the keyboard closes and one is due: with no timer
 * of Android's, a phone left alone makes none, but nothing changes on it either.
 */
internal object AutoBackup {
    enum class Result { SAVED, NOTHING_NEW, NO_FOLDER, NO_PASSWORD, NOT_MADE }

    private const val KEY_FOLDER = "auto_backup_folder"
    private const val KEY_CHOICES = "auto_backup_choices"
    private const val KEY_LEFT_OUT = "auto_backup_left_out"
    private const val KEY_LOCK = "auto_backup_key"
    private const val KEY_COPIES = "auto_backup_made"
    private const val KEY_PRINT = "auto_backup_print"
    private const val KEY_STICKER_COPIES = "auto_backup_stickers_made"
    private const val KEY_STICKER_PRINT = "auto_backup_stickers_print"
    private const val KEY_DONE_AT = "auto_backup_done_at"
    private const val KEY_TRIED_AT = "auto_backup_tried_at"
    private const val KEY_FAILED = "auto_backup_failed"
    private const val KEY_NOT_MADE = "auto_backup_not_made"

    private const val DAY_MS = 24 * 60 * 60_000L
    private const val RETRY_MS = 60 * 60_000L
    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private val running = AtomicBoolean()

    /** What goes in them besides the settings. */
    fun choices(context: Context): Set<Part> = backupChoicesFrom(KiboPrefs.prefs(context).getString(KEY_CHOICES, null).orEmpty())

    fun setChoices(context: Context, choices: Set<Part>) =
        KiboPrefs.prefs(context).edit().putString(KEY_CHOICES, storedBackupChoices(choices)).apply()

    /** What stays out of each part, as [SettingsBackup.export] wants it; of the stickers, out of the copies of their own. */
    fun leftOut(context: Context): Map<Part, Set<String>> = orNull {
        val saved = JSONObject(KiboPrefs.prefs(context).getString(KEY_LEFT_OUT, null) ?: return emptyMap())
        Part.entries.filter { saved.has(it.name) }.associateWith { part ->
            val array = saved.getJSONArray(part.name)
            val ids = (0 until array.length()).mapTo(HashSet(), array::getString)
            if (part == Part.PERSONAL_WORDS) PersonalWords.list(context).filter { it.word in ids }.mapTo(HashSet(), PersonalWords::idOf) else ids
        }
    }.orEmpty()

    fun leaveOut(context: Context, leftOut: Map<Part, Set<String>>) {
        val saved = JSONObject()
        for ((part, ids) in leftOut) if (ids.isNotEmpty()) {
            // The word alone: with another shortcut or language it would be back in.
            saved.put(part.name, JSONArray(if (part == Part.PERSONAL_WORDS) ids.map { it.substringBefore(SEP) } else ids))
        }
        KiboPrefs.prefs(context).edit().putString(KEY_LEFT_OUT, saved.toString()).apply()
    }

    /** Null for none. On the phone it guards nothing that is not there to read anyway: it is for the files. */
    fun setKey(context: Context, key: BackupLock.Key?) = KiboPrefs.prefs(context).edit().putString(KEY_LOCK, key?.stored()).apply()

    fun folder(context: Context): Uri? = KiboPrefs.prefs(context).getString(KEY_FOLDER, null)?.let(Uri::parse)

    /** Starts making them in [folder], which the user has just picked. */
    fun start(context: Context, folder: Uri) {
        val before = folder(context)
        context.contentResolver.takePersistableUriPermission(folder, ACCESS)
        if (before != folder) {
            if (before != null) letGo(context, before)
            // Those made in the other one stay there.
            KiboPrefs.prefs(context).edit().putString(KEY_FOLDER, folder.toString()).remove(KEY_COPIES).remove(KEY_STICKER_COPIES).apply()
        }
        BackupSettings.AUTO_BACKUP.set(context, true)
    }

    /** What was made stays, and is still counted if the user picks the same folder again. */
    fun stop(context: Context) {
        BackupSettings.AUTO_BACKUP.set(context, false)
        setKey(context, null)
        folder(context)?.let { letGo(context, it) }
    }

    // Android throws for one it no longer grants.
    private fun letGo(context: Context, folder: Uri) = orNull { context.contentResolver.releasePersistableUriPermission(folder, ACCESS) }

    /** When the last one was made or found to be still good, or null for never. */
    fun doneAt(context: Context): Long? = KiboPrefs.prefs(context).getLong(KEY_DONE_AT, 0L).takeIf { it > 0 }

    /** Whether the last could not be written. */
    fun hasFailed(context: Context): Boolean = KiboPrefs.prefs(context).getBoolean(KEY_FAILED, false)

    /** Whether the last, or a part of it, was too much to make. */
    fun wasNotMade(context: Context): Boolean = KiboPrefs.prefs(context).getBoolean(KEY_NOT_MADE, false)

    private fun key(context: Context) = KiboPrefs.prefs(context).getString(KEY_LOCK, null)?.let(BackupLock.Key::from)

    /** An import may lock the backups with a password Kibo was never given: better none than one anybody can read. */
    fun needsPassword(context: Context): Boolean = BackupSettings.BACKUP_LOCKED.get(context) && key(context) == null

    fun runIfDue(context: Context) {
        if (!BackupSettings.AUTO_BACKUP.get(context) || !isDue(context, System.currentTimeMillis())) return
        // Before the first unlock no folder can be reached.
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        run(context.applicationContext) {}
    }

    /** [done] is told on the main thread; not at all while another is being made. */
    fun run(context: Context, done: (Result) -> Unit) {
        if (!running.compareAndSet(false, true)) return
        offMainThread({ save(context, documents(context), System.currentTimeMillis()) }) {
            running.set(false)
            done(it ?: Result.NOT_MADE)
        }
    }

    private fun documents(context: Context) = folder(context)?.let { DocumentFolder(context, it) }

    /** Those in the folder, the last ones first; null if it can not be read. Not for the main thread. */
    fun copies(context: Context): List<BackupCopy>? = documents(context)?.copies()

    /** What is in [locked] if it is one of those made here, whose password the user does not have to write. */
    fun open(context: Context, locked: BackupLock): String? = key(context)?.let(locked::open)

    /** Keeps the settings as they are before others take their place. Not for the main thread. */
    @Synchronized
    fun saveBeforeImport(context: Context) {
        if (!BackupSettings.AUTO_BACKUP.get(context) || needsPassword(context)) return
        orNull { documents(context)?.let { saveSettings(context, it, System.currentTimeMillis()) } }
    }

    internal fun isDue(context: Context, now: Long): Boolean {
        val prefs = KiboPrefs.prefs(context)
        // A clock put back would hold them off for as long.
        fun passed(key: String, ms: Long) = now - prefs.getLong(key, 0L) !in 0 until ms
        return passed(KEY_DONE_AT, BackupSettings.AUTO_BACKUP_DAYS.get(context) * DAY_MS) && passed(KEY_TRIED_AT, RETRY_MS)
    }

    @Synchronized
    internal fun save(context: Context, folder: BackupFolder?, now: Long): Result {
        val prefs = KiboPrefs.prefs(context)
        prefs.edit().putLong(KEY_TRIED_AT, now).apply()
        val result = orNull { make(context, folder, now) } ?: Result.NOT_MADE
        val isDone = result == Result.SAVED || result == Result.NOTHING_NEW
        prefs.edit().putBoolean(KEY_FAILED, result == Result.NO_FOLDER).putBoolean(KEY_NOT_MADE, result == Result.NOT_MADE)
            .apply { if (isDone) putLong(KEY_DONE_AT, now) }.apply()
        return result
    }

    private fun make(context: Context, folder: BackupFolder?, now: Long): Result {
        if (needsPassword(context)) return Result.NO_PASSWORD
        folder ?: return Result.NO_FOLDER
        // One too large for the memory does not keep the other from being made.
        val results = listOf(::saveSettings, ::saveStickers).map { save -> orNull { save(context, folder, now) } ?: Result.NOT_MADE }
        return listOf(Result.NO_FOLDER, Result.NOT_MADE, Result.SAVED).find { it in results } ?: Result.NOTHING_NEW
    }

    private fun saveSettings(context: Context, folder: BackupFolder, now: Long): Result {
        val key = key(context)
        val backup = SettingsBackup.export(context, choices(context), leftOut(context))
        return keep(context, folder, now, BackupKind.SETTINGS, BackupSettings.AUTO_BACKUP_COPIES.get(context), printOf(backup + key?.stored())) {
            if (key == null) it.write(backup.toByteArray()) else BackupLock.lock(backup, key).writeTo(it)
        }
    }

    private fun saveStickers(context: Context, folder: BackupFolder, now: Long): Result {
        if (!BackupSettings.AUTO_BACKUP_STICKERS.get(context)) return Result.NOTHING_NEW
        val without = StickerFolders.leftOutOf(context, StickerFolders.Backup.AUTOMATIC)
        val leftOut = leftOut(context)[Part.STICKERS].orEmpty()
        val withTemplates = StickersBackup.TEMPLATES_ID !in leftOut
        // Once all are gone, a copy with none would only push out those that had them.
        val state = StickerArchive.state(context, without, leftOut, withTemplates) ?: return Result.NOTHING_NEW
        return keep(context, folder, now, BackupKind.STICKERS, BackupSettings.AUTO_BACKUP_STICKER_COPIES.get(context), printOf(state)) {
            StickerArchive.writeAll(context, it, without, leftOut, withTemplates)
        }
    }

    /** Writes one more, unless its [print] is that of the last, and leaves the last [count]. */
    private fun keep(
        context: Context, folder: BackupFolder, now: Long, kind: BackupKind, count: Int, print: String, write: (OutputStream) -> Unit
    ): Result {
        val prefs = KiboPrefs.prefs(context)
        val (madeKey, printKey) = if (kind == BackupKind.SETTINGS) KEY_COPIES to KEY_PRINT else KEY_STICKER_COPIES to KEY_STICKER_PRINT
        var copies = prefs.getString(madeKey, null).orEmpty().split(ENTRY_SEP).filter { it.isNotEmpty() }
        // The same again would only push out one that is different.
        val isNew = print != prefs.getString(printKey, null) || copies.isEmpty() || !folder.has(copies.last())
        if (isNew) {
            val name = kind.nameAt(LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()))
            copies = copies + (folder.write(name, kind.type, write) ?: return Result.NO_FOLDER)
        }
        val kept = copies.takeLast(count)
        prefs.edit().putString(madeKey, kept.joinToString(ENTRY_SEP)).putString(printKey, print).apply()
        (copies - kept.toSet()).forEach(folder::delete)
        return if (isNew) Result.SAVED else Result.NOTHING_NEW
    }

    private fun printOf(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
