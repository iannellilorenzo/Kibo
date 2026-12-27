package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText

/** What is over a sticker: which layers, and how the picked one looks. [ask] lets the user pick what a new one shows. */
internal class StickerLayersSection(activity: Activity, draft: StickerDraft, private val ask: Ask) : StickerSection(activity, draft) {
    interface Ask {
        fun forEmoji(onPick: (String) -> Unit)
        /** For a picture, or for one of the user's stickers: it gets there later, when this may no longer be on show. */
        fun forPicture(isSticker: Boolean)
    }

    /** Where the picked one is and how large: a finger on the preview changes it too. */
    private val placeRows = activity.column()

    init {
        show()
    }

    /** What belongs to the picked layer, or how to have one. */
    fun show(): Unit = with(activity) {
        view.removeAllViews()
        val layers = draft.design.layers
        if (draft.hasRoom) evenRows(listOf(
            choiceButton(getString(R.string.layer_add_text), picked = false, onClick = ::addText),
            choiceButton(getString(R.string.layer_add_emoji), picked = false) { ask.forEmoji { add(StickerText.emoji(it)) } },
            choiceButton(getString(R.string.layer_add_photo), picked = false) { ask.forPicture(isSticker = false) },
            choiceButton(getString(R.string.layer_add_sticker), picked = false) { ask.forPicture(isSticker = true) }
        ), perRow = 4).forEach(view::addView)
        evenRows(layers.mapIndexed { i, layer ->
            choiceButton(nameOf(layer.content), i == draft.picked) { pick(if (i == draft.picked) -1 else i) }
        }).forEach(view::addView)
        val layer = layers.getOrNull(draft.picked)
        view.addView(rowSubtitle(getString(if (layer == null) R.string.layer_desc_none else R.string.layer_desc_picked), bottomDp = 4))
        if (layer == null) return@with
        val words = layer.words
        if (words != null) view.addView(textField(words).also { if (words.written.isEmpty()) it.write() })
        view.addView(placeRows)
        refresh()
        if (words != null) addLook(words.look)
        (layer.content as? StickerPhoto)?.let { addPhotoRows(it) }
        view.addView(slider(R.string.layer_opacity, R.string.layer_opacity_desc, HeldValue(10, 100, layer.opacityPct) {
            change { copy(opacityPct = it) }
        }, step = 5, display = { getString(R.string.percent, it) }).below())
        val motion = draft.motion
        if (motion != null) addTiming(layer.timing, motion) else view.addView(rowSubtitle(getString(R.string.layer_still)).below())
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
        is StickerPhoto -> activity.getString(if (content.isSticker) R.string.layer_sticker else R.string.layer_photo)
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
        filters = arrayOf(InputFilter.LengthFilter(MAX_LENGTH))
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
        placeRows.removeAllViews()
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
        placeRows.addView(evenRows(listOf(top to R.string.place_top, 0.5f to R.string.place_middle, bottom to R.string.place_bottom).map { (y, name) ->
            choiceButton(getString(name), layer.x == 0.5f && layer.y == y) {
                change { copy(x = 0.5f, y = y) }
                refresh()
            }
        }).single().below())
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
        fun showShapes(cut: StickerCut) {
            shapes.removeAllViews()
            evenRows(StickerShape.entries.filter { it != StickerShape.BY_HAND }.map { shape ->
                choiceButton(getString(shape.label), shape == StickerShape.of(cut)) {
                    val picked = shape.frame?.let { StickerCut.Frame(it) } ?: StickerCut.Whole
                    changePhoto { copy(cut = picked) }
                    showShapes(picked)
                }
            }).forEach(shapes::addView)
        }
        showShapes(design.cut)
        view.addView(shapes.below(8))
        view.addView(evenRows(listOf(choiceButton(getString(R.string.sticker_mirror), picked = false) {
            changePhoto { copy(turn = turn.flipped(), cut = cut.flipped()) }
        }), perRow = 1).single())
        view.addView(border(design) { pct, color -> changePhoto { copy(borderPct = pct, borderColor = color) } }.below())
    }

    /** Of a sticker that moves: when the layer comes and goes, and how. */
    private fun addTiming(timing: StickerLayer.Timing, motion: StickerDraft.Motion) = with(activity) {
        val lastsMs = draft.clip.run { lastsMs(count(motion.durationMs.toLong())) }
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
        leaves.isVisible = timing.entrance != StickerLayer.Entrance.NONE
        view.addView(titledChoice(R.string.entrance, R.string.entrance_desc, choiceButtons(
            StickerLayer.Entrance.entries.map { it to getString(it.label) }, timing.entrance, radiusDp = 20
        ) {
            changeTiming { copy(entrance = it) }
            leaves.isVisible = it != StickerLayer.Entrance.NONE
        }).below(16))
        view.addView(leaves.below())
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
        const val MAX_LENGTH = 120
        val SPEEDS_PCT = listOf(0, 50, 100, 200)
    }
}
