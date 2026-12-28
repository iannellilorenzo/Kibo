package com.iannox.kibo.clipboard

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.editor.ClipPlayer
import com.iannox.kibo.stickers.editor.StickerDraft
import com.iannox.kibo.stickers.editor.StickerMotionSection
import com.iannox.kibo.stickers.editor.VideoFrames
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.showStyled

/**
 * Asks which part of a [video] to take and how it goes, without its sound: at first as in [first]. What it plays in is
 * for the screen to pause, until [onClose].
 */
internal fun Activity.askClip(
    video: Uri,
    durationMs: Int,
    title: Int,
    first: StickerClip = StickerClip(withSound = false),
    onClose: () -> Unit = {},
    onPick: (StickerClip) -> Unit
): ClipPlayer {
    val draft = StickerDraft(this).apply {
        motion = StickerDraft.Motion(durationMs, hasSound = false, showsOrder = false)
        clip = first.copy(lengthMs = minOf(first.lengthMs, durationMs))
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
