package com.iannox.kibo.panels

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.keyboard.MoveTowards
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.textView
import com.iannox.kibo.writing.EditHistory
import kotlin.math.abs

/**
 * The last [steps] in the keys' place, the latest on top: a tap goes back to how the text was right after one, or
 * on to it again if it was undone. It stays open, for the user to look at the text and try another.
 */
internal class UndoHistoryPanel(private val host: PanelHost, private val steps: () -> EditHistory.Steps?) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    private var rows: LinearLayout? = null
    private var hint: View? = null

    /** Those on show, the latest first, and how many of them are undone. */
    private var shown = emptyList<EditHistory.Step>()
    private var undone = 0

    fun build(totalHeightPx: Int): View {
        val rows = context.column { setPadding(dp(4), dp(4), dp(4), dp(4)) }.also { rows = it }
        val hint = note(R.string.undo_history_hint).also { hint = it }
        fill()
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(rows)
                // Those undone may take all the room above it.
                post { scrollTo(0, (undone - 1) * dp(ROW_DP)) }
            }, LayoutParams(MATCH, 0, 1f))
            addView(host.panelBar(hint, deletes = false), fullWidth(dp(44)))
        }
    }

    fun detach() {
        rows = null
        hint = null
    }

    /** The text changed: maybe in a way that leaves nothing to undo. */
    fun refresh() {
        if (rows == null) return
        val now = steps() ?: return
        if (now.undone.size != undone || latestFirst(now) != shown) fill()
    }

    private fun latestFirst(steps: EditHistory.Steps) = steps.undone + steps.done.asReversed()

    private fun fill() {
        val rows = rows ?: return
        val steps = steps()
        shown = steps?.let(::latestFirst).orEmpty()
        undone = steps?.undone?.size ?: 0
        rows.removeAllViews()
        hint?.isVisible = shown.isNotEmpty()
        if (shown.isEmpty()) {
            rows.addView(note(if (steps == null) R.string.undo_history_password else R.string.undo_history_empty), fullWidth(dp(ROW_DP * 2)))
            return
        }
        for ((i, step) in shown.withIndex()) rows.addView(row(i, textOf(step), nameOf(step)))
        rows.addView(row(shown.size, context.getString(R.string.undo_history_start)))
    }

    private fun row(at: Int, text: String, name: String = text) = context.textView(text, 15f, host.keyFont) {
        val isNow = at == undone
        setTextColor(if (isNow) palette.keyEnterText else palette.keyText)
        background = host.keyBackground(if (isNow) KeySpec.STYLE_ENTER else KeySpec.STYLE_NORMAL)
        if (at < undone) alpha = 0.55f
        isSelected = isNow
        contentDescription = name
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(12), 0)
        layoutParams = fullWidth(dp(ROW_DP - 4)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        onTap(host) { goTo(at) }
    }

    private fun goTo(at: Int) {
        val step = shown.getOrNull(at)
        // One at a time: some apps start the field over at each, and the next one has to wait for it.
        repeat(abs(at - undone)) { host.perform(MoveTowards(step)) }
        fill()
    }

    private fun textOf(step: EditHistory.Step) = when {
        step.removed.isEmpty() -> "+  ${seen(step.inserted)}"
        step.inserted.isEmpty() -> "−  ${seen(step.removed)}"
        else -> "${seen(step.removed)}  →  ${seen(step.inserted)}"
    }

    private fun nameOf(step: EditHistory.Step) = when {
        step.removed.isEmpty() -> context.getString(R.string.undo_step_wrote, seen(step.inserted))
        step.inserted.isEmpty() -> context.getString(R.string.undo_step_deleted, seen(step.removed))
        else -> context.getString(R.string.undo_step_replaced, seen(step.removed), seen(step.inserted))
    }

    private fun seen(text: String) =
        text.take(MAX_SEEN).replace('\n', '↵').trim().ifEmpty { context.getString(R.string.undo_step_space) }

    private fun note(text: Int) = context.textView(context.getString(text), 13f, host.labelFont, palette.barText) {
        shrinkToFit(maxSp = 13)
        gravity = Gravity.CENTER
    }

    private companion object {
        const val ROW_DP = 44

        // More than a row has room for: a whole page may have been pasted.
        const val MAX_SEEN = 80
    }
}
