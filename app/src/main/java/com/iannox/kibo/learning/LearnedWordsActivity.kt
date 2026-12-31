package com.iannox.kibo.learning

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.learning.WordRow.Tab
import com.iannox.kibo.settings.AutoBackup
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.ifStillOpen
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.paintChoice
import com.iannox.kibo.ui.paintPage
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.searchField
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withButton
import com.iannox.kibo.words.KiboDictionaryLoader

/**
 * Lists learned words, words Kibo stopped writing by itself, and words removed from suggestions,
 * with fuzzy search: learned words can be forgotten, the others restored.
 */
internal class LearnedWordsActivity : Activity(), WordRowView.Actions {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    companion object {
        /** Opens the screen on the swipes recorded for tuning glide typing. */
        const val EXTRA_SHOW_SWIPES = "show_swipes"
        /** With [EXTRA_SHOW_SWIPES]: only the words whose swipes Kibo misreads. */
        const val EXTRA_MISREAD_ONLY = "misread_only"
        private const val STATE_TAB = "tab"
        private const val STATE_MISREAD_ONLY = "misread_only"
    }

    private var tab = Tab.LEARNED
    private var misreadOnly = false
    private val swipes = RecordedSwipes(
        this, onProgress = { if (tab == Tab.SWIPES) renderBar() }, onRead = { if (tab == Tab.SWIPES) reload() }
    )
    private var expandedSwipeWord: String? = null
    private var rows: List<WordRow> = emptyList()
    private var visible: List<WordRow> = emptyList()
    // Forgetting only edits storage; the engine is rebuilt once when the screen is left.
    private var engineStale = false
    private var typos: Map<String, String> = emptyMap()

