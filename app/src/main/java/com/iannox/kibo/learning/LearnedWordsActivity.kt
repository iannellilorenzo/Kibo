package com.iannox.kibo.learning

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.iannox.kibo.KiboDictionaryLoader
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.NoticeTone
import com.iannox.kibo.R
import com.iannox.kibo.SettingsTheme
import com.iannox.kibo.dp
import com.iannox.kibo.errorColor
import com.iannox.kibo.showNotice
import com.iannox.kibo.showStyled
import com.iannox.kibo.uiColor

/**
 * Lists learned words, words Kibo stopped writing by itself, and words removed from suggestions,
 * with fuzzy search: learned words can be forgotten, the others restored.
 */
class LearnedWordsActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        SettingsTheme.applyTo(this, newBase)
    }

    /** [typoOf] is the dictionary word this learned one looks like a slip of. */
    private class Row(
        val entry: LearnedVocabulary.Entry,
        val typoOf: String? = null,
        val misread: GlideTuner.Misread? = null,
        val held: LearnedVocabulary.Held? = null
    ) {
        val key = FuzzyMatcher.Key(entry.word)
    }

    companion object {
        /** Opens the screen on the swipes recorded for tuning glide typing. */
        const val EXTRA_SHOW_SWIPES = "show_swipes"
        /** With [EXTRA_SHOW_SWIPES]: only the words whose swipes Kibo misreads. */
        const val EXTRA_MISREAD_ONLY = "misread_only"
        private val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private enum class Tab(val label: Int) {
        LEARNED(R.string.tab_learned), HELD(R.string.tab_held), REMOVED(R.string.tab_removed), SWIPES(R.string.tab_swipes)
    }

    private var tab = Tab.LEARNED
    private val showRemoved get() = tab == Tab.REMOVED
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
    private val tabs = ArrayList<TextView>(4)
    private lateinit var summary: TextView
    private lateinit var typoBar: LinearLayout
    private lateinit var typoLabel: TextView
    private lateinit var barAction: Button
    private lateinit var emptyState: TextView
    private lateinit var forgetAll: Button
    private val adapter = WordsAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(uiColor(R.color.kb_background))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(iconButton(R.drawable.ic_set_back, getString(R.string.back)) { finish() })
        header.addView(TextView(this).apply {
            text = getString(R.string.learned_words_screen)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(uiColor(R.color.key_text))
            setPadding(dp(6), 0, 0, 0)
        })
        content.addView(header)

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(uiColor(R.color.key_action_bg), 22)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        for (t in Tab.entries) {
            val tabView = TextView(this).apply {
                text = getString(t.label)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = MEDIUM
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    if (tab != t) {
                        tab = t
                        search.setText("")
                        reload()
                    }
                }
            }
            tabs.add(tabView)
            tabRow.addView(tabView)
        }
        content.addView(tabRow)

        description = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(10), 0, dp(12))
        }
        content.addView(description)

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        search = EditText(this).apply {
            hint = getString(R.string.search_words)
            setTextColor(uiColor(R.color.key_text))
            setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x99))
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                getDrawable(R.drawable.ic_set_search)?.mutate()?.apply { setTint(withAlpha(uiColor(R.color.key_text), 0xB3)) },
                null, null, null
            )
            compoundDrawablePadding = dp(12)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = rounded(uiColor(R.color.key_bg), 28)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = applyFilter()
            })
        }
        searchRow.addView(search)
        searchRow.addView(iconButton(R.drawable.ic_set_close, getString(R.string.clear_search)) {
            search.setText("")
        }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(4) })
        content.addView(searchRow)

        summary = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_enter_bg))
            setPadding(dp(2), dp(12), 0, dp(6))
        }
        content.addView(summary)

        typoLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        typoBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(uiColor(R.color.key_action_bg), 18)
            setPadding(dp(14), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            addView(typoLabel)
            barAction = pillButton("", uiColor(R.color.key_enter_bg), uiColor(R.color.key_enter_text)) {}
            addView(barAction)
        }
        content.addView(typoBar)

        emptyState = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.6f
            gravity = Gravity.CENTER
            setPadding(0, dp(32), 0, dp(32))
        }
        content.addView(emptyState)

        content.addView(ListView(this).apply {
            adapter = this@LearnedWordsActivity.adapter
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(2)
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        })

        forgetAll = Button(this).apply {
            text = getString(R.string.forget_all_learned_words)
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_enter_text))
            background = ripple(uiColor(R.color.key_enter_bg), 24)
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply {
                topMargin = dp(10)
            }
            setOnClickListener {
                when (tab) {
                    Tab.LEARNED -> confirmForgetAll()
                    Tab.HELD, Tab.REMOVED -> restore(rows)
                    Tab.SWIPES -> confirmDeleteSwipes()
                }
            }
        }
        content.addView(forgetAll)

        root.addView(content)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        setContentView(root)
        if (intent.getBooleanExtra(EXTRA_SHOW_SWIPES, false)) tab = Tab.SWIPES
        misreadOnly = intent.getBooleanExtra(EXTRA_MISREAD_ONLY, false)
        reload()
        findTypos()
    }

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
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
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

    private fun renderBar() {
        fun show(label: String, action: String?, onClick: () -> Unit = {}) {
            typoBar.visibility = View.VISIBLE
            typoLabel.text = label
            barAction.text = action.orEmpty()
            barAction.visibility = if (action != null) View.VISIBLE else View.GONE
            barAction.setOnClickListener { onClick() }
        }
        when (tab) {
            Tab.LEARNED -> {
                val typoCount = rows.count { it.typoOf != null }
                if (typoCount == 0) typoBar.visibility = View.GONE
                else show(
                    resources.getQuantityString(R.plurals.likely_typos, typoCount, typoCount),
                    getString(R.string.forget_them),
                    ::confirmForgetTypos
                )
            }
            Tab.HELD, Tab.REMOVED -> typoBar.visibility = View.GONE
            Tab.SWIPES -> {
                val found = misreads
                val misreadWords = found?.count { it.value.wrong > 0 } ?: 0
                when {
                    swipeCounts.isNullOrEmpty() -> typoBar.visibility = View.GONE
                    found == null -> show(getString(R.string.checking_swipes, checkProgress.coerceAtLeast(0)), null)
                    found.isEmpty() -> show(getString(R.string.swipes_need_keyboard), null)
                    misreadOnly -> show(
                        getString(R.string.misread_words_header),
                        getString(R.string.show_all)
                    ) { misreadOnly = false; reload() }
                    misreadWords == 0 -> show(getString(R.string.swipes_all_right), null)
                    else -> show(
                        resources.getQuantityString(R.plurals.words_misread, misreadWords, misreadWords),
                        getString(R.string.show_them)
                    ) { misreadOnly = true; reload() }
                }
            }
        }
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
            Tab.HELD -> LearnedVocabulary.heldWords(this).map { Row(LearnedVocabulary.Entry(it.word, 0), held = it) }
            Tab.REMOVED -> LearnedVocabulary.removedWords(this).map { Row(LearnedVocabulary.Entry(it, 0)) }
            Tab.SWIPES -> swipeCounts
                ?.map { Row(it, misread = misreads?.get(it.word)) }
                ?.let { all -> if (misreadOnly) all.filter { (it.misread?.wrong ?: 0) > 0 }.sortedByDescending { it.misread?.wrong } else all }
                ?: emptyList<Row>().also { loadSwipes() }
            // Likely typos first: they are the ones worth a look.
            Tab.LEARNED -> LearnedVocabulary.entries(this)
                .map { Row(it, typos[it.word]) }
                .sortedByDescending { it.typoOf != null }
        }
        renderBar()

        for ((i, tabView) in tabs.withIndex()) {
            val active = i == tab.ordinal
            tabView.setTextColor(uiColor(if (active) R.color.key_enter_text else R.color.key_text))
            tabView.background = if (active) rounded(uiColor(R.color.key_enter_bg), 20) else null
        }
        description.text = when (tab) {
            Tab.LEARNED -> getString(R.string.tab_learned_desc)
            Tab.HELD -> getString(R.string.tab_held_desc)
            Tab.REMOVED -> getString(R.string.tab_removed_desc)
            Tab.SWIPES -> getString(R.string.tab_swipes_desc)
        }
        forgetAll.text = when (tab) {
            Tab.LEARNED -> getString(R.string.forget_all_learned_words)
            Tab.HELD -> getString(R.string.restore_all_held)
            Tab.REMOVED -> getString(R.string.restore_all_words)
            Tab.SWIPES -> getString(R.string.delete_all_swipes)
        }
        applyFilter()
    }

    private fun wordCount(n: Int) = resources.getQuantityString(R.plurals.words_count, n, n)

    private fun applyFilter() {
        val query = search.text?.toString().orEmpty()
        visible = if (query.isBlank()) rows else FuzzyMatcher.rank(query, rows) { it.key }
        adapter.notifyDataSetChanged()
        summary.text = when {
            rows.isEmpty() -> ""
            query.isBlank() -> wordCount(rows.size)
            else -> getString(R.string.shown_of_words, visible.size, wordCount(rows.size))
        }
        emptyState.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        emptyState.text = when {
            rows.isNotEmpty() -> getString(R.string.no_word_matches, query)
            tab == Tab.SWIPES && swipeCounts == null -> getString(R.string.loading_swipes)
            tab == Tab.SWIPES && misreadOnly && misreads == null && swipeCounts.orEmpty().isNotEmpty() -> getString(R.string.checking_swipes_empty)
            tab == Tab.SWIPES && misreadOnly && swipeCounts.orEmpty().isNotEmpty() -> getString(R.string.swipes_all_right_empty)
            tab == Tab.SWIPES -> getString(R.string.no_swipes)
            tab == Tab.HELD -> getString(R.string.nothing_held)
            showRemoved -> getString(R.string.nothing_removed)
            else -> getString(R.string.nothing_learned)
        }
        forgetAll.isEnabled = rows.isNotEmpty()
        forgetAll.alpha = if (rows.isEmpty()) 0.4f else 1f
    }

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
            runOnUiThread { if (!isDestroyed && samples.isNotEmpty()) showSwipeDialog(word, samples, reads) }
        }.start()
    }

    private fun showSwipeDialog(
        word: String,
        samples: MutableList<GlideSampleRecorder.Sample>,
        reads: MutableList<Pair<Boolean, String>?>
    ) {
        var at = reads.indexOfLast { it?.first == false }.takeIf { it >= 0 } ?: samples.lastIndex
        val trace = SwipeTraceView(this).apply {
            background = rounded(uiColor(R.color.kb_background), 16)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val position = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(uiColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val verdict = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = MEDIUM
            setPadding(0, dp(8), 0, 0)
        }
        val older = iconButton(R.drawable.ic_set_back, getString(R.string.older_swipe)) {}
        val newer = iconButton(R.drawable.ic_set_back, getString(R.string.newer_swipe)) {}.apply { rotation = 180f }
        val movedLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(uiColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val undoMove = pillButton(getString(R.string.undo), uiColor(R.color.key_action_bg), uiColor(R.color.key_text)) {}
        // Stays until the next step, so a mistaken tap is one tap from undone.
        val movedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(uiColor(R.color.key_action_bg), 18)
            setPadding(dp(14), dp(4), dp(4), dp(4))
            visibility = View.GONE
            addView(movedLabel)
            addView(undoMove)
        }
        val meant = pillButton("", uiColor(R.color.key_enter_bg), uiColor(R.color.key_enter_text)) {}.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
        }
        val allLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(uiColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val moveAll = pillButton(getString(R.string.move_all), uiColor(R.color.key_enter_bg), uiColor(R.color.key_enter_text)) {}
        // When every replayable swipe reads as one other word, they were likely all filed under the
        // wrong one: offered up front, so fixing them is one tap instead of one per swipe.
        val allRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(uiColor(R.color.key_action_bg), 18)
            setPadding(dp(14), dp(6), dp(6), dp(6))
            addView(allLabel)
            addView(moveAll)
        }
        fun sharedGuess(): String? {
            val known = reads.filterNotNull()
            val guess = known.firstOrNull()?.second ?: return null
            return guess.takeIf { known.size >= 2 && guess.isNotEmpty() && known.all { !it.first && it.second == guess } }
        }
        lateinit var dialog: AlertDialog
        fun render() {
            val sample = samples[at]
            trace.show(sample, reads[at]?.takeIf { !it.first }?.second)
            position.text = if (sample.prev.isBlank()) getString(R.string.swipe_position, at + 1, samples.size)
                else getString(R.string.swipe_position_after, at + 1, samples.size, sample.prev)
            val read = reads[at]
            verdict.text = when {
                read == null -> getString(R.string.swipe_unreplayable)
                read.first -> getString(R.string.swipe_read_right)
                read.second.isEmpty() -> getString(R.string.swipe_no_word)
                else -> getString(R.string.swipe_read_as, read.second)
            }
            verdict.setTextColor(if (read?.first == false) errorColor() else uiColor(R.color.key_text))
            verdict.alpha = if (read?.first == false) 1f else 0.7f
            val guess = read?.takeIf { !it.first }?.second.orEmpty()
            meant.text = getString(R.string.swipe_i_meant, guess)
            meant.contentDescription = getString(R.string.swipe_file_under, guess)
            meant.visibility = if (guess.isNotEmpty()) View.VISIBLE else View.GONE
            val shared = sharedGuess()
            allRow.visibility = if (shared != null) View.VISIBLE else View.GONE
            if (shared != null) {
                val n = reads.count { it != null }
                allLabel.text = getString(R.string.swipes_all_read_as, n, shared)
                moveAll.contentDescription = getString(R.string.swipes_file_all_under, n, shared)
            }
            older.isEnabled = at > 0
            older.alpha = if (at > 0) 1f else 0.3f
            newer.isEnabled = at < samples.lastIndex
            newer.alpha = if (at < samples.lastIndex) 1f else 0.3f
        }
        older.setOnClickListener { if (at > 0) { at--; movedRow.visibility = View.GONE; render() } }
        newer.setOnClickListener { if (at < samples.lastIndex) { at++; movedRow.visibility = View.GONE; render() } }
        fun dropCurrent(): Pair<GlideSampleRecorder.Sample, Pair<Boolean, String>?> {
            val sample = samples.removeAt(at)
            val read = reads.removeAt(at)
            countSwipe(word, read, -1)
            return sample to read
        }
        fun afterDrop() {
            if (samples.isEmpty()) dialog.dismiss() else { at = at.coerceAtMost(samples.lastIndex); render() }
        }
        val delete = pillButton(getString(R.string.delete_swipe), uiColor(R.color.key_action_bg), uiColor(R.color.key_text)) {
            movedRow.visibility = View.GONE
            GlideSampleRecorder.deleteSample(this, dropCurrent().first)
            reload()
            afterDrop()
        }
        fun move(indices: List<Int>, guess: String) {
            movedRow.visibility = View.GONE
            // Taken from the end so earlier indices hold, then kept in their original order.
            val taken = indices.sortedDescending().map { i -> Triple(i, samples.removeAt(i), reads.removeAt(i)) }.reversed()
            for ((_, _, read) in taken) {
                countSwipe(word, read, -1)
                countSwipe(guess, true to guess, +1)
            }
            val moved = GlideSampleRecorder.relabelSamples(this, taken.map { it.second }, guess)
            reload()
            val undo = {
                val back = GlideSampleRecorder.relabelSamples(this, moved, word)
                for ((_, _, read) in taken) {
                    countSwipe(guess, true to guess, -1)
                    countSwipe(word, read, +1)
                }
                reload()
                back
            }
            val done = resources.getQuantityString(R.plurals.swipes_moved_to, taken.size, taken.size, guess)
            if (samples.isEmpty()) {
                dialog.dismiss()
                showNotice("$done.", NoticeTone.SUCCESS, actionLabel = getString(R.string.undo), action = { undo() })
                return
            }
            movedLabel.text = done
            movedRow.visibility = View.VISIBLE
            undoMove.setOnClickListener {
                // Deleting hides this row and another move replaces this listener, so the indices hold.
                for ((t, back) in taken.zip(undo())) {
                    samples.add(t.first, back)
                    reads.add(t.first, t.third)
                }
                at = taken.first().first
                movedRow.visibility = View.GONE
                render()
            }
            afterDrop()
        }
        meant.setOnClickListener {
            val guess = reads[at]?.takeIf { !it.first }?.second?.takeIf { it.isNotEmpty() } ?: return@setOnClickListener
            move(listOf(at), guess)
        }
        moveAll.setOnClickListener {
            val guess = sharedGuess() ?: return@setOnClickListener
            move(reads.indices.filter { reads[it] != null }, guess)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(allRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })
            addView(trace)
            addView(verdict)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, 0)
                addView(older)
                addView(position)
                addView(newer)
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(8), 0, 0)
                addView(meant)
                addView(delete)
            })
            addView(movedRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) })
        }
        render()
        dialog = AlertDialog.Builder(this)
            .setTitle(word)
            .setView(body)
            .setPositiveButton(getString(R.string.close), null)
            .showStyled()
    }

    /**
     * Keeps the per-word counts and misread marks in step with the file, one swipe of [word]
     * added ([delta] 1) or taken away (-1). [read] is how Kibo reads it, null if it cannot.
     */
    private fun countSwipe(word: String, read: Pair<Boolean, String>?, delta: Int) {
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
            row.background = rounded(
                uiColor(R.color.key_bg),
                if (position == 0) 24 else 6,
                if (position == visible.lastIndex) 24 else 6
            )
            return row
        }
    }

    private inner class WordRowView : LinearLayout(this@LearnedWordsActivity) {
        private val word = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = MEDIUM
            setTextColor(uiColor(R.color.key_text))
            isSingleLine = true
        }
        private val subtitle = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(uiColor(R.color.key_enter_bg))
            isSingleLine = true
        }
        private val uses = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_enter_bg))
            setPadding(dp(8), 0, dp(8), 0)
        }
        private var bound: Row? = null
        private val forgetButton = iconButton(R.drawable.ic_set_close, getString(R.string.forget)) { bound?.entry?.word?.let(::forget) }
        private val restoreButton = pillButton(getString(R.string.restore), uiColor(R.color.key_action_bg), uiColor(R.color.key_text)) {
            restore(listOf(bound ?: return@pillButton))
        }
        private val preview = pillButton(getString(R.string.show_swipes), uiColor(R.color.key_enter_bg), uiColor(R.color.key_enter_text)) {
            showSwipes(bound?.entry?.word ?: return@pillButton)
        }.apply { (layoutParams as LayoutParams).marginEnd = dp(2) }
        private val keep = pillButton(getString(R.string.keep), uiColor(R.color.key_action_bg), uiColor(R.color.key_text)) {
            keepAsWritten(bound?.entry?.word ?: return@pillButton)
        }.apply {
            contentDescription = getString(R.string.not_a_typo)
            (layoutParams as LayoutParams).marginEnd = dp(6)
        }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(6), dp(6))
            minimumHeight = dp(60)
            layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                addView(word)
                addView(subtitle)
            })
            addView(uses)
            addView(preview)
            addView(keep)
            addView(forgetButton)
            addView(restoreButton)
        }

        fun bind(row: Row) {
            val entry = row.entry
            bound = row
            word.text = entry.word
            // A removed entry with a space is a split the engine offered for words typed together.
            val split = showRemoved && ' ' in entry.word
            val misread = row.misread?.takeIf { it.wrong > 0 }
            val restorable = showRemoved || row.held != null
            val hint = row.typoOf?.let { getString(R.string.typo_of, it) }
                ?: row.held?.let { held ->
                    held.swipedAs?.let { getString(R.string.held_swipe, it) } ?: getString(R.string.held_correction)
                }
                ?: getString(R.string.split_of_words).takeIf { split }
                ?: misread?.let { m ->
                    when {
                        m.allAsOneWord -> getString(R.string.misread_all_as, m.wrong, m.checked, m.topAs)
                        m.topAs.isNotEmpty() -> getString(R.string.misread_mostly_as, m.wrong, m.checked, m.topAs)
                        else -> getString(R.string.misread, m.wrong, m.checked)
                    }
                }
            subtitle.text = hint.orEmpty()
            subtitle.visibility = if (hint != null) View.VISIBLE else View.GONE
            subtitle.setTextColor(if (misread != null) errorColor() else uiColor(R.color.key_enter_bg))
            keep.visibility = if (row.typoOf != null) View.VISIBLE else View.GONE
            uses.text = if (entry.uses > 0) "${entry.uses}×" else ""
            val swipes = tab == Tab.SWIPES
            val expanded = swipes && entry.word == expandedSwipeWord
            preview.visibility = if (expanded) View.VISIBLE else View.GONE
            uses.visibility = if (expanded) View.GONE else View.VISIBLE
            forgetButton.visibility = if (restorable || (swipes && !expanded)) View.GONE else View.VISIBLE
            if (swipes) {
                setOnClickListener {
                    expandedSwipeWord = entry.word.takeIf { it != expandedSwipeWord }
                    adapter.notifyDataSetChanged()
                }
            } else {
                setOnClickListener(null)
                isClickable = false
            }
            restoreButton.visibility = if (restorable) View.VISIBLE else View.GONE
            forgetButton.contentDescription = getString(if (swipes) R.string.delete_swipes_of else R.string.forget_word, entry.word)
            restoreButton.contentDescription = getString(R.string.restore_word, entry.word)
            contentDescription = when {
                restorable && hint != null -> getString(R.string.word_with_details, entry.word, hint)
                showRemoved -> entry.word
                else -> getString(
                    R.string.word_with_details,
                    entry.word,
                    resources.getQuantityString(
                        if (swipes) R.plurals.swipes_recorded else R.plurals.used_times, entry.uses, entry.uses
                    )
                )
            }
        }
    }

    private fun pillButton(label: String, bg: Int, fg: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(fg)
        background = ripple(bg, 18)
        stateListAnimator = null
        minimumWidth = 0
        minimumHeight = 0
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int, radiusDp: Int, bottomRadiusDp: Int = radiusDp) = GradientDrawable().apply {
        val top = dp(radiusDp).toFloat()
        val bottom = dp(bottomRadiusDp).toFloat()
        cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        setColor(color)
    }

    private fun ripple(fill: Int, radiusDp: Int) = RippleDrawable(
        ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x1F)),
        rounded(fill, radiusDp),
        rounded(Color.WHITE, radiusDp)
    )

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun iconButton(icon: Int, label: String, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
        scaleType = ImageView.ScaleType.CENTER
        background = ripple(Color.TRANSPARENT, 22)
        contentDescription = label
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick() }
    }
}
