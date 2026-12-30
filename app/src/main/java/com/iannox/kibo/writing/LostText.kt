package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection
import com.iannox.kibo.ui.Timer

/** Follows what is written in the field under way, and offers it back where the app lost it. */
internal class LostText(
    private val timer: Timer,
    now: () -> Long,
    private val connection: () -> InputConnection?,
    /** Whether what the field holds came from Kibo, not from the app. */
    private val isTextOurs: () -> Boolean,
    /** Shows the text to give back, or takes it away. */
    private val offer: (String?) -> Unit
) {
    // What is offered is forgotten with the rest.
    private val recovery = TextRecovery(timer, now, ::offerIfEmpty)

    /** The field under way, null where what is written is not to be kept. */
    private var field: FieldKey? = null

    /** The field opened empty with a lost text to offer, and nothing was written since: the app did not empty it now. */
    private var isOffering = false

    private var isReadDue = false
    private val read = Runnable {
        isReadDue = false
        follow()
    }

    /** False when it is another field than before. */
    fun startField(started: FieldKey?): Boolean {
        val isSame = started == field
        field = started
        return isSame
    }

    /** On a web page this may be another field, with only its [hint] to tell. */
    fun resumeField(hint: String?) {
        field = field?.copy(hint = hint)
        onTextChanged(readNow = false)
    }

    /** The text is read now and then as it is written, and at once when it may have just been emptied. */
    fun onTextChanged(readNow: Boolean) {
        val field = field ?: return
        val written = isTextOurs()
        if (!written && !recovery.follows(field)) return
        if (written) isOffering = false
        if (readNow) {
            cancelRead()
            follow()
        } else if (!isReadDue) {
            isReadDue = true
            timer.start(read, READ_EVERY_MS)
        }
    }

    private fun follow() {
        val field = field ?: return
        // A field that starts over has no text to tell for a moment.
        val text = connection()?.readAll() ?: return
        when {
            text.isNotBlank() -> {
                recovery.onWritten(field, text)
                // The app may put a draft back once the field is open.
                show(null)
            }
            // Emptied by the user, who has Undo for it.
            isTextOurs() -> recovery.forget(field)
            !isOffering -> recovery.onEmptied(field)
        }
    }

    fun offerIfEmpty() {
        val lost = field?.let(recovery::lostBy)
        show(lost?.takeIf { connection()?.isEmpty() == true })
    }

    /** Undo in a field its app emptied: there is nothing else to take back. */
    fun putBackEmptied(ic: InputConnection): Boolean {
        val text = emptiedText(ic) ?: return false
        return ic.commitText(text, 1)
    }

    val canPutBackEmptied: Boolean get() = connection()?.let(::emptiedText) != null

    private fun emptiedText(ic: InputConnection) = field?.let(recovery::emptiedFrom)?.takeIf { ic.isEmpty() }

    /** The keyboard closes. */
    fun endField() {
        if (isReadDue) {
            cancelRead()
            // Closing, a field may read as empty with its text still there to be lost.
            val text = connection()?.readAll()
            if (!text.isNullOrBlank()) field?.let { recovery.onWritten(it, text) }
        }
        field = null
    }

    /** What is written in this field from now on is not kept either. */
    fun forget() {
        field = null
        recovery.clear()
        show(null)
    }

    fun stop() {
        cancelRead()
        recovery.clear()
    }

    private fun cancelRead() {
        isReadDue = false
        timer.cancel(read)
    }

    private fun show(text: String?) {
        isOffering = text != null
        offer(text)
    }

    private companion object {
        const val READ_EVERY_MS = 500L
    }
}