    private lateinit var search: EditText
    private lateinit var description: TextView
    private lateinit var tabs: List<TextView>
    private lateinit var summary: TextView
    private lateinit var bar: LinearLayout
    private lateinit var barLabel: TextView
    private lateinit var barAction: Button
    private lateinit var emptyState: TextView
    private lateinit var list: ListView
    private lateinit var actOnAll: Button
    private val adapter = WordsAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        setContentView(column {
            paintPage()
            padForSystemBarsAndKeyboard()
            addView(createContent(), LinearLayout.LayoutParams(MATCH, 0, 1f))
        })
        if (savedInstanceState != null) {
            tab = Tab.entries[savedInstanceState.getInt(STATE_TAB)]
            misreadOnly = savedInstanceState.getBoolean(STATE_MISREAD_ONLY)
        } else {
            if (intent.getBooleanExtra(EXTRA_SHOW_SWIPES, false)) tab = Tab.SWIPES
            misreadOnly = intent.getBooleanExtra(EXTRA_MISREAD_ONLY, false)
        }
        reload()
        findTypos()
    }

    private fun createContent() = column {
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(row {
            addView(iconButton(R.drawable.ic_set_back, getString(R.string.back)) { finish() })
            addView(textView(getString(R.string.learned_words_screen), 24f) { setPadding(dp(6), 0, 0, 0) })
        })
        addView(createTabRow())
        addView(createSearchRow())
        list = createList()
        addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        actOnAll = createActOnAllButton()
        addView(actOnAll)
    }

    /** What the tab's words are. It scrolls away with them: in a large font it alone fills the screen. */
    private fun createListHeader() = column {
        description = textView("", 13f) {
            alpha = 0.7f
            setPadding(0, dp(12), 0, 0)
        }
        addView(description)
        summary = textView("", 12.5f, Typeface.DEFAULT_BOLD, uiColor(R.color.key_enter_bg)) {
            setPadding(dp(2), dp(12), 0, dp(6))
        }
        addView(summary)
        addView(createBar())
        emptyState = textView("", 13.5f) {
            alpha = 0.6f
            gravity = Gravity.CENTER
            setPadding(0, dp(32), 0, dp(32))
        }
        addView(emptyState)
    }

    private fun createTabRow() = LinearLayout(this).apply {
        background = roundedBox(uiColor(R.color.key_action_bg), 22)
        setPadding(dp(3), dp(3), dp(3), dp(3))
        layoutParams = fullWidth().apply { topMargin = dp(14) }
        tabs = Tab.entries.map(::createTab)
        tabs.forEach(::addView)
    }

    private fun createTab(shown: Tab) = textView(getString(shown.label), 14f, MEDIUM_FONT) {
        gravity = Gravity.CENTER
        maxLines = 1
        setFittingTextSize(14f)
        layoutParams = stretched(dp(38))
        setOnClickListener {
            if (tab != shown) {
                tab = shown
                search.setText("")
                reload()
                list.setSelection(0)
            }
        }
    }

    private fun createSearchRow() = row {
        layoutParams = fullWidth().apply { topMargin = dp(12) }
        search = searchField(R.string.search_words, hintAlpha = 0x99) {
            applyFilter()
            list.setSelection(0)
        }.apply { layoutParams = stretched() }
        addView(search)
        addView(iconButton(R.drawable.ic_set_close, getString(R.string.clear_search)) { search.setText("") }
            .margins { marginStart = dp(4) })
    }

    /** One line about the tab's words, with a button that acts on it. */
    private fun createBar(): View {
        barLabel = textView("", 13f) { layoutParams = stretched() }
        barAction = accentPill("") {}
        bar = withButton(barLabel, barAction).apply {
            background = roundedBox(uiColor(R.color.key_action_bg), 18)
            setPadding(dp(14), dp(6), dp(6), dp(6))
            layoutParams = fullWidth().apply { bottomMargin = dp(8) }
        }
        return bar
    }

    private fun createList() = ListView(this).apply {
        addHeaderView(createListHeader(), null, false)
        adapter = this@LearnedWordsActivity.adapter
        divider = ColorDrawable(Color.TRANSPARENT)
        dividerHeight = dp(2)
        isVerticalScrollBarEnabled = true
    }

    private fun createActOnAllButton() = actionButton("") {
        when (tab) {
            Tab.LEARNED -> confirmForgetAll()
            Tab.HELD, Tab.REMOVED -> restoreAll(rows)
            Tab.SWIPES -> confirmDeleteSwipes()
        }
    }.apply { layoutParams = fullWidth().apply { topMargin = dp(10) } }

    /** Asks the engine, once it holds the dictionaries, which learned words look like slips. */
    private fun findTypos() {
        val kept = LearnedVocabulary.keptWords(this)
        val words = LearnedVocabulary.entries(this).map { it.word }.filterNot { it in kept }
        KiboDictionaryLoader.ensureLoadedAsync(this)
        KiboDictionaryLoader.runAfterLoad {
            val found = KrustBridge.safeLikelyTypos(words)
            ifStillOpen {
                if (found.isEmpty()) return@ifStillOpen
                typos = found
                if (tab == Tab.LEARNED) reload()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, tab.ordinal)
        outState.putBoolean(STATE_MISREAD_ONLY, misreadOnly)
    }

    override fun onDestroy() {
        swipes.stop()
        super.onDestroy()
    }

    private fun isSearching() = !search.text.isNullOrBlank()

    private fun renderBar() {
        if (isSearching()) {
            bar.isVisible = false
            return
        }
        // Never hidden just to be shown again: a screen reader reading it would lose its place.
        when (tab) {
            Tab.LEARNED -> {
                val typoCount = rows.count { it.typoOf != null }
                if (typoCount == 0) bar.isVisible = false
                else showBar(
                    resources.getQuantityString(R.plurals.likely_typos, typoCount, typoCount),
                    resources.getQuantityString(R.plurals.forget_typos, typoCount),
                    ::confirmForgetTypos
                )
            }
            Tab.HELD, Tab.REMOVED -> bar.isVisible = false
            Tab.SWIPES -> {
                val tally = swipes.tally
                if (tally == null || tally.counts.isEmpty()) bar.isVisible = false else renderMisreadsBar(tally)
            }
        }
    }

    private fun showBar(label: String, action: String? = null, onClick: () -> Unit = {}) {
        bar.isVisible = true
        barLabel.text = label
        barAction.text = action.orEmpty()
        barAction.isVisible = action != null
        barAction.setOnClickListener { onClick() }
    }

    private fun renderMisreadsBar(tally: SwipeTally) {
        val misreadWords = tally.misreadWords
        when {
            tally.misreads == null -> showBar(getString(R.string.checking_swipes, swipes.checkedPct))
            tally.misreads.isEmpty() -> showBar(getString(R.string.swipes_need_keyboard))
            misreadOnly -> showBar(getString(R.string.misread_words_header), getString(R.string.show_all)) { showMisreads(only = false) }
            misreadWords == 0 -> showBar(getString(R.string.swipes_all_right))
            else -> showBar(
                resources.getQuantityString(R.plurals.words_misread, misreadWords, misreadWords),
                getString(R.string.show_them)
            ) { showMisreads(only = true) }
        }
    }

    private fun showMisreads(only: Boolean) {
        misreadOnly = only
        reload()
    }

    override fun onPause() {
        super.onPause()
        if (engineStale) {
            engineStale = false
            LearnedVocabulary.applyToEngine(this)
        }
    }

    private fun reload() {
        rows = when (tab) {
            // Likely typos first: they are the ones worth a look.
            Tab.LEARNED -> LearnedVocabulary.entries(this)
                .map { WordRow(tab, it, typos[it.word]) }
                .sortedByDescending { it.typoOf != null }
            Tab.HELD -> LearnedVocabulary.heldWords(this).map { WordRow(tab, LearnedVocabulary.Entry(it.word, 0), held = it) }
            Tab.REMOVED -> LearnedVocabulary.removedWords(this).map { WordRow(tab, LearnedVocabulary.Entry(it, 0)) }
            Tab.SWIPES -> swipeRows()
        }
        for ((view, shown) in tabs.zip(Tab.entries)) view.paintChoice(shown == tab, radiusDp = 20, idle = null)
        description.text = getString(tab.description)
        actOnAll.text = getString(tab.actOnAll)
        applyFilter()
    }

    private fun swipeRows(): List<WordRow> {
        val tally = swipes.tally
        if (tally == null) {
            swipes.load()
            return emptyList()
        }
        val all = tally.counts.map { WordRow(tab, it, misread = tally.misreads?.get(it.word)) }
        return if (misreadOnly) all.filter { it.isMisread }.sortedByDescending { it.misread?.wrong } else all
    }

    private fun wordCount(n: Int) = resources.getQuantityString(R.plurals.words_count, n, n)

    private fun applyFilter() {
        val query = search.text?.toString().orEmpty()
        val searching = isSearching()
        visible = if (searching) FuzzyMatcher.rank(query, rows) { it.key } else rows
        // Above the keyboard there is room for what was found, and little else.
        description.isVisible = !searching
        renderBar()
        adapter.notifyDataSetChanged()
        summary.text = when {
            rows.isEmpty() -> ""
            searching -> getString(R.string.shown_of_words, visible.size, wordCount(rows.size))
            else -> wordCount(rows.size)
        }
        emptyState.isVisible = visible.isEmpty()
        emptyState.text = if (rows.isEmpty()) whyEmpty() else getString(R.string.no_word_matches, query)
        actOnAll.isEnabled = rows.isNotEmpty()
        actOnAll.alpha = if (rows.isEmpty()) 0.4f else 1f
    }

    private fun whyEmpty(): String = getString(when (tab) {
        Tab.LEARNED -> R.string.nothing_learned
        Tab.HELD -> R.string.nothing_held
        Tab.REMOVED -> R.string.nothing_removed
        Tab.SWIPES -> when {
            swipes.tally == null -> R.string.loading_swipes
            !misreadOnly || swipes.tally?.counts.isNullOrEmpty() -> R.string.no_swipes
            swipes.tally?.misreads == null -> R.string.checking_swipes_empty
            else -> R.string.swipes_all_right_empty
        }
    })

    override fun forget(row: WordRow) {
        val word = row.entry.word
        if (row.tab == Tab.SWIPES) {
            swipes.delete(word)
        } else {
            LearnedVocabulary.forget(this, listOf(word))
            engineStale = true
        }
        reload()
    }

    override fun keep(word: String) {
        LearnedVocabulary.keep(this, word)
        typos = typos - word
        reload()
    }

    override fun restore(row: WordRow) = restoreAll(listOf(row))

    private fun restoreAll(restored: List<WordRow>) {
        val (held, removed) = restored.partition { it.held != null }
        held.mapNotNull { it.held }.forEach { LearnedVocabulary.release(this, it) }
        if (removed.isNotEmpty()) LearnedVocabulary.restore(this, removed.map { it.entry.word })
        reload()
    }

    override fun expand(word: String) {
        expandedSwipeWord = word.takeIf { it != expandedSwipeWord }
        adapter.notifyDataSetChanged()
    }

    override fun showSwipes(word: String) {
        val appCtx = applicationContext
        inBackground({
            val samples = GlideSampleRecorder.samples(appCtx, word)
            samples to KrustBridge.safeReadRecordedSwipes(samples.map { it.line })
        }) { found ->
            val (samples, reads) = found ?: return@inBackground
            if (samples.isNotEmpty()) SwipeDialog(this, word, samples.toMutableList(), reads.toMutableList(), swipes, ::reload).show()
        }
    }

    private fun confirmDeleteSwipes() {
        val total = swipes.tally?.counts.orEmpty().sumOf { it.uses }
        val message = getString(
            R.string.delete_swipes_message, resources.getQuantityString(R.plurals.swipes_count, total, total), wordCount(rows.size)
        )
        confirm(R.string.delete_all_swipes_title, message, R.string.delete) {
            swipes.deleteAll()
            misreadOnly = false
        }
    }

    private fun confirmForgetTypos() {
        val slips = rows.filter { it.typoOf != null }
        val message = getString(R.string.forget_typos_message, slips.joinToString("\n") { "${it.entry.word} → ${it.typoOf}" })
        confirm(R.string.forget_typos_title, message, R.string.forget) {
            LearnedVocabulary.forget(this, slips.map { it.entry.word })
            engineStale = true
        }
    }

    private fun confirmForgetAll() {
        val message = resources.getQuantityString(R.plurals.forget_all_message, rows.size, rows.size)
        confirm(R.string.forget_all_title, message, R.string.forget_all) {
            LearnedVocabulary.forgetAll(this)
            AutoBackup.leaveOut(this, AutoBackup.leftOut(this) - Part.LEARNED)
            engineStale = true
        }
    }

    private fun confirm(title: Int, message: String, button: Int, change: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(getString(title))
            .setMessage(message)
            .setPositiveButton(getString(button)) { _, _ ->
                change()
                reload()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private inner class WordsAdapter : BaseAdapter() {
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView as? WordRowView ?: WordRowView(this@LearnedWordsActivity, this@LearnedWordsActivity)
            val row = visible[position]
            view.bind(row, isExpanded = tab == Tab.SWIPES && row.entry.word == expandedSwipeWord)
            // The group's outer corners are round, the ones between rows nearly square.
            view.background = roundedBox(
                uiColor(R.color.key_bg),
                if (position == 0) 24 else 6,
                if (position == visible.lastIndex) 24 else 6
            )
            return view
        }
    }
}
