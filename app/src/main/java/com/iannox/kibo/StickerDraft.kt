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
        val showsOrder: Boolean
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

    /** Which of the texts of [design] is being changed; -1 for none. */
    var picked = -1
        set(value) {
            field = value
            onChange()
        }

    val shown get() = if (drawing) StickerDesign(turn = design.turn, tone = design.tone) else design

    fun changeText(index: Int, change: StickerText.() -> StickerText) {
        design = design.copy(texts = design.texts.mapIndexed { i, text -> if (i == index) text.change() else text })
    }

    /** The design to make the sticker with, which nothing on the screen draws with at the same time. */
    fun finished() = design.copy(texts = design.texts.filter { it.written.isNotBlank() }.map { it.copy() })
}
