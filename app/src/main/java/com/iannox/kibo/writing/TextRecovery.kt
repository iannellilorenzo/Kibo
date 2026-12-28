package com.iannox.kibo.writing

import com.iannox.kibo.ui.Timer

/** Tells a field from the others: many apps, and every web page, give all of theirs one id. */
internal data class FieldKey(val app: String, val id: Int?, val inputType: Int, val hint: String?)

/**
 * What was being written, in memory alone and for [KEPT_MS], to give it back when an app closes or
 * empties its field. Only a field with something in it when it was left is one an app lost the text
 * of: one emptied while written in was most likely sent, and comes back only if asked for.
 */
internal class TextRecovery(
    private val timer: Timer,
    private val now: () -> Long,
    private val onExpired: () -> Unit
) {
    private class Written(val field: FieldKey, val text: String, val atMs: Long, val emptied: Boolean)

    // One for each field, the oldest first.
    private val kept = ArrayDeque<Written>()
    private val expiry = Runnable {
        forgetOld()
        onExpired()
    }

    fun follows(field: FieldKey) = find(field, emptied = false) != null

    /** [text] is in [field] now. */
    fun onWritten(field: FieldKey, text: String) = keep(field, text, emptied = false)

    /** Nothing is left in [field], and not because the user deleted it. */
    fun onEmptied(field: FieldKey) {
        find(field, emptied = false)?.let { keep(field, it, emptied = true) }
    }

    private fun keep(field: FieldKey, text: String, emptied: Boolean) {
        forget(field)
        kept.addLast(Written(field, text, now(), emptied))
        if (kept.size > MAX_FIELDS) kept.removeFirst()
        forgetOld()
    }

    /** What [field], now opened empty, had in it when it was left. Too short a text is quicker to write again. */
    fun lostBy(field: FieldKey): String? = find(field, emptied = false)?.takeIf { it.length >= WORTH_OFFERING }

    /** What [field] had in it before the app emptied it. */
    fun emptiedFrom(field: FieldKey): String? = find(field, emptied = true)

    private fun find(field: FieldKey, emptied: Boolean): String? =
        kept.find { it.field == field && it.emptied == emptied && !isOld(it) }?.text

    fun forget(field: FieldKey) {
        kept.removeAll { it.field == field }
    }

    fun clear() {
        kept.clear()
        timer.cancel(expiry)
    }

    private fun isOld(written: Written) = now() - written.atMs >= KEPT_MS

    /** Waits for the oldest left: writing on in one field must not keep the text of another for longer. */
    private fun forgetOld() {
        kept.removeAll(::isOld)
        val oldest = kept.firstOrNull() ?: return
        timer.start(expiry, oldest.atMs + KEPT_MS - now())
    }

    companion object {
        const val KEPT_MS = 10 * 60_000L
        private const val WORTH_OFFERING = 20
        private const val MAX_FIELDS = 8
    }
}
