package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerCut
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerFrame
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.stickers.design.StickerShade
import com.iannox.kibo.stickers.design.StickerTone
import com.iannox.kibo.stickers.design.StickerTurn
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.slider
import com.iannox.kibo.ui.titledChoice
import com.iannox.kibo.ui.toggleRow
import java.text.NumberFormat

/** A page of what can be changed of a [StickerDraft]. */
internal abstract class StickerSection(protected val activity: Activity, protected val draft: StickerDraft) {
    val view: LinearLayout = activity.column()

    /** Shows again what a finger on the preview may have changed. */
    abstract fun refresh()

    protected fun times(pct: Int): String = with(activity) {
        getString(R.string.times, NumberFormat.getInstance(resources.configuration.locales[0]).format(pct / 100.0))
    }

    protected fun View.below(dp: Int = 12) = apply {
        layoutParams = (layoutParams as? LinearLayout.LayoutParams ?: fullWidth()).apply { topMargin = activity.dp(dp) }
    }

    /** For a color that may be left to Kibo, or be none at all: 0, called [none]. */
    protected fun colorOr(none: Int, title: Int, current: Int, first: Int, onPick: (Int) -> Unit): View = with(activity) {
        column {
            var color = if (current != 0) current else first
            val swatches = colorSwatches(title, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, color) {
                color = it
                onPick(it)
            }, SWATCHES).apply {
                setPadding(0, dp(12), 0, 0)
                isVisible = current != 0
            }
            addView(rowTitle(getString(title)))
            addView(choiceButtons(listOf(false to getString(none), true to getString(R.string.color_picked)), current != 0, radiusDp = 20) { picked ->
                swatches.isVisible = picked
                onPick(if (picked) color else 0)
            }.below(8))
            addView(swatches)
        }
    }

    /** How wide the border of [design] is, and its color once there is one. */
    protected fun border(design: StickerDesign, onChange: (pct: Int, color: Int) -> Unit) =
        border(R.string.sticker_border, R.string.sticker_border_desc, design.borderPct, design.borderColor, onChange)

    protected fun border(title: Int, subtitle: Int, firstPct: Int, firstColor: Int, onChange: (pct: Int, color: Int) -> Unit): View = with(activity) {
        var pct = firstPct
        var color = firstColor
        val swatches = colorSwatches(R.string.sticker_border_color, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, color) {
            color = it
            onChange(pct, color)
        }, SWATCHES)
        swatches.isVisible = pct > 0
        column {
            addView(slider(title, subtitle, HeldValue(StickerDesign.BORDERS_PCT.first, StickerDesign.BORDERS_PCT.last, pct) {
                pct = it
                swatches.isVisible = pct > 0
                onChange(pct, color)
            }, step = 1, display = { if (it == 0) getString(R.string.filter_none) else "$it" }))
            addView(swatches.below(8))
        }
    }

    /** What gives it depth, if anything. */
    protected fun shade(first: StickerShade?, onChange: (StickerShade?) -> Unit): View = with(activity) {
        val rows = column()
        fun show(shade: StickerShade?) {
            rows.removeAllViews()
            for (some in evenRows((listOf(null) + StickerShade.Kind.entries).map { kind ->
                choiceButton(getString(kind?.label ?: R.string.frame_none), kind == shade?.kind) {
                    if (kind != shade?.kind) {
                        val picked = kind?.let { StickerShade(it) }
                        onChange(picked)
                        show(picked)
                    }
                }
            }, perRow = 4)) rows.addView(some)
            var now = shade ?: return
            fun add(title: Int, subtitle: Int, range: IntRange, value: Int, step: Int, display: (Int) -> String, write: StickerShade.(Int) -> StickerShade) =
                rows.addView(slider(title, subtitle, HeldValue(range.first, range.last, value) {
                    now = now.write(it)
                    onChange(now)
                }, step = step, display = display).below(6))
            if (now.kind != StickerShade.Kind.GLOW) {
                add(R.string.shade_direction, R.string.shade_direction_desc, 0..345, now.degrees, 15, { "$it°" }) { copy(degrees = it) }
                add(R.string.shade_distance, R.string.shade_distance_desc, StickerShade.DISTANCES_PCT, now.distancePct, 1, { "$it" }) { copy(distancePct = it) }
            }
            add(R.string.shade_soft, R.string.shade_soft_desc, StickerShade.SOFT_PCT, now.softPct, 1, { "$it" }) { copy(softPct = it) }
            add(R.string.shade_strength, R.string.shade_strength_desc, StickerShade.STRENGTHS_PCT, now.strengthPct, 5, { getString(R.string.percent, it) }) {
                copy(strengthPct = it)
            }
            rows.addView(colorSwatches(R.string.shade_color, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, now.color) {
                now = now.copy(color = it)
                onChange(now)
            }, SWATCHES).below(8))
        }
        show(first)
        column {
            addView(rowTitle(getString(R.string.shade)))
            addView(rows.below(8))
        }
    }

    /** What the picture of [design] is put in, if anything. */
    protected fun frame(design: StickerDesign, onChange: (StickerFrame?) -> Unit): View = with(activity) {
        column {
            val rows = column()
            fun show(frame: StickerFrame?) {
                rows.removeAllViews()
                evenRows((listOf(null) + StickerFrame.Kind.entries).map { kind ->
                    choiceButton(getString(kind?.label ?: R.string.frame_none), kind == frame?.kind) {
                        if (kind != frame?.kind) {
                            val picked = kind?.let { StickerFrame(it) }
                            onChange(picked)
                            show(picked)
                        }
                    }
                }).forEach(rows::addView)
                var now = frame ?: return
                val sizes = StickerFrame.SIZES_PCT
                rows.addView(slider(R.string.frame_size, R.string.frame_size_desc, HeldValue(sizes.first, sizes.last, now.sizePct) {
                    now = now.copy(sizePct = it)
                    onChange(now)
                }, step = 1, display = { "$it" }).below(6))
                rows.addView(colorSwatches(R.string.frame_color, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, now.color) {
                    now = now.copy(color = it)
                    onChange(now)
                }, SWATCHES).below(8))
            }
            show(design.frame)
            addView(rowTitle(getString(R.string.frame)))
            addView(rows.below(8))
        }
    }

    protected companion object {
        val SWATCHES = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFEB3B.toInt(), 0xFFFF5252.toInt(), 0xFF69F0AE.toInt(), 0xFF40C4FF.toInt()
        )
    }
}

