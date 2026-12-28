package com.iannox.kibo.writing

import com.iannox.kibo.R
import java.text.Collator

/** Tidies the lines of a selected text. In a list the marks stay where they are, and only what they mark moves. */
object TextLines {
    enum class Action(val label: Int, val description: Int) {
        SORT(R.string.lines_sort, R.string.lines_sort_desc),
        UNIQUE(R.string.lines_unique, R.string.lines_unique_desc),
        JOIN(R.string.lines_join, R.string.lines_join_desc),
        LIST(R.string.lines_list, R.string.lines_list_desc)
    }

    const val MAX_CHARS = 20_000
    private const val BULLET = "- "
    private val DIGITS_OR_NOT = Regex("\\d+|\\D+")

    /** What there is to do with [text]: nothing on a single line. */
    fun actionsFor(text: String): List<Action> =
        if ('\n' !in text.trim()) emptyList() else Action.entries.filter { apply(text, it) != null }

    /** [text] after [action], null if it stays the same. */
    fun apply(text: String, action: Action): String? {
        val lines = text.split('\n')
        return when (action) {
            Action.SORT -> sorted(lines)
            Action.UNIQUE -> unique(lines)
            Action.JOIN -> joined(lines)
            Action.LIST -> listed(lines)
        }.takeIf { it != text }
    }

    private fun itemsOf(lines: List<String>): List<ListLines.Item>? =
        lines.filter { it.isNotBlank() }.map { ListLines.itemIn(it) ?: return null }.takeIf { it.isNotEmpty() }

    /** From the first to the last, or back if they already are. Blank lines stay where they are. */
    private fun sorted(lines: List<String>): String {
        val items = itemsOf(lines)
        val contents = items?.map { it.content } ?: lines.filter { it.isNotBlank() }
        val inOrder = contents.sortedWith(NATURAL)
        val next = (if (inOrder == contents) contents.sortedWith(NATURAL.reversed()) else inOrder).iterator()
        val marks = items?.iterator()
        return lines.joinToString("\n") { if (it.isBlank()) it else marks?.next()?.mark.orEmpty() + next.next() }
    }

    /** Keeps the first of the lines that say the same, whatever their case. A list is numbered again. */
    private fun unique(lines: List<String>): String {
        val seen = HashSet<String>()
        val items = itemsOf(lines)
        val kept = lines.filter { it.isBlank() || seen.add((if (items == null) it else ListLines.itemIn(it)!!.content).trim().lowercase()) }
        if (items == null || kept.size == lines.size) return kept.joinToString("\n")
        val marks = items.iterator()
        return kept.joinToString("\n") { if (it.isBlank()) it else marks.next().mark + ListLines.itemIn(it)!!.content }
    }

    /** One line for each paragraph; the items of a list, with commas between them. */
    private fun joined(lines: List<String>): String {
        itemsOf(lines)?.let { items -> return items.joinToString(", ") { it.content.trim().trimEnd(',', ';') } }
        val joined = StringBuilder()
        for ((i, line) in lines.withIndex()) {
            val isNewParagraph = line.isBlank() || i == 0 || lines[i - 1].isBlank()
            when {
                isNewParagraph -> if (i > 0) joined.append('\n')
                // A word parted at the end of its line.
                joined.endsWith('-') && joined.getOrNull(joined.length - 2)?.isLetter() == true && line.trimStart()[0].isLowerCase() ->
                    joined.setLength(joined.length - 1)
                else -> joined.append(' ')
            }
            joined.append(if (isNewParagraph) line.trimEnd() else line.trim())
        }
        return joined.toString()
    }

    /** With a bullet each, or without their marks if they all have one. */
    private fun listed(lines: List<String>): String {
        val isList = itemsOf(lines) != null
        return lines.joinToString("\n") {
            if (it.isBlank()) it else if (isList) ListLines.itemIn(it)!!.content else BULLET + it.trimStart()
        }
    }

    /** As a person would: whatever the case, accents beside their letter, and 2 before 10. */
    private val NATURAL = Comparator<String> { a, b ->
        val collator = Collator.getInstance()
        val mine = DIGITS_OR_NOT.findAll(a.trim()).map { it.value }.toList()
        val others = DIGITS_OR_NOT.findAll(b.trim()).map { it.value }.toList()
        mine.zip(others).firstNotNullOfOrNull { (one, other) ->
            val order = if (one[0].isDigit() && other[0].isDigit()) one.toBigInteger().compareTo(other.toBigInteger()) else collator.compare(one, other)
            order.takeIf { it != 0 }
        } ?: mine.size.compareTo(others.size)
    }
}
