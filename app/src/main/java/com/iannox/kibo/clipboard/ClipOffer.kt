package com.iannox.kibo.clipboard

/**
 * The text copied last, or the one in the code of a picture copied last, which the suggestion bar offers for a short while: right after a copy it is
 * likely what gets written next. It is only what the clipboard history keeps, so nothing a password
 * manager marks sensitive or copied in incognito.
 */
internal class ClipOffer {
    class Copied(val text: String, val copiedAtMs: Long)

    private var copied: Copied? = null

    fun onCopied(text: String, copiedAtMs: Long) {
        copied = Copied(text, copiedAtMs)
    }

    /** Pasted once, a text is no longer the next thing to write. */
    fun onPasted(text: String) {
        if (copied?.text == text) copied = null
    }

    /** What to offer at [now], given what the history still holds: an entry deleted there goes from here too. */
    fun current(history: List<ClipboardHistory.Entry>, now: Long): Copied? {
        val offer = copied ?: return null
        if (now >= endsAt(offer) || history.none { it.says(offer.text) }) copied = null
        return copied
    }

    fun endsAt(offer: Copied): Long = offer.copiedAtMs + OFFERED_MS

    private companion object {
        const val OFFERED_MS = 2 * 60_000L
    }
}
