package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** What is over a sticker: which layers, and how the picked one looks. [ask] lets the user pick what a new one shows. */
internal class StickerLayersSection(activity: Activity, draft: StickerDraft, private val ask: Ask) : StickerSection(activity, draft) {
    interface Ask {
        fun forEmoji(onPick: (String) -> Unit)
        /** It gets there later, when this may no longer be on show. */
        fun forPicture(kind: StickerPhoto.Kind)
    }

    /** Where the picked one is and how large: a finger on the preview changes it too. */
    private val placeRows = activity.column()
    private val curveRows = activity.column()

    init {
        show()
    }

    /** What belongs to the picked layer, or how to have one. */
    fun show(): Unit = with(activity) {
        view.removeAllViews()
        // Only what it takes, for all of it to be in sight of the sticker.
        if (draft.inking) return@with addInkRows()
        val layers = draft.design.layers
        if (draft.hasRoom) evenRows(listOf(
            choiceButton(getString(R.string.layer_add_text), picked = false, onClick = ::addText),
            choiceButton(getString(R.string.layer_add_emoji), picked = false) { ask.forEmoji { add(StickerText.emoji(it)) } },
            choiceButton(getString(R.string.layer_add_drawing), picked = false, onClick = ::addDrawing),
            choiceButton(getString(R.string.layer_add_photo), picked = false) { ask.forPicture(StickerPhoto.Kind.PHOTO) },
            choiceButton(getString(R.string.layer_add_video), picked = false) { ask.forPicture(StickerPhoto.Kind.VIDEO) },
            choiceButton(getString(R.string.layer_add_sticker), picked = false) { ask.forPicture(StickerPhoto.Kind.STICKER) }
        )).forEach(view::addView)
        evenRows(layers.mapIndexed { i, layer ->
            choiceButton(nameOf(layer.content), i == draft.picked) { pick(if (i == draft.picked) -1 else i) }
        }).forEach(view::addView)
        val layer = layers.getOrNull(draft.picked)
        view.addView(rowSubtitle(getString(if (layer == null) R.string.layer_desc_none else R.string.layer_desc_picked), bottomDp = 4))
        if (layer == null) return@with
        if (layer.content is StickerDrawing) view.addView(inkOrMove())
        val words = layer.words
        if (words != null) view.addView(textField(words).also { if (words.written.isEmpty()) it.write() })
        view.addView(placeRows)
        refresh()
        if (words != null) {
            view.addView(curveRows)
            addLook(words.look)
        }
        (layer.content as? StickerPhoto)?.let { addPhotoRows(it) }
        view.addView(slider(R.string.layer_opacity, R.string.layer_opacity_desc, HeldValue(10, 100, layer.opacityPct) {
            change { copy(opacityPct = it) }
        }, step = 5, display = { getString(R.string.percent, it) }).below())
        val lastsMs = draft.lastsMs
        if (lastsMs != null) addTiming(layer, lastsMs) else view.addView(rowSubtitle(getString(R.string.layer_still)).below())
        val order = if (layers.size == 1) emptyList() else listOf(
            choiceButton(getString(R.string.layer_behind), picked = false) { swap(-1) },
            choiceButton(getString(R.string.layer_in_front), picked = false) { swap(1) }
        )
        val buttons = order + choiceButton(getString(R.string.delete), picked = false, onClick = ::delete)
        view.addView(evenRows(buttons, perRow = buttons.size).single().below(16))
    }

    /** Null for one without words to write. */
    private val StickerLayer.words get() = (content as? StickerText)?.takeIf { !it.isEmoji }

    private fun nameOf(content: StickerLayer.Content) = when (content) {
        is StickerText -> content.written.trim().ifEmpty { activity.getString(R.string.layer_text) }
        is StickerPhoto -> activity.getString(content.kind.label)
        is StickerDrawing -> activity.getString(R.string.layer_drawing)
    }

    fun pick(index: Int) {
        draft.picked = index
        show()
    }

    private fun addText() {
        // As memes have them: one at the top, the other at the bottom.
        val y = listOf(0f, 1f).find { place -> draft.design.layers.none { it.words != null && it.y == place } } ?: 0.5f
        add(StickerLayer(StickerText("", StickerText.lastLook(activity)), y = y, sizePct = KiboPrefs.CAPTION_SIZE_PCT.get(activity)))
    }

    private fun addDrawing() {
        draft.add(StickerLayer(StickerDrawing()))
        draft.inking = true
        show()
    }

