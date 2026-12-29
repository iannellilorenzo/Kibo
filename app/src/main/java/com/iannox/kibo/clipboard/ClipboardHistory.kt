package com.iannox.kibo.clipboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import com.iannox.kibo.pictures.Light
import com.iannox.kibo.pictures.RetouchDrafts
import com.iannox.kibo.pictures.RetouchSettings
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.nextId
import com.iannox.kibo.qr.QrReader
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Copied texts and screenshots, kept in Kibo's settings file until their timer runs out. A deleted
 * entry stays blocked until the system clip changes, so a later sync cannot bring it back.
 */
object ClipboardHistory {
    private const val KEY_HISTORY = "clipboard_history_v4"
    private const val KEY_DELETED_KEYS = "clipboard_deleted_keys_v1"
    private const val KEY_LAST_DELETED_AT_MS = "clipboard_last_deleted_at_ms"
    private const val INCOMING_IMAGE = "clipboard_incoming.png"
    private const val MAX_IMAGE_PIXELS = 8_000_000L
    private const val FINGERPRINT_SIDE = 1080
    private const val PREVIEW_SIDE = 720

    private const val MAX_TEXT_CHARS = 100_000
    const val MAX_NAME = 30
    private const val NAME_SEP = '|'

    private const val UNPINNED = "0"
    private const val PINNED = "1"
    private const val PINNED_IN_BACKUP = "2"

    /** For how many minutes a pinned clip lasts, where it is not a number of them. */
    const val LIKE_OTHERS = 0
    const val FOREVER = -1
    private const val LASTS_SEP = ':'
    val DURATIONS = listOf(LIKE_OTHERS, 60, 24 * 60, 7 * 24 * 60, FOREVER)

    enum class Picture { SAVED, KNOWN, UNREADABLE }