/** What can be picked as the shape of a picture. */
internal enum class StickerShape(val label: Int, val frame: StickerCut.FrameShape? = null) {
    WHOLE(R.string.sticker_shape_whole),
    SQUARE(R.string.sticker_shape_square, StickerCut.FrameShape.SQUARE),
    ROUNDED(R.string.sticker_shape_rounded, StickerCut.FrameShape.ROUNDED),
    ROUND(R.string.sticker_shape_round, StickerCut.FrameShape.ROUND),
    HEART(R.string.sticker_shape_heart, StickerCut.FrameShape.HEART),
    STAR(R.string.sticker_shape_star, StickerCut.FrameShape.STAR),
    BY_HAND(R.string.sticker_shape_by_hand);

    companion object {
        fun of(cut: StickerCut) = when (cut) {
            is StickerCut.Outline -> BY_HAND
            is StickerCut.Frame -> entries.first { it.frame == cut.shape }
            else -> WHOLE
        }
    }
}

/** The part of the picture to keep, and what is around it. */
internal class StickerShapeSection(activity: Activity, draft: StickerDraft) : StickerSection(activity, draft) {
    private val cutRows = activity.column()
    private val shapeRows = activity.column()
    private val rubRows = activity.column()

    init {
        refresh()
        with(activity) {
            view.addView(choiceButtons(listOf(false to getString(R.string.rub_shape), true to getString(R.string.rub)), draft.rubbing, radiusDp = 20) {
                if (it) draft.drawing = false
                draft.rubbing = it
                refresh()
            })
            view.addView(shapeRows.below())
            view.addView(rubRows.below())
            shapeRows.addView(cutRows)
            shapeRows.addView(evenRows(listOf(
                choiceButton(getString(R.string.sticker_rotate), picked = false) { turn(StickerTurn::rotated, StickerCut::rotated) },
                choiceButton(getString(R.string.sticker_mirror), picked = false) { turn(StickerTurn::flipped, StickerCut::flipped) }
            ), perRow = 2).single())
            shapeRows.addView(border(draft.design) { pct, color ->
                KiboPrefs.STICKER_BORDER_PCT.set(this, pct)
                KiboPrefs.STICKER_BORDER_COLOR.set(this, color)
                draft.design = draft.design.copy(borderPct = pct, borderColor = color)
            }.below())
            shapeRows.addView(frame(draft.design) { draft.design = draft.design.copy(frame = it) }.below())
            shapeRows.addView(shade(draft.design.shade) { draft.design = draft.design.copy(shade = it) }.below())
            shapeRows.addView(colorOr(R.string.sticker_background_none, R.string.sticker_background, draft.design.background, 0xFFFFFFFF.toInt()) {
                KiboPrefs.STICKER_BACKGROUND.set(this, it)
                draft.design = draft.design.copy(background = it)
            }.below())
        }
    }