    /** Whether a finger on the preview draws, or moves what is drawn. */
    private fun inkOrMove(): View = with(activity) {
        choiceButtons(listOf(true to getString(R.string.ink_draw), false to getString(R.string.ink_move)), draft.inking, radiusDp = 20) {
            draft.inking = it
            show()
        }.below(0)
    }

    private fun addInkRows() = with(activity) {
        view.addView(inkOrMove())
        val brushes = column()
        fun showBrushes() {
            brushes.removeAllViews()
            evenRows(Brush.entries.map { brush ->
                choiceButton(getString(brush.label), brush.ordinal == KiboPrefs.INK_BRUSH.get(this)) {
                    KiboPrefs.INK_BRUSH.set(this, brush.ordinal)
                    showBrushes()
                }
            }).forEach(brushes::addView)
        }
        showBrushes()
        view.addView(brushes.below())
        view.addView(colorSwatches(R.string.ink_color, KiboPrefs.INK_COLOR, SWATCHES).below(6))
        view.addView(evenRows(listOf(
            choiceButton(getString(R.string.drawing_undo), picked = false) { changeStrokes { dropLast(1) } },
            choiceButton(getString(R.string.drawing_wipe), picked = false) { changeStrokes { emptyList() } }
        ), perRow = 2).single().below())
        view.addView(slider(R.string.ink_width, R.string.ink_width_desc, KiboPrefs.INK_WIDTH_DP, step = 1, display = { "$it" }).below())
    }

    private fun changeStrokes(change: List<Stroke>.() -> List<Stroke>) = change {
        StickerDrawing.Sheet(this, draft.shownWidth, draft.shownHeight).holding((content as StickerDrawing).strokes.change())
    }

    private fun add(layer: StickerLayer) {
        draft.add(layer)
        show()
    }

    private fun delete() {
        val index = draft.picked
        draft.picked = -1
        draft.design = draft.design.copy(layers = draft.design.layers.filterIndexed { i, _ -> i != index })
        show()
    }

    /** With the one [by] places over it. */
    private fun swap(by: Int) {
        val from = draft.picked
        val to = from + by
        val layers = draft.design.layers.toMutableList()
        if (to !in layers.indices) return
        layers[from] = layers[to].also { layers[to] = layers[from] }
        draft.design = draft.design.copy(layers = layers)
        pick(to)
    }

    private fun change(change: StickerLayer.() -> StickerLayer) = draft.changeLayer(draft.picked, change)

    private fun changeText(change: StickerText.() -> StickerText) = change { copy(content = (content as StickerText).change()) }

    private fun changePhoto(change: StickerDesign.() -> StickerDesign) =
        change { copy(content = (content as StickerPhoto).run { copy(design = design.change()) }) }

