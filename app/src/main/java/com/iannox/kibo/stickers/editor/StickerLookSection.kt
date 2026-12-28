package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.Hues
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.stickers.design.TextFill
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.readableOn
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.slider
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.withButton
import kotlin.math.roundToInt

/** How the text picked is written: what its letters are made of, what is around them and their font. */
internal class StickerLookSection(activity: Activity, draft: StickerDraft, private val askPhoto: () -> Unit) : StickerSection(activity, draft) {
    private val fillRows = activity.column()
    private val edgeRows = activity.column()
    private val look get() = (draft.design.layers[draft.picked].content as StickerText).look

    init {
        with(activity) {
            view.addView(rowTitle(getString(R.string.text_fill)))
            view.addView(fillRows.below(8))
            view.addView(rowTitle(getString(R.string.sticker_text_style)).below())
            view.addView(edgeRows.below(8))
            view.addView(withButton(rowTitle(getString(R.string.theme_font)).apply { layoutParams = stretched() }, fontButton()).below())
            val capitals = materialSwitch(look.caps) {
                KiboPrefs.CAPTION_CAPS.set(this, it)
                change { copy(caps = it) }
            }
            view.addView(withButton(rowTitle(getString(R.string.sticker_text_caps)).apply { layoutParams = stretched() }, capitals).apply {
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { capitals.toggle() }
            }.below(6))
        }
        refresh()
    }

    override fun refresh() {
        showFill()
        showEdge()
    }

    private fun change(change: StickerText.Look.() -> StickerText.Look) = draft.changeText { copy(look = look.change()) }

    private fun percent(pct: Int): String = activity.getString(R.string.percent, pct)

