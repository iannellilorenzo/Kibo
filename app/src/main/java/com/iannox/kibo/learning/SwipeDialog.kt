package com.iannox.kibo.learning

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.errorColor
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.plainPill
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withButton

/**
 * Steps through the swipes recorded for [word], to delete them or file them under the word Kibo
 * reads instead. [reads] goes with [samples]: whether each is read right and as what, null if it
 * cannot be replayed.
 */
internal class SwipeDialog(
    private val activity: Activity,
    private val word: String,
    private val samples: MutableList<GlideSampleRecorder.Sample>,
    private val reads: MutableList<Pair<Boolean, String>?>,
    private val swipes: RecordedSwipes,
    private val onChange: () -> Unit
) {
    private var at = reads.indexOfLast { it?.first == false }.takeIf { it >= 0 } ?: samples.lastIndex

    private val trace = SwipeTraceView(activity).apply {
        background = activity.roundedBox(activity.uiColor(R.color.kb_background), 16)
        setPadding(dp(4), dp(4), dp(4), dp(4))
    }
    private val verdict = activity.textView("", 13.5f, MEDIUM_FONT) {
        gravity = Gravity.CENTER
        setPadding(0, dp(8), 0, 0)
    }
    private val older = activity.iconButton(R.drawable.ic_set_back, activity.getString(R.string.older_swipe)) { step(-1) }
    private val position = stretchedLabel(14f).apply { gravity = Gravity.CENTER }
    private val newer = activity.iconButton(R.drawable.ic_set_back, activity.getString(R.string.newer_swipe)) { step(+1) }
        .apply { rotation = 180f }
    private val meant = activity.accentPill("") { misreadAs(reads[at])?.let { move(listOf(at), it) } }
    private val delete = activity.plainPill(activity.getString(R.string.delete_swipe)) { deleteCurrent() }

    private val allLabel = stretchedLabel(13.5f)
    private val moveAll = activity.accentPill(activity.getString(R.string.move_all)) {
        sharedGuess()?.let { guess -> move(reads.indices.filter { reads[it] != null }, guess) }
    }
    // When every replayable swipe reads as one other word, they were likely all filed under the
    // wrong one: offered up front, so fixing them is one tap instead of one per swipe.
    private val allRow = noticeRow(allLabel, moveAll).apply { setPadding(dp(14), dp(6), dp(6), dp(6)) }

    private val movedLabel = stretchedLabel(13.5f)
    private val undoMove = activity.plainPill(activity.getString(R.string.undo)) {}
    // Stays until the next step, so a mistaken tap is one tap from undone.
    private val movedRow = noticeRow(movedLabel, undoMove).apply {
        setPadding(dp(14), dp(4), dp(4), dp(4))
        isVisible = false
    }

    private lateinit var dialog: AlertDialog

    fun show() {
        render()
        dialog = AlertDialog.Builder(activity)
            .setTitle(word)
            .setView(ScrollView(activity).apply { addView(body()) })
            .setPositiveButton(activity.getString(R.string.close), null)
            .showStyled()
    }

    private fun body() = activity.column {
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(allRow, fullWidth().apply { bottomMargin = dp(10) })
        addView(trace)
        addView(verdict)
        addView(activity.row {
            setPadding(0, dp(6), 0, 0)
            addView(older)
            addView(position)
            addView(newer)
        })
        // One under the other: side by side a longer word or language would cut them.
        addView(meant, fullWidth().apply { topMargin = dp(8) })
        addView(delete, fullWidth().apply { topMargin = dp(8) })
        addView(movedRow, fullWidth().apply { topMargin = dp(10) })
    }

    private fun render() {
        val sample = samples[at]
        val read = reads[at]
        val misread = read?.first == false
        trace.show(sample, read?.takeIf { misread }?.second)
        position.text = if (sample.prev.isBlank()) activity.getString(R.string.swipe_position, at + 1, samples.size)
            else activity.getString(R.string.swipe_position_after, at + 1, samples.size, sample.prev)

        verdict.text = when {
            read == null -> activity.getString(R.string.swipe_unreplayable)
            read.first -> activity.getString(R.string.swipe_read_right)
            read.second.isEmpty() -> activity.getString(R.string.swipe_no_word)
            else -> activity.getString(R.string.swipe_read_as, read.second)
        }
        verdict.setTextColor(if (misread) activity.errorColor() else activity.uiColor(R.color.key_text))
        verdict.alpha = if (misread) 1f else 0.7f

        val guess = misreadAs(read)
        meant.isVisible = guess != null
        if (guess != null) {
            meant.text = activity.getString(R.string.swipe_i_meant, guess)
            meant.contentDescription = activity.getString(R.string.swipe_file_under, guess)
        }

        val shared = sharedGuess()
        allRow.isVisible = shared != null
        if (shared != null) {
            val n = reads.count { it != null }
            allLabel.text = activity.getString(R.string.swipes_all_read_as, n, shared)
            moveAll.contentDescription = activity.getString(R.string.swipes_file_all_under, n, shared)
        }

        older.isEnabled = at > 0
        older.alpha = if (older.isEnabled) 1f else 0.3f
        newer.isEnabled = at < samples.lastIndex
        newer.alpha = if (newer.isEnabled) 1f else 0.3f
    }

    private fun step(by: Int) {
        if (at + by !in samples.indices) return
        at += by
        movedRow.isVisible = false
        render()
    }

    /** The other word Kibo reads a swipe as, if it reads one. */
    private fun misreadAs(read: Pair<Boolean, String>?): String? =
        read?.takeIf { !it.first }?.second?.takeIf { it.isNotEmpty() }

    private fun sharedGuess(): String? {
        val known = reads.filterNotNull()
        val guess = misreadAs(known.firstOrNull()) ?: return null
        return guess.takeIf { known.size >= 2 && known.all { misreadAs(it) == guess } }
    }

    private fun deleteCurrent() {
        movedRow.isVisible = false
        val sample = samples.removeAt(at)
        swipes.count(word, reads.removeAt(at), -1)
        GlideSampleRecorder.deleteSample(activity, sample)
        onChange()
        showNext()
    }

    /** Files the swipes at [indices] under [guess]. */
    private fun move(indices: List<Int>, guess: String) {
        movedRow.isVisible = false
        // Taken from the end so earlier indices hold, then kept in their original order.
        val taken = indices.sortedDescending().map { i -> Triple(i, samples.removeAt(i), reads.removeAt(i)) }.reversed()
        for ((_, _, read) in taken) {
            swipes.count(word, read, -1)
            swipes.count(guess, true to guess, +1)
        }
        val moved = GlideSampleRecorder.relabelSamples(activity, taken.map { it.second }, guess)
        onChange()
        val undo = {
            val back = GlideSampleRecorder.relabelSamples(activity, moved, word)
            for ((_, _, read) in taken) {
                swipes.count(guess, true to guess, -1)
                swipes.count(word, read, +1)
            }
            onChange()
            back
        }
        val done = activity.resources.getQuantityString(R.plurals.swipes_moved_to, taken.size, taken.size, guess)
        if (samples.isEmpty()) {
            dialog.dismiss()
            activity.showNotice("$done.", NoticeTone.SUCCESS, actionLabel = activity.getString(R.string.undo), action = { undo() })
            return
        }
        movedLabel.text = done
        movedRow.isVisible = true
        undoMove.setOnClickListener {
            // Deleting hides this row and another move replaces this listener, so the indices hold.
            for ((t, back) in taken.zip(undo())) {
                samples.add(t.first, back)
                reads.add(t.first, t.third)
            }
            at = taken.first().first
            movedRow.isVisible = false
            render()
        }
        showNext()
    }

    private fun showNext() {
        if (samples.isEmpty()) {
            dialog.dismiss()
        } else {
            at = at.coerceAtMost(samples.lastIndex)
            render()
        }
    }

    private fun dp(value: Int) = activity.dp(value)

    private fun stretchedLabel(sizeSp: Float) = activity.textView("", sizeSp) { layoutParams = stretched() }

    private fun noticeRow(label: View, action: View) = activity.withButton(label, action).apply {
        background = activity.roundedBox(activity.uiColor(R.color.key_action_bg), 18)
    }
}
