package com.iannox.kibo.clipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.ui.orNull
import java.util.concurrent.Executors

/**
 * Keeps [ClipboardHistory] in step with the system clipboard and new screenshots, and the system
 * clipboard in step with the history: a clip deleted or expired here stops pasting there too.
 * [onChanged] runs on the main thread whenever the history may have changed.
 */
internal class ClipboardSync(private val context: Context, private val onChanged: () -> Unit) : ClipStore {
    private val handler = Handler(Looper.getMainLooper())
    private var manager: ClipboardManager? = null
    private var lastSyncedClipAt = 0L
    private val offer = ClipOffer()

    /** The text to offer in the suggestion bar, up to date whenever [onChanged] runs. */
    var offered: ClipOffer.Copied? = null
        private set

    private val expiry = Runnable { expire() }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { sync() }

    // Held in a field: SharedPreferences keeps its listeners only weakly.
    private val ttlListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (ClipboardSettings.isClipboardTtlKey(key)) expire()
    }

    // One worker, so two MediaStore scans never race on the last seen id and import a screenshot twice.
    private val worker = Executors.newSingleThreadExecutor()
    private val screenshotCheck = Runnable { importImages() }
    private val screenshotObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            handler.removeCallbacks(screenshotCheck)
            handler.postDelayed(screenshotCheck, 350L)
        }
    }

    fun start() {
        manager = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.also {
            it.addPrimaryClipChangedListener(clipListener)
        }
        KiboPrefs.registerChangeListener(context, ttlListener)
        // Android may have closed Kibo: what was copied meanwhile is gone at the next copy, before any opening.
        sync()
        context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, screenshotObserver)
    }

    fun stop() {
        manager?.removePrimaryClipChangedListener(clipListener)
        KiboPrefs.unregisterChangeListener(context, ttlListener)
        handler.removeCallbacksAndMessages(null)
        worker.shutdown()
        orNull {
            context.contentResolver.unregisterContentObserver(screenshotObserver)
        }
    }

    /** Records the system clip, then looks for screenshots taken while the observer was not running. */
    fun sync() {
        var picture: CopiedPicture? = null
        orNull {
            val clip = manager?.primaryClip
            val desc = clip?.description
            // Each keyboard opening syncs again: a clip already seen is not decoded twice.
            if (clip != null && desc != null && clip.itemCount > 0 && desc.timestamp != lastSyncedClipAt &&
                desc.timestamp > Incognito.untilMs(context) &&
                desc.extras?.getBoolean(EXTRA_CLIP_IS_SENSITIVE) != true
            ) {
                lastSyncedClipAt = desc.timestamp
                val item = clip.getItemAt(0)
                val uri = item.uri ?: item.intent?.data
                if (uri != null && isPicture(uri.scheme, desc.hasMimeType("image/*"), item.text != null)) {
                    picture = CopiedPicture(uri, item.text?.toString(), desc.timestamp)
                } else {
                    textOf(clip)?.let { recordText(it, desc.timestamp) }
                }
            }
        }
        expire()
        importImages(picture)
    }

    private fun recordText(text: String, copiedAt: Long) {
        ClipboardHistory.recordText(context, text, copiedAt)
        offer.onCopied(text, copiedAt)
    }

    fun onPasted(text: String) {
        offer.onPasted(text)
        if (offered?.text == text) offered = null
    }

    override fun entries() = ClipboardHistory.entries(context)

    override fun togglePin(id: Long) = ClipboardHistory.togglePin(context, id)

    override fun delete(id: Long) {
        val removed = ClipboardHistory.delete(context, id) ?: return
        val isSystemClip = if (removed.isImage) {
            // An image entry keeps a copy, not the clip's URI: only the copy time ties the two.
            currentClipTimestamp() == removed.createdAtMs
        } else {
            currentClipText() == removed.text
        }
        if (isSystemClip) clearSystemClip()
    }

    override fun clearUnpinned() {
        val kept = ClipboardHistory.clearUnpinned(context)
        // A pinned text stays pasteable from the system clipboard too.
        val clipText = currentClipText()
        if (kept.none { !it.isImage && it.text == clipText }) clearSystemClip()
    }

    override val restorable get() = ClipboardHistory.restorable

    /** Only to the history: put back in the system clipboard too, a clip would look just copied. */
    override fun restoreDeleted() {
        ClipboardHistory.restoreDeleted(context)
        expire()
    }

    override fun forgetDeleted() = ClipboardHistory.forgetDeleted(context)

    private class CopiedPicture(val uri: Uri, val text: String?, val copiedAt: Long)

    private fun importImages(copied: CopiedPicture? = null) {
        val appContext = context.applicationContext
        worker.execute {
            val clip = copied?.let { ClipboardHistory.recordImage(appContext, it.uri, it.copiedAt) }
            // The app that copied may not let its picture be read: what it wrote next to it is still worth keeping.
            val textInstead = if (clip == ClipboardHistory.Picture.UNREADABLE) join(listOf(copied.text)) else null
            val savedScreenshot = Screenshots.sync(appContext)
            // expire also times the new entry's expiry, not only the panel refresh.
            if (clip == ClipboardHistory.Picture.SAVED || savedScreenshot || textInstead != null) handler.post {
                if (textInstead != null) recordText(textInstead, copied!!.copiedAt)
                else ClipboardHistory.entries(context).filter { it.isImage }.maxByOrNull { it.createdAtMs }?.let { last ->
                    if (last.code != null) offer.onCopied(last.code, last.createdAtMs)
                }
                expire()
            }
        }
    }

    /**
     * Drops what outlived its timer when it does, not at the next read, and wakes again for the
     * next one. An expired clip also leaves the system clipboard, where it would still paste.
     */
    private fun expire() {
        handler.removeCallbacks(expiry)
        val entries = ClipboardHistory.entries(context)
        val now = System.currentTimeMillis()
        var next = ClipboardHistory.expiryAt(context, entries)
        orNull {
            val clip = manager?.primaryClip
            val copiedAt = clip?.description?.timestamp ?: 0L
            if (clip != null && copiedAt > 0) {
                val clipExpiry = copiedAt + ClipboardHistory.ttlMs(context, pinned = false)
                if (clipExpiry > now) {
                    next = minOf(next ?: clipExpiry, clipExpiry)
                } else {
                    val text = textOf(clip)
                    // A pinned text keeps its clip pasteable until its own, longer timer; an image clip goes at
                    // the normal one, since its URI matches no saved entry.
                    if (entries.none { !it.isImage && it.text == text }) clearSystemClip()
                }
            }
        }
        offered = offer.current(entries, now)?.also { next = minOf(next ?: Long.MAX_VALUE, offer.endsAt(it)) }
        onChanged()
        if (next != null) handler.postDelayed(expiry, (next - now).coerceAtLeast(1_000L))
    }

    private fun textOf(clip: ClipData): String? =
        join((0 until clip.itemCount).map { clip.getItemAt(it).coerceToText(context)?.toString() })

    fun currentClipText(): String? = orNull {
        manager?.primaryClip?.let(::textOf)
    }

    private fun currentClipTimestamp(): Long? = orNull {
        manager?.primaryClipDescription?.timestamp
    }

    private fun clearSystemClip() {
        orNull {
            manager?.clearPrimaryClip()
        }
    }

    companion object {
        // ClipDescription.EXTRA_IS_SENSITIVE, which password managers set; the constant is API 33.
        private const val EXTRA_CLIP_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

        /**
         * The text of a whole clip, null without any: the first item may be empty, or one of several.
         * Trimmed the way [ClipboardHistory.recordText] saves it, so it compares with saved entries.
         */
        fun join(texts: List<String?>): String? =
            texts.mapNotNull { text -> text?.trim('\u0000')?.takeIf { it.isNotBlank() } }.joinToString("\n").ifEmpty { null }

        /**
         * Whether a clip's URI may hold a picture. A web link, or the text a shared file carries
         * next to its URI, is saved as text: decoding it as an image would fail and drop the clip.
         */
        fun isPicture(scheme: String?, describedAsImage: Boolean, hasText: Boolean): Boolean =
            (scheme == "content" || scheme == "file" || scheme == "android.resource") && (describedAsImage || !hasText)
    }
}