    private fun swatches(title: Int, color: Int, onPick: (Int) -> Unit) =
        activity.colorSwatches(title, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, color, onPick), SWATCHES)

    private fun setFill(fill: TextFill) {
        change { copy(fill = fill) }
        showFill()
    }

    /** As it is by now: more than one slider changes it. */
    private inline fun <reified F : TextFill> changeFill(crossinline change: F.() -> TextFill) = change { copy(fill = (fill as F).change()) }

    private fun showFill(): Unit = with(activity) {
        fillRows.removeAllViews()
        val fill = look.fill
        fun kind(name: Int, picked: Boolean, onPick: () -> Unit) = choiceButton(getString(name), picked) { if (!picked) onPick() }
        fillRows.addView(evenRows(listOf(
            kind(R.string.text_fill_color, fill == TextFill.Plain) { setFill(TextFill.Plain) },
            kind(R.string.text_fill_gradient, fill is TextFill.Gradient) { setFill(TextFill.Gradient(Hues.SUNSET.colors)) },
            // In a color that neither the letters nor the black or white around them have.
            kind(R.string.text_fill_pattern, fill is TextFill.Pattern) { setFill(TextFill.Pattern(TextFill.Pattern.Kind.STRIPES, SWATCHES.first { it != look.color && it != Color.BLACK && it != Color.WHITE })) },
            kind(R.string.text_fill_photo, fill is TextFill.Photo, askPhoto)
        ), perRow = 4).single())
        when (fill) {
            TextFill.Plain -> fillRows.addView(letterColor(R.string.sticker_text_color).below(6))
            is TextFill.Gradient -> addGradient(fill)
            is TextFill.Pattern -> addPattern(fill)
            is TextFill.Photo -> addPhoto(fill)
        }
    }

    private fun letterColor(title: Int) = swatches(title, look.color) {
        KiboPrefs.CAPTION_COLOR.set(activity, it)
        change { copy(color = it) }
    }

    private fun LinearLayout.addColor(title: Int, swatches: View) {
        addView(activity.rowTitle(activity.getString(title)).below())
        addView(swatches.below(8))
    }

    private fun addGradient(fill: TextFill.Gradient) = with(activity) {
        val ready = Hues.entries.find { it.colors == fill.colors }
        evenRows(Hues.entries.map { hues ->
            choiceButton(getString(hues.label), hues == ready) { setFill(fill.copy(colors = hues.colors)) }
        } + choiceButton(getString(R.string.gradient_own), ready == null) {
            if (ready != null) setFill(fill.copy(colors = listOf(ready.colors.first(), ready.colors.last())))
        }).forEach(fillRows::addView)
        if (ready == null) {
            fillRows.addColor(R.string.gradient_first, swatches(R.string.gradient_first, fill.colors.first()) { changeFill<TextFill.Gradient> { copy(colors = listOf(it, colors.last())) } })
            fillRows.addColor(R.string.gradient_last, swatches(R.string.gradient_last, fill.colors.last()) { changeFill<TextFill.Gradient> { copy(colors = listOf(colors.first(), it)) } })
        }
        fillRows.addView(slider(R.string.gradient_angle, R.string.gradient_angle_desc, HeldValue(0, 345, fill.angle) {
            changeFill<TextFill.Gradient> { copy(angle = it) }
        }, step = 15, display = { "$it°" }).below())
    }

    private fun addPattern(fill: TextFill.Pattern) = with(activity) {
        evenRows(TextFill.Pattern.Kind.entries.map { kind ->
            choiceButton(getString(kind.label), kind == fill.kind) { setFill(fill.copy(kind = kind)) }
        }).forEach(fillRows::addView)
        fillRows.addColor(R.string.pattern_ground, letterColor(R.string.pattern_ground))
        fillRows.addColor(R.string.pattern_ink, swatches(R.string.pattern_ink, fill.ink) { changeFill<TextFill.Pattern> { copy(ink = it) } })
        val sizes = TextFill.Pattern.SIZES_PCT
        fillRows.addView(slider(R.string.pattern_size, R.string.pattern_size_desc, HeldValue(sizes.first, sizes.last, fill.sizePct) {
            changeFill<TextFill.Pattern> { copy(sizePct = it) }
        }, step = 10, display = ::percent).below())
    }

    private fun addPhoto(fill: TextFill.Photo) = with(activity) {
        fillRows.addView(evenRows(listOf(choiceButton(getString(R.string.text_photo_change), picked = false, onClick = askPhoto)), perRow = 1).single())
        fun add(title: Int, subtitle: Int, value: HeldValue, step: Int) =
            fillRows.addView(slider(title, subtitle, value, step, ::percent).below(6))
        add(R.string.sticker_zoom, R.string.text_photo_zoom_desc, HeldValue(100, (TextFill.Photo.MAX_ZOOM * 100).roundToInt(), (fill.zoom * 100).roundToInt()) {
            changeFill<TextFill.Photo> { copy(zoom = it / 100f) }
        }, step = 10)
        add(R.string.layer_across, R.string.text_photo_place_desc, HeldValue(0, 100, (fill.x * 100).roundToInt()) { changeFill<TextFill.Photo> { copy(x = it / 100f) } }, step = 5)
        add(R.string.layer_down, R.string.text_photo_place_desc, HeldValue(0, 100, (fill.y * 100).roundToInt()) { changeFill<TextFill.Photo> { copy(y = it / 100f) } }, step = 5)
    }

    private fun showEdge(): Unit = with(activity) {
        edgeRows.removeAllViews()
        val look = look
        edgeRows.addView(choiceButtons(StickerText.Style.entries.map { it to getString(it.label) }, look.style, radiusDp = 20) {
            KiboPrefs.CAPTION_STYLE.set(this, it.ordinal)
            change { copy(style = it) }
            showEdge()
        })
        if (look.style != StickerText.Style.PLAIN) {
            edgeRows.addView(colorOr(R.string.color_automatic, R.string.sticker_text_edge, look.edge, 0xFF000000.toInt()) {
                KiboPrefs.CAPTION_EDGE_COLOR.set(this, it)
                change { copy(edge = it) }
            }.below())
        }
        if (look.style != StickerText.Style.OUTLINE) return
        edgeRows.addView(thickness(look.edgePct) { change { copy(edgePct = it) } })
        for ((i, ring) in look.rings.withIndex()) {
            fun changeRing(change: StickerText.Ring.() -> StickerText.Ring) =
                change { copy(rings = rings.mapIndexed { at, one -> if (at == i) one.change() else one }) }
            edgeRows.addView(withButton(
                rowTitle(getString(R.string.text_ring_number, i + 2)).apply { layoutParams = stretched() },
                smallButton(getString(R.string.delete)) { setRings { filterIndexed { at, _ -> at != i } } }
            ).below(16))
            edgeRows.addView(swatches(R.string.text_ring_color, ring.color) { changeRing { copy(color = it) } }.below(8))
            edgeRows.addView(thickness(ring.pct) { changeRing { copy(pct = it) } })
        }
        if (look.rings.size < StickerText.MAX_RINGS) {
            // One that shows on the one before it.
            val last = look.rings.lastOrNull()?.color ?: look.shownEdge
            edgeRows.addView(evenRows(listOf(choiceButton(getString(R.string.text_ring_add), picked = false) {
                setRings { this + StickerText.Ring(readableOn(last)) }
            }), perRow = 1).single().below())
        }
    }

    private fun setRings(change: List<StickerText.Ring>.() -> List<StickerText.Ring>) {
        change { copy(rings = rings.change()) }
        showEdge()
    }

    private fun thickness(pct: Int, onChange: (Int) -> Unit) = activity.slider(
        R.string.text_ring_width, R.string.text_ring_width_desc,
        HeldValue(StickerText.RINGS_PCT.first, StickerText.RINGS_PCT.last, pct, onChange), step = 1, display = { "$it" }
    ).below()

    private fun fontButton(): Button = with(activity) {
        val fonts = listOf(StickerText.MEME_FONT to getString(R.string.sticker_text_font_meme)) + KeyFonts.all(this)
        var picked = fonts.indexOfFirst { it.first == look.font }.coerceAtLeast(0)
        lateinit var button: Button
        button = smallButton(fonts[picked].second) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.theme_font))
                .setSingleChoiceItems(fonts.map { it.second }.toTypedArray(), picked) { dialog, i ->
                    picked = i
                    val (font, name) = fonts[i]
                    button.text = name
                    KiboPrefs.CAPTION_FONT.set(this, font)
                    change { copy(font = font, typeface = StickerText.typeface(activity, font)) }
                    dialog.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .showStyled()
        }
        button
    }
}
