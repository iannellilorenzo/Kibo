package com.iannox.kibo.stickers.editor

import android.content.Context
import com.iannox.kibo.stickers.SoundTune
import com.iannox.kibo.stickers.StickerProject
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerEffect
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerPhoto
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.stickers.design.Travel

/** What a sticker is being made of, before it is one. */
internal class StickerDraft(context: Context) {
    /** Runs at every change. */
    var onChange: () -> Unit = {}

    /** What moves in the source: null for a still picture, or until it is known. */
    class Motion(
        val durationMs: Int,
        /** Whether the preview goes in the order chosen, or only forward. */
        val showsOrder: Boolean,
        /** Of a picture that does not move, under layers that do. */
        val isStill: Boolean = false
    )

    var motion: Motion? = null

    var design = StickerDesign(
        borderPct = MakerSettings.STICKER_BORDER_PCT.get(context),
        borderColor = MakerSettings.STICKER_BORDER_COLOR.get(context),
        background = MakerSettings.STICKER_BACKGROUND.get(context)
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

    /** What the sticker is made of, if it is more pictures. */
    var collage: Collage? = null
        set(value) {
            field = value
            if (value != null) follow(value)
            onChange()
        }

    /** Whether what the sticker is of has a sound. */
    var sourceSound = false
    val hasOwnSound get() = collage?.heard?.isNotEmpty() ?: sourceSound

    /** Whether it is a video that has it: what is only beside a sticker gives way to one [added]. */
    var isSoundOfVideo = false

    /** Whether its own can be heard under the one [added]. */
    val canMix get() = collage?.heard?.isNotEmpty() ?: isSoundOfVideo

    /** A sound of nothing in the sticker, in place of its own or over it. */
    var added: StickerProjects.Sound? = null
        set(value) {
            field = value
            onChange()
        }

    /** Its videos may now last more or less, or be silent. */
    private fun follow(collage: Collage) {
        val before = motion?.takeIf { !it.isStill } ?: return
        motion = Motion(collage.durationMs, before.showsOrder)
        if (clip.fromMs >= collage.durationMs) clip = clip.copy(fromMs = 0)
    }

    /** Whether the finger moves the pictures of [collage]: nothing else is then on show. */
    var arranging = false
        set(value) {
            field = value
            cell = -1
        }

    /** Which picture of [collage] is being changed; -1 for none. */
    var cell = -1
        set(value) {
            field = value
            swapping = false
        }

    /** Whether the next one touched trades places with that. */
    var swapping = false
        set(value) {
            field = value
            onChange()
        }

    /** For a finger on the [i]th picture. */
    fun touchCell(i: Int) {
        if (swapping && i != cell) collage = collage?.swapped(cell, i)
        cell = i
    }

    /** Whether the finger draws the outline of what to keep: the whole picture is then on show, with nothing in its way. */
    var drawing = false
        set(value) {
            field = value
            onChange()
        }

    /** Whether the finger takes away parts of the picture: nothing else is then on show. */
    var rubbing = false
        set(value) {
            field = value
            restoring = false
        }

    /** Whether it puts back what was taken away, instead. */
    var restoring = false
        set(value) {
            field = value
            onChange()
        }

    /** Whether the finger draws on the layer picked, a [StickerDrawing]. */
    var inking = false
        set(value) {
            field = value
            onChange()
        }

    /** Whether what moves the layer picked is for where its [Travel] ends. */
    var arriving = false
        set(value) {
            field = value
            onChange()
        }

    /** Whether a finger on the preview does more than place what is there, which takes more room. */
    val takesFinger get() = drawing || rubbing || inking || arranging

    /** Lets a finger on the preview do only what [tab] tells of: only there is it clear what it does. */
    fun turnTo(tab: MakerTab) {
        if (tab != MakerTab.LAYERS) picked = -1
        if (tab != MakerTab.SHAPE) {
            drawing = false
            rubbing = false
        }
        arranging = tab == MakerTab.COLLAGE
    }

    /** Which of the layers of [design] is being changed; -1 for none. */
    var picked = -1
        set(value) {
            field = value
            inking = false
            arriving = false
            onChange()
        }

    /** How large the sticker is on the screen, in pixels. */
    var shownWidth = 1f
    var shownHeight = 1f

    val shown get() = when {
        drawing -> StickerDesign(turn = design.turn, tone = design.tone)
        // All that can be touched, and still under the finger.
        rubbing -> StickerDesign(cut = design.cut, turn = design.turn, tone = design.tone, mask = design.mask.trimming(false))
        arranging -> StickerDesign(tone = design.tone)
        // All the time and all of it: a finger draws on what it sees.
        inking -> withLayer(picked) { copy(timing = StickerLayer.Timing(), travel = null) }
        else -> design
    }

    /** How long the sticker will go on for; null for a still one. */
    val lastsMs get() = motion?.let { clip.lastsMs(clip.count(it.durationMs.toLong())) }

    /** The same, for what moves without its layers. */
    val ownLastsMs get() = lastsMs.takeIf { motion?.isStill == false }

    val hasRoom get() = design.layers.size < MAX_LAYERS

    /** Makes a sticker that moves of a still picture. */
    fun moveStill(clip: StickerClip = StickerClip(lengthMs = STILL_MS)) {
        motion = Motion(StickerClip.MAX_MS, showsOrder = true, isStill = true)
        this.clip = clip.copy(withSound = this.clip.withSound, tune = this.clip.tune.takeIf { it != SoundTune() } ?: clip.tune)
    }

    fun keepStill() {
        motion = null
        clip = StickerClip(withSound = clip.withSound, tune = clip.tune)
    }

    /** A still picture moves for as long as there is something to see move. */
    fun setEffect(effect: StickerEffect?) {
        design = design.copy(effect = effect)
        if (effect != null && motion == null) moveStill()
        else if (motion?.isStill == true && !design.overMoves) keepStill()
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
        design = withLayer(index, change)
    }

    /** Of the layer picked, if it is one. */
    fun changeText(change: StickerText.() -> StickerText) = changeLayer(picked) { copy(content = (content as? StickerText)?.change() ?: content) }

    /** For what moves it: maybe only where it arrives. */
    fun changePlace(index: Int, change: StickerLayer.() -> StickerLayer) =
        changeLayer(index) { if (arriving && index == picked) atArrival(change) else change() }

    private fun withLayer(index: Int, change: StickerLayer.() -> StickerLayer) =
        design.copy(layers = design.layers.mapIndexed { i, layer -> if (i == index) layer.change() else layer })

    /** As long as the sticker, wherever that starts. */
    private val wholeClip get() = lastsMs?.let { clip.copy(fromMs = 0, lengthMs = it) }

    /** What can be made of other pictures too. */
    fun template() = StickerProject(finished().template(), wholeClip, caption = "")

    /** Of the last template used. */
    private var wornPace: StickerClip? = null

    /** The one of the pictures made together with this. Null to leave each as it is: that this one moves is not a reason for the others to. */
    fun pace() = if (motion?.isStill == false && !design.overMoves) wornPace else wholeClip

    /** Leaves which part of the picture, or of what moves in it, is kept. */
    fun wear(template: StickerProject) {
        picked = -1
        // One without leaves the one there was, as on what moves here.
        wornPace = template.clip ?: wornPace
        val own = clip.takeIf { motion?.isStill == false }
        val paced = StickerClip.paced(own, template.clip)
        when {
            paced == null -> keepStill()
            own == null -> moveStill(paced)
            else -> clip = paced
        }
        design = design.wearing(template.design)
    }

    /** The design to make the sticker with, which nothing on the screen draws with at the same time. */
    fun finished() = design.copy(mask = design.mask.copy(), layers = design.layers.filterNot { layer ->
        when (val content = layer.content) {
            is StickerText -> content.written.isBlank()
            is StickerDrawing -> content.isBlank
            is StickerPhoto -> false
        }
    }.map { it.copy(content = it.content.forAnotherThread()) })

    companion object {
        const val MAX_LAYERS = 10
        private const val STILL_MS = 3_000
    }
}
