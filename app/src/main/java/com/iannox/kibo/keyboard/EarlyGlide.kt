package com.iannox.kibo.keyboard

import android.os.Handler
import com.iannox.kibo.words.KiboDictionaryLoader

/** Holds a swipe made as Kibo starts until the words it could be are loaded: before, it would write nothing. */
internal class EarlyGlide(private val handler: Handler, private val write: (GlideTracker.Stroke) -> Unit, private val onWritten: () -> Unit) {
    private var stroke: GlideTracker.Stroke? = null
    val isWaiting get() = stroke != null

    private val read = Runnable {
        val waited = stroke ?: return@Runnable
        stroke = null
        write(waited)
        onWritten()
    }

    fun onGlided(glided: GlideTracker.Stroke) {
        if (KiboDictionaryLoader.firstLoadOver) return write(glided)
        stroke = glided
        // The keys wait behind it, so not for ever: a large imported dictionary may take longer.
        handler.postDelayed(read, MAX_WAIT_MS)
        KiboDictionaryLoader.runAfterLoad { handler.post(read) }
    }

    fun forget() {
        stroke = null
    }

    private companion object {
        const val MAX_WAIT_MS = 2_000L
    }
}
