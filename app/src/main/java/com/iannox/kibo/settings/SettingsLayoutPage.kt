package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.DARK_SWATCH_COLORS
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.choiceSection
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.segmentedSelector
import com.iannox.kibo.ui.setTreeEnabled
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor

internal fun SettingsActivity.createLayoutCard(): View {
    val categoryHint = subsectionSubtitle()
    val categorySwatches = colorSwatches(R.string.emoji_tab_color, KiboPrefs.EMOJI_TAB_COLOR)

    fun refreshCategoryColor() {
        val themed = KiboPrefs.everyThemeSetsAccent(this)
        categoryHint.text = getString(if (themed) R.string.color_from_theme else R.string.emoji_tab_color_desc)
        categorySwatches.setTreeEnabled(!themed)
    }

    val body = column {
        addGroup(switchRow(R.string.number_row_letters, R.string.number_row_letters_desc, KiboPrefs.NUMBER_ROW))
        addGroup(switchRow(R.string.number_row_symbols, R.string.number_row_symbols_desc, KiboPrefs.SYMBOLS_NUMBER_ROW))
        addGroup(switchRow(R.string.split_landscape, R.string.split_landscape_desc, KiboPrefs.SPLIT_LANDSCAPE))
        addGroup(switchRow(R.string.one_handed_mode, R.string.one_handed_mode_desc, KiboPrefs.ONE_HANDED))
        addGroup(sliderRow(R.string.one_handed_width, R.string.one_handed_width_desc, KiboPrefs.ONE_HANDED_WIDTH_PCT, "%"))
        addGroup(switchRow(R.string.floating_keyboard, R.string.floating_keyboard_desc, KiboPrefs.FLOATING))
        addGroup(sliderRow(R.string.floating_width, R.string.floating_width_desc, KiboPrefs.FLOATING_WIDTH_PCT, "%"))
        addGroup(createEmojiKeySection())
        addGroup(titledSection(R.string.numpad_layout, R.string.numpad_layout_desc, createNumpadSelector(), bottomDp = 6))
        addGroup(titledSection(R.string.emoji_category_color, categoryHint, categorySwatches, bottomDp = 4))
        addGroup(titledSection(
            R.string.emoji_abc_key_color, R.string.emoji_abc_key_color_desc,
            colorSwatches(R.string.abc_key_color, KiboPrefs.EMOJI_ABC_COLOR, DARK_SWATCH_COLORS),
            bottomDp = 4
        ))
        addGroup(createSkinToneSection())
        addGroup(createStickerOrderSection())
        addGroup(switchRow(R.string.sticker_text, R.string.sticker_text_desc, KiboPrefs.STICKER_TEXT))
        addGroup(switchRow(R.string.sticker_many, R.string.sticker_many_desc, KiboPrefs.STICKER_MANY))
        addGroup(switchRow(R.string.sticker_draw, R.string.sticker_draw_desc, KiboPrefs.STICKER_DRAW))
        addGroup(switchRow(R.string.emoji_favorites, R.string.emoji_favorites_desc, KiboPrefs.EMOJI_FAVORITES_ROW))
        addGroup(switchRow(R.string.emoji_mix, R.string.emoji_mix_desc, KiboPrefs.EMOJI_MIX))
        addGroup(switchRow(R.string.sticker_sound_send, R.string.sticker_sound_send_desc, KiboPrefs.STICKER_SOUND))
        addGroup(
            switchRow(R.string.sticker_projects, R.string.sticker_projects_desc, KiboPrefs.STICKER_PROJECTS),
            actionButton(getString(R.string.sticker_projects_delete), accent = false) { askDeleteProjects() }
        )
        addGroup(switchRow(R.string.sticker_share, R.string.sticker_share_desc, KiboPrefs.STICKER_SHARE))
        addGroup(sliderRow(R.string.key_row_height, R.string.key_row_height_desc, KiboPrefs.KEY_HEIGHT_DP, "dp"))
        addGroup(sliderRow(R.string.bottom_padding, R.string.bottom_padding_desc, KiboPrefs.KEYBOARD_BOTTOM_PAD_DP, "dp"))
        addGroup(subsectionSubtitle(getString(R.string.row_heights_desc)), *createRowHeightSliders())
        addGroup(KeyLayoutEditor(this@createLayoutCard).view)
    }
    return lockableCard(
        title = R.string.page_layout,
        icon = R.drawable.ic_set_keyboard,
        summary = R.string.page_layout_summary,
        body = body,
        group = KiboPrefs.SettingsGroup.LAYOUT,
        withPreview = true,
        refreshRows = ::refreshCategoryColor
    )
}