    /**
     * What was deleted last, each with its place at the time, while it can come back. In memory alone,
     * with the pictures still on the disk: once Kibo is closed, it is gone.
     */
    private val deleted = ArrayList<IndexedValue<Entry>>()
    val restorable: Int get() = deleted.size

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
        val code: String? = null,
        /** What the user calls it. */
        val name: String? = null,
        /** Whether the user lets backups carry it. Only what is pinned can be. */
        val inBackup: Boolean = false,
        /** One of the [DURATIONS]: any but [LIKE_OTHERS] comes before what its folder and the settings say. Only for what is pinned. */
        val lasts: Int = LIKE_OTHERS
    ) {
        val isImage: Boolean get() = !imageFileName.isNullOrEmpty()
        val dedupeKey: String get() = if (isImage) "IMG:${imageFingerprint ?: imageFileName}" else "TXT:$text"

        /** Whether [text] is what it holds, written or in a code. */
        fun says(text: String) = text == if (isImage) code else this.text
    }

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

    /** What [pinnedClips] were read from: the preferences hand out the same string until it changes. */
    private var pinnedFrom: String? = null
    private var pinned = emptyList<Entry>()

    /** The pinned texts. For every key typed: the history is only read again once it changed. */
    @Synchronized
    internal fun pinnedClips(context: Context): List<Entry> {
        val raw = KiboPrefs.prefs(context).getString(KEY_HISTORY, null)
        if (raw !== pinnedFrom) {
            pinnedFrom = raw
            // Pictures are left out by not being found.
            pinned = raw.orEmpty().split(ENTRY_SEP).mapNotNull { decodeEntry(it) { false } }.filter { it.pinned }
        }
        val now = System.currentTimeMillis()
        return pinned.filter { clip -> expiresAt(context, clip).let { it == null || it > now } }
    }

    /** Null for a malformed chunk, or an image whose private copy is gone. */
    internal fun decodeEntry(chunk: String, imageExists: (String) -> Boolean): Entry? {
        val parts = chunk.split(SEP, limit = 6)
        if (parts.size != 6) return null
        val id = parts[0].toLongOrNull() ?: return null
        val createdAt = parts[2].toLongOrNull() ?: return null
        val pin = parts[1].substringBefore(LASTS_SEP)
        val pinned = pin != UNPINNED
        val inBackup = pin == PINNED_IN_BACKUP
        val lasts = parts[1].substringAfter(LASTS_SEP, "").toIntOrNull() ?: LIKE_OTHERS
        val meta = parts[4]
        val payload = parts[5]
        // The kind has the folder after it, if there is one.
        val folder = parts[3].drop(1).toIntOrNull() ?: ClipFolders.NONE
        if (payload.isEmpty()) return null
        // After the fingerprint of a picture, which never has the separator in it.
        val called = meta.substringAfter(NAME_SEP, "").ifEmpty { null }
        return if (parts[3].startsWith("I")) {
            val name = payload.substringBefore(SEP)
            if (!imageExists(name)) return null
            val fingerprint = meta.substringBefore(NAME_SEP).ifEmpty { name }
            Entry(id, "", name, fingerprint, pinned, createdAt, folder, payload.substringAfter(SEP, "").ifEmpty { null }, called, inBackup, lasts)
        } else {
            Entry(id, payload, pinned = pinned, createdAtMs = createdAt, folder = folder, name = called, inBackup = inBackup, lasts = lasts)
        }
    }

    internal fun encode(entries: List<Entry>): String =
        entries.joinToString(ENTRY_SEP) { entry ->
            val kind = (if (entry.isImage) "I" else "T") + if (entry.folder == ClipFolders.NONE) "" else entry.folder
            val meta = (if (entry.isImage) entry.imageFingerprint.orEmpty() else "") + entry.name?.let { "$NAME_SEP$it" }.orEmpty()
            val payload = if (entry.isImage) listOfNotNull(entry.imageFileName, entry.code).joinToString(SEP) else entry.text
            val pin = if (!entry.pinned) UNPINNED else if (entry.inBackup) PINNED_IN_BACKUP else PINNED
            val lasts = if (entry.pinned && entry.lasts != LIKE_OTHERS) "$LASTS_SEP${entry.lasts}" else ""
            "${entry.id}$SEP$pin$lasts$SEP${entry.createdAtMs}$SEP$kind$SEP$meta$SEP$payload"
        }

    private fun normalize(context: Context, entries: List<Entry>): MutableList<Entry> = normalize(
        entries,
        System.currentTimeMillis(),
        unpinnedTtlMs = ttlMs(context, pinned = false),
        pinnedTtlMs = ttlMs(context, pinned = true),
        maxItems = ClipboardSettings.CLIPBOARD_MAX_ITEMS.get(context),
        forever = ClipFolders.forever(context),
        unfinished = unfinished(context),
        pinnedForever = ClipboardSettings.CLIP_PINNED_FOREVER.get(context)
    )

    /** The pictures kept for what was being done on them. */
    private fun unfinished(context: Context): Set<String> =
        if (RetouchSettings.RETOUCH_DRAFTS.get(context) == RetouchSettings.DRAFTS_UNTIL_DONE) RetouchDrafts.pictures(context) else emptySet()

    /**
     * Drops expired entries and duplicates, where a pinned copy wins over an unpinned one, then
     * keeps pinned entries first, each group in its stored order, up to [maxItems]. The last copy
     * stays even past that: with the history full of pins, copying would seem not to work. What is
     * in the folders kept [forever], all that is pinned if [pinnedForever], or an [unfinished] picture, neither expires nor counts.
     * What has a duration of its own does not count either: the limit would take it away before its time.
     */
    internal fun normalize(
        entries: List<Entry>,
        now: Long,
        unpinnedTtlMs: Long,
        pinnedTtlMs: Long,
        maxItems: Int,
        forever: Set<Int> = emptySet(),
        unfinished: Set<String> = emptySet(),
        pinnedForever: Boolean = false
    ): MutableList<Entry> {
        fun stays(entry: Entry) = isForever(entry, forever, pinnedForever) || entry.imageFileName in unfinished
        fun isPastLimit(entry: Entry) = stays(entry) || entry.lasts != LIKE_OTHERS
        val deduped = LinkedHashMap<String, Entry>(entries.size)
        for (entry in entries) {
            val expired = now - entry.createdAtMs >= lifeMs(entry, pinnedTtlMs, unpinnedTtlMs)
            if (expired && !stays(entry)) continue
            val existing = deduped[entry.dedupeKey]
            if (existing == null || entry.pinned && !existing.pinned) deduped[entry.dedupeKey] = entry
        }
        val (pinned, unpinned) = deduped.values.partition { it.pinned }
        var room = maxItems
        val kept = pinned.filter { isPastLimit(it) || room-- > 0 }
        room = room.coerceAtLeast(1)
        return (kept + unpinned.filter { stays(it) || room-- > 0 }).toMutableList()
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
        ClipboardSettings.CLIPBOARD_PINNED_TTL_MINUTES.get(context)
    } else {
        ClipboardSettings.CLIPBOARD_TTL_MINUTES.get(context)
    }

    private fun lifeMs(entry: Entry, pinnedTtlMs: Long, unpinnedTtlMs: Long): Long = when {
        entry.lasts > 0 -> 60_000L * entry.lasts
        entry.pinned -> pinnedTtlMs
        else -> unpinnedTtlMs
    }

    /** Whether only the user takes [entry] away. */
    fun isForever(context: Context, entry: Entry): Boolean =
        isForever(entry, ClipFolders.forever(context), ClipboardSettings.CLIP_PINNED_FOREVER.get(context))

    private fun isForever(entry: Entry, folders: Set<Int>, pinnedForever: Boolean) =
        if (entry.lasts == LIKE_OTHERS) entry.folder in folders || entry.pinned && pinnedForever else entry.lasts == FOREVER

    /** Makes the pinned clip last one of the [DURATIONS], from now. It stays where it is. */
    @Synchronized
    internal fun keepFor(context: Context, id: Long, lasts: Int) {
        val now = System.currentTimeMillis()
        persist(context, KiboPrefs.prefs(context), entries(context).map { if (it.id == id && it.pinned) it.copy(lasts = lasts, createdAtMs = now) else it })
    }

    /** With all the time a pinned clip has, if they no longer stay: theirs may have long run out. */
    @Synchronized
    internal fun keepPinnedForever(context: Context, on: Boolean) {
        if (!on) {
            val now = System.currentTimeMillis()
            persist(context, KiboPrefs.prefs(context), entries(context).map { if (it.pinned) it.restarted(now) else it })
        }
        ClipboardSettings.CLIP_PINNED_FOREVER.set(context, on)
    }

    /** Not if it has a duration of its own, which what changed around it is no part of. */
    private fun Entry.restarted(now: Long) = if (lasts == LIKE_OTHERS) copy(createdAtMs = now) else this

    /** Null for one kept forever. */
    fun expiresAt(context: Context, entry: Entry): Long? =
        if (isForever(context, entry) || entry.imageFileName in unfinished(context)) null
        else entry.createdAtMs + lifeMs(entry, ttlMs(context, pinned = true), ttlMs(context, pinned = false))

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
        val activeFiles = (activeEntries + deleted.map { it.value }).mapNotNullTo(HashSet()) { it.imageFileName }
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in activeFiles) {
                file.delete()
            }
        }
        RetouchDrafts.keepOnly(context, activeFiles)
    }

    /**
     * History lives in the settings file, which every process start loads whole: a copied log or book
     * stays pasteable from the system clipboard only. [ENTRY_SEP] inside would split the entry when read back.
     */
    internal fun canKeep(text: String) = text.isNotBlank() && text.length <= MAX_TEXT_CHARS && ENTRY_SEP !in text

    @Synchronized
    fun recordText(
        context: Context,
        rawText: String,
        sourceTimestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        val text = rawText.trim('\u0000')
        if (!canKeep(text)) return false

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
            placeFor(previous, existingIdx),
            Entry(
                id = nextId(),
                text = text,
                pinned = previous?.pinned == true,
                createdAtMs = copiedAt,
                folder = previous?.folder ?: ClipFolders.NONE,
                name = previous?.name,
                inBackup = previous?.inBackup == true,
                lasts = previous?.lasts ?: LIKE_OTHERS
            )
        )

        val normalized = normalize(context, current)
        persist(context, sp, normalized)
        return true
    }

    /** Of what was copied again: on top, unless it is pinned where the user put it. */
    private fun placeFor(previous: Entry?, place: Int) = if (previous?.pinned == true) place else 0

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
            val code = if (ClipboardSettings.CLIPBOARD_CODES.get(context)) codeIn(bytes) else null
            return addFile(context, incoming, imagesDir, fingerprint, code, sourceTimestampMs)
        } catch (failure: Throwable) {
            Log.w("Kibo", "Picture not kept", failure)
            return Picture.UNREADABLE
        } finally {
            incoming.delete()
        }
    }

    /** Moves [incoming] into [imagesDir], with an entry in place of the one it may already have. */
    @Synchronized
    private fun addFile(
        context: Context, incoming: File, imagesDir: File, fingerprint: String, code: String?, sourceTimestampMs: Long
    ): Picture {
        val dedupeKey = "IMG:$fingerprint"
        val copiedAt = copiedAt(sourceTimestampMs)
        val sp = KiboPrefs.prefs(context)
        if (isBlockedByDeletion(sp, dedupeKey, sourceTimestampMs)) return Picture.KNOWN
        unmarkKeyDeleted(sp, dedupeKey)

        val current = entries(context)
        val existingIdx = current.indexOfFirst { it.isImage && it.imageFingerprint == fingerprint }
        if (existingIdx != -1 && copiedAt <= current[existingIdx].createdAtMs) return Picture.KNOWN
        val newId = nextId()
        val fileName = "clip_$newId.png"
        if (!incoming.renameTo(File(imagesDir, fileName))) return Picture.UNREADABLE

        val previous = if (existingIdx != -1) current.removeAt(existingIdx) else null
        previous?.imageFileName?.let { RetouchDrafts.move(context, it, fileName) }
        current.add(
            placeFor(previous, existingIdx),
            Entry(
                id = newId,
                text = "",
                imageFileName = fileName,
                imageFingerprint = fingerprint,
                pinned = previous?.pinned == true,
                createdAtMs = copiedAt,
                folder = previous?.folder ?: ClipFolders.NONE,
                code = code,
                name = previous?.name,
                inBackup = previous?.inBackup == true,
                lasts = previous?.lasts ?: LIKE_OTHERS
            )
        )
        persist(context, sp, normalize(context, current))
        return Picture.SAVED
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

    private fun openImageBytes(context: Context, uri: Uri): ByteArray? =
        readAll { context.contentResolver.openInputStream(uri) }
            ?: readAll { context.contentResolver.openTypedAssetFileDescriptor(uri, "image/*", null)?.createInputStream() }

    private fun readAll(open: () -> InputStream?): ByteArray? =
        orNull { open()?.use { it.readBytes() } }?.takeIf { it.isNotEmpty() }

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
        val bitmap = decodeUpright(bytes, sample)
        return try {
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    /** As it is seen: a camera's photo says which side is up next to its pixels, which a PNG would lose. */
    private fun decodeUpright(bytes: ByteArray, sampleSize: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sampleSize)
            // One cut short is still worth keeping.
            decoder.setOnPartialImageListener { true }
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

    fun togglePin(context: Context, id: Long) = change(context, id) { copy(pinned = !pinned, folder = ClipFolders.NONE, lasts = LIKE_OTHERS) }

    /** Out of a folder, it is still pinned. */
    fun move(context: Context, id: Long, folder: Int) = change(context, id) { copy(pinned = true, folder = folder) }

    /**
     * Pins [text], in a [folder] if one is told; a part of a clip becomes one of its own. Returns what
     * undoes it, or null if it can not be kept.
     */
    @Synchronized
    internal fun keep(context: Context, text: String, folder: Int = ClipFolders.NONE): (() -> Unit)? {
        val before = textClip(context, text)
        if (before == null) recordText(context, text)
        val id = (before ?: textClip(context, text) ?: return null).id
        move(context, id, folder)
        return {
            when {
                before == null -> drop(context, id)
                before.pinned -> move(context, id, before.folder)
                else -> change(context, id) { copy(pinned = false, folder = ClipFolders.NONE) }
            }
        }
    }

    /** A picture shared from another app, read and not kept yet. */
    internal class SharedPicture(val bytes: ByteArray, val fingerprint: String, val preview: Bitmap)

    /** Not for the main thread. */
    internal fun readShared(context: Context, uri: Uri): SharedPicture? {
        val bytes = readImageWithRetry(context, uri) ?: return null
        val bounds = boundsOf(bytes)
        val sample = sampleSize(bounds.outWidth, bounds.outHeight) { w, h -> maxOf(w, h) <= PREVIEW_SIDE }
        return SharedPicture(bytes, fingerprintOf(bytes) ?: return null, decodeUpright(bytes, sample))
    }

    /** Pins it in [folder], called [name]. Not for the main thread. */
    internal fun keep(context: Context, picture: SharedPicture, folder: Int, name: String): Boolean {
        if (record(context, picture.bytes, isOurs = false, System.currentTimeMillis()) == Picture.UNREADABLE) return false
        val id = pictureClip(context, picture)?.id ?: return false
        move(context, id, folder)
        rename(context, id, name)
        return true
    }

    internal fun pictureClip(context: Context, picture: SharedPicture): Entry? =
        entries(context).find { it.isImage && it.imageFingerprint == picture.fingerprint }

    internal fun textClip(context: Context, text: String): Entry? = entries(context).find { !it.isImage && it.text == text }

    /** Not as the user deletes one: nothing offers to bring it back. */
    @Synchronized
    private fun drop(context: Context, id: Long) = persist(context, KiboPrefs.prefs(context), entries(context).filter { it.id != id })

    /** The clip goes to the front, with its timer started over. */
    @Synchronized
    private fun change(context: Context, id: Long, change: Entry.() -> Entry) {
        val current = entries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return
        current.add(0, current.removeAt(idx).change().copy(createdAtMs = System.currentTimeMillis()))
        persist(context, KiboPrefs.prefs(context), normalize(context, current))
    }

    internal fun cleanName(name: String): String? = name.filterNot(Char::isISOControl).trim().take(MAX_NAME).trim().ifEmpty { null }

    /** Calls the clip [name], or nothing if it is blank. It stays where it is, for as long as it had. */
    @Synchronized
    internal fun rename(context: Context, id: Long, name: String) {
        val called = cleanName(name)
        persist(context, KiboPrefs.prefs(context), entries(context).map { if (it.id == id) it.copy(name = called) else it })
    }

    /**
     * Writes [text] in place of what the pinned clip says; all the rest of it stays, and so does its time.
     * False if it can not be kept.
     */
    @Synchronized
    internal fun correct(context: Context, id: Long, text: String): Boolean {
        val sp = KiboPrefs.prefs(context)
        val current = entries(context)
        val clip = current.find { it.id == id && it.pinned && !it.isImage }
        if (clip == null || !canKeep(text)) return false
        if (text == clip.text) return true
        val corrected = clip.copy(text = text)
        // Still in the system clipboard, what it said would come back as a clip of its own.
        markKeysAsDeleted(sp, listOf(clip.dedupeKey))
        unmarkKeyDeleted(sp, corrected.dedupeKey)
        persist(context, sp, current.filter { it === clip || it.dedupeKey != corrected.dedupeKey }.map { if (it === clip) corrected else it })
        return true
    }

    /** Lets backups carry the pinned clips with these [ids], and no others. */
    @Synchronized
    internal fun chooseForBackup(context: Context, ids: Set<Long>) =
        persist(context, KiboPrefs.prefs(context), entries(context).map { it.copy(inBackup = it.pinned && it.id in ids) })

    /**
     * Puts the pinned [clips] of a backup after those pinned here, which stay as they are, with the bytes of
     * their [pictures] by file name. Returns how many are new.
     */
    @Synchronized
    internal fun restore(context: Context, clips: List<Entry>, pictures: Map<String, ByteArray>): Int {
        val (pinned, others) = entries(context).partition { it.pinned }
        val known = pinned.mapTo(HashSet()) { it.dedupeKey }
        val added = clips.filter { known.add(it.dedupeKey) }
        val dir = KiboClipboardProvider.getImagesDir(context)
        for (clip in added) clip.imageFileName?.let { File(dir, it).writeBytes(pictures.getValue(it)) }
        val kept = normalize(context, pinned + added + others)
        persist(context, KiboPrefs.prefs(context), kept)
        return kept.count { it in added }
    }

    /** Pins the clips with these [ids] and puts them in [folder], the first of them on top. */
    @Synchronized
    internal fun moveAll(context: Context, ids: List<Long>, folder: Int) = ids.asReversed().forEach { move(context, it, folder) }

    /** Puts the clips with these [ids] in this order, in the places they have among the others. */
    @Synchronized
    internal fun arrange(context: Context, ids: List<Long>) {
        val current = entries(context)
        val there = ids.mapNotNull { id -> current.find { it.id == id } }
        val next = there.iterator()
        persist(context, KiboPrefs.prefs(context), current.map { if (it in there) next.next() else it })
    }

    /** Puts what is in [folder] in [into], with all the time a pinned clip has. */
    @Synchronized
    internal fun restartTimers(context: Context, folder: Int, into: Int = folder) {
        val now = System.currentTimeMillis()
        val changed = entries(context).map { if (it.folder == folder) it.copy(folder = into).restarted(now) else it }
        persist(context, KiboPrefs.prefs(context), changed)
    }

    /** Drops what was being done on this [picture], which has all of its time again: its own may have long run out. */
    @Synchronized
    internal fun endRetouch(context: Context, picture: String) {
        val now = System.currentTimeMillis()
        val changed = entries(context).map { if (it.imageFileName == picture) it.copy(createdAtMs = now) else it }
        RetouchDrafts.delete(context, picture)
        persist(context, KiboPrefs.prefs(context), changed)
    }

    @Synchronized
    fun delete(context: Context, id: Long): Entry? {
        val sp = KiboPrefs.prefs(context)
        val current = entries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return null
        val removed = current.removeAt(idx)
        hold(context, listOf(IndexedValue(idx, removed)))
        markKeysAsDeleted(sp, listOf(removed.dedupeKey))
        persist(context, sp, current)
        return removed
    }

    /** Returns the pinned entries, which stay. */
    @Synchronized
    fun clearUnpinned(context: Context): List<Entry> {
        val sp = KiboPrefs.prefs(context)
        val (pinned, unpinned) = entries(context).withIndex().partition { it.value.pinned }
        hold(context, unpinned.reversed())
        markKeysAsDeleted(sp, unpinned.map { it.value.dedupeKey })
        return pinned.map { it.value }.also { persist(context, sp, it) }
    }

    /** From the last deleted to the first, so that each finds the place it had. */
    @Synchronized
    fun restoreDeleted(context: Context) {
        val sp = KiboPrefs.prefs(context)
        val current = entries(context)
        for ((place, entry) in deleted.asReversed()) {
            unmarkKeyDeleted(sp, entry.dedupeKey)
            // Copied again meanwhile, it is back already.
            if (current.none { it.dedupeKey == entry.dedupeKey }) current.add(place.coerceAtMost(current.size), entry)
        }
        deleted.clear()
        persist(context, sp, normalize(context, current))
    }

    @Synchronized
    fun forgetDeleted(context: Context) {
        if (deleted.isEmpty()) return
        deleted.clear()
        pruneOrphanPrivateCopies(context, entries(context))
    }

    private fun hold(context: Context, removed: List<IndexedValue<Entry>>) {
        if (ClipboardSettings.CLIP_UNDO_SECONDS.get(context) > 0) deleted += removed
    }
}
