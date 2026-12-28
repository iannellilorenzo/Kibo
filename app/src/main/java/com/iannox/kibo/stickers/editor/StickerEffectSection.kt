package com.iannox.kibo.stickers.editor

import android.app.Activity
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.Hues
import com.iannox.kibo.stickers.design.StickerEffect
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.slider
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.withButton

/** What moves all over the sticker. */
internal class StickerEffectSection(
    activity: Activity,
    draft: StickerDraft,
    private val askEmoji: (onPick: (String) -> Unit) -> Unit
) : StickerSection(activity, draft) {
    init {
        refresh()
    }

    private fun set(effect: StickerEffect?) {
        draft.setEffect(effect)
        refresh()
    }

    /** Without showing the rows again, for what is still under the finger. */
    private fun change(change: StickerEffect.() -> StickerEffect) = draft.setEffect(draft.design.effect?.change())

    override fun refresh(): Unit = with(activity) {
        view.removeAllViews()
        val effect = draft.design.effect
        evenRows((listOf(null) + StickerEffect.Kind.entries).map { kind ->
            choiceButton(getString(kind?.label ?: R.string.effect_none), kind == effect?.kind) {
                // Another one keeps how many there are, how large and how fast.
                if (kind != effect?.kind) set(kind?.let { effect?.copy(kind = it, colors = it.colors) ?: StickerEffect(it, emoji = KiboPrefs.getInkEmoji(this)) })
            }
        }).forEach(view::addView)
        if (effect == null) return@with view.addView(rowSubtitle(getString(R.string.effect_hint)))
        if (effect.kind == StickerEffect.Kind.EMOJI) view.addView(withButton(
            rowTitle(getString(R.string.effect_emoji_pick)).apply { layoutParams = stretched() },
            smallButton(effect.emoji) { askEmoji { set(draft.design.effect?.copy(emoji = it)) } }
        ).below(6)) else addColors(effect)
        fun add(title: Int, subtitle: Int, range: IntRange, value: Int, step: Int, write: StickerEffect.(Int) -> StickerEffect, display: (Int) -> String) =
            view.addView(slider(title, subtitle, HeldValue(range.first, range.last, value) { change { write(it) } }, step, display).below())
        fun percent(pct: Int) = getString(R.string.percent, pct)
        add(R.string.effect_amount, R.string.effect_amount_desc, StickerEffect.AMOUNTS, effect.amount, 5, { copy(amount = it) }, { "$it" })
        add(R.string.effect_speed, R.string.effect_speed_desc, StickerEffect.SPEEDS_PCT, effect.speedPct, 25, { copy(speedPct = it) }, ::percent)
        add(R.string.effect_size, R.string.effect_size_desc, StickerEffect.SIZES_PCT, effect.sizePct, 10, { copy(sizePct = it) }, ::percent)
        view.addView(toggleRow(R.string.effect_over, R.string.effect_over_desc, materialSwitch(effect.overLayers) { change { copy(overLayers = it) } }).below())
        view.addView(toggleRow(R.string.effect_inside, R.string.effect_inside_desc, materialSwitch(effect.inside) { change { copy(inside = it) } }).below())
    }

    private fun addColors(effect: StickerEffect) = with(activity) {
        view.addView(rowTitle(getString(R.string.effect_colors)).below(6))
        val single = effect.colors.singleOrNull()
        val rows = evenRows(listOf(choiceButton(getString(R.string.effect_one_color), single != null) {
            if (single == null) set(effect.copy(colors = effect.colors.take(1)))
        }) + Hues.entries.map { hues ->
            choiceButton(getString(hues.label), hues.colors == effect.colors) { set(draft.design.effect?.copy(colors = hues.colors)) }
        })
        rows.first().below(8)
        rows.forEach(view::addView)
        if (single != null) view.addView(colorSwatches(R.string.effect_colors, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, single) {
            change { copy(colors = listOf(it)) }
        }, SWATCHES).below(6))
    }
}
