package com.iannox.kibo

import android.content.Context

/** What a sticker is being made of, before it is one. */
internal class StickerDraft(context: Context) {
    /** Runs at every change. */
    var onChange: () -> Unit = {}

    /** What moves in the source: null for a still picture, or until it is known. */
    class Motion(
        val durationMs: Int,
        val hasSound: Boolean,
        /** Whether the preview goes in the order chosen, or only forward. */
        val showsOrder: Boolean,
        /** Of a picture that does not move, under layers that do. */
        val isStill: Boolean = false
    )

    var motion: Motion? = null

    var design = StickerDesign(
        borderPct = KiboPrefs.STICKER_BORDER_PCT.get(context),
        borderColor = KiboPrefs.STICKER_BORDER_COLOR.get(context),
        background = KiboPrefs.STICKER_BACKGROUND.get(context)
    )
        set(value) {
            field = value
            onChange()
        }

    var clip = StickerClip()
        set(value) {
            field = value
            onChange()
        }

    /** Whether the finger draws the outline of what to keep: the whole picture is then on show, with nothing in its way. */
    var drawing = false
        set(value) {
            field = value
            onChange()
        }

    /** Which of the layers of [design] is being changed; -1 for none. */
    var picked = -1
        set(value) {
            field = value
            onChange()
        }

    val shown get() = if (drawing) StickerDesign(turn = design.turn, tone = design.tone) else design

    val hasRoom get() = design.layers.size < MAX_LAYERS

    /** Makes a sticker that moves of a still picture. */
    fun moveStill(clip: StickerClip = StickerClip(lengthMs = STILL_MS)) {
        motion = Motion(StickerClip.MAX_MS, hasSound = false, showsOrder = true, isStill = true)
        this.clip = clip
    }

    fun keepStill() {
        motion = null
        clip = StickerClip()
    }

    /** Over the others, and picked. */
    fun add(layer: StickerLayer) {
        val photo = layer.content as? StickerPhoto
        if (motion == null && photo?.moves == true) {
            moveStill(StickerClip(lengthMs = photo.picture.durationMs.coerceIn(StickerClip.MIN_MS, StickerClip.MAX_MS)))
        }
        design = design.copy(layers = design.layers + layer)
        picked = design.layers.lastIndex
    }

    fun changeLayer(index: Int, change: StickerLayer.() -> StickerLayer) {
        design = design.copy(layers = design.layers.mapIndexed { i, layer -> if (i == index) layer.change() else layer })
    }

    /** The design to make the sticker with, which nothing on the screen draws with at the same time. */
    fun finished() = design.copy(layers = design.layers.filterNot { it.content is StickerText && it.content.written.isBlank() }.map { layer ->
        val content = layer.content
        layer.copy(content = if (content is StickerPhoto) content.copy(picture = content.picture.copy()) else content)
    })

    private companion object {
        const val MAX_LAYERS = 10
        const val STILL_MS = 3_000
    }
}