private fun SettingsActivity.askDeleteProjects() {
    val bytes = StickerProjects.bytes(this)
    if (bytes == 0L) return showNotice(getString(R.string.sticker_projects_none), NoticeTone.INFO)
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.sticker_projects_delete))
        .setMessage(getString(R.string.sticker_projects_delete_message, Formatter.formatShortFileSize(this, bytes)))
        .setPositiveButton(getString(R.string.delete)) { _, _ -> StickerProjects.deleteAll(this) }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

private fun SettingsActivity.createEmojiKeySection() = choiceSection(
    R.string.emoji_key, R.string.emoji_key_desc, KiboPrefs.EMOJI_KEY_PLACEMENT,
    KiboPrefs.EMOJI_KEY_COMMA to R.string.emoji_key_comma,
    KiboPrefs.EMOJI_KEY_OWN to R.string.emoji_key_own,
    KiboPrefs.EMOJI_KEY_NONE to R.string.emoji_key_none
)

private fun SettingsActivity.createSkinToneSection() = titledSection(
    R.string.default_skin_tone, R.string.default_skin_tone_desc,
    segmentedSelector(
        KiboPrefs.EMOJI_DEFAULT_TONE,
        listOf("", "🏻", "🏼", "🏽", "🏾", "🏿").mapIndexed { tone, modifier -> tone to "👋$modifier" }
    ),
    bottomDp = 6
)

private fun SettingsActivity.createStickerOrderSection() = choiceSection(
    R.string.sticker_order, R.string.sticker_order_desc, KiboPrefs.STICKER_ORDER,
    KiboPrefs.STICKERS_MOST_USED to R.string.stickers_most_used,
    KiboPrefs.STICKERS_LAST_USED to R.string.stickers_last_used
)

/** From the top row of the keyboard to the bottom one; [KiboPrefs.ROW_HEIGHT_PCT] counts the other way. */
private fun SettingsActivity.createRowHeightSliders(): Array<View> = listOf(
    R.string.number_row to R.string.number_row_desc,
    R.string.top_letter_row to R.string.top_letter_row_desc,
    R.string.middle_letter_row to R.string.middle_letter_row_desc,
    R.string.bottom_letter_row to R.string.bottom_letter_row_desc,
    R.string.space_bar_row to R.string.space_bar_row_desc
).zip(KiboPrefs.ROW_HEIGHT_PCT.reversed()) { (title, subtitle), setting ->
    sliderRow(title, subtitle, setting, "%").apply { layoutParams = fullWidth().apply { topMargin = dp(10) } }
}.toTypedArray()

/** The two numeric pads drawn side by side; a tap on one picks it. */
private fun SettingsActivity.createNumpadSelector(): View {
    val pads = listOf(
        KiboPrefs.NUMPAD_COMPUTER to getString(R.string.numpad_layout_computer),
        KiboPrefs.NUMPAD_PHONE to getString(R.string.numpad_layout_phone)
    )
    val names = pads.map { (_, name) ->
        textView(name, 13f, Typeface.DEFAULT_BOLD) {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        }
    }
    val cards = pads.zip(names) { (pad, name), nameView ->
        column {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            contentDescription = name
            addView(NumpadSketchView(context, pad))
            addView(nameView)
        }
    }

    fun repaint() {
        val picked = KiboPrefs.NUMPAD_LAYOUT.get(this)
        for ((i, pad) in pads.withIndex()) {
            val active = pad.first == picked
            cards[i].isSelected = active
            cards[i].background = roundedBox(uiColor(if (active) R.color.key_enter_bg else R.color.key_action_bg), 18)
            names[i].setTextColor(uiColor(if (active) R.color.key_enter_text else R.color.key_text))
        }
    }
    repaint()
    return LinearLayout(this).apply {
        for ((i, card) in cards.withIndex()) {
            card.setOnClickListener {
                KiboPrefs.NUMPAD_LAYOUT.set(context, pads[i].first)
                repaint()
            }
            addView(card, stretched().apply { if (i > 0) marginStart = dp(10) })
        }
    }
}
