package com.iannox.kibo.stickers.whatsapp

import android.content.Context
import android.os.SystemClock
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.ui.offMainThread

/** The stickers that came to WhatsApp since the user last knew of them, for the panel to offer. [onChange] follows each change of it. */
internal class WhatsAppNews(private val context: Context, private val onChange: () -> Unit) {
    private var found: List<WhatsAppStickers.Found> = emptyList()
    private var isLooking = false
    /** When they were last looked for, by a clock that does not change: 0 to look again the next time. */
    private var lookedAt = 0L
    /** The same moment, as files tell theirs. */
    private var knownUntil = 0L

    val count get() = found.size

    var isAdding = false
        private set

    /** Looks for them, unless it did a moment ago. */
    fun look() {
        if (!StickerSettings.STICKER_NEWS.get(context)) {
            found = emptyList()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (isLooking || isAdding || lookedAt != 0L && now - lookedAt < AGAIN_AFTER_MS) return
        isLooking = true
        lookedAt = now
        val until = System.currentTimeMillis()
        offMainThread({ WhatsAppStickers.news(context) }) { news ->
            isLooking = false
            // Done with those there were meanwhile: what was found may still have them.
            if (lookedAt != now) return@offMainThread
            knownUntil = until
            val before = count
            found = news.orEmpty()
            if (count != before) onChange()
        }
    }

    /** Makes all of them the user's, in the sticker folder [into]; [onDone] is told how many that was. */
    fun add(into: Int, onDone: (Int) -> Unit) {
        val folder = WhatsAppStickers.folder(context)
        if (isAdding || folder == null) return
        val wanted = found
        isAdding = true
        lookedAt = 0
        onChange()
        offMainThread({ WhatsAppStickers.add(context, folder, wanted, into, isWanted = { true }) {} }) { added ->
            isAdding = false
            // Not even one could be read: they may be there the next time.
            if (added == null || added == 0) onChange() else forget()
            onDone(added ?: 0)
        }
    }

    /** Another screen shows them now. */
    fun handOver() {
        found = emptyList()
        lookedAt = 0
        onChange()
    }

    /** The user does not want them. */
    fun forget() {
        WhatsAppStickers.markSeen(context, knownUntil)
        handOver()
    }

    private companion object {
        const val AGAIN_AFTER_MS = 10_000L
    }
}
