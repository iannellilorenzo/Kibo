package com.iannox.kibo

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.iannox.kibo.KiboPrefs.ENTRY_SEP
import com.iannox.kibo.KiboPrefs.SEP
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Copied texts and screenshots, kept in Kibo's settings file until their timer runs out. A deleted
 * entry stays blocked until the system clip changes, so a later sync cannot bring it back.
 */
object ClipboardHistory {
    private const val KEY_HISTORY = "clipboard_history_v4"
    private const val KEY_DELETED_KEYS = "clipboard_deleted_keys_v1"
    private const val KEY_LAST_DELETED_AT_MS = "clipboard_last_deleted_at_ms"
    private const val KEY_LAST_SEEN_MEDIA_ID = "clipboard_last_seen_media_id"
    private const val INCOMING_IMAGE = "clipboard_incoming.png"
    private const val MAX_IMAGE_PIXELS = 8_000_000L
    private const val FINGERPRINT_SIDE = 1080

    private const val MAX_TEXT_CHARS = 100_000

    enum class Picture { SAVED, KNOWN, UNREADABLE }

    data class Entry(
        val id: Long,
        val text: String,
        val imageFileName: String? = null,
        val imageFingerprint: String? = null,
        val pinned: Boolean,
        val createdAtMs: Long,
        /** The id of its [ClipFolder]. What is in one is pinned. */
        val folder: Int = ClipFolders.NONE,
        /** What the QR code in its picture says, if there is one. */
        val code: String? = null
    ) {
        val isImage: Boolean get() = !imageFileName.isNullOrEmpty()
        val dedupeKey: String get() = if (isImage) "IMG:${imageFingerprint ?: imageFileName}" else "TXT:$text"

        /** Whether [text] is what it holds, written or in a code. */
        fun says(text: String) = text == if (isImage) code else this.text
    }

    val screenshotReadPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasScreenshotReadPermission(context: Context): Boolean =
        context.checkSelfPermission(screenshotReadPermission) == PackageManager.PERMISSION_GRANTED

    private fun getDeletedKeys(sp: SharedPreferences): MutableSet<String> {
        val raw = sp.getString(KEY_DELETED_KEYS, null) ?: return LinkedHashSet()
        return raw.split(ENTRY_SEP).filterTo(LinkedHashSet()) { it.isNotEmpty() }
    }

    private fun markKeysAsDeleted(sp: SharedPreferences, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val existing = getDeletedKeys(sp)
        existing.removeAll(keys.toSet())
        existing.addAll(keys)
        val trimmed = existing.toList().takeLast(60)
        sp.edit()
            .putString(KEY_DELETED_KEYS, trimmed.joinToString(ENTRY_SEP))
            .putLong(KEY_LAST_DELETED_AT_MS, System.currentTimeMillis())
            .apply()
    }

    private fun unmarkKeyDeleted(sp: SharedPreferences, key: String) {
        val existing = getDeletedKeys(sp)
        if (existing.remove(key)) {
            sp.edit().putString(KEY_DELETED_KEYS, existing.joinToString(ENTRY_SEP)).apply()
        }
    }

    private fun isBlockedByDeletion(sp: SharedPreferences, key: String, sourceTimestampMs: Long): Boolean {
        val deletedKeys = getDeletedKeys(sp)
        if (key !in deletedKeys) return false
        val lastDeletedAt = sp.getLong(KEY_LAST_DELETED_AT_MS, 0L)
        // If the system clip timestamp is unknown (0) or older/equal to when the user deleted it, block resurrection
        return sourceTimestampMs <= 0L || sourceTimestampMs <= lastDeletedAt
    }

    @Synchronized
    fun entries(context: Context): MutableList<Entry> {
        val sp = KiboPrefs.prefs(context)
        if (sp.contains("clipboard_history_v2") || sp.contains("clipboard_history_v3")) {
            sp.edit()
                .remove("clipboard_history_v2")
                .remove("clipboard_history_v3")
                .apply()
        }

        val raw = sp.getString(KEY_HISTORY, null)
        if (raw.isNullOrEmpty()) {
            pruneOrphanPrivateCopies(context, emptyList())
            return mutableListOf()
        }

        val imagesDir = KiboClipboardProvider.getImagesDir(context)
        val chunks = raw.split(ENTRY_SEP)
        val decoded = chunks.mapNotNull { decodeEntry(it) { name -> File(imagesDir, name).exists() } }
        val normalized = normalize(context, decoded)
        if (decoded.size != chunks.size || normalized.size != decoded.size) {
            persist(context, sp, normalized)
        }
        return normalized
    }

