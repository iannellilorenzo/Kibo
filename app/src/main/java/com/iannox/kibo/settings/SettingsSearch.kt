package com.iannox.kibo.settings

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.learning.FuzzyMatcher
import com.iannox.kibo.ui.DIVIDER_TAG
import com.iannox.kibo.ui.FoldingText
import com.iannox.kibo.ui.HEADING_TAG
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.words.Languages
import java.util.Locale

/**
 * Shows, of the pages, only the rows that say what is looked for. Laid out all together they would hold up the keys
 * being typed, which are drawn by the same thread: there are a few at first, and the others as they are scrolled to.
 */
internal class SettingsSearch(private val activity: SettingsActivity) {
    /** The [rows] found in a page, all of it if it is its title that was found. */
    private class Hit(val section: SettingsSection, val rows: List<View>, val rank: Int)

    // Visibility each view had before the search changed it.
    private val before = HashMap<View, Int>()

    /** As they were when [before] was last right about their rows: they can be opened among the results too. */
    private val wereOpen = HashMap<MoreRow, Boolean>()
    private val words = HashMap<String, List<FuzzyMatcher.Key>>()
    private var hits = emptyList<Hit>()
    private var query = ""
    private var limit = 0

    val hasFound get() = hits.isNotEmpty()
    val hasMore get() = hits.sumOf { it.rows.size } > limit

    /** The pages with something of [query], those that say it in a title first. */
    fun find(query: String, pages: List<SettingsSection>): List<SettingsSection> {
        if (query != this.query) limit = ROWS_AT_ONCE
        this.query = query
        followMoreRows()
        val wanted = SettingsQuery(query)
        hits = pages.mapNotNull { hitIn(it, wanted) }.sortedByDescending { it.rank }
        return hits.map { it.section }
    }

    /** Puts what was found on screen, out of the [pages] made so far. */
    fun show(pages: List<SettingsSection>) {
        var left = limit
        val shown = hits.associate { hit ->
            val rows = hit.rows.take(left)
            left -= rows.size
            hit.section to rows.toHashSet()
        }
        for (page in pages) {
            val rows = shown[page]
            val isShown = rows != null && (rows.isNotEmpty() || page.onShown != null)
            if (rows != null && isShown) {
                if (page.onShown == null) {
                    for (row in rowsOf(page)) setVisible(row, row in rows)
                } else if (!page.card.view.isShown) {
                    page.onShown.invoke()
                }
            }
            page.card.view.isVisible = isShown
        }
    }

    fun showMore(pages: List<SettingsSection>) {
        limit += ROWS_AT_ONCE
        find(query, pages)
        show(pages)
    }

    /** Everything as it was. */
    fun end() {
        followMoreRows()
        for ((view, visibility) in before) view.visibility = visibility
        before.clear()
        wereOpen.clear()
        hits = emptyList()
        query = ""
    }

    /** Whether [row] will be [shown] once the search ends: until then that is what hides it. */
    fun setShownLater(row: View, shown: Boolean): Boolean {
        if (row !in before) return false
        before[row] = if (shown) View.VISIBLE else View.GONE
        return true
    }

    private fun followMoreRows() {
        for ((more, wasOpen) in wereOpen) {
            if (more.isOpen == wasOpen) continue
            wereOpen[more] = more.isOpen
            for (row in more.rows) setShownLater(row, more.isOpen)
        }
    }

    private fun setVisible(row: View, visible: Boolean) {
        before.putIfAbsent(row, row.visibility)
        if (row is MoreRow) wereOpen.putIfAbsent(row, row.isOpen)
        row.isVisible = visible
    }

    private fun rowsOf(page: SettingsSection) = page.card.body.let { body -> (0 until body.childCount).map(body::getChildAt) }

