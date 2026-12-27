package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText

/** The texts and emoji over a sticker: which ones, and how the picked one looks. */
internal class StickerTextSection(activity: Activity, draft: StickerDraft, private val pickEmoji: ((String) -> Unit) -> Unit) : StickerSection(activity, draft) {
    /** Where the picked one is and how large: a finger on the preview changes it too. */
    private val placeRows = activity.column()

    init {
        show()
    }

    /** What belongs to the picked text, or how to have one. */
    fun show(): Unit = with(activity) {
        view.removeAllViews()
        val texts = draft.design.texts
        val buttons = texts.mapIndexed { i, text ->
            choiceButton(nameOf(text), i == draft.picked) { pick(if (i == draft.picked) -1 else i) }
        }
        val adders = if (texts.size >= MAX_TEXTS) emptyList() else listOf(
            choiceButton(getString(R.string.sticker_text_add), picked = false, onClick = ::addText),
            choiceButton(getString(R.string.sticker_emoji_add), picked = false) { pickEmoji { add(StickerText.emoji(it)) } }
        )
        for (some in evenRows(buttons + adders)) view.addView(some)
        val text = texts.getOrNull(draft.picked)
        view.addView(rowSubtitle(getString(if (text == null) R.string.sticker_text_desc_none else R.string.sticker_text_desc_picked), bottomDp = 4))
        if (text == null) return@with
        if (!text.isEmoji) view.addView(textField(text).also { if (text.written.isEmpty()) it.write() })
        view.addView(placeRows)
        refresh()
        if (!text.isEmoji) addLook(text.look)
        view.addView(actionButton(getString(R.string.delete), accent = false) {
            val index = draft.picked
            draft.picked = -1
            draft.design = draft.design.copy(texts = draft.design.texts.filterIndexed { i, _ -> i != index })
            show()
        }.below())
    }

    private fun nameOf(text: StickerText) = text.written.trim().ifEmpty { activity.getString(R.string.sticker_text_empty) }

    fun pick(index: Int) {
        draft.picked = index
        show()
    }

    private fun addText() {
        // As memes have them: one at the top, the other at the bottom.
        val y = listOf(0f, 1f).find { place -> draft.design.texts.none { !it.isEmoji && it.y == place } } ?: 0.5f
        add(StickerText("", StickerText.lastLook(activity), y = y, sizePct = KiboPrefs.CAPTION_SIZE_PCT.get(activity)))
    }

    private fun add(text: StickerText) {
        draft.design = draft.design.copy(texts = draft.design.texts + text)
        pick(draft.design.texts.lastIndex)
    }

    private fun change(change: StickerText.() -> StickerText) = draft.changeText(draft.picked, change)

    private fun textField(text: StickerText) = activity.writingField(R.string.sticker_text_hint, text.written, R.color.key_bg).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        maxLines = 3
        filters = arrayOf(InputFilter.LengthFilter(MAX_LENGTH))
        layoutParams = fullWidth()
        onTextChanged { change { copy(written = it) } }
    }

    /** With the keyboard open, once it is on the screen. */
    private fun EditText.write() = post {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
    }

    override fun refresh(): Unit = with(activity) {
        val text = draft.design.texts.getOrNull(draft.picked) ?: return@with
        if (!text.isEmoji) KiboPrefs.CAPTION_SIZE_PCT.set(this, text.sizePct)
        placeRows.removeAllViews()
        placeRows.addView(slider(
            R.string.sticker_text_size, R.string.sticker_text_size_desc,
            HeldValue(StickerText.SIZES_PCT.first, StickerText.SIZES_PCT.last, text.sizePct) {
                if (!text.isEmoji) KiboPrefs.CAPTION_SIZE_PCT.set(this, it)
                change { copy(sizePct = it) }
            }, step = 5, display = { getString(R.string.percent, it) }
        ).below())
        placeRows.addView(slider(
            R.string.sticker_text_angle, R.string.sticker_text_angle_desc,
            HeldValue(-180, 180, text.angle.toInt()) { change { copy(angle = it.toFloat()) } }, step = 5, display = { "$it°" }
        ).below())
        // Also for those who can not drag it there.
        placeRows.addView(evenRows(listOf(0f to R.string.place_top, 0.5f to R.string.place_middle, 1f to R.string.place_bottom).map { (y, name) ->
            choiceButton(getString(name), text.x == 0.5f && text.y == y) {
                change { copy(x = 0.5f, y = y) }
                refresh()
            }
        }).single().below())
    }

    private fun addLook(look: StickerText.Look) = with(activity) {
        fun changeLook(change: StickerText.Look.() -> StickerText.Look) = change { copy(look = this.look.change()) }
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
        const val MAX_TEXTS = 10
        const val MAX_LENGTH = 120
    }
}
