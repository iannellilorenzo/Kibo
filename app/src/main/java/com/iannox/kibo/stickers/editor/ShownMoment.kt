package com.iannox.kibo.stickers.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerLayer

/** Which moment of what moves the preview shows, as the time goes by. */
internal class ShownMoment(private val draft: StickerDraft) {
    /** What the picture on show is taken from, if it goes by itself. */
    var moving: MovingPicture? = null
        private set
    private var scale = 1f

    /** What the picture on show has, of a collage. */
    private var drawn: Collage? = null
    private var moments: Pair<StickerClip, List<Int>>? = null

    /** The moment of [moving] on show. */
    var ms = 0
        private set

    private var startedAt = 0L
    private val sinceStart get() = SystemClock.uptimeMillis() - startedAt

    /** From its first moment. */
    fun restart() {
        startedAt = SystemClock.uptimeMillis()
    }

    /** What the picture on show comes from, if it is a video. */
    var player: ClipPlayer? = null

    /** The picture that is to show the moments of [moving]. */
    fun start(moving: MovingPicture?): Bitmap? {
        this.moving = moving
        drawn = null
        moments = null
        scale = if (moving == null) 1f else minOf(1f, MAX_PX / maxOf(moving.width, moving.height))
        return moving?.let {
            Bitmap.createBitmap((it.width * scale).toInt().coerceAtLeast(1), (it.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        }
    }

    /** Where what is on show is, of all the sticker will last; null for a still one. */
    fun now(): StickerLayer.Moment? {
        val motion = draft.motion ?: return null
        val clip = draft.clip
        val count = clip.count(motion.durationMs.toLong())
        val steps = clip.steps(count)
        val player = player ?: return StickerLayer.Moment((sinceStart / clip.stepMs % steps).toInt(), steps, clip.stepMs)
        // A video only plays forward: every other time stands for the way back.
        val before = if (clip.order == StickerClip.Order.BOTH_WAYS && player.laps % 2 == 1) count else 0
        return StickerLayer.Moment((before + player.playedMs / clip.stepMs).coerceAtMost(steps - 1), steps, clip.stepMs)
    }

    /** Draws [moment] on [picture]. In how long the next one is, in ms; null if it goes by itself no more. */
    fun drawOn(picture: Bitmap, moment: StickerLayer.Moment?): Long? {
        val moving = moving ?: return null
        val clip = draft.clip
        // A collage that does not move is drawn again only as it changes.
        if (moving.durationMs == 0 && drawn === draft.collage) return null
        drawn = draft.collage
        picture.eraseColor(0)
        val canvas = Canvas(picture).apply { scale(scale, scale) }
        if (moving.durationMs == 0) {
            moving.draw(canvas, 0)
            return null
        }
        ms = if (moment == null || clip.keepsAll(moving.durationMs) && !draft.design.overMoves) {
            (sinceStart % moving.durationMs.coerceAtLeast(1)).toInt()
        } else if (moving.goesBack) {
            momentsOf(clip, moving)[moment.step]
        } else {
            clip.sourceMs(moment.step % clip.count(moving.durationMs.toLong()))
        }
        moving.draw(canvas, ms)
        return minOf(clip.stepMs, StickerClip.STEP_MS).toLong()
    }

    private fun momentsOf(clip: StickerClip, moving: MovingPicture): List<Int> {
        moments?.let { (of, kept) -> if (of == clip) return kept }
        return clip.moments(moving.durationMs).also { moments = clip to it }
    }

    private companion object {
        const val MAX_PX = 1024f
    }
}
