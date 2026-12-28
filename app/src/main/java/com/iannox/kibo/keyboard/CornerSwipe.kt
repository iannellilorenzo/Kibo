package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.ui.Timer

/** The quick swipe up that types a letter's corner character, and the preview that tells it would. */
internal class CornerSwipe(
    private val keyboard: TouchedKeyboard,
    private val altKeys: AltKeys,
    private val glide: GlideGesture,
    private val timer: Timer
) {
    private var enabled = true
    private var previewEnabled = true
    private var keyPreviewsEnabled = true

    private val swipe = SwipeUpTracker()
    private val previewExpiry = Runnable { if (swipe.pointerId != -1) retractPreview() }

    /** Where the finger landed. */
    val downX get() = swipe.downX
    val downY get() = swipe.downY

    fun reloadPreferences(context: Context) {
        enabled = KeyboardSettings.SWIPE_UP_ALTERNATE.get(context)
        previewEnabled = KeyboardSettings.SWIPE_UP_PREVIEW.get(context)
        keyPreviewsEnabled = KeyboardSettings.KEY_PREVIEW.get(context)
    }

    /** A finger landed on [key], [possible] if it may swipe up. */
    fun await(pointerId: Int, key: Int, x: Float, y: Float, time: Long, possible: Boolean) {
        if (enabled && possible) {
            swipe.arm(pointerId, key, x, y, time)
            // A finger held still sends no moves, so the preview could outlive the flick window.
            timer.cancel(previewExpiry)
            if (previewEnabled) timer.start(previewExpiry, SwipeUpTracker.MAX_MS)
        } else {
            swipe.disarm()
            // With key previews on, this finger's key already took the popup over.
            if (swipe.previewShown && !keyPreviewsEnabled) keyboard.hidePreview()
            swipe.previewShown = false
        }
    }

    fun move(finger: FingerMove) {
        if (finger.pointerId != swipe.pointerId) return
        swipe.track(finger)
        if (previewEnabled) preview(finger.x, finger.y, finger.time)
    }

    /** The character that lifting the finger there types, if it swiped up. */
    fun end(pointerId: Int, x: Float, y: Float, time: Long): Char? {
        if (pointerId != swipe.pointerId) return null
        swipe.disarm()
        return charAt(x, y, time)
    }

    fun forget() = swipe.disarm()

    fun forget(pointerId: Int) {
        if (pointerId == swipe.pointerId) swipe.disarm()
    }

    /** [text] stands in for the key's own, and shows even with key previews off. */
    fun showPreview(key: Int, text: String? = null) {
        if ((keyPreviewsEnabled || text != null) && !altKeys.isShowing) keyboard.showPreview(key, text)
    }

    // Shown only while lifting the finger would type it: drifting aside or taking too long takes it back.
    private fun preview(x: Float, y: Float, time: Long) {
        val char = charAt(x, y, time) ?: return retractPreview()
        if (!swipe.previewShown || !keyboard.previewShowing) showPreview(swipe.keyIdx, char.toString())
        swipe.previewShown = true
    }

    private fun retractPreview() {
        if (!swipe.previewShown) return
        swipe.previewShown = false
        if (glide.isActive || !keyPreviewsEnabled) keyboard.hidePreview() else showPreview(swipe.keyIdx)
    }

    private fun charAt(x: Float, y: Float, time: Long): Char? {
        val key = swipe.keyIdx
        if (keyboard.codeOf(key) == 0) return null
        if (!swipe.completesAt(x, y, time, keyboard.keyWidth(key), keyboard.keyHeight(key))) return null
        return keyboard.cornerCharOf(key)
    }
}
