package com.iannox.kibo.learning

import android.app.AlertDialog
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.NoticeTone
import com.iannox.kibo.R
import com.iannox.kibo.dp
import com.iannox.kibo.errorColor
import com.iannox.kibo.iconButton
import com.iannox.kibo.pillButton
import com.iannox.kibo.roundedBox
import com.iannox.kibo.showNotice
import com.iannox.kibo.showStyled
import com.iannox.kibo.uiColor

/**
 * Steps through the swipes recorded for [word], to delete them or file them under the word Kibo
 * reads instead. [reads] goes with [samples]: whether each is read right and as what, null if it
 * cannot be replayed.
 */
internal class SwipeDialog(
    private val activity: LearnedWordsActivity,
    private val word: String,
    private val samples: MutableList<GlideSampleRecorder.Sample>,
    private val reads: MutableList<Pair<Boolean, String>?>
) {
    private var at = reads.indexOfLast { it?.first == false }.takeIf { it >= 0 } ?: samples.lastIndex

    private val trace = SwipeTraceView(activity).apply {
        background = activity.roundedBox(activity.uiColor(R.color.kb_background), 16)
        setPadding(dp(4), dp(4), dp(4), dp(4))
    }
    private val verdict = TextView(activity).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        typeface = LearnedWordsActivity.MEDIUM
        setPadding(0, dp(8), 0, 0)
    }
    private val older = activity.iconButton(R.drawable.ic_set_back, activity.getString(R.string.older_swipe)) { step(-1) }
    private val position = stretchedLabel(14f).apply { gravity = Gravity.CENTER }
    private val newer = activity.iconButton(R.drawable.ic_set_back, activity.getString(R.string.newer_swipe)) { step(+1) }
        .apply { rotation = 180f }
    private val meant = accentButton("") { misreadAs(reads[at])?.let { move(listOf(at), it) } }.apply {
        (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
    }
    private val delete = plainButton(activity.getString(R.string.delete_swipe)) { deleteCurrent() }

    private val allLabel = stretchedLabel(13.5f)
    private val moveAll = accentButton(activity.getString(R.string.move_all)) {
        sharedGuess()?.let { guess -> move(reads.indices.filter { reads[it] != null }, guess) }
    }
    // When every replayable swipe reads as one other word, they were likely all filed under the
    // wrong one: offered up front, so fixing them is one tap instead of one per swipe.
    private val allRow = noticeRow(allLabel, moveAll).apply { setPadding(dp(14), dp(6), dp(6), dp(6)) }

    private val movedLabel = stretchedLabel(13.5f)
    private val undoMove = plainButton(activity.getString(R.string.undo)) {}
    // Stays until the next step, so a mistaken tap is one tap from undone.
    private val movedRow = noticeRow(movedLabel, undoMove).apply {
        setPadding(dp(14), dp(4), dp(4), dp(4))
        visibility = View.GONE
    }

    private lateinit var dialog: AlertDialog

    fun show() {
        render()
        dialog = AlertDialog.Builder(activity)
            .setTitle(word)
            .setView(body())
            .setPositiveButton(activity.getString(R.string.close), null)
            .showStyled()
    }

    private fun body() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(allRow, fullWidth().apply { bottomMargin = dp(10) })
        addView(trace)
        addView(verdict)
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
            addView(older)
            addView(position)
            addView(newer)
        })
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            addView(meant)
            addView(delete)
        })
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
        meant.visibility = if (guess != null) View.VISIBLE else View.GONE
        if (guess != null) {
            meant.text = activity.getString(R.string.swipe_i_meant, guess)
            meant.contentDescription = activity.getString(R.string.swipe_file_under, guess)
        }

        val shared = sharedGuess()
        allRow.visibility = if (shared != null) View.VISIBLE else View.GONE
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
        movedRow.visibility = View.GONE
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
        movedRow.visibility = View.GONE
        val sample = samples.removeAt(at)
        activity.countSwipe(word, reads.removeAt(at), -1)
        GlideSampleRecorder.deleteSample(activity, sample)
        activity.reload()
        showNext()
    }

    /** Files the swipes at [indices] under [guess]. */
    private fun move(indices: List<Int>, guess: String) {
        movedRow.visibility = View.GONE
        // Taken from the end so earlier indices hold, then kept in their original order.
        val taken = indices.sortedDescending().map { i -> Triple(i, samples.removeAt(i), reads.removeAt(i)) }.reversed()
        for ((_, _, read) in taken) {
            activity.countSwipe(word, read, -1)
            activity.countSwipe(guess, true to guess, +1)
        }
        val moved = GlideSampleRecorder.relabelSamples(activity, taken.map { it.second }, guess)
        activity.reload()
        val undo = {
            val back = GlideSampleRecorder.relabelSamples(activity, moved, word)
            for ((_, _, read) in taken) {
                activity.countSwipe(guess, true to guess, -1)
                activity.countSwipe(word, read, +1)
            }
            activity.reload()
            back
        }
        val done = activity.resources.getQuantityString(R.plurals.swipes_moved_to, taken.size, taken.size, guess)
        if (samples.isEmpty()) {
            dialog.dismiss()
            activity.showNotice("$done.", NoticeTone.SUCCESS, actionLabel = activity.getString(R.string.undo), action = { undo() })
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

    private fun accentButton(label: String, onClick: () -> Unit) =
        activity.pillButton(label, activity.uiColor(R.color.key_enter_bg), activity.uiColor(R.color.key_enter_text), onClick)

    private fun plainButton(label: String, onClick: () -> Unit) =
        activity.pillButton(label, activity.uiColor(R.color.key_action_bg), activity.uiColor(R.color.key_text), onClick)

    private fun stretchedLabel(sizeSp: Float) = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(activity.uiColor(R.color.key_text))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    private fun noticeRow(label: View, action: View) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = activity.roundedBox(activity.uiColor(R.color.key_action_bg), 18)
        addView(label)
        addView(action)
    }

    private fun fullWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )
}