    override fun refresh() {
        shapeRows.isVisible = !draft.rubbing
        rubRows.isVisible = draft.rubbing
        if (draft.rubbing) showRub() else showCut()
    }

    private fun showRub() = with(activity) {
        // Made anew as a finger is lifted from the picture, they would close what else it may be on.
        if (rubRows.childCount > 0) return@with
        rubRows.addView(choiceButtons(listOf(false to getString(R.string.rub_erase), true to getString(R.string.rub_restore)), draft.restoring, radiusDp = 20) {
            draft.restoring = it
        })
        rubRows.addView(rowSubtitle(getString(R.string.rub_desc)).below(8))
        fun mask(change: StickerMask.() -> StickerMask) {
            draft.design = draft.design.run { copy(mask = mask.change()) }
        }
        rubRows.addView(evenRows(listOf(
            choiceButton(getString(R.string.rub_undo), picked = false) { mask { undone() } },
            choiceButton(getString(R.string.rub_erase_all), picked = false) { mask { plus(StickerMask.everything()) } },
            choiceButton(getString(R.string.rub_restore_all), picked = false) { mask { StickerMask(trims = trims) } }
        )).single().below(8))
        rubRows.addView(slider(R.string.rub_width, R.string.rub_width_desc, KiboPrefs.RUB_WIDTH_DP, step = 2, display = { "$it" }).below(6))
        rubRows.addView(slider(R.string.rub_soft, R.string.rub_soft_desc, KiboPrefs.RUB_SOFT_PCT, step = 5, display = { getString(R.string.percent, it) }).below())
        rubRows.addView(toggleRow(R.string.rub_glass, R.string.rub_glass_desc, materialSwitch(KiboPrefs.RUB_GLASS.get(this)) { KiboPrefs.RUB_GLASS.set(this, it) }).below())
        rubRows.addView(toggleRow(R.string.rub_trim, R.string.rub_trim_desc, materialSwitch(draft.design.mask.trims) { mask { trimming(it) } }).below())
    }

    private fun showCut() = with(activity) {
        val cut = draft.design.cut
        val shown = if (draft.drawing) StickerShape.BY_HAND else StickerShape.of(cut)
        cutRows.removeAllViews()
        for (some in evenRows(StickerShape.entries.map { choiceButton(getString(it.label), it == shown) { pick(it) } }, perRow = 4)) cutRows.addView(some)
        when {
            shown == StickerShape.BY_HAND -> cutRows.addView(rowSubtitle(getString(R.string.sticker_shape_draw), bottomDp = 8))
            cut is StickerCut.Frame -> cutRows.addView(slider(
                R.string.sticker_zoom, R.string.sticker_shape_drag, HeldValue(100, 500, (cut.zoom * 100).toInt()) {
                    (draft.design.cut as? StickerCut.Frame)?.let { frame -> draft.design = draft.design.copy(cut = frame.zoomed(it / 100f)) }
                }, step = 10, display = { getString(R.string.percent, it) }
            ).apply { setPadding(0, 0, 0, dp(10)) })
        }
    }

    /** Starts over with [shape], also when it is the one already picked. */
    private fun pick(shape: StickerShape) {
        val before = draft.design.cut as? StickerCut.Frame
        draft.design = draft.design.copy(cut = when {
            shape.frame == null -> StickerCut.Whole
            // Another shape around the same part.
            before != null && before.shape != shape.frame -> before.copy(shape = shape.frame)
            else -> StickerCut.Frame(shape.frame)
        })
        draft.drawing = shape == StickerShape.BY_HAND
        refresh()
    }

    private fun turn(turn: StickerTurn.() -> StickerTurn, cut: StickerCut.() -> StickerCut) {
        draft.design = draft.design.copy(turn = draft.design.turn.turn(), cut = draft.design.cut.cut())
    }
}

/** How its colors change. */
internal class StickerToneSection(activity: Activity, draft: StickerDraft) : StickerSection(activity, draft) {
    init {
        refresh()
    }

