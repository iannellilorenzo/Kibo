package com.iannox.kibo

import android.view.inputmethod.InputConnection

/**
 * The words autocorrect replaced lately, followed through later edits so the cursor landing on
 * one can offer the original back. [onActiveChanged] gets the correction the cursor is on, or
 * null when it leaves it.
 */
internal class AutoCorrections(private val onActiveChanged: (Record?) -> Unit) {
    class Record(
        val original: String,
        val replacement: String,
        val prevWord: String,
        val separator: String,
        var start: Int,
        var end: Int,
    ) {
        /**
         * Whether [written], which the user left where this correction was undone, shows it was
         * wrong. Writing the correction after all says the undo was the slip, and another first
         * letter that a different word was started.
         */
        fun wasWrong(written: String): Boolean =
            !written.equals(replacement, ignoreCase = true) &&
                written.take(1).equals(original.take(1), ignoreCase = true)
    }

    private val records = ArrayDeque<Record>()
    var active: Record? = null
        private set
    private var cursor = -1
    // Our own edit moved the cursor: that update is no landing on a correction.
    private var ignoreNextSelection = false

    val lastSeparator: String? get() = records.lastOrNull()?.separator

    /** [replacement] now stands at [start] in place of [original], followed by [separator]. */
    fun add(original: String, replacement: String, prevWord: String, separator: String, start: Int) {
        if (records.size >= MAX_TRACKED) records.removeFirst()
        val end = start + replacement.length
        records.addLast(Record(original, replacement, prevWord, separator, start, end))
        cursor = end + separator.length
        ignoreNextSelection = true
    }

    /**
     * Follows the text through a selection change: corrections after the cursor shift with what
     * was typed or deleted before them, and a word edited since stops counting as a correction
     * once the cursor reaches it. True when the suggestion bar should follow the cursor, false
     * while it offers the original of the correction the cursor landed on.
     */
    fun onSelectionChanged(ic: InputConnection?, oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int): Boolean {
        if (ignoreNextSelection) {
            ignoreNextSelection = false
            cursor = newEnd
            return true
        }
        if (records.isNotEmpty()) {
            if (oldStart >= 0 && oldStart == oldEnd && newStart == newEnd) followEdit(ic, oldStart, newStart - oldStart)

            if (newStart == newEnd && newStart != oldStart) {
                val hit = records.lastOrNull { newStart in it.start..it.end }
                if (hit != null && ic != null && isIntact(ic, hit, newStart)) {
                    active = hit
                    cursor = newStart
                    onActiveChanged(hit)
                    return false
                }
                // Edited since it was corrected: the word is the user's now, not a correction.
                if (hit != null) records.remove(hit)
            }

            val current = active
            if (current != null && (newStart != newEnd || newStart !in current.start..current.end || current !in records)) {
                active = null
                onActiveChanged(null)
            }
        }
        cursor = newStart
        return active == null
    }

