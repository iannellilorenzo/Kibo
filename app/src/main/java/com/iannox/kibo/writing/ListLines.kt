package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection

/**
 * Goes on with a list as Enter starts a new line: "- milk" is followed by "- ", "2. eggs" by "3. ".
 * Enter on an item with nothing in it ends the list, and Backspace takes back a mark just written.
 */
internal class ListLines {
    /** What a line of a list starts with, and what the one after it does. */
    class Item(val mark: String, val next: String, val content: String)

    /** The [line] Enter was pressed at the end of, whose list is to go on once the new one is there. */
    private class Pending(val line: String, val item: Item)

    private var pending: Pending? = null
    /** The item before the mark just written, and that mark. */
    private var written: Item? = null
    // The mark the key being handled may still take back.
    private var reworkable: Item? = null

    fun clear() {
        pending = null
        written = null
        reworkable = null
    }

    /** A key is about to act. The app may not have told yet that the new line is there. */
    fun keyPressed(ic: InputConnection) {
        follow(ic)
        val last = written
        clear()
        reworkable = last
    }

    /** Enter is about to start a new line. True when it ended the list instead. */
    fun enter(ic: InputConnection, withNumbers: Boolean): Boolean {
        val before = ic.getTextBeforeCursor(MAX_LINE, 0)?.toString() ?: return false
        val line = before.substringAfterLast('\n')
        if (line.length == MAX_LINE) return false
        val item = itemIn(line, withNumbers) ?: return false
        if (item.content.isBlank() && ic.getTextAfterCursor(1, 0)?.firstOrNull().let { it == null || it == '\n' }) {
            ic.deleteSurroundingText(line.length, 0)
            return true
        }
        pending = Pending(line, item)
        return false
    }

    /**
     * Writes the next mark once the new line is there. An app with lists of its own has put one
     * there by then, and a line that is not empty gets none.
     */
    fun follow(ic: InputConnection) {
        val (line, item) = pending?.let { it.line to it.item } ?: return
        if (ic.getTextBeforeCursor(line.length + 1, 0)?.toString() != line + "\n") return
        pending = null
        ic.commitText(item.next, 1)
        written = item
    }

    /** Backspace right after a mark takes it whole, and leaves the line. */
    fun takeBack(ic: InputConnection): Boolean {
        val item = reworkable?.takeIf { isAtCursor(ic, it) } ?: return false
        return ic.deleteSurroundingText(item.next.length, 0)
    }

    /** Whether the item at the cursor starts with a capital, as the one before it does. Null anywhere else. */
    fun startsWithCapital(ic: InputConnection): Boolean? =
        written?.takeIf { isAtCursor(ic, it) }?.content?.firstOrNull(Char::isLetter)?.isUpperCase()

    private fun isAtCursor(ic: InputConnection, item: Item) =
        ic.getTextBeforeCursor(item.next.length + 1, 0)?.toString() == "\n" + item.next

    companion object {
        private const val MAX_LINE = 1_000
        private val BOX = Regex("([ \\t]*[-*] \\[)[ xX](] +)(.*)")
        private val BULLET = Regex("([ \\t]*[-*•–▪◦→] +)(.*)")
        private val NUMBER = Regex("([ \\t]*)(\\d{1,3})([.)] +)(.*)")
        private val LETTER = Regex("([ \\t]*)([a-yA-Y])(\\) +)(.*)")

        fun itemIn(line: String, withNumbers: Boolean = true): Item? {
            BOX.matchEntire(line)?.destructured?.let { (start, end, content) ->
                return Item(line.dropLast(content.length), "$start $end", content)
            }
            BULLET.matchEntire(line)?.destructured?.let { (mark, content) -> return Item(mark, mark, content) }
            if (!withNumbers) return null
            NUMBER.matchEntire(line)?.destructured?.let { (indent, number, end, content) ->
                return Item(indent + number + end, "$indent${number.toInt() + 1}$end", content)
            }
            return LETTER.matchEntire(line)?.destructured?.let { (indent, letter, end, content) ->
                Item(indent + letter + end, "$indent${letter[0] + 1}$end", content)
            }
        }
    }
}
