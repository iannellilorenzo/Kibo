package com.iannox.kibo.keyboard

import android.view.inputmethod.EditorInfo
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER

/** One key, or the empty space a spacer keeps between two. [weight] is its share of the row's width. */
internal data class KeySpec(
    val label: String,
    val code: Int,
    val weight: Float = 1f,
    val style: Int = STYLE_NORMAL,
    val iconRes: Int = 0,
    val isSpacer: Boolean = false
) {
    companion object {
        const val STYLE_NORMAL = 0
        const val STYLE_ACTION = 1
        const val STYLE_ENTER = 2

        // Keys the view carries out itself: the engine knows nothing of these codes.
        const val KEY_EXIT_NUMPAD_OVERRIDE = -910
        const val KEY_EMOJI = -920
    }
}

/**
 * The keys of each page, row by row. [splitGap] is the weight of the space between the halves of a
 * split keyboard, 0 for one in a single piece.
 */
internal class KeyRows(private val imeAction: Int, private val splitGap: Float) {

    fun letters(
        rows: List<String>,
        shiftState: Int,
        numberRow: Boolean,
        commaKey: Char,
        emojiKey: Boolean
    ): List<List<KeySpec>> {
        val (top, middle, lower) = rows
        val upper = shiftState > KrustBridge.SHIFT_OFF
        // Rows are measured against the wider of the top two: a shorter one gets equal gaps at
        // its edges (asdf…l), and Shift and Backspace take what the bottom letters leave.
        val width = maxOf(top.length, middle.length)
        val actionWeight = ((width - lower.length) / 2f).coerceAtLeast(1f)
        val shiftLabel = if (shiftState == KrustBridge.SHIFT_CAPS) "⇪" else "⇧"
        return buildList {
            if (numberRow) add(digits())
            for (row in listOf(top, middle)) {
                val edge = if (row.length < width) listOf(spacer((width - row.length) / 2f)) else emptyList()
                val half = (row.length + 1) / 2
                add(split(edge + letterKeys(row.substring(0, half), upper), letterKeys(row.substring(half), upper) + edge))
            }
            val half = (lower.length + 1) / 2
            add(
                split(
                    listOf(KeySpec(shiftLabel, KrustBridge.KEY_SHIFT, actionWeight, STYLE_ACTION, shiftIcon(shiftState))) +
                        letterKeys(lower.substring(0, half), upper),
                    letterKeys(lower.substring(half), upper) + backspace(actionWeight)
                )
            )
            add(bottomRow("?123", KrustBridge.KEY_TO_SYMBOLS, commaKey, '.', emojiKey))
        }
    }

    /** [chars] in the order of [CustomLayouts.DEFAULT_SYM1_CHARS]. */
    fun symbols(chars: String, numberRow: Boolean): List<List<KeySpec>> = buildList {
        if (numberRow) add(digits())
        add(split(charKeys(chars.substring(0, 5)), charKeys(chars.substring(5, 10))))
        add(
            split(
                listOf(KeySpec("=\\<", KrustBridge.KEY_TO_SYMBOLS_ALT, 1.5f, STYLE_ACTION)) + charKeys(chars.substring(10, 14)),
                charKeys(chars.substring(14, 17)) + backspace(1.5f)
            )
        )
        add(bottomRow("ABC", KrustBridge.KEY_TO_LETTERS, chars[17], chars[18]))
    }

    /** [chars] in the order of [CustomLayouts.DEFAULT_SYM2_CHARS]. */
    fun moreSymbols(chars: String, numberRow: Boolean): List<List<KeySpec>> = buildList {
        if (numberRow) add(digits())
        add(split(charKeys(chars.substring(0, 5)), charKeys(chars.substring(5, 10))))
        add(split(charKeys(chars.substring(10, 15)), charKeys(chars.substring(15, 20))))
        add(
            split(
                listOf(KeySpec("?123", KrustBridge.KEY_TO_SYMBOLS, 1.5f, STYLE_ACTION)) + charKeys(chars.substring(20, 24)),
                charKeys(chars.substring(24, 27)) + backspace(1.5f)
            )
        )
        add(bottomRow("ABC", KrustBridge.KEY_TO_LETTERS, chars[27], chars[28]))
    }