    override fun refresh(): Unit = with(activity) {
        view.removeAllViews()
        fun change(change: StickerTone.() -> StickerTone) {
            draft.design = draft.design.copy(tone = draft.design.tone.change())
        }
        val tone = draft.design.tone
        for (some in evenRows(StickerTone.Filter.entries.map {
            choiceButton(getString(it.label), it == tone.filter) {
                change { copy(filter = it) }
                refresh()
            }
        }, perRow = 4)) view.addView(some)
        fun add(title: Int, subtitle: Int, value: Int, write: StickerTone.(Int) -> StickerTone) = view.addView(
            slider(title, subtitle, HeldValue(-100, 100, value) { change { write(it) } }, step = 5, display = { if (it > 0) "+$it" else "$it" }).below()
        )
        add(R.string.tone_brightness, R.string.tone_brightness_desc, tone.brightness) { copy(brightness = it) }
        add(R.string.tone_contrast, R.string.tone_contrast_desc, tone.contrast) { copy(contrast = it) }
        add(R.string.tone_saturation, R.string.tone_saturation_desc, tone.saturation) { copy(saturation = it) }
        view.addView(actionButton(getString(R.string.tone_reset), accent = false) {
            change { StickerTone() }
            refresh()
        }.below())
    }
}

/** Which part of what moves to keep, and how it goes. */
internal class StickerMotionSection(activity: Activity, draft: StickerDraft) : StickerSection(activity, draft) {
    init {
        refresh()
    }

    override fun refresh(): Unit = with(activity) {
        view.removeAllViews()
        val motion = draft.motion
        if (motion == null || motion.isStill) return@with addStillRows(moves = motion != null)
        val clip = draft.clip
        val longest = minOf(clip.longestMs, motion.durationMs)
        view.addView(clipSliders(motion.durationMs, longest, minOf(clip.lengthMs, longest), clip.fromMs) { from, length ->
            draft.clip = draft.clip.copy(fromMs = from, lengthMs = length)
        })
        fun choice(title: Int, subtitle: Int, buttons: View) = view.addView(titledChoice(title, subtitle, buttons).below(16))
        choice(R.string.clip_speed, if (motion.hasSound) R.string.clip_speed_desc else R.string.clip_speed_silent_desc, choiceButtons(
            SPEEDS_PCT.map { it to times(it) }, clip.speedPct, radiusDp = 20
        ) { change { copy(speedPct = it) } })
        choice(R.string.clip_order, if (motion.showsOrder) R.string.clip_order_desc else R.string.clip_order_video_desc, choiceButtons(listOf(
            StickerClip.Order.FORWARD to getString(R.string.clip_forward),
            StickerClip.Order.BACKWARD to getString(R.string.clip_backward),
            StickerClip.Order.BOTH_WAYS to getString(R.string.clip_both_ways)
        ), clip.order, radiusDp = 20) { change { copy(order = it) } })
        view.addView(smoothness())
        if (motion.hasSound) {
            val sound = materialSwitch(clip.withSound) { draft.clip = draft.clip.copy(withSound = it) }
            view.addView(toggleRow(R.string.clip_sound, R.string.clip_sound_desc, sound).below(16))
        }
    }

    /** For a picture that does not move: whether what is over it does, and for how long. */
    private fun addStillRows(moves: Boolean) = with(activity) {
        view.addView(toggleRow(R.string.still_moves, R.string.still_moves_desc, materialSwitch(moves) { on ->
            if (on) draft.moveStill() else draft.keepStill()
            refresh()
        }))
        if (!moves) return@with
        view.addView(slider(R.string.clip_length, R.string.clip_length_desc, HeldValue(StickerClip.MIN_MS, StickerClip.MAX_MS, draft.clip.lengthMs) {
            draft.clip = draft.clip.copy(lengthMs = it)
        }, step = 100, display = { getString(R.string.seconds, it / 1000f) }).below(16))
        view.addView(smoothness())
    }

    private fun smoothness(): View = with(activity) {
        titledChoice(R.string.clip_smoothness, R.string.clip_smoothness_desc, choiceButtons(listOf(
            120 to getString(R.string.clip_smoothness_low),
            StickerClip.STEP_MS to getString(R.string.clip_smoothness_medium),
            50 to getString(R.string.clip_smoothness_high)
        ), draft.clip.stepMs, radiusDp = 20) { draft.clip = draft.clip.copy(stepMs = it) }).below(16)
    }

    /** With what changes how long it can be, which the sliders have to follow. */
    private fun change(change: StickerClip.() -> StickerClip) {
        draft.clip = draft.clip.change().fitted()
        refresh()
    }

    private companion object {
        val SPEEDS_PCT = listOf(25, 50, 75, 100, 150, 200, 300)
    }
}