    private fun hitIn(page: SettingsSection, wanted: SettingsQuery): Hit? {
        val isNamed = wanted.matches(wordsOf(activity.getString(page.title)))
        if (page.onShown != null) return if (isNamed) Hit(page, emptyList(), PAGE_TITLE) else null
        val rows = rowsOf(page)
        fun isThere(row: View) = (before[row] ?: row.visibility) != View.GONE
        if (isNamed) return Hit(page, rows.filter(::isThere), PAGE_TITLE)
        val folded = rows.filterIsInstance<MoreRow>().flatMapTo(HashSet()) { it.rows }
        var rank = 0
        val found = rows.filter { row ->
            if (row is MoreRow || row.tag == DIVIDER_TAG || row.tag == HEADING_TAG || row !in folded && !isThere(row)) return@filter false
            val texts = ArrayList<String>().also { collectTexts(row, it) }
            if (!wanted.matches(texts.flatMap(::wordsOf))) return@filter false
            rank = maxOf(rank, if (wanted.matches(wordsOf(texts.first()))) ROW_TITLE else ROW_TEXT)
            true
        }
        return if (found.isEmpty()) null else Hit(page, found, rank)
    }

    /** Reduced once: what the rows say hardly ever changes between a letter and the next. */
    private fun wordsOf(text: String) = words.getOrPut(text) { SettingsQuery.wordsOf(text) }

    private fun collectTexts(view: View, into: MutableList<String>) {
        when (view) {
            is EditText -> view.hint?.let { into += it.toString() }
            is FoldingText -> into += view.whole.toString()
            is TextView -> into += withLanguageNames(view.text?.toString().orEmpty(), activity.resources.configuration.locales[0])
            is ViewGroup -> for (i in 0 until view.childCount) collectTexts(view.getChildAt(i), into)
        }
    }

    private companion object {
        /** More than fit on a phone's screen, title of the page included. */
        const val ROWS_AT_ONCE = 14

        const val PAGE_TITLE = 3
        const val ROW_TITLE = 2
        const val ROW_TEXT = 1
    }
}

/** A language's code with the names it is looked for by: its own, and the one in [locale]. Any other [text] as it is. */
internal fun withLanguageNames(text: String, locale: Locale): String {
    if (text !in Languages.ALL) return text
    return "$text ${KeyboardLayouts.spaceLabel(text)} ${Locale.forLanguageTag(text).getDisplayLanguage(locale)}"
}

/** What was typed in the search: a text matches when it has every word, or one close to it. */
internal class SettingsQuery(query: String) {
    private val wanted = query.split(' ').filter { it.isNotBlank() }.take(MAX_WORDS).map(FuzzyMatcher::Key)

    /** Which of the [wanted] each word is, as bits: the same words come back in most rows. */
    private val known = HashMap<String, Int>()
    private val all = (1 shl wanted.size) - 1

    fun matches(text: String): Boolean = matches(wordsOf(text))

    fun matches(words: List<FuzzyMatcher.Key>): Boolean {
        var found = 0
        for (word in words) found = found or known.getOrPut(word.text) { wantedIn(word) }
        return found == all
    }

    private fun wantedIn(word: FuzzyMatcher.Key): Int {
        var bits = 0
        for ((i, key) in wanted.withIndex()) {
            // One or two letters are in the middle of half the words there are.
            val enough = if (key.text.length <= 2) STARTS_ALIKE else CLOSE
            if ((FuzzyMatcher.score(key, word) ?: 0) >= enough) bits = bits or (1 shl i)
        }
        return bits
    }

    companion object {
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        /** As many as the bits of an Int can tell apart. */
        private const val MAX_WORDS = 30

        // FuzzyMatcher's: below the first are letters inside a word, below the second only scattered ones, too loose for labels.
        private const val STARTS_ALIKE = 850
        private const val CLOSE = 400

        fun wordsOf(text: String) = text.split(NON_WORD).filter { it.isNotEmpty() }.distinct().map(FuzzyMatcher::Key)
    }
}
