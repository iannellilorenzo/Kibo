package com.iannox.kibo.bar

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped

/**
 * A message over the whole suggestion bar with one button: the question before removing a word, or
 * what Kibo just did, with Undo.
 */
internal class BarNotice(private val pieces: BarPieces) {
    /** [readMs] is how long it stays though new suggestions arrive. */
    private class Notice(
        val message: CharSequence,
        val button: Int,
        val buttonDescription: String,
        val isQuestion: Boolean,
        val icon: Int = 0,
        val readMs: Long = 0L,
        val onButton: () -> Unit
    ) {
        val shownAt = SystemClock.uptimeMillis()
    }

    private val context get() = pieces.context
    private val host get() = pieces.host
    private val handler = Handler(Looper.getMainLooper())
    private val close = Runnable { show(null) }
    private var notice: Notice? = null

    private lateinit var pill: LinearLayout
    private lateinit var label: TextView
    private lateinit var button: TextView
    private lateinit var closeButton: TextView

    val isShowing get() = notice != null

    /** [message] about [words], which it puts in bold, with a button that runs [onUndo]. */
    fun announce(message: Int, vararg words: String, onUndo: () -> Unit) = show(
        Notice(
            quoting(message, *words),
            R.string.undo,
            context.getString(R.string.undo),
            isQuestion = false,
            readMs = READ_MS,
            onButton = onUndo
        )
    )

    // Long-press asks before removing: a slightly slow tap must not silently drop a word.
    fun askToRemove(word: String) = show(
        Notice(
            quoting(R.string.never_suggest, word),
            R.string.remove,
            context.getString(R.string.remove_from_suggestions, word),
            isQuestion = true,
            icon = R.drawable.ic_sugg_remove
        ) { remove(word) }
    )

    /** Removes [word] at once; the notice then offers Undo. */
    fun remove(word: String) {
        host.remove(word)
        // After the callback, whose fresh suggestions would dismiss the notice.
        show(
            Notice(
                quoting(R.string.wont_be_suggested, word),
                R.string.undo,
                context.getString(R.string.undo_removing, word),
                isQuestion = false,
                icon = R.drawable.ic_sugg_remove
            ) { host.undoRemove(word) }
        )
    }

    /** Adds [word] to the dictionary; the notice then offers Undo. */
    fun add(word: String) {
        val added = host.add(word) ?: return
        announce(R.string.added_to_dictionary, added) { host.undoAdd(added) }
    }

    /** New suggestions mean the user moved on, unless they come with the notice itself. */
    fun passOn() {
        val showing = notice ?: return
        if (SystemClock.uptimeMillis() - showing.shownAt < showing.readMs) return
        handler.removeCallbacks(close)
        notice = null
    }

    private fun show(next: Notice?) {
        handler.removeCallbacks(close)
        notice = next
        if (next != null) handler.postDelayed(close, if (next.isQuestion) 6_000L else 4_000L)
        host.refresh()
    }

    private fun quoting(message: Int, vararg words: String): CharSequence {
        val quoted = words.map { "“$it”" }
        return SpannableString(context.getString(message, *quoted.toTypedArray())).apply {
            for (word in quoted) {
                val start = indexOf(word)
                setSpan(StyleSpan(Typeface.BOLD), start, start + word.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    fun build(): LinearLayout {
        label = TextView(context).apply {
            setAutoSizeTextTypeUniformWithConfiguration(11, BarPieces.PRIMARY_SP.toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = context.dp(8)
            // Read out by a screen reader as it appears: it is gone again in a few seconds.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, 0, context.dp(8), 0)
            layoutParams = stretched(MATCH)
        }
        button = TextView(context).apply {
            setFittingTextSize(BUTTON_SP)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(context.dp(14), 0, context.dp(14), 0)
            layoutParams = wrapped(MATCH)
            pieces.onTap(this) {
                val answered = notice ?: return@onTap
                if (!answered.isQuestion) show(null)
                answered.onButton()
            }
        }
        closeButton = pieces.closeButton(BUTTON_SP, startDp = 12) { show(null) }
        pill = context.row {
            isVisible = false
            setPadding(context.dp(12), context.dp(3), context.dp(3), context.dp(3))
            // Full width, so a long word ellipsizes in the label instead of pushing the buttons out.
            layoutParams = fullWidth(MATCH)
            addView(label)
            addView(button)
            addView(closeButton)
        }
        return pill
    }

    /** Shows the notice, or nothing if there is none. */
    fun render(accentColor: Int) {
        val notice = notice
        if (notice == null) {
            pill.isVisible = false
            return
        }
        if (!pill.isVisible) {
            pill.isVisible = true
            if (host.animationsEnabled) {
                pill.alpha = 0f
                pill.animate().alpha(1f).setDuration(140L).start()
            }
        }
        val palette = pieces.palette
        val danger = pieces.removalColor
        pill.background = context.roundedBox(palette.keyBg, 17).apply {
            if (notice.isQuestion) setStroke(context.dp(1), withAlpha(danger, 0.5f))
        }
        label.apply {
            // Set once: each time counts as news to a screen reader.
            if (text.toString() != notice.message.toString()) text = notice.message
            setTextColor(palette.keyText)
            pieces.setLeadingIcon(this, notice.icon, if (notice.isQuestion) danger else withAlpha(palette.keyText, 0.59f))
        }
        button.apply {
            text = context.getString(notice.button)
            contentDescription = notice.buttonDescription
            setTextColor(if (notice.isQuestion) pieces.onRemovalColor else accentColor)
            background = GradientDrawable().apply {
                cornerRadius = context.dp(14).toFloat()
                if (notice.isQuestion) setColor(danger) else setStroke(context.dp(1), accentColor)
            }
        }
        closeButton.setTextColor(withAlpha(palette.keyText, 0.7f))
    }

    private companion object {
        /** Time to notice an announcement while typing on. */
        const val READ_MS = 2_000L
        const val BUTTON_SP = 13f
    }
}
