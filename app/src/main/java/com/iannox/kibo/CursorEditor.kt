package com.iannox.kibo

import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import kotlin.math.abs

/**
 * Moves the cursor and deletes around it, for the toolbar, the space-bar trackpad and backspace.
 * While selecting, moves drag the selection's free end and its anchor stays put.
 * [followed] is the selection as last followed, for fields that do not tell theirs, and
 * [onSelectingChanged] tells the keyboard when to redraw the selection toggle.
 */
internal class CursorEditor(
    private val followed: () -> TextSelection? = { null },
    private val onSelectingChanged: (Boolean) -> Unit
) {
    var selecting = false
        private set
    private var anchor = -1

    /** A new field starts without selecting; the keyboard redraws its toggle on its own then. */
    fun reset() {
        selecting = false
        anchor = -1
    }

    fun stopSelecting() {
        if (!selecting) return
        reset()
        onSelectingChanged(false)
    }

    fun toggleSelecting(ic: InputConnection): Boolean {
        val selection = selection(ic)
        if (!selecting) {
            selecting = true
            anchor = selection?.start ?: -1
            onSelectingChanged(true)
        } else {
            reset()
            selection?.let { ic.setSelection(it.end, it.end) }
            onSelectingChanged(false)
        }
        return true
    }

    fun selectWord(ic: InputConnection): Boolean {
        val before = ic.getTextBeforeCursor(WORD_WINDOW, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(WORD_WINDOW, 0)?.toString().orEmpty()
        val (left, right) = TextScan.wordAround(before, after)
        if (left == 0 && right == 0) return false
        val (start, end) = selection(ic) ?: return false
        val wordStart = (start - left).coerceAtLeast(0)
        ic.setSelection(wordStart, end + right)
        selecting = true
        anchor = wordStart
        onSelectingChanged(true)
        return true
    }

    fun selectAll(ic: InputConnection): Boolean {
        if (!ic.performContextMenuAction(android.R.id.selectAll)) return false
        selecting = true
        anchor = 0
        onSelectingChanged(true)
        return true
    }

    /** [steps] chars back (negative) or forward, stopping at either end of the text. */
    fun moveBy(ic: InputConnection, steps: Int): Boolean {
        if (steps == 0) return false
        val forward = steps > 0
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        val (start, end) = TextSelection.of(ic, followed(), extracted) ?: return false
        val focus = focus(start, end, forward)
        // How far the cursor can go: to the end of the whole text, or of what the editor shows of it.
        val length = extracted?.takeIf { it.startOffset == 0 }?.text?.length ?: -1
        val room = when {
            length >= end -> if (forward) length - focus else focus
            else -> textBesideFocus(ic, start, end, forward, abs(steps))?.length ?: return false
        }
        val target = focus + steps.coerceIn(-room, room)
        if (target == focus) return false
        return moveFocusTo(ic, target)
    }

    fun moveByWord(ic: InputConnection, forward: Boolean): Boolean {
        val (start, end) = selection(ic) ?: return false
        val text = textBesideFocus(ic, start, end, forward, WORD_WINDOW) ?: return false
        val delta = if (forward) TextScan.wordForward(text) else TextScan.wordBack(text)
        if (delta <= 0) return false
        val focus = focus(start, end, forward)
        return moveFocusTo(ic, if (forward) focus + delta else (focus - delta).coerceAtLeast(0))
    }

    fun moveToLineEdge(ic: InputConnection, toEnd: Boolean): Boolean {
        val (start, end) = selection(ic) ?: return false
        var window = LINE_WINDOW
        var delta: Int
        do {
            val text = textBesideFocus(ic, start, end, toEnd, window) ?: return false
            delta = if (toEnd) TextScan.lineForward(text) else TextScan.lineBack(text)
            // No line break in all that was asked for: the paragraph goes on.
            val cutShort = delta >= window && window < MAX_LINE_WINDOW
            window *= 8
        } while (cutShort)
        if (delta <= 0) return false
        val focus = focus(start, end, toEnd)
        return moveFocusTo(ic, if (toEnd) focus + delta else (focus - delta).coerceAtLeast(0))
    }

    /**
     * To the line above or below as they are on screen, which only the editor can tell: it gets an arrow key.
     * Not at either end of the text, where the arrow would leave the field for what is next to it.
     */
    fun moveByLine(ic: InputConnection, down: Boolean): Boolean {
        val (start, end) = selection(ic) ?: return false
        if (textBesideFocus(ic, start, end, down, 1).isNullOrEmpty()) return false
        val arrow = if (down) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
        if (!selecting) return ic.pressKey(arrow)
        if (anchor < 0) anchor = start
        // With Shift the arrow moves the second end the editor was given, which may be the anchor.
        val focus = focus(start, end, down)
        if (focus < anchor) ic.setSelection(anchor, focus)
        return ic.pressKey(arrow, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
    }

    fun deleteCharBefore(ic: InputConnection): Boolean {
        if (deleteSelection(ic)) return true
        // Long enough for the longest emoji sequences (a family with skin tones).
        val before = ic.getTextBeforeCursor(32, 0)?.toString()
        if (before.isNullOrEmpty()) return false
        ic.deleteSurroundingText(TextScan.characterBack(before), 0)
        return true
    }

    /**
     * Presses Delete rather than use deleteSurroundingText, which Chrome and WebViews announce to
     * the page as a Backspace whichever side it deletes: editors that go by that name, such as
     * Obsidian's, then take the character before the cursor.
     */
    fun deleteCharAfter(ic: InputConnection): Boolean {
        if (deleteSelection(ic)) return true
        val atEnd = ic.getTextAfterCursor(1, 0)?.isEmpty() == true
        // Pressed at the end too: some editors take the key but show no text to the keyboard.
        ic.pressKey(KeyEvent.KEYCODE_FORWARD_DEL)
        return !atEnd
    }

    /** Puts the selection in its next case and leaves it selected. False with no letters selected. */
    fun changeCase(ic: InputConnection): Boolean = changeSelection(ic, TextCase::next)

    /** Puts the selection in letters of [style], or takes it out of them, and leaves it selected. */
    fun decorate(ic: InputConnection, style: FancyText.Style): Boolean =
        changeSelection(ic) { selected -> FancyText.toggle(selected, style).takeIf { it != selected } }

    /** Tidies the selected lines, and leaves them selected. */
    fun tidy(ic: InputConnection, action: TextLines.Action): Boolean = changeSelection(ic) { TextLines.apply(it, action) }

    private fun changeSelection(ic: InputConnection, change: (String) -> String?): Boolean {
        val selected = ic.getSelectedText(0)?.toString().orEmpty()
        val changed = change(selected) ?: return false
        val (start, end) = selection(ic) ?: return false
        // An editor that hands over only part of a long selection would lose the rest.
        if (end - start != selected.length) return false
        ic.beginBatchEdit()
        try {
            ic.commitText(changed, 1)
            ic.setSelection(start, start + changed.length)
        } finally {
            ic.endBatchEdit()
        }
        // Selected backwards, it is held by its end, which moves with the length.
        if (anchor == end) anchor = start + changed.length
        return true
    }

    /** Puts the selection in [style] with the [marks] the app reads, or takes it out, and leaves it selected. */
    fun format(ic: InputConnection, marks: TextFormat.Marks, style: TextFormat.Style): Boolean {
        val selected = ic.getSelectedText(0)?.toString().orEmpty()
        val (start, end) = selection(ic) ?: return false
        if (selected.isEmpty() || end - start != selected.length) return false
        val before = ic.getTextBeforeCursor(MARKS_WINDOW, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(MARKS_WINDOW, 0)?.toString().orEmpty()
        val edit = TextFormat.toggle(before, selected, after, marks, style) ?: return false
        val from = start - edit.outside
        ic.beginBatchEdit()
        try {
            if (edit.outside > 0) ic.setSelection(from, end + edit.outside)
            ic.commitText(edit.text, 1)
            ic.setSelection(from, from + edit.text.length)
        } finally {
            ic.endBatchEdit()
        }
        // The marks may start before the selection and end after it, and what holds it moves with them.
        anchor = when (anchor) {
            start -> from
            end -> from + edit.text.length
            else -> anchor
        }
        return true
    }

    /** The same for the word the cursor is on when nothing is selected, after which the cursor goes. */
    fun formatWord(ic: InputConnection, marks: TextFormat.Marks, style: TextFormat.Style): Boolean {
        if (!ic.getSelectedText(0).isNullOrEmpty()) return format(ic, marks, style)
        if (!selectWord(ic)) return false
        val done = format(ic, marks, style)
        stopSelecting()
        selection(ic)?.let { ic.setSelection(it.end, it.end) }
        return done
    }

    fun deleteWordBefore(ic: InputConnection): Boolean {
        if (deleteSelection(ic)) return true
        val before = ic.getTextBeforeCursor(48, 0) ?: return false
        val count = TextScan.wordBack(before)
        if (count <= 0) return false
        ic.deleteSurroundingText(count, 0)
        return true
    }

    private fun deleteSelection(ic: InputConnection): Boolean {
        if (ic.getSelectedText(0).isNullOrEmpty()) return false
        ic.commitText("", 1)
        return true
    }

    /** The selection end that moves: the one away from the anchor while selecting, else the side moved toward. */
    private fun focus(start: Int, end: Int, forward: Boolean): Int = when {
        selecting && anchor >= 0 -> if (start == anchor) end else start
        forward -> end
        else -> start
    }

    /** Up to [n] chars on the [forward] side of the moving end, or null when the editor gives none. */
    private fun textBesideFocus(ic: InputConnection, start: Int, end: Int, forward: Boolean, n: Int): String? {
        val beside = (if (forward) ic.getTextAfterCursor(n, 0) else ic.getTextBeforeCursor(n, 0))?.toString() ?: return null
        val selected = if (start != end) ic.getSelectedText(0)?.toString().orEmpty() else ""
        return TextScan.besideFocus(beside, selected, focusAtEnd = focus(start, end, forward) == end, forward)
    }

    private fun moveFocusTo(ic: InputConnection, target: Int): Boolean {
        if (selecting) {
            if (anchor < 0) anchor = selection(ic)?.start ?: return false
            ic.setSelection(minOf(anchor, target), maxOf(anchor, target))
        } else {
            ic.setSelection(target, target)
        }
        return true
    }

    private fun selection(ic: InputConnection): TextSelection? = TextSelection.of(ic, followed())

    private companion object {
        const val WORD_WINDOW = 64
        const val MARKS_WINDOW = 8
        const val LINE_WINDOW = 512
        const val MAX_LINE_WINDOW = 32_768
    }
}

/** Presses and releases a key as a hardware keyboard would, with the [meta] keys held. */
internal fun InputConnection.pressKey(keyCode: Int, meta: Int = 0): Boolean {
    val now = SystemClock.uptimeMillis()
    val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
    fun send(action: Int) =
        sendKeyEvent(KeyEvent(now, now, action, keyCode, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
    return send(KeyEvent.ACTION_DOWN) && send(KeyEvent.ACTION_UP)
}
