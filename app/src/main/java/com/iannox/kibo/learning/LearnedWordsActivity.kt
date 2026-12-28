package com.iannox.kibo.learning

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.errorColor
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.paintChoice
import com.iannox.kibo.ui.plainPill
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
class LearnedWordsActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    /** [typoOf] is the dictionary word this learned one looks like a slip of. */
    private class Row(
        val entry: LearnedVocabulary.Entry,
        val typoOf: String? = null,
        val misread: GlideTuner.Misread? = null,
        val held: LearnedVocabulary.Held? = null
    ) {
        val key = FuzzyMatcher.Key(entry.word)
        val isMisread get() = misread != null && misread.wrong > 0
    }

    companion object {
        /** Opens the screen on the swipes recorded for tuning glide typing. */
        const val EXTRA_SHOW_SWIPES = "show_swipes"
        /** With [EXTRA_SHOW_SWIPES]: only the words whose swipes Kibo misreads. */
        const val EXTRA_MISREAD_ONLY = "misread_only"
        private const val STATE_TAB = "tab"
        private const val STATE_MISREAD_ONLY = "misread_only"
    }

    private enum class Tab(val label: Int, val description: Int, val actOnAll: Int) {
        LEARNED(R.string.tab_learned, R.string.tab_learned_desc, R.string.forget_all_learned_words),
        HELD(R.string.tab_held, R.string.tab_held_desc, R.string.restore_all_held),
        REMOVED(R.string.tab_removed, R.string.tab_removed_desc, R.string.restore_all_words),
        SWIPES(R.string.tab_swipes, R.string.tab_swipes_desc, R.string.delete_all_swipes)
    }

    private var tab = Tab.LEARNED
    // Read off the main thread, since the recordings file runs to megabytes; null until then.
    private var swipeCounts: List<LearnedVocabulary.Entry>? = null
    private var loadingSwipes = false
    // Settings offers to review the misread words, so its count follows every move and deletion here.
    private var misreads: Map<String, GlideTuner.Misread>? = null
        set(value) {
            field = value
            if (value != null) KiboPrefs.GLIDE_MISREAD_WORDS.set(this, value.count { it.value.wrong > 0 })
        }
    // Percent of the swipes replayed so far, -1 before the check starts.
    private var checkProgress = -1
    private var misreadOnly = false
    @Volatile private var closing = false
    // The Swipes tab keeps a row's actions hidden until it is tapped, so the list stays readable.
    private var expandedSwipeWord: String? = null
    private var rows: List<Row> = emptyList()
    private var visible: List<Row> = emptyList()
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
            setBackgroundColor(uiColor(R.color.kb_background))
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
            Tab.HELD, Tab.REMOVED -> restore(rows)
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
            runOnUiThread {
                if (isDestroyed || found.isEmpty()) return@runOnUiThread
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
        closing = true
        super.onDestroy()
    }

    /**
     * Replays every recorded swipe with the current tuning, in the background, so the words whose
     * swipes Kibo still gets wrong can be found and looked at.
     */
    private fun checkMisreads() {
        if (checkProgress >= 0) return
        checkProgress = 0
        val appCtx = applicationContext
        KiboDictionaryLoader.ensureLoadedAsync(this)
        KiboDictionaryLoader.runAfterLoad {
            Thread {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val result = GlideTuner.replayAll(appCtx, cancelled = { closing }) { percent ->
                    runOnUiThread {
                        checkProgress = percent
                        if (!isDestroyed && tab == Tab.SWIPES) renderBar()
                    }
                } ?: return@Thread
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    misreads = result
                    checkProgress = 100
                    if (tab == Tab.SWIPES) reload()
                }
            }.start()
        }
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
                    getString(R.string.forget_them),
                    ::confirmForgetTypos
                )
            }
            Tab.HELD, Tab.REMOVED -> bar.isVisible = false
            Tab.SWIPES -> if (swipeCounts.isNullOrEmpty()) bar.isVisible = false else renderMisreadsBar(misreads)
        }
    }

    private fun showBar(label: String, action: String? = null, onClick: () -> Unit = {}) {
        bar.isVisible = true
        barLabel.text = label
        barAction.text = action.orEmpty()
        barAction.isVisible = action != null
        barAction.setOnClickListener { onClick() }
    }

    private fun renderMisreadsBar(found: Map<String, GlideTuner.Misread>?) {
        val misreadWords = found?.count { it.value.wrong > 0 } ?: 0
        when {
            found == null -> showBar(getString(R.string.checking_swipes, checkProgress.coerceAtLeast(0)))
            found.isEmpty() -> showBar(getString(R.string.swipes_need_keyboard))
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

    internal fun reload() {
        rows = when (tab) {
            // Likely typos first: they are the ones worth a look.
            Tab.LEARNED -> LearnedVocabulary.entries(this)
                .map { Row(it, typos[it.word]) }
                .sortedByDescending { it.typoOf != null }
            Tab.HELD -> LearnedVocabulary.heldWords(this).map { Row(LearnedVocabulary.Entry(it.word, 0), held = it) }
            Tab.REMOVED -> LearnedVocabulary.removedWords(this).map { Row(LearnedVocabulary.Entry(it, 0)) }
            Tab.SWIPES -> swipeRows()
        }
        for ((view, shown) in tabs.zip(Tab.entries)) view.paintChoice(shown == tab, radiusDp = 20, idle = null)
        description.text = getString(tab.description)
        actOnAll.text = getString(tab.actOnAll)
        applyFilter()
    }

    private fun swipeRows(): List<Row> {
        val counts = swipeCounts
        if (counts == null) {
            loadSwipes()
            return emptyList()
        }
        val all = counts.map { Row(it, misread = misreads?.get(it.word)) }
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
            swipeCounts == null -> R.string.loading_swipes
            !misreadOnly || swipeCounts.orEmpty().isEmpty() -> R.string.no_swipes
            misreads == null -> R.string.checking_swipes_empty
            else -> R.string.swipes_all_right_empty
        }
    })

    private fun forget(word: String) {
        if (tab == Tab.SWIPES) {
            GlideSampleRecorder.deleteWords(this, listOf(word))
            swipeCounts = swipeCounts?.filterNot { it.word == word }
            misreads = misreads?.minus(word)
        } else {
            LearnedVocabulary.forget(this, listOf(word))
            engineStale = true
        }
        reload()
    }

    private fun loadSwipes() {
        if (loadingSwipes) return
        loadingSwipes = true
        val appCtx = applicationContext
        Thread {
            val counts = GlideSampleRecorder.wordCounts(appCtx).map { (word, n) -> LearnedVocabulary.Entry(word, n) }
            runOnUiThread {
                loadingSwipes = false
                if (isDestroyed) return@runOnUiThread
                swipeCounts = counts
                if (counts.isNotEmpty()) checkMisreads()
                if (tab == Tab.SWIPES) reload()
            }
        }.start()
    }

    private fun showSwipes(word: String) {
        val appCtx = applicationContext
        Thread {
            val samples = GlideSampleRecorder.samples(appCtx, word).toMutableList()
            val reads = KrustBridge.safeReadRecordedSwipes(samples.map { it.line }).toMutableList()
            runOnUiThread { if (!isDestroyed && samples.isNotEmpty()) SwipeDialog(this, word, samples, reads).show() }
        }.start()
    }

    /**
     * Keeps the per-word counts and misread marks in step with the file, one swipe of [word]
     * added ([delta] 1) or taken away (-1). [read] is how Kibo reads it, null if it cannot.
     */
    internal fun countSwipe(word: String, read: Pair<Boolean, String>?, delta: Int) {
        val counts = swipeCounts.orEmpty()
        swipeCounts = if (counts.none { it.word == word }) {
            if (delta > 0) counts + LearnedVocabulary.Entry(word, delta) else counts
        } else {
            counts.mapNotNull { e ->
                if (e.word != word) e else LearnedVocabulary.Entry(e.word, e.uses + delta).takeIf { it.uses > 0 }
            }
        }
        val found = misreads ?: return
        if (read == null) return
        val m = found[word] ?: GlideTuner.Misread(0, 0, "", 0)
        val wrong = m.wrong + if (read.first) 0 else delta
        val topAsCount = m.topAsCount + if (!read.first && read.second == m.topAs) delta else 0
        misreads = found + (word to GlideTuner.Misread(wrong, (m.checked + delta).coerceAtLeast(0), m.topAs, topAsCount))
    }

    private fun confirmDeleteSwipes() {
        val total = swipeCounts.orEmpty().sumOf { it.uses }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_all_swipes_title))
            .setMessage(getString(
                R.string.delete_swipes_message,
                resources.getQuantityString(R.plurals.swipes_count, total, total),
                wordCount(rows.size)
            ))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                GlideSampleRecorder.clear(this)
                swipeCounts = emptyList()
                misreads = emptyMap()
                misreadOnly = false
                reload()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun keepAsWritten(word: String) {
        LearnedVocabulary.keep(this, word)
        typos = typos - word
        reload()
    }

    private fun restore(restored: List<Row>) {
        val (held, removed) = restored.partition { it.held != null }
        held.mapNotNull { it.held }.forEach { LearnedVocabulary.release(this, it) }
        if (removed.isNotEmpty()) LearnedVocabulary.restore(this, removed.map { it.entry.word })
        reload()
    }

    private fun confirmForgetTypos() {
        val slips = rows.filter { it.typoOf != null }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.forget_typos_title))
            .setMessage(
                getString(R.string.forget_typos_message, slips.joinToString("\n") { "${it.entry.word} → ${it.typoOf}" })
            )
            .setPositiveButton(getString(R.string.forget)) { _, _ ->
                LearnedVocabulary.forget(this, slips.map { it.entry.word })
                engineStale = true
                reload()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun confirmForgetAll() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.forget_all_title))
            .setMessage(resources.getQuantityString(R.plurals.forget_all_message, rows.size, rows.size))
            .setPositiveButton(getString(R.string.forget_all)) { _, _ ->
                LearnedVocabulary.forgetAll(this)
                engineStale = true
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
            val row = convertView as? WordRowView ?: WordRowView()
            row.bind(visible[position])
            // The group's outer corners are round, the ones between rows nearly square.
            row.background = roundedBox(
                uiColor(R.color.key_bg),
                if (position == 0) 24 else 6,
                if (position == visible.lastIndex) 24 else 6
            )
            return row
        }
    }

    private inner class WordRowView : LinearLayout(this@LearnedWordsActivity) {
        private var bound: Row? = null
        private val word = textView("", 16f, MEDIUM_FONT) { isSingleLine = true }
        private val hint = textView("", 12.5f)
        private val uses = textView("", 12f, Typeface.DEFAULT_BOLD, uiColor(R.color.key_enter_bg)) {
            setPadding(dp(8), 0, dp(8), 0)
        }
        private val showButton = accentPill(getString(R.string.show_swipes)) { bound?.let { showSwipes(it.entry.word) } }
            .margins { marginEnd = dp(2) }
        private val keepButton = plainPill(getString(R.string.keep)) { bound?.let { keepAsWritten(it.entry.word) } }
            .margins { marginEnd = dp(6) }
            .apply { contentDescription = getString(R.string.not_a_typo) }
        private val forgetButton = iconButton(R.drawable.ic_set_close, getString(R.string.forget)) {
            bound?.let { forget(it.entry.word) }
        }
        private val restoreButton = plainPill(getString(R.string.restore)) { bound?.let { restore(listOf(it)) } }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(6), dp(6))
            minimumHeight = dp(60)
            layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
            addView(column {
                layoutParams = stretched()
                addView(word)
                addView(hint)
            })
            addView(uses)
            addView(showButton)
            addView(keepButton)
            addView(forgetButton)
            addView(restoreButton)
        }

        fun bind(row: Row) {
            bound = row
            val entry = row.entry
            val swipes = tab == Tab.SWIPES
            val expanded = swipes && entry.word == expandedSwipeWord
            val restorable = tab == Tab.REMOVED || row.held != null
            val rowHint = hintFor(row)

            word.text = entry.word
            hint.text = rowHint.orEmpty()
            hint.isVisible = rowHint != null
            hint.setTextColor(if (row.isMisread) errorColor() else uiColor(R.color.key_enter_bg))
            uses.text = if (entry.uses > 0) "${entry.uses}×" else ""
            uses.isVisible = !expanded
            showButton.isVisible = expanded
            keepButton.isVisible = row.typoOf != null
            forgetButton.isVisible = !restorable && (!swipes || expanded)
            restoreButton.isVisible = restorable

            if (swipes) {
                setOnClickListener {
                    expandedSwipeWord = entry.word.takeIf { it != expandedSwipeWord }
                    adapter.notifyDataSetChanged()
                }
            } else {
                setOnClickListener(null)
                isClickable = false
            }

            forgetButton.contentDescription = getString(if (swipes) R.string.delete_swipes_of else R.string.forget_word, entry.word)
            restoreButton.contentDescription = getString(R.string.restore_word, entry.word)
            contentDescription = when {
                restorable && rowHint != null -> getString(R.string.word_with_details, entry.word, rowHint)
                tab == Tab.REMOVED -> entry.word
                else -> {
                    val used = if (swipes) R.plurals.swipes_recorded else R.plurals.used_times
                    getString(R.string.word_with_details, entry.word, resources.getQuantityString(used, entry.uses, entry.uses))
                }
            }
        }

        /** Why the word is on its tab, or what stands out about it. */
        private fun hintFor(row: Row): String? = when {
            row.typoOf != null -> getString(R.string.typo_of, row.typoOf)
            row.held != null -> row.held.swipedAs?.let { getString(R.string.held_swipe, it) } ?: getString(R.string.held_correction)
            // A removed entry with a space is a split the engine offered for words typed together.
            tab == Tab.REMOVED && ' ' in row.entry.word -> getString(R.string.split_of_words)
            row.misread != null && row.isMisread -> hintFor(row.misread)
            else -> null
        }

        private fun hintFor(misread: GlideTuner.Misread): String = when {
            misread.allAsOneWord -> getString(R.string.misread_all_as, misread.wrong, misread.checked, misread.topAs)
            misread.topAs.isNotEmpty() -> getString(R.string.misread_mostly_as, misread.wrong, misread.checked, misread.topAs)
            else -> getString(R.string.misread, misread.wrong, misread.checked)
        }
    }
}
