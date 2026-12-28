package com.iannox.kibo.learning

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.widget.AbsListView
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.errorColor
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.plainPill
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor

/** A word of a [tab] of [LearnedWordsActivity]. [typoOf] is the dictionary word this learned one looks like a slip of. */
internal class WordRow(
    val tab: Tab,
    val entry: LearnedVocabulary.Entry,
    val typoOf: String? = null,
    val misread: GlideTuner.Misread? = null,
    val held: LearnedVocabulary.Held? = null
) {
    enum class Tab(val label: Int, val description: Int, val actOnAll: Int) {
        LEARNED(R.string.tab_learned, R.string.tab_learned_desc, R.string.forget_all_learned_words),
        HELD(R.string.tab_held, R.string.tab_held_desc, R.string.restore_all_held),
        REMOVED(R.string.tab_removed, R.string.tab_removed_desc, R.string.restore_all_words),
        SWIPES(R.string.tab_swipes, R.string.tab_swipes_desc, R.string.delete_all_swipes)
    }

    val key = FuzzyMatcher.Key(entry.word)
    val isMisread get() = misread != null && misread.wrong > 0
    val isRestorable get() = tab == Tab.REMOVED || held != null
}

internal class WordRowView(private val activity: Activity, private val actions: Actions) : LinearLayout(activity) {
    interface Actions {
        fun showSwipes(word: String)
        fun keep(word: String)
        fun forget(row: WordRow)
        fun restore(row: WordRow)
        /** Of a word with swipes: its actions are hidden until it is tapped, so the list stays readable. */
        fun expand(word: String)
    }

    private lateinit var bound: WordRow
    private val word = activity.textView("", 16f, MEDIUM_FONT) { isSingleLine = true }
    private val hint = activity.textView("", 12.5f)
    private val uses = activity.textView("", 12f, Typeface.DEFAULT_BOLD, activity.uiColor(R.color.key_enter_bg)) {
        setPadding(dp(8), 0, dp(8), 0)
    }
    private val showButton = activity.accentPill(activity.getString(R.string.show_swipes)) { actions.showSwipes(bound.entry.word) }
        .margins { marginEnd = activity.dp(2) }
    private val keepButton = activity.plainPill(activity.getString(R.string.keep)) { actions.keep(bound.entry.word) }
        .margins { marginEnd = activity.dp(6) }
        .apply { contentDescription = activity.getString(R.string.not_a_typo) }
    private val forgetButton = activity.iconButton(R.drawable.ic_set_close, activity.getString(R.string.forget)) { actions.forget(bound) }
    private val restoreButton = activity.plainPill(activity.getString(R.string.restore)) { actions.restore(bound) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(activity.dp(14), activity.dp(6), activity.dp(6), activity.dp(6))
        minimumHeight = activity.dp(60)
        layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
        addView(activity.column {
            layoutParams = stretched()
            addView(word)
            addView(hint)
        })
        for (view in listOf(uses, showButton, keepButton, forgetButton, restoreButton)) addView(view)
    }

    fun bind(row: WordRow, isExpanded: Boolean) {
        bound = row
        val entry = row.entry
        val isOfSwipes = row.tab == WordRow.Tab.SWIPES
        val rowHint = hintFor(row)

        word.text = entry.word
        hint.text = rowHint.orEmpty()
        hint.isVisible = rowHint != null
        hint.setTextColor(if (row.isMisread) activity.errorColor() else activity.uiColor(R.color.key_enter_bg))
        uses.text = if (entry.uses > 0) "${entry.uses}×" else ""
        uses.isVisible = !isExpanded
        showButton.isVisible = isExpanded
        keepButton.isVisible = row.typoOf != null
        forgetButton.isVisible = !row.isRestorable && (!isOfSwipes || isExpanded)
        restoreButton.isVisible = row.isRestorable

        if (isOfSwipes) {
            setOnClickListener { actions.expand(entry.word) }
        } else {
            setOnClickListener(null)
            isClickable = false
        }
        describe(row, rowHint)
    }

    /** For a screen reader. */
    private fun describe(row: WordRow, rowHint: String?) {
        val entry = row.entry
        val isOfSwipes = row.tab == WordRow.Tab.SWIPES
        forgetButton.contentDescription = activity.getString(if (isOfSwipes) R.string.delete_swipes_of else R.string.forget_word, entry.word)
        restoreButton.contentDescription = activity.getString(R.string.restore_word, entry.word)
        contentDescription = when {
            row.isRestorable && rowHint != null -> activity.getString(R.string.word_with_details, entry.word, rowHint)
            row.tab == WordRow.Tab.REMOVED -> entry.word
            else -> {
                val used = if (isOfSwipes) R.plurals.swipes_recorded else R.plurals.used_times
                activity.getString(R.string.word_with_details, entry.word, resources.getQuantityString(used, entry.uses, entry.uses))
            }
        }
    }

    /** Why the word is on its tab, or what stands out about it. */
    private fun hintFor(row: WordRow): String? = when {
        row.typoOf != null -> activity.getString(R.string.typo_of, row.typoOf)
        row.held != null -> row.held.swipedAs?.let { activity.getString(R.string.held_swipe, it) } ?: activity.getString(R.string.held_correction)
        // A removed entry with a space is a split the engine offered for words typed together.
        row.tab == WordRow.Tab.REMOVED && ' ' in row.entry.word -> activity.getString(R.string.split_of_words)
        row.misread != null && row.isMisread -> hintFor(row.misread)
        else -> null
    }

    private fun hintFor(misread: GlideTuner.Misread): String = when {
        misread.allAsOneWord -> activity.getString(R.string.misread_all_as, misread.wrong, misread.checked, misread.topAs)
        misread.topAs.isNotEmpty() -> activity.getString(R.string.misread_mostly_as, misread.wrong, misread.checked, misread.topAs)
        else -> activity.getString(R.string.misread, misread.wrong, misread.checked)
    }
}