    /**
     * Puts back what was typed before the correction that just ended a word, if the cursor is
     * still right after it. [keepSeparator] keeps the separator that followed it.
     */
    fun revertLast(ic: InputConnection, keepSeparator: Boolean): Record? {
        val rec = records.lastOrNull() ?: return null
        val expected = rec.replacement + rec.separator
        if (cursor != rec.end + rec.separator.length || ic.getTextBeforeCursor(expected.length, 0)?.toString() != expected) {
            return null
        }
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(expected.length, 0)
            ic.commitText(if (keepSeparator) rec.original + rec.separator else rec.original, 1)
        } finally {
            ic.endBatchEdit()
        }
        records.removeLast()
        return rec
    }

    /**
     * Puts [word] where the active correction is. The cursor ends after the word and one space,
     * unless punctuation follows. Null, with nothing changed, when the cursor ([editorCursor], or
     * where it was last seen) is no longer on the correction; else whether a space ends the word.
     */
    fun replaceActive(ic: InputConnection, word: String, editorCursor: Int?): Boolean? {
        val rec = active ?: return null
        val at = editorCursor ?: cursor
        if (at < rec.start || at > rec.end) return null

        val beforeLen = at - rec.start
        val afterLen = rec.end - at
        var shift = word.length - (rec.end - rec.start)
        var endsWithSpace = true
        // Read before editing: inside a batch edit Chrome and WebViews still answer with the old
        // text, so a cursor tapped mid-word would see a letter and add a space before the comma.
        val nextChar = ic.getTextAfterCursor(afterLen + 1, 0)?.getOrNull(afterLen)

        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(beforeLen, afterLen)
            when {
                nextChar == ' ' -> {
                    ic.deleteSurroundingText(0, 1)
                    ic.commitText("$word ", 1)
                }
                nextChar == null || nextChar.isLetterOrDigit() -> {
                    ic.commitText("$word ", 1)
                    shift += 1
                }
                else -> {
                    ic.commitText(word, 1)
                    endsWithSpace = false
                }
            }
        } finally {
            ic.endBatchEdit()
        }

        for (other in records) {
            if (other !== rec && other.start >= rec.end) {
                other.start += shift
                other.end += shift
            }
        }
        ignoreNextSelection = true
        dismissActive()
        return endsWithSpace
    }

    /** The active correction is settled, replaced or turned down: it is no longer offered. */
    fun dismissActive() {
        active?.let { records.remove(it) }
        active = null
        onActiveChanged(null)
    }

    fun clear() {
        records.clear()
        active = null
        cursor = -1
        onActiveChanged(null)
    }

    /**
     * A collapsed cursor that moved by [delta] from [from] either typed or deleted there, which
     * shifts the corrections after it, or jumped, which shifts nothing. After an edit each of them
     * still reads at the same distance past the cursor; after a jump it rarely does.
     */
    private fun followEdit(ic: InputConnection?, from: Int, delta: Int) {
        val reach = records.maxOf { if (it.start > from) it.end - from else 0 }
        if (reach == 0) return
        val after = ic?.getTextAfterCursor(minOf(reach, READ_WINDOW), 0)?.toString()
        val iter = records.iterator()
        while (iter.hasNext()) {
            val rec = iter.next()
            if (rec.start <= from) continue
            // Out of sight, typing is the likelier of the two.
            val edited = rec.end - from > READ_WINDOW ||
                after?.regionMatches(rec.start - from, rec.replacement, 0, rec.replacement.length) != false
            if (!edited) continue
            rec.start += delta
            rec.end += delta
            if (rec.start < 0) iter.remove()
        }
    }

    /**
     * Whether the corrected word still reads as written, with no letter glued to either side:
     * the cursor reaching it may offer the original back, an edited word no longer may.
     */
    private fun isIntact(ic: InputConnection, rec: Record, at: Int): Boolean {
        val beforeLen = at - rec.start
        val afterLen = rec.end - at
        val before = ic.getTextBeforeCursor(beforeLen + 1, 0)?.toString() ?: return false
        val after = ic.getTextAfterCursor(afterLen + 1, 0)?.toString() ?: return false
        if (before.takeLast(beforeLen) + after.take(afterLen) != rec.replacement) return false
        val outsideBefore = before.dropLast(beforeLen).lastOrNull()
        val outsideAfter = after.drop(afterLen).firstOrNull()
        return outsideBefore?.isLetterOrDigit() != true && outsideAfter?.isLetterOrDigit() != true
    }

    companion object {
        private const val MAX_TRACKED = 5
        private const val READ_WINDOW = 256
        private const val ACCENTED_VOWELS = "àèéìòù"

        /**
         * Whether autocorrect would change [typed] into [top] beyond case or the apostrophe's
         * style. A word ending in an apostrophe is left as written, "po'" being complete and
         * "dell'" unfinished, unless it stands for an accent ("perche'").
         */
        fun changes(typed: String, top: String?): Boolean = when {
            top == null || typed.isEmpty() -> false
            typed.last() in TextScan.APOSTROPHES ->
                top.isNotEmpty() && top.last().lowercaseChar() in ACCENTED_VOWELS &&
                    top.dropLast(1).equals(typed.dropLast(2), ignoreCase = true)
            else -> !top.equals(typed.replace('\u2019', '\''), ignoreCase = true)
        }
    }
}