    /** Null for a malformed chunk, or an image whose private copy is gone. */
    internal fun decodeEntry(chunk: String, imageExists: (String) -> Boolean): Entry? {
        val parts = chunk.split(SEP, limit = 6)
        if (parts.size != 6) return null
        val id = parts[0].toLongOrNull() ?: return null
        val createdAt = parts[2].toLongOrNull() ?: return null
        val pinned = parts[1] == "1"
        val meta = parts[4]
        val payload = parts[5]
        // The kind has the folder after it, if there is one.
        val folder = parts[3].drop(1).toIntOrNull() ?: ClipFolders.NONE
        if (payload.isEmpty()) return null
        return if (parts[3].startsWith("I")) {
            val name = payload.substringBefore(SEP)
            if (!imageExists(name)) return null
            Entry(id, "", name, meta.ifEmpty { name }, pinned, createdAt, folder, payload.substringAfter(SEP, "").ifEmpty { null })
        } else {
            Entry(id, payload, pinned = pinned, createdAtMs = createdAt, folder = folder)
        }
    }

    internal fun encode(entries: List<Entry>): String =
        entries.joinToString(ENTRY_SEP) { entry ->
            val kind = (if (entry.isImage) "I" else "T") + if (entry.folder == ClipFolders.NONE) "" else entry.folder
            val meta = if (entry.isImage) (entry.imageFingerprint ?: "") else ""
            val payload = if (entry.isImage) listOfNotNull(entry.imageFileName, entry.code).joinToString(SEP) else entry.text
            "${entry.id}$SEP${if (entry.pinned) "1" else "0"}$SEP${entry.createdAtMs}$SEP$kind$SEP$meta$SEP$payload"
        }

    private fun normalize(context: Context, entries: List<Entry>): MutableList<Entry> = normalize(
        entries,
        System.currentTimeMillis(),
        unpinnedTtlMs = ttlMs(context, pinned = false),
        pinnedTtlMs = ttlMs(context, pinned = true),
        maxItems = KiboPrefs.CLIPBOARD_MAX_ITEMS.get(context),
        forever = ClipFolders.forever(context)
    )

    /**
     * Drops expired entries and duplicates, where a pinned copy wins over an unpinned one, then
     * keeps pinned entries first, each group in its stored order, up to [maxItems]. The last copy
     * stays even past that: with the history full of pins, copying would seem not to work. What is
     * in the folders kept [forever] neither expires nor counts.
     */
    internal fun normalize(
        entries: List<Entry>,
        now: Long,
        unpinnedTtlMs: Long,
        pinnedTtlMs: Long,
        maxItems: Int,
        forever: Set<Int> = emptySet()
    ): MutableList<Entry> {
        val deduped = LinkedHashMap<String, Entry>(entries.size)
        for (entry in entries) {
            val expired = now - entry.createdAtMs >= if (entry.pinned) pinnedTtlMs else unpinnedTtlMs
            if (expired && entry.folder !in forever) continue
            val existing = deduped[entry.dedupeKey]
            if (existing == null || entry.pinned && !existing.pinned) deduped[entry.dedupeKey] = entry
        }
        val (pinned, unpinned) = deduped.values.partition { it.pinned }
        var room = maxItems
        val kept = pinned.filter { it.folder in forever || room-- > 0 }
        return (kept + unpinned.take(room.coerceAtLeast(1))).toMutableList()
    }

    /**
     * An entry's timer runs from the copy, not from when Kibo saw it: the system clip is synced
     * again at every keyboard opening, and must not come back with its time reset.
     */
    private fun copiedAt(sourceTimestampMs: Long): Long {
        val now = System.currentTimeMillis()
        return if (sourceTimestampMs in 1..now) sourceTimestampMs else now
    }

    fun ttlMs(context: Context, pinned: Boolean): Long = 60_000L * if (pinned) {
        KiboPrefs.CLIPBOARD_PINNED_TTL_MINUTES.get(context)
    } else {
        KiboPrefs.CLIPBOARD_TTL_MINUTES.get(context)
    }

    /** Null for one kept forever. */
    fun expiresAt(context: Context, entry: Entry): Long? =
        if (entry.folder in ClipFolders.forever(context)) null else entry.createdAtMs + ttlMs(context, entry.pinned)

    /** When the first of [entries] runs out of time, or null if none does. */
    fun expiryAt(context: Context, entries: List<Entry>): Long? = entries.mapNotNull { expiresAt(context, it) }.minOrNull()

