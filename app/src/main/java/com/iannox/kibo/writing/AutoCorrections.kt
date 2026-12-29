package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection

/**
 * The words autocorrect replaced lately, followed through later edits so the cursor landing on
 * one can offer the original back. [inText] finds one the text itself still marks where the cursor
 * is, for those no longer followed. [onActiveChanged] gets the correction the cursor is on, or null
 * when it leaves it.
 */
internal class AutoCorrections(
    private val inText: (InputConnection, Int) -> Record? = { _, _ -> null },
    private val onActiveChanged: (Record?) -> Unit
) {
    class Record(
        val original: String,
        val replacement: String,
        val prevWord: String,
        val separator: String,
        var start: Int,
        var end: Int,
    ) {
        /** The user does not want the original: kept, or it would be found in the text again. */
        var turnedDown = false

        /** What it did to the word itself, where it corrected the one before too. */
        fun ofLastWord(): Record =
            if (' ' !in original) this
            else Record(
                original.substringAfterLast(' '), replacement.substringAfterLast(' '), prevWord, separator, start, end
            )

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
    // Where our own edit left the cursor: getting there is no landing on a correction.
    private var ownCursor = -1

    val lastSeparator: String? get() = records.lastOrNull()?.separator

    /** [replacement] now stands at [start] in place of [original], followed by [separator]. */
    fun add(original: String, replacement: String, prevWord: String, separator: String, start: Int) {
        if (records.size >= MAX_TRACKED) records.removeFirst()
        val end = start + replacement.length
        shiftFrom(start + original.length, by = replacement.length + separator.length - original.length)
        records.addLast(Record(original, replacement, prevWord, separator, start, end))
        cursor = end + separator.length
        ownCursor = cursor
    }

    private fun shiftFrom(position: Int, by: Int) {
        for (rec in records) {
            if (rec.start < position) continue
            rec.start += by
            rec.end += by
        }
    }

    /**
     * Follows the text through a selection change: corrections after the cursor shift with what
     * was typed or deleted before them, and a word edited since stops counting as a correction
     * once the cursor reaches it. True when the suggestion bar should follow the cursor, false
     * while it offers the original of the correction the cursor landed on. [typed] when a key
     * moved it: the word there is one being written.
     */
    fun onSelectionChanged(
        ic: InputConnection?, oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, typed: Boolean = false
    ): Boolean {
        val collapsed = newStart == newEnd
        val ours = collapsed && newStart == ownCursor
        ownCursor = -1
        if (ours) {
            cursor = newEnd
            return true
        }
        if (oldStart >= 0 && oldStart == oldEnd && collapsed) followEdit(ic, oldStart, newStart - oldStart)
        if (collapsed && (newStart != oldStart || newEnd != oldEnd) && land(ic, newStart, searchText = !typed)) return false

        val current = active
        if (current != null && (!collapsed || newStart !in current.start..current.end || current !in records)) leave()
        cursor = newStart
        return active == null
    }

    /** Offers the original of the correction the cursor, now [at], is on. False with none there. */
    fun land(ic: InputConnection?, at: Int, searchText: Boolean = true): Boolean {
        if (ic == null || at < 0) return false
        val hit = records.lastOrNull { at in it.start..it.end }
        val found = when (hit?.let { isIntact(ic, it, at) ?: return false }) {
            true -> hit.takeIf { !it.turnedDown } ?: return false
            else -> {
                // Edited since it was corrected: the word is the user's now, not a correction.
                if (hit != null) records.remove(hit)
                (if (searchText) inText(ic, at) else null)?.also(records::addFirst) ?: return false
            }
        }
        active = found
        cursor = at
        onActiveChanged(found)
        return true
    }

    /** The field is back with the cursor [at], perhaps with another text, as once a message is sent. */
    fun reopen(ic: InputConnection, at: Int) {
        val before = ic.getTextBeforeCursor(READ_WINDOW, 0)?.toString() ?: return
        val after = ic.getTextAfterCursor(READ_WINDOW, 0)?.toString() ?: return
        val from = at - before.length
        records.removeAll {
            // Past the window only the text's end tells.
            val beyond = it.start < from || it.end > at + after.length && after.length == READ_WINDOW
            !beyond && !(before + after).regionMatches(it.start - from, it.replacement, 0, it.replacement.length)
        }
        land(ic, at)
    }

    /** The cursor is on no correction any more; they are all still followed. */
    fun leave() {
        if (active == null) return
        active = null
        onActiveChanged(null)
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
        ic.replaceAround(expected.length, 0, if (keepSeparator) rec.original + rec.separator else rec.original)
        records.removeLast()
        return rec
    }

    /**
     * Puts [word] where the active correction is. The cursor ends after the word and one space,
     * unless punctuation follows. Null, with nothing changed, when the cursor ([editorCursor], or
     * where it was last seen) is no longer on the correction or it was edited; else whether a
     * space ends the word.
     */
    fun replaceActive(ic: InputConnection, word: String, editorCursor: Int?): Boolean? {
        val rec = active ?: return null
        val at = cursorOn(rec, ic, editorCursor) ?: return null

        val beforeLen = at - rec.start
        val afterLen = rec.end - at
        var shift = word.length - (rec.end - rec.start)
        var endsWithSpace = true
        // Read before editing: inside a batch edit Chrome and WebViews still answer with the old
        // text, so a cursor tapped mid-word would see a letter and add a space before the comma.
        val nextChar = ic.getTextAfterCursor(afterLen + 1, 0)?.getOrNull(afterLen)

        ic.inBatch {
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
        }

        records.remove(rec)
        shiftFrom(rec.end, by = shift)
        ownCursor = rec.start + word.length + if (endsWithSpace) 1 else 0
        leave()
        return endsWithSpace
    }

    /** Deletes the word of the active correction and a space beside it. False, with nothing changed, where [replaceActive] is null. */
    fun deleteActive(ic: InputConnection, editorCursor: Int?): Boolean {
        val rec = active ?: return false
        val at = cursorOn(rec, ic, editorCursor) ?: return false
        val beforeLen = at - rec.start
        val afterLen = rec.end - at
        val nextChar = ic.getTextAfterCursor(afterLen + 1, 0)?.getOrNull(afterLen)
        val spaced = ic.getTextBeforeCursor(beforeLen + 1, 0)?.let { it.length > beforeLen && it[0] == ' ' } == true
        // At the end of the text, the space before is for the word that comes next.
        val spaceBefore = if (spaced && nextChar != null) 1 else 0
        val spaceAfter = if (!spaced && nextChar == ' ') 1 else 0
        ic.deleteSurroundingText(beforeLen + spaceBefore, afterLen + spaceAfter)

        records.remove(rec)
        shiftFrom(rec.end, by = rec.start - rec.end - spaceBefore - spaceAfter)
        ownCursor = rec.start - spaceBefore
        leave()
        return true
    }

    /** Where on [rec] the cursor is, null if it left it or the word was edited. */
    private fun cursorOn(rec: Record, ic: InputConnection, editorCursor: Int?): Int? {
        val at = editorCursor ?: cursor
        // A letter typed into it just before may not have been reported yet.
        return at.takeIf { it in rec.start..rec.end && isIntact(ic, rec, it) != false }
    }

    /** The original of the active correction is not wanted: it is no longer offered. */
    fun turnDown() {
        active?.turnedDown = true
        leave()
    }

    fun clear() {
        records.clear()
        active = null
        cursor = -1
        ownCursor = -1
        onActiveChanged(null)
    }

    /**
     * A collapsed cursor that moved by [delta] from [from] either typed or deleted there, which
     * shifts the corrections after it, or jumped, which shifts nothing. After an edit each of them
     * still reads at the same distance past the cursor; after a jump it rarely does.
     */
    private fun followEdit(ic: InputConnection?, from: Int, delta: Int) {
        if (delta < 0) dropDeleted(ic, from + delta, from)
        if (records.isEmpty()) return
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

    /** Forgets the corrections the cursor went back over from [until] to [at], unless it only jumped. */
    private fun dropDeleted(ic: InputConnection?, at: Int, until: Int) {
        if (records.none { it.start in at until until }) return
        val after = ic?.getTextAfterCursor(READ_WINDOW, 0)?.toString() ?: return
        records.removeAll {
            it.start in at until until && it.end - at <= READ_WINDOW &&
                !after.regionMatches(it.start - at, it.replacement, 0, it.replacement.length)
        }
    }

    /**
     * Whether the corrected word still reads as written, with no letter glued to either side:
     * the cursor reaching it may offer the original back, an edited word no longer may. Null when
     * the text can not be read.
     */
    private fun isIntact(ic: InputConnection, rec: Record, at: Int): Boolean? {
        val beforeLen = at - rec.start
        val afterLen = rec.end - at
        val before = ic.getTextBeforeCursor(beforeLen + 1, 0)?.toString() ?: return null
        val after = ic.getTextAfterCursor(afterLen + 1, 0)?.toString() ?: return null
        if (before.takeLast(beforeLen) + after.take(afterLen) != rec.replacement) return false
        val outsideBefore = before.dropLast(beforeLen).lastOrNull()
        val outsideAfter = after.drop(afterLen).firstOrNull()
        return outsideBefore?.isLetterOrDigit() != true && outsideAfter?.isLetterOrDigit() != true
    }

    companion object {
        private const val MAX_TRACKED = 50
        private const val READ_WINDOW = 256
        private const val ACCENTED_VOWELS = "àèéìòù"

        /**
         * Whether autocorrect would change [typed] into [top] beyond the apostrophe's style, or case
         * but for the English pronoun's ("i'm"). A word ending in an apostrophe is left as written,
         * "po'" being complete and "dell'" unfinished, unless it stands for an accent ("perche'").
         */
        fun changes(typed: String, top: String?): Boolean = when {
            top == null || typed.isEmpty() -> false
            typed.last() in TextScan.APOSTROPHES ->
                top.isNotEmpty() && top.last().lowercaseChar() in ACCENTED_VOWELS &&
                    top.dropLast(1).equals(typed.dropLast(2), ignoreCase = true)
            typed.startsWith('i') && top.startsWith("I'") -> true
            else -> !top.equals(typed.replace('\u2019', '\''), ignoreCase = true)
        }
    }
}
