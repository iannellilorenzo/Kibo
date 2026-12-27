package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ScrollView

/**
 * Asks which part of a [video] to take and how it goes, without its sound: at first [lengthMs] of it. What it plays in is
 * for the screen to pause, until [onClose].
 */
internal fun Activity.askClip(
    video: Uri,
    durationMs: Int,
    title: Int,
    lengthMs: Int = StickerClip.DEFAULT_MS,
    onClose: () -> Unit = {},
    onPick: (StickerClip) -> Unit
): ClipPlayer {
    val draft = StickerDraft(this).apply {
        motion = StickerDraft.Motion(durationMs, hasSound = false, showsOrder = false)
        clip = StickerClip(lengthMs = minOf(lengthMs, durationMs), withSound = false)
    }
    val preview = VideoFrames(this, video) {}
    fun play() = draft.clip.let { preview.player.play(it.fromMs, it.sourceLengthMs(it.count(durationMs.toLong())), it.speedPct) }
    preview.player.setSound(false)
    draft.onChange = ::play
    play()
    AlertDialog.Builder(this)
        .setTitle(getString(title))
        .setView(ScrollView(this).apply {
            addView(column {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(FrameLayout(context).apply { addView(preview, FrameLayout.LayoutParams(1, 1, Gravity.CENTER)) }, fullWidth(dp(180)))
                addView(StickerMotionSection(this@askClip, draft).view)
            })
        })
        .setPositiveButton(getString(R.string.set)) { _, _ -> onPick(draft.clip) }
        .setNegativeButton(getString(R.string.cancel), null)
        .setOnDismissListener {
            preview.player.release()
            onClose()
        }
        .showStyled()
    return preview.player
}
