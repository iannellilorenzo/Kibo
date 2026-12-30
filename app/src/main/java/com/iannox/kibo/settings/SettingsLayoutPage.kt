package com.iannox.kibo.settings

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.KeyboardFrame
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor

internal fun SettingsActivity.createLayoutCard() = lockableCard(
    title = R.string.page_layout,
    body = column {
        addHeading(R.string.section_size)
        addGroup(*createResizeRow())
        addGroup(sliderRow(R.string.key_row_height, R.string.key_row_height_desc, KeyboardSettings.KEY_HEIGHT_DP, "dp"))
        addGroup(sliderRow(R.string.bottom_padding, R.string.bottom_padding_desc, KeyboardSettings.KEYBOARD_BOTTOM_PAD_DP, "dp"))

        addHeading(R.string.section_modes)
        addGroup(
            switchRow(R.string.one_handed_mode, R.string.one_handed_mode_desc, KeyboardSettings.ONE_HANDED),
            sliderRow(R.string.one_handed_width, R.string.one_handed_width_desc, KeyboardSettings.ONE_HANDED_WIDTH_PCT, "%"),
            switchRow(R.string.one_handed_whole, R.string.one_handed_whole_desc, KeyboardSettings.ONE_HANDED_WHOLE)
        )
        addGroup(
            switchRow(R.string.floating_keyboard, R.string.floating_keyboard_desc, KeyboardSettings.FLOATING),
            sliderRow(R.string.floating_width, R.string.floating_width_desc, KeyboardSettings.FLOATING_WIDTH_PCT, "%")
        )
        addGroup(switchRow(R.string.split_landscape, R.string.split_landscape_desc, KeyboardSettings.SPLIT_LANDSCAPE))

        addHeading(R.string.section_numbers)
        addGroup(switchRow(R.string.number_row_letters, R.string.number_row_letters_desc, KeyboardSettings.NUMBER_ROW))
        addGroup(switchRow(R.string.number_row_symbols, R.string.number_row_symbols_desc, KeyboardSettings.SYMBOLS_NUMBER_ROW))
        val sketches = listOf(KeyboardSettings.NUMPAD_COMPUTER, KeyboardSettings.NUMPAD_PHONE).map { NumpadSketchView(context, it) }
        fun refreshSketches() = sketches.forEach(NumpadSketchView::refresh)
        addMore {
            addGroup(choiceSection(
                R.string.digit_signs, R.string.digit_signs_desc, KeyboardSettings.DIGIT_SIGNS,
                KeyboardSettings.DIGIT_SIGNS_NONE to R.string.digit_signs_none,
                KeyboardSettings.DIGIT_SIGNS_POWERS to R.string.digit_signs_powers,
                KeyboardSettings.DIGIT_SIGNS_LOW_TOO to R.string.digit_signs_low_too,
                topDp = 0
            ))
            addGroup(
                titledSection(R.string.numpad_layout, R.string.numpad_layout_desc, createNumpadSelector(sketches), bottomDp = 6),
                choiceSection(
                    R.string.numpad_space, R.string.numpad_space_desc, KeyboardSettings.NUMPAD_SPACE,
                    KeyboardSettings.NUMPAD_SPACE_RETURNS to R.string.numpad_space_returns,
                    KeyboardSettings.NUMPAD_SPACE_STAYS to R.string.numpad_space_stays,
                    KeyboardSettings.NUMPAD_SPACE_NONE to R.string.numpad_space_none
                ) { refreshSketches() }
            )
        }

        addHeading(R.string.section_row_heights)
        addGroup(subsectionSubtitle(getString(R.string.row_heights_desc)), *createRowHeightSliders())

        addHeading(R.string.section_key_places)
        addGroup(KeyLayoutEditor(this@createLayoutCard, onNumpadChanged = ::refreshSketches).view)
        addGroup(KeySignsEditor(this@createLayoutCard).view)
        changeables.addArranged("key_places", SettingsGroup.LAYOUT.name, getString(R.string.key_positions), {
            arrangedIf(CustomLayouts.movesKeys(context))
        }) { CustomLayouts.reset(context) }
        changeables.addArranged(CustomLayouts.KEY_HELD_SIGNS, SettingsGroup.LAYOUT, R.string.held_signs) {
            CustomLayouts.heldSigns(context).keys.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.toChar().toString() }
        }
    },
    group = SettingsGroup.LAYOUT,
    withPreview = true
)

/** The keyboard only opens for a field, which nobody needs to see. */
private fun SettingsActivity.createResizeRow(): Array<View> {
    val field = EditText(this).apply {
        privateImeOptions = KeyboardFrame.RESIZE_OPTION
        alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        // Nothing smaller takes the focus.
        layoutParams = LinearLayout.LayoutParams(1, 1)
    }
    val row = tapRow(R.string.tool_resize, { getString(R.string.tool_resize_desc) }) {
        field.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }
    return arrayOf(row, field)
}

/** From the top row of the keyboard to the bottom one; [KeyboardSettings.ROW_HEIGHT_PCT] counts the other way. */
private fun SettingsActivity.createRowHeightSliders(): Array<View> = listOf(
    R.string.number_row to R.string.number_row_desc,
    R.string.top_letter_row to R.string.top_letter_row_desc,
    R.string.middle_letter_row to R.string.middle_letter_row_desc,
    R.string.bottom_letter_row to R.string.bottom_letter_row_desc,
    R.string.space_bar_row to R.string.space_bar_row_desc
).zip(KeyboardSettings.ROW_HEIGHT_PCT.reversed()) { (title, subtitle), setting ->
    sliderRow(title, subtitle, setting, "%").apply { layoutParams = fullWidth().apply { topMargin = dp(10) } }
}.toTypedArray()

/** The two numeric pads drawn side by side; a tap on one picks it. */
private fun SettingsActivity.createNumpadSelector(sketches: List<NumpadSketchView>): View {
    val pads = listOf(
        KeyboardSettings.NUMPAD_COMPUTER to getString(R.string.numpad_layout_computer),
        KeyboardSettings.NUMPAD_PHONE to getString(R.string.numpad_layout_phone)
    )
    val names = pads.map { (_, name) ->
        textView(name, 13f, Typeface.DEFAULT_BOLD) {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        }
    }
    val cards = pads.zip(names).zip(sketches) { (pad, nameView), sketch ->
        column {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            contentDescription = pad.second
            addView(sketch)
            addView(nameView)
        }
    }

    fun repaint() {
        val picked = KeyboardSettings.NUMPAD_LAYOUT.get(this)
        for ((i, pad) in pads.withIndex()) {
            val active = pad.first == picked
            cards[i].isSelected = active
            cards[i].background = roundedBox(uiColor(if (active) R.color.key_enter_bg else R.color.key_action_bg), 18)
            names[i].setTextColor(uiColor(if (active) R.color.key_enter_text else R.color.key_text))
        }
    }
    fun pick(pad: Int) {
        KeyboardSettings.NUMPAD_LAYOUT.set(this, pad)
        repaint()
    }
    repaint()
    changeables.add(KeyboardSettings.NUMPAD_LAYOUT, getString(R.string.numpad_layout), { pads.toMap()[it].orEmpty() }, ::pick)
    return LinearLayout(this).apply {
        for ((i, card) in cards.withIndex()) {
            card.setOnClickListener { pick(pads[i].first) }
            addView(card, stretched().apply { if (i > 0) marginStart = dp(10) })
        }
    }
}
