package com.iannox.kibo.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log

private val mainThread by lazy { Handler(Looper.getMainLooper()) }

/** On the main thread, unless the screen is gone by then. */
internal fun Activity.ifStillOpen(block: () -> Unit) = runOnUiThread { if (!isDestroyed) block() }

/**
 * Does [work] off the main thread and hands what it made over to [done] on it: null if it failed.
 * Once the screen is gone nobody is told, unless what [done] does matters [evenIfGone].
 */
internal fun <T> Activity.inBackground(work: () -> T?, evenIfGone: Boolean = false, done: (T?) -> Unit) =
    offMainThread(work) { if (evenIfGone || !isDestroyed) done(it) }

/** The same for the keyboard, which is no screen that may be gone. */
internal fun <T> offMainThread(work: () -> T?, done: (T?) -> Unit) = Thread {
    val made = orNull(work)
    mainThread.post { done(made) }
}.start()

/**
 * Null for what can not be done. The files of others may be broken, no longer there, or made to be
 * too much for the memory or the stack, which are no exceptions.
 */
internal inline fun <T> orNull(work: () -> T?): T? = try {
    work()
} catch (failure: Throwable) {
    Log.w("Kibo", "Given up", failure)
    null
}
