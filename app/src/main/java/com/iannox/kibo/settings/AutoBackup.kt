package com.iannox.kibo.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import android.provider.DocumentsContract
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.ui.offMainThread
import com.iannox.kibo.ui.orNull
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Backups Kibo makes by itself in a folder of the user's, as the keyboard closes and one is due: with no timer
 * of Android's, a phone left alone makes none, but nothing changes on it either.
 */
internal object AutoBackup {
    /** Where the copies go. Each is known by what [write] gave it: files Kibo did not make are not its to delete. */
    interface Folder {
        /** Null if it could not. */
        fun write(name: String, text: String): String?
        fun has(copy: String): Boolean
        fun delete(copy: String)
    }

    enum class Result { SAVED, NOTHING_NEW, NO_FOLDER, NO_PASSWORD }

    private const val KEY_FOLDER = "auto_backup_folder"
    private const val KEY_CHOICES = "auto_backup_choices"
    private const val KEY_LOCK = "auto_backup_key"
    private const val KEY_COPIES = "auto_backup_made"
    private const val KEY_PRINT = "auto_backup_print"
    private const val KEY_DONE_AT = "auto_backup_done_at"
    private const val KEY_TRIED_AT = "auto_backup_tried_at"
    private const val KEY_FAILED = "auto_backup_failed"

    private const val DAY_MS = 24 * 60 * 60_000L
    private const val RETRY_MS = 60 * 60_000L
    private val NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("'kibo_backup_'yyyy-MM-dd_HH-mm'.json'")
    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private val running = AtomicBoolean()

    /** What goes in them, as [DEFAULT_BACKUP_CHOICES]. */
    fun choices(context: Context): BooleanArray {
        val stored = KiboPrefs.prefs(context).getString(KEY_CHOICES, null) ?: return DEFAULT_BACKUP_CHOICES
        return DEFAULT_BACKUP_CHOICES.also { for (i in it.indices) it[i] = stored.getOrNull(i) == '1' }
    }

    fun setChoices(context: Context, choices: BooleanArray) =
        KiboPrefs.prefs(context).edit().putString(KEY_CHOICES, choices.joinToString("") { if (it) "1" else "0" }).apply()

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
            KiboPrefs.prefs(context).edit().putString(KEY_FOLDER, folder.toString()).remove(KEY_COPIES).apply()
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
        offMainThread({ save(context, folder(context)?.let { DocumentFolder(context, it) }, System.currentTimeMillis()) }) {
            running.set(false)
            done(it ?: Result.NO_FOLDER)
        }
    }

    internal fun isDue(context: Context, now: Long): Boolean {
        val prefs = KiboPrefs.prefs(context)
        // A clock put back would hold them off for as long.
        fun passed(key: String, ms: Long) = now - prefs.getLong(key, 0L) !in 0 until ms
        return passed(KEY_DONE_AT, BackupSettings.AUTO_BACKUP_DAYS.get(context) * DAY_MS) && passed(KEY_TRIED_AT, RETRY_MS)
    }

    internal fun save(context: Context, folder: Folder?, now: Long): Result {
        val prefs = KiboPrefs.prefs(context)
        prefs.edit().putLong(KEY_TRIED_AT, now).apply()
        val result = orNull { make(context, folder, now) } ?: Result.NO_FOLDER
        val isDone = result == Result.SAVED || result == Result.NOTHING_NEW
        prefs.edit().putBoolean(KEY_FAILED, result == Result.NO_FOLDER).apply { if (isDone) putLong(KEY_DONE_AT, now) }.apply()
        return result
    }

    private fun make(context: Context, folder: Folder?, now: Long): Result {
        if (needsPassword(context)) return Result.NO_PASSWORD
        folder ?: return Result.NO_FOLDER
        val prefs = KiboPrefs.prefs(context)
        val key = key(context)
        val (withWords, withDictionaries, withLearned, withClips) = choices(context).toList()
        val backup = SettingsBackup.export(context, withWords, withDictionaries, withLearned, withClips)
        val print = printOf(backup + key?.stored())
        var copies = prefs.getString(KEY_COPIES, null).orEmpty().split(ENTRY_SEP).filter { it.isNotEmpty() }
        // The same again would only push out one that is different.
        val isNew = print != prefs.getString(KEY_PRINT, null) || copies.isEmpty() || !folder.has(copies.last())
        if (isNew) {
            val name = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(NAME)
            copies = copies + (folder.write(name, if (key == null) backup else BackupLock.lock(backup, key)) ?: return Result.NO_FOLDER)
        }
        val kept = copies.takeLast(BackupSettings.AUTO_BACKUP_COPIES.get(context))
        prefs.edit().putString(KEY_COPIES, kept.joinToString(ENTRY_SEP)).putString(KEY_PRINT, print).apply()
        (copies - kept.toSet()).forEach(folder::delete)
        return if (isNew) Result.SAVED else Result.NOTHING_NEW
    }

    private fun printOf(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private class DocumentFolder(context: Context, private val tree: Uri) : Folder {
        private val resolver = context.contentResolver

        override fun write(name: String, text: String): String? {
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val file = orNull { DocumentsContract.createDocument(resolver, folder, "application/json", name) } ?: return null
            val written = orNull { resolver.openOutputStream(file)?.use { it.write(text.toByteArray()) } }
            if (written == null) delete(file.toString())
            return file.toString().takeIf { written != null }
        }

        override fun has(copy: String) = orNull {
            resolver.query(Uri.parse(copy), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.count > 0 }
        } == true

        /** The user may have done so already. */
        override fun delete(copy: String) {
            orNull { DocumentsContract.deleteDocument(resolver, Uri.parse(copy)) }
        }
    }
}