    private fun persist(context: Context, sp: SharedPreferences, entries: List<Entry>) {
        if (entries.isEmpty()) {
            sp.edit().remove(KEY_HISTORY).apply()
        } else {
            sp.edit().putString(KEY_HISTORY, encode(entries)).apply()
        }
        pruneOrphanPrivateCopies(context, entries)
    }

    // Only deletes Kibo's own private sandboxed cache files; never touches Gallery or DCIM
    private fun pruneOrphanPrivateCopies(context: Context, activeEntries: List<Entry>) {
        val dir = KiboClipboardProvider.getImagesDir(context)
        val activeFiles = activeEntries.mapNotNullTo(HashSet()) { it.imageFileName }
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in activeFiles) {
                file.delete()
            }
        }
    }

    @Synchronized
    fun recordText(
        context: Context,
        rawText: String,
        sourceTimestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        val text = rawText.trim('\u0000')
        // History lives in the settings file, which every process start loads whole: a copied log or book
        // stays pasteable from the system clipboard only. ENTRY_SEP inside would split the entry when read back.
        if (text.isBlank() || text.length > MAX_TEXT_CHARS || ENTRY_SEP in text) return false

        val sp = KiboPrefs.prefs(context)
        val dedupeKey = "TXT:$text"
        if (isBlockedByDeletion(sp, dedupeKey, sourceTimestampMs)) {
            return false
        }
        unmarkKeyDeleted(sp, dedupeKey)

        val copiedAt = copiedAt(sourceTimestampMs)
        val current = entries(context)

        val existingIdx = current.indexOfFirst { !it.isImage && it.text == text }
        if (existingIdx != -1 && copiedAt <= current[existingIdx].createdAtMs) return false

        val previous = if (existingIdx != -1) current.removeAt(existingIdx) else null
        current.add(
            0,
            Entry(
                id = KiboPrefs.nextId(),
                text = text,
                pinned = previous?.pinned == true,
                createdAtMs = copiedAt,
                folder = previous?.folder ?: ClipFolders.NONE
            )
        )

        val normalized = normalize(context, current)
        persist(context, sp, normalized)
        return true
    }

    fun recordImage(
        context: Context,
        sourceUri: Uri,
        sourceTimestampMs: Long = System.currentTimeMillis()
    ): Picture {
        val bytes = readImageWithRetry(context, sourceUri) ?: return Picture.UNREADABLE
        return record(context, bytes, isOurs = false, sourceTimestampMs)
    }

    /**
     * One made here, kept whole however long. Told apart by all of its bytes: a word covered on a screenshot does not show
     * in the small copy others are compared by, and it would take the place of the screenshot. Not for the main thread.
     */
    internal fun addPicture(context: Context, png: ByteArray): Boolean =
        record(context, png, isOurs = true, System.currentTimeMillis()) == Picture.SAVED

    private fun record(context: Context, bytes: ByteArray, isOurs: Boolean, sourceTimestampMs: Long): Picture {
        // Compressing a whole screen takes a while, so it is done before taking the lock, which the
        // panel waits for to open, and outside the images' folder, where files with no entry go.
        val imagesDir = KiboClipboardProvider.getImagesDir(context)
        val incoming = File(imagesDir.parentFile, INCOMING_IMAGE)
        try {
            val fingerprint = if (isOurs) hexOf(MessageDigest.getInstance("SHA-256").digest(bytes))
            else fingerprintOf(bytes) ?: return Picture.UNREADABLE
            if (isOurs) incoming.writeBytes(bytes) else if (!savePng(bytes, incoming)) return Picture.UNREADABLE
            val code = if (KiboPrefs.CLIPBOARD_CODES.get(context)) codeIn(bytes) else null
            val dedupeKey = "IMG:$fingerprint"
            val copiedAt = copiedAt(sourceTimestampMs)

            synchronized(this) {
                val sp = KiboPrefs.prefs(context)
                if (isBlockedByDeletion(sp, dedupeKey, sourceTimestampMs)) return Picture.KNOWN
                unmarkKeyDeleted(sp, dedupeKey)

                val current = entries(context)
                val existingIdx = current.indexOfFirst { it.isImage && it.imageFingerprint == fingerprint }
                if (existingIdx != -1 && copiedAt <= current[existingIdx].createdAtMs) return Picture.KNOWN

                val newId = KiboPrefs.nextId()
                val fileName = "clip_$newId.png"
                if (!incoming.renameTo(File(imagesDir, fileName))) return Picture.UNREADABLE

                val previous = if (existingIdx != -1) current.removeAt(existingIdx) else null
                current.add(
                    0,
                    Entry(
                        id = newId,
                        text = "",
                        imageFileName = fileName,
                        imageFingerprint = fingerprint,
                        pinned = previous?.pinned == true,
                        createdAtMs = copiedAt,
                        folder = previous?.folder ?: ClipFolders.NONE,
                        code = code
                    )
                )

                val normalized = normalize(context, current)
                persist(context, sp, normalized)
                return Picture.SAVED
            }
        } catch (_: Throwable) {
            return Picture.UNREADABLE
        } finally {
            incoming.delete()
        }
    }

    /**
     * Automatically detects new screenshots added to Android's MediaStore (just like Gboard),
     * without requiring the user to tap any system "Copy" button.
     */
    fun syncRecentScreenshots(context: Context): Boolean {
        if (!hasScreenshotReadPermission(context) || KiboPrefs.incognitoUntilMs(context) == Long.MAX_VALUE) return false
        return try {
            val sp = KiboPrefs.prefs(context)
            var lastSeenId = sp.getLong(KEY_LAST_SEEN_MEDIA_ID, -1L)

            // On first run, set baseline to screenshots older than 15 seconds so old history isn't imported
            if (lastSeenId < 0L) {
                val baselineCutoffSec = (System.currentTimeMillis() - 15_000L) / 1000L
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Images.Media._ID),
                    "${MediaStore.Images.Media.DATE_ADDED} < ?",
                    arrayOf(baselineCutoffSec.toString()),
                    "${MediaStore.Images.Media._ID} DESC"
                )?.use { c ->
                    lastSeenId = if (c.moveToFirst()) c.getLong(0) else 0L
                } ?: run { lastSeenId = 0L }
                sp.edit().putLong(KEY_LAST_SEEN_MEDIA_ID, lastSeenId).apply()
            }

            // MediaStore counts in whole seconds: the one incognito ended in is left out with it.
            val recentCutoffSec = maxOf(
                (System.currentTimeMillis() - 120_000L) / 1000L,
                KiboPrefs.incognitoUntilMs(context) / 1000L + 1
            )
            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.MediaColumns.IS_PENDING
            )

            val selection = "${MediaStore.Images.Media._ID} > ? AND ${MediaStore.Images.Media.DATE_ADDED} >= ?"
            val args = arrayOf(lastSeenId.toString(), recentCutoffSec.toString())

            var importedAny = false
            var highestCompletedId = lastSeenId

            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                "${MediaStore.Images.Media._ID} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val relPathCol = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                val pendingCol = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (pendingCol != -1 && cursor.getInt(pendingCol) != 0) {
                        // Still being written by SystemUI; wait for next observer tick
                        break
                    }
                    if (id > highestCompletedId) {
                        highestCompletedId = id
                    }

                    val relPath = if (relPathCol != -1) cursor.getString(relPathCol) ?: "" else ""
                    val displayName = if (nameCol != -1) cursor.getString(nameCol) ?: "" else ""

                    val isScreenshot = relPath.contains("screenshot", ignoreCase = true) ||
                            displayName.startsWith("Screenshot", ignoreCase = true)

                    if (isScreenshot) {
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        if (recordImage(context, uri, System.currentTimeMillis()) == Picture.SAVED) {
                            importedAny = true
                        }
                    }
                }
            }

            if (highestCompletedId > lastSeenId) {
                sp.edit().putLong(KEY_LAST_SEEN_MEDIA_ID, highestCompletedId).apply()
            }
            importedAny
        } catch (_: Throwable) {
            false
        }
    }

    /** The bytes of an image that can be read: a new screenshot may still be on its way to the disk. */
    private fun readImageWithRetry(context: Context, uri: Uri): ByteArray? {
        for (attempt in 0..2) {
            val bytes = openImageBytes(context, uri)
            if (bytes != null && boundsOf(bytes).outWidth > 0) return bytes
            if (attempt < 2) {
                try {
                    Thread.sleep(220L)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
    }

    private fun openImageBytes(context: Context, uri: Uri): ByteArray? {
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                if (bytes.isNotEmpty()) return bytes
            }
        } catch (_: Throwable) {
        }
        try {
            context.contentResolver.openTypedAssetFileDescriptor(uri, "image/*", null)?.use { afd ->
                afd.createInputStream().use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.isNotEmpty()) return bytes
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun boundsOf(bytes: ByteArray) = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, this)
    }

    private fun decode(bytes: ByteArray, sampleSize: Int): Bitmap? = BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize }
    )

    /** How many times smaller to read a picture for it to fit, by powers of two as the decoder does. */
    internal inline fun sampleSize(width: Int, height: Int, fits: (Int, Int) -> Boolean): Int {
        var sample = 1
        while (!fits(width / sample, height / sample)) sample *= 2
        return sample
    }

    /** Sizes a picture is kept at: any phone's screen whole, a camera's photo smaller. */
    internal fun isKeptWhole(width: Int, height: Int): Boolean = width.toLong() * height <= MAX_IMAGE_PIXELS

    private fun savePng(bytes: ByteArray, file: File): Boolean {
        val bounds = boundsOf(bytes)
        val sample = sampleSize(bounds.outWidth, bounds.outHeight, ::isKeptWhole)
        if (sample == 1 && bounds.outMimeType == "image/png") {
            file.writeBytes(bytes)
            return true
        }
        val bitmap = decode(bytes, sample) ?: return false
        return try {
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun codeIn(bytes: ByteArray): String? {
        val bounds = boundsOf(bytes)
        val picture = decode(bytes, sampleSize(bounds.outWidth, bounds.outHeight, ::isKeptWhole)) ?: return null
        val light = try {
            Light.of(picture)
        } finally {
            picture.recycle()
        }
        return QrReader.read(light)?.takeIf { ENTRY_SEP !in it }
    }

    /** Taken from a small copy, the size pictures were once kept at: those saved then still match. */
    private fun fingerprintOf(bytes: ByteArray): String? {
        val bounds = boundsOf(bytes)
        val sample = sampleSize(bounds.outWidth, bounds.outHeight) { w, h -> maxOf(w, h) <= FINGERPRINT_SIDE }
        val bitmap = decode(bytes, sample) ?: return null
        return try {
            computeBitmapFingerprint(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun hexOf(digest: ByteArray) = digest.take(12).joinToString("") { "%02x".format(it) }

    private fun computeBitmapFingerprint(bitmap: Bitmap): String {
        val thumb = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        return try {
            val pixels = IntArray(256)
            thumb.getPixels(pixels, 0, 16, 0, 0, 16, 16)
            val md = MessageDigest.getInstance("SHA-256")
            md.update("${bitmap.width}x${bitmap.height}:".toByteArray())
            for (p in pixels) {
                md.update((p ushr 24).toByte())
                md.update((p ushr 16).toByte())
                md.update((p ushr 8).toByte())
                md.update(p.toByte())
            }
            hexOf(md.digest())
        } finally {
            if (thumb !== bitmap) thumb.recycle()
        }
    }

    fun togglePin(context: Context, id: Long) = change(context, id) { copy(pinned = !pinned, folder = ClipFolders.NONE) }

    /** Out of a folder, it is still pinned. */
    fun move(context: Context, id: Long, folder: Int) = change(context, id) { copy(pinned = true, folder = folder) }

    /** The clip goes to the front, with its timer started over. */
    @Synchronized
    private fun change(context: Context, id: Long, change: Entry.() -> Entry) {
        val current = entries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return
        current.add(0, current.removeAt(idx).change().copy(createdAtMs = System.currentTimeMillis()))
        persist(context, KiboPrefs.prefs(context), normalize(context, current))
    }

    /** Puts what is in [folder] in [into], with all the time a pinned clip has. */
    @Synchronized
    internal fun restartTimers(context: Context, folder: Int, into: Int = folder) {
        val now = System.currentTimeMillis()
        val changed = entries(context).map { if (it.folder == folder) it.copy(createdAtMs = now, folder = into) else it }
        persist(context, KiboPrefs.prefs(context), changed)
    }

    @Synchronized
    fun delete(context: Context, id: Long): Entry? {
        val sp = KiboPrefs.prefs(context)
        val current = entries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return null
        val removed = current.removeAt(idx)
        markKeysAsDeleted(sp, listOf(removed.dedupeKey))
        persist(context, sp, current)
        return removed
    }

    /** Returns the pinned entries, which stay. */
    @Synchronized
    fun clearUnpinned(context: Context): List<Entry> {
        val sp = KiboPrefs.prefs(context)
        val (pinned, unpinned) = entries(context).partition { it.pinned }
        markKeysAsDeleted(sp, unpinned.map { it.dedupeKey })
        persist(context, sp, pinned)
        return pinned
    }
}