    private fun textField(text: StickerText) = activity.writingField(R.string.sticker_text_hint, text.written, R.color.key_bg).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        maxLines = 3
        filters = arrayOf(InputFilter.LengthFilter(StickerText.MAX_LENGTH))
        layoutParams = fullWidth()
        onTextChanged { changeText { copy(written = it) } }
    }

    /** With the keyboard open, once it is on the screen. */
    private fun EditText.write() = post {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
    }

    override fun refresh(): Unit = with(activity) {
        val layer = draft.design.layers.getOrNull(draft.picked) ?: return@with
        val isText = layer.words != null
        if (isText) KiboPrefs.CAPTION_SIZE_PCT.set(this, layer.sizePct)
        showCurve()
        placeRows.removeAllViews()
        val travel = layer.travel.takeIf { draft.motion != null }
        if (travel != null) {
            val ends = listOf(false to getString(R.string.travel_start), true to getString(R.string.travel_end))
            placeRows.addView(titledChoice(R.string.travel_ends, R.string.travel_ends_desc, choiceButtons(ends, draft.arriving, radiusDp = 20) {
                draft.arriving = it
                refresh()
            }).below())
        }
        placeRows.addView(slider(
            R.string.layer_size, if (layer.content.staysInside) R.string.layer_size_desc else R.string.layer_size_photo_desc,
            HeldValue(StickerLayer.SIZES_PCT.first, StickerLayer.SIZES_PCT.last, layer.sizePct) {
                if (isText) KiboPrefs.CAPTION_SIZE_PCT.set(this, it)
                change { copy(sizePct = it) }
            }, step = 5, display = { getString(R.string.percent, it) }
        ).below())
        placeRows.addView(slider(
            R.string.layer_angle, R.string.layer_angle_desc,
            HeldValue(-180, 180, layer.angle.toInt()) { change { copy(angle = it.toFloat()) } }, step = 5, display = { "$it°" }
        ).below())
        // Also for those who can not drag it there. What may go past the edges would be half out against them.
        val (top, bottom) = if (layer.content.staysInside) 0f to 1f else 0.25f to 0.75f
        val (x, y) = if (travel != null && draft.arriving) travel.x to travel.y else layer.x to layer.y
        placeRows.addView(evenRows(listOf(top to R.string.place_top, 0.5f to R.string.place_middle, bottom to R.string.place_bottom).map { (place, name) ->
            choiceButton(getString(name), x == 0.5f && y == place) {
                draft.changePlace(draft.picked) { copy(x = 0.5f, y = place) }
                refresh()
            }
        }).single().below())
    }

    private fun showCurve(): Unit = with(activity) {
        val text = draft.design.layers.getOrNull(draft.picked)?.words ?: return
        curveRows.removeAllViews()
        val isBent = text.curve != TextBend.Curve.NONE
        curveRows.addView(titledChoice(
            R.string.curve, if (isBent) R.string.curve_desc_drag else R.string.curve_desc,
            choiceButtons(TextBend.Curve.entries.map { it to getString(it.label) }, text.curve, radiusDp = 20) { curve ->
                change {
                    val bent = copy(content = (content as StickerText).copy(curve = curve, bendPct = if (curve == TextBend.Curve.RING) 100 else 50))
                    // Around the middle of the sticker, or it would be along none of its edges.
                    if (curve == TextBend.Curve.RING) bent.copy(x = 0.5f, y = 0.5f) else bent
                }
                refresh()
            }
        ).below(16))
        fun percent(pct: Int) = getString(R.string.percent, pct)
        if (text.curve == TextBend.Curve.RING) {
            val ends = listOf(true to getString(R.string.place_top), false to getString(R.string.place_bottom))
            curveRows.addView(choiceButtons(ends, text.bendPct > 0, radiusDp = 20) { onTop ->
                changeText { copy(bendPct = abs(bendPct) * (if (onTop) 1 else -1)) }
            }.below(8))
            curveRows.addView(slider(R.string.curve_ring_size, R.string.curve_ring_size_desc, HeldValue(TextBend.MIN_RING_PCT, 100, abs(text.bendPct)) {
                changeText { bent(it.toFloat()) }
            }, step = 5, display = ::percent).below())
        } else if (isBent) {
            curveRows.addView(slider(R.string.travel_bend, R.string.travel_bend_desc, HeldValue(-100, 100, text.bendPct) {
                changeText { bent(it.toFloat()) }
            }, step = 5, display = ::percent).below())
        }
    }

    private fun addPhotoRows(photo: StickerPhoto) = with(activity) {
        if (draft.motion != null && photo.picture.durationMs > 0) {
            val speeds = SPEEDS_PCT.map { it to if (it == 0) getString(R.string.layer_speed_still) else times(it) }
            view.addView(titledChoice(R.string.clip_speed, R.string.layer_speed_desc, choiceButtons(speeds, photo.speedPct, radiusDp = 20) {
                change { copy(content = (content as StickerPhoto).copy(speedPct = it)) }
            }).below())
        }
        val design = photo.design
        view.addView(rowTitle(getString(R.string.sticker_tab_shape)).below())
        val shapes = column()
        fun showShapes() {
            val cut = (draft.design.layers[draft.picked].content as StickerPhoto).design.cut
            shapes.removeAllViews()
            evenRows(StickerShape.entries.filter { it != StickerShape.BY_HAND }.map { shape ->
                choiceButton(getString(shape.label), shape == StickerShape.of(cut)) {
                    // The sliders may have moved it since these were shown.
                    changePhoto { copy(cut = shape.frame?.let(this.cut::shaped) ?: StickerCut.Whole) }
                    showShapes()
                }
            }).forEach(shapes::addView)
            if (cut is StickerCut.Frame) addFraming(shapes, photo.picture, cut)
        }
        showShapes()
        view.addView(shapes.below(8))
        view.addView(evenRows(listOf(choiceButton(getString(R.string.sticker_mirror), picked = false) {
            changePhoto { copy(turn = turn.flipped(), cut = cut.flipped()) }
            showShapes()
        }), perRow = 1).single())
        view.addView(border(design) { pct, color -> changePhoto { copy(borderPct = pct, borderColor = color) } }.below())
        view.addView(frame(design) { changePhoto { copy(frame = it) } }.below())
    }

    /** Which part of [picture] is in its shape: on the preview, fingers move the whole layer. */
    private fun addFraming(rows: LinearLayout, picture: LayerPicture, cut: StickerCut.Frame) = with(activity) {
        val (across, down) = cut.place(picture.width, picture.height)
        var framed = cut
        var acrossPct = (across * 100).roundToInt()
        var downPct = (down * 100).roundToInt()
        fun frame() {
            // At any zoom, the sliders go from an edge of the picture to the other.
            framed = framed.placed(acrossPct / 100f, downPct / 100f, picture.width, picture.height)
            changePhoto { copy(cut = framed) }
        }
        fun percent(pct: Int) = getString(R.string.percent, pct)
        rows.addView(slider(R.string.sticker_zoom, R.string.layer_zoom_desc, HeldValue(100, 500, (cut.zoom * 100).roundToInt()) {
            framed = framed.zoomed(it / 100f)
            frame()
        }, step = 10, display = ::percent).below(6))
        rows.addView(slider(R.string.layer_across, R.string.layer_framing_desc, HeldValue(0, 100, acrossPct) {
            acrossPct = it
            frame()
        }, step = 5, display = ::percent).below(6))
        rows.addView(slider(R.string.layer_down, R.string.layer_framing_desc, HeldValue(0, 100, downPct) {
            downPct = it
            frame()
        }, step = 5, display = ::percent).below(6))
    }

    /** Of a sticker that moves: when the layer comes and goes, and how. */
    private fun addTiming(layer: StickerLayer, lastsMs: Int) = with(activity) {
        val timing = layer.timing
        fun changeTiming(change: StickerLayer.Timing.() -> StickerLayer.Timing) = change { copy(timing = this.timing.change()) }
        fun seconds(pct: Int) = getString(R.string.seconds, lastsMs * pct / 100_000f)
        view.addView(slider(R.string.layer_from, R.string.layer_from_desc, HeldValue(0, 95, timing.fromPct) {
            changeTiming { copy(fromPct = it) }
        }, step = 5, display = ::seconds).below())
        view.addView(slider(R.string.layer_length, R.string.layer_length_desc, HeldValue(5, 100, timing.lengthPct) {
            changeTiming { copy(lengthPct = it) }
        }, step = 5, display = { if (it == 100) getString(R.string.layer_length_all) else seconds(it) }).below())
        val leaves = toggleRow(R.string.entrance_leaves, R.string.entrance_leaves_desc, materialSwitch(timing.leavesToo) {
            changeTiming { copy(leavesToo = it) }
        })
        val length = column()
        fun showRest() {
            val now = draft.design.layers[draft.picked].timing
            leaves.isVisible = now.entrance != StickerLayer.Entrance.NONE
            length.removeAllViews()
            if (!leaves.isVisible) return
            length.addView(slider(
                R.string.entrance_length, R.string.entrance_length_desc,
                HeldValue(ENTRANCE_STEP_MS, StickerClip.MAX_MS, now.entranceMs) { changeTiming { copy(entranceMs = it) } },
                step = ENTRANCE_STEP_MS, display = { getString(R.string.seconds, it / 1000f) }
            ))
        }
        showRest()
        view.addView(rowTitle(getString(R.string.entrance)).below(16))
        view.addView(rowSubtitle(getString(R.string.entrance_desc), bottomDp = 8))
        val entrances = column()
        fun showEntrances(picked: StickerLayer.Entrance) {
            entrances.removeAllViews()
            val some = StickerLayer.Entrance.entries.filter { it.suits(layer.content) }
            evenRows(some.map {
                choiceButton(getString(it.label), it == picked) {
                    changeTiming { entering(it) }
                    showEntrances(it)
                    showRest()
                }
            }).forEach(entrances::addView)
        }
        showEntrances(timing.entrance)
        view.addView(entrances)
        view.addView(length.below())
        view.addView(leaves.below())
        addTravel(layer)
    }

    /** Where it goes while it is seen, and how. */
    private fun addTravel(layer: StickerLayer) = with(activity) {
        val rows = column()
        fun changeTravel(change: Travel.() -> Travel) = change { copy(travel = travel?.change()) }
        fun percent(pct: Int) = getString(R.string.percent, pct)
        fun showRows() {
            val travel = draft.design.layers[draft.picked].travel
            rows.removeAllViews()
            val ways = listOf(null) + Travel.Way.entries
            rows.addView(titledChoice(R.string.travel, R.string.travel_desc, choiceButtons(
                ways.map { it to getString(it?.label ?: R.string.travel_none) }, travel?.way, radiusDp = 20
            ) { way ->
                change { copy(travel = way?.let { this.travel?.copy(way = it) ?: Travel.from(x, y, it) }) }
                // From here on, what is left to choose is where it goes.
                draft.arriving = way != null
                showRows()
                refresh()
            }))
            if (travel == null) return
            if (travel.way == Travel.Way.CURVED) rows.addView(slider(
                R.string.travel_bend, R.string.travel_bend_desc, HeldValue(-100, 100, travel.bendPct) { changeTravel { copy(bendPct = it) } },
                step = 10, display = ::percent
            ).below())
            if (travel.way == Travel.Way.BOUNCING) rows.addView(slider(
                R.string.travel_bounces, R.string.travel_bounces_desc,
                HeldValue(Travel.BOUNCES.first, Travel.BOUNCES.last, travel.bounces) { changeTravel { copy(bounces = it) } }, step = 1, display = { "$it" }
            ).below())
            rows.addView(slider(R.string.travel_takes, R.string.travel_takes_desc, HeldValue(10, 100, travel.takesPct) {
                changeTravel { copy(takesPct = it) }
            }, step = 10, display = ::percent).below())
            rows.addView(toggleRow(R.string.travel_returns, R.string.travel_returns_desc, materialSwitch(travel.returns) {
                changeTravel { copy(returns = it) }
            }).below())
        }
        showRows()
        view.addView(rows.below(16))
    }

    private fun addLook(look: StickerText.Look) = with(activity) {
        fun changeLook(change: StickerText.Look.() -> StickerText.Look) = changeText { copy(look = this.look.change()) }
        view.addView(rowTitle(getString(R.string.sticker_text_color)).below())
        view.addView(colorSwatches(R.string.sticker_text_color, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, look.color) {
            KiboPrefs.CAPTION_COLOR.set(this, it)
            changeLook { copy(color = it) }
        }, SWATCHES).below(8))
        view.addView(rowTitle(getString(R.string.sticker_text_style)).below())
        val edge = colorOr(R.string.color_automatic, R.string.sticker_text_edge, look.edge, 0xFF000000.toInt()) {
            KiboPrefs.CAPTION_EDGE_COLOR.set(this, it)
            changeLook { copy(edge = it) }
        }
        fun showEdge(style: StickerText.Style) {
            edge.isVisible = style != StickerText.Style.PLAIN
        }
        showEdge(look.style)
        view.addView(choiceButtons(StickerText.Style.entries.map { it to getString(it.label) }, look.style, radiusDp = 20) {
            KiboPrefs.CAPTION_STYLE.set(this, it.ordinal)
            changeLook { copy(style = it) }
            showEdge(it)
        }.below(8))
        view.addView(edge.below())
        view.addView(withButton(rowTitle(getString(R.string.theme_font)).apply { layoutParams = stretched() }, fontButton(look.font) {
            KiboPrefs.CAPTION_FONT.set(this, it)
            changeLook { copy(font = it, typeface = StickerText.typeface(activity, it)) }
        }).below())
        val capitals = materialSwitch(look.caps) {
            KiboPrefs.CAPTION_CAPS.set(this, it)
            changeLook { copy(caps = it) }
        }
        view.addView(withButton(rowTitle(getString(R.string.sticker_text_caps)).apply { layoutParams = stretched() }, capitals).apply {
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { capitals.toggle() }
        }.below(6))
    }

    private fun fontButton(current: Int, onPick: (Int) -> Unit): Button = with(activity) {
        val fonts = listOf(StickerText.MEME_FONT to getString(R.string.sticker_text_font_meme)) + KeyFonts.all(this)
        var picked = fonts.indexOfFirst { it.first == current }.coerceAtLeast(0)
        lateinit var button: Button
        button = smallButton(fonts[picked].second) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.theme_font))
                .setSingleChoiceItems(fonts.map { it.second }.toTypedArray(), picked) { dialog, i ->
                    picked = i
                    button.text = fonts[i].second
                    onPick(fonts[i].first)
                    dialog.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .showStyled()
        }
        button
    }

    private companion object {
        const val ENTRANCE_STEP_MS = 200
        val SPEEDS_PCT = listOf(0, 50, 100, 200)
    }
}