    /**
     * [layout] is one of [KeyboardSettings.NUMPAD_LAYOUT]. [exitCode] is the key back to the letters, null
     * where the field takes only numbers and a space stands in its place. [signs] are the one of the first
     * row and the ones after 6 and 0. A [space] on the way back to the letters goes beside the 0, where the
     * letters have theirs, and the third sign beside the second: the digits stay where the fingers know them.
     */
    fun numpad(
        exitCode: Int?,
        signs: String = CustomLayouts.DEFAULT_NUMPAD_SIGNS,
        layout: Int = KeyboardSettings.NUMPAD_COMPUTER,
        space: Boolean = false
    ): List<List<KeySpec>> {
        val phoneOrder = layout == KeyboardSettings.NUMPAD_PHONE
        val movesSign = space && exitCode != null
        return listOf(
            charKeys(if (phoneOrder) "123" else "789") + sign(signs[0]),
            charKeys("456") + if (movesSign) listOf(sign(signs[1], 0.5f), sign(signs[2], 0.5f)) else listOf(sign(signs[1])),
            charKeys(if (phoneOrder) "789" else "123") + backspace(1f),
            listOf(
                if (exitCode != null) KeySpec("ABC", exitCode, 1f, STYLE_ACTION) else numpadSpace(),
                KeySpec("0", '0'.code),
                if (movesSign) numpadSpace() else sign(signs[2]),
                enter(1f)
            )
        )
    }

    private fun sign(char: Char, weight: Float = 1f) = KeySpec(char.toString(), char.code, weight, STYLE_ACTION)

    private fun numpadSpace() = KeySpec(" ", ' '.code, 1f, STYLE_ACTION, R.drawable.ic_key_space)

    private fun bottomRow(
        pageLabel: String,
        pageCode: Int,
        leftChar: Char,
        rightChar: Char,
        emojiKey: Boolean = false
    ): List<KeySpec> {
        val leading = listOfNotNull(
            KeySpec(pageLabel, pageCode, 1.5f, STYLE_ACTION),
            if (emojiKey) KeySpec("", KeySpec.KEY_EMOJI, 1f, STYLE_ACTION, R.drawable.ic_key_emoji) else null,
            KeySpec(leftChar.toString(), leftChar.code)
        )
        val trailing = listOf(KeySpec(rightChar.toString(), rightChar.code), enter(1.5f))
        // The emoji key takes its width from the space bar, as Gboard's does.
        val spaceShare = if (emojiKey) 1f else 0f
        return if (splitGap > 0f) {
            leading + space(2.5f - spaceShare) + spacer(splitGap) + space(2.5f) + trailing
        } else {
            leading + space(5f - spaceShare) + trailing
        }
    }

    private fun split(left: List<KeySpec>, right: List<KeySpec>): List<KeySpec> =
        if (splitGap > 0f) left + spacer(splitGap) + right else left + right

    private fun digits() = split(charKeys("12345"), charKeys("67890"))

    private fun letterKeys(chars: String, upper: Boolean) =
        chars.map { KeySpec((if (upper) it.uppercaseChar() else it).toString(), it.code) }

    private fun charKeys(chars: String) = chars.map { KeySpec(it.toString(), it.code) }

    private fun spacer(weight: Float) = KeySpec("", 0, weight, isSpacer = true)

    private fun space(weight: Float) = KeySpec(" ", ' '.code, weight)

    private fun backspace(weight: Float) =
        KeySpec("⌫", KrustBridge.KEY_BACKSPACE, weight, STYLE_ACTION, R.drawable.ic_key_backspace)

    private fun enter(weight: Float) = KeySpec("", KrustBridge.KEY_ENTER, weight, STYLE_ENTER, enterIcon())

    private fun enterIcon(): Int = when (imeAction) {
        EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_key_enter_search
        EditorInfo.IME_ACTION_SEND -> R.drawable.ic_key_enter_send
        EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_key_enter_go
        EditorInfo.IME_ACTION_DONE -> R.drawable.ic_key_enter_done
        else -> R.drawable.ic_key_enter_return
    }

    companion object {
        fun shiftIcon(shiftState: Int): Int = when (shiftState) {
            KrustBridge.SHIFT_CAPS -> R.drawable.ic_key_caps_lock
            KrustBridge.SHIFT_OFF -> R.drawable.ic_key_shift
            else -> R.drawable.ic_key_shift_on
        }
    }
}
