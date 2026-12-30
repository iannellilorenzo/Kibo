package com.iannox.kibo.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.ui.dp
import kotlin.math.abs

/**
 * One row for both the suggestions and the toolbar: the tools show while there is nothing to
 * suggest, and a toggle or a swipe brings them up over the words. [refresh] runs [show] again.
 */
internal class SharedRow(
    private val host: PanelHost,
    private val toolbar: KeyboardToolbar,
    private val refresh: () -> Unit,
    private val openSettings: () -> Unit
) {
    private val context = host.view.context
    private var animationsEnabled = true

    private var words: View? = null
    private var tools: View? = null
    private var toggle: ImageButton? = null
    val isBuilt get() = tools != null

    // The tools brought up over the words with the toggle; typing brings the words back.
    private var toolsOverWords = false
    // What the row last showed, null right after a rebuild so the first state lands unanimated.
    private var showsWords: Boolean? = null

    private var tipShown = false
    // When the tip went up, 0 once it is gone: it covers the top rows, so typing on dismisses it.
    private var tipAt = 0L

    fun reloadPreferences() {
        animationsEnabled = KeyboardSettings.ANIMATIONS.get(context)
        tipShown = KeyboardSettings.SHARED_ROW_TIP_SHOWN.get(context)
    }

    /** The row on show is about to go. */
    fun detach() {
        words = null
        tools = null
        toggle = null
        showsWords = null
    }

    fun build(words: View, tools: View): View {
        val toggle = ImageButton(context).apply {
            setImageResource(R.drawable.ic_set_toolbar)
            scaleType = ImageView.ScaleType.CENTER
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LayoutParams(dp(TOGGLE_DP - 4), dp(30)).apply { marginStart = dp(4) }
            setOnClickListener { flip() }
            setOnLongClickListener {
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                openSettings()
                true
            }
        }
        this.toggle = toggle
        this.words = words
        this.tools = tools
        return SwipeRow(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(host.palette.strip)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(KeyboardView.SUGGESTION_STRIP_DP))
            addView(toggle)
            addView(FrameLayout(context).apply {
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                addView(words)
                addView(tools)
            })
        }
    }

    /** Shows [words] or the tools, and tells whether it was the words. */
    fun show(words: View, hasWords: Boolean): Boolean {
        val showWords = hasWords && !toolsOverWords
        toggle?.apply {
            // Only with words to swap the tools for; with none, the tools already show.
            visibility = if (hasWords) VISIBLE else GONE
            background = toolbar.buttonBackground(toolsOverWords)
            imageTintList = ColorStateList.valueOf(if (toolsOverWords) host.palette.keyEnterText else host.palette.barText)
            contentDescription = context.getString(if (toolsOverWords) R.string.show_suggestions else R.string.show_tools)
        }
        if (hasWords && !tipShown) showTip()
        tools?.let { switch(words, it, showWords) }
        return showWords
    }

    /** A finger came down on the keys. */
    fun onKeyDown(eventTime: Long) {
        // Not before it had a moment to be read: the first keys after it are mid-word.
        if (tipAt != 0L && eventTime - tipAt > TIP_MIN_MS) {
            tipAt = 0L
            host.tooltip.hide()
        }
        if (toolsOverWords) {
            toolsOverWords = false
            refresh()
        }
    }

    private fun flip() {
        toolsOverWords = !toolsOverWords
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        refresh()
    }

    /**
     * Once ever, the first time the toggle shows: the row's swipe and long press leave nothing on
     * screen to find them by. Counted as seen only once the bubble is actually up.
     */
    private fun showTip() {
        val toggle = toggle ?: return
        tipShown = true
        toggle.post {
            if (!toggle.isAttachedToWindow || toggle.visibility != VISIBLE) {
                tipShown = false
                return@post
            }
            host.tooltip.flash(toggle, context.getString(R.string.shared_row_tip), TIP_MS)
            tipAt = SystemClock.uptimeMillis()
            KeyboardSettings.SHARED_ROW_TIP_SHOWN.set(context, true)
        }
    }

    // Words and tools share one FrameLayout slot, so the swap cross-fades in place.
    private fun switch(words: View, tools: View, showWords: Boolean) {
        val previous = showsWords
        if (previous == showWords) return
        showsWords = showWords
        val incoming = if (showWords) words else tools
        val outgoing = if (showWords) tools else words
        incoming.animate().cancel()
        outgoing.animate().cancel()
        if (previous == null || !animationsEnabled) {
            incoming.alpha = 1f
            incoming.visibility = VISIBLE
            outgoing.alpha = 1f
            outgoing.visibility = GONE
            return
        }
        // A swap reversed mid-fade carries on from the current alpha instead of blinking.
        if (incoming.visibility != VISIBLE) incoming.alpha = 0f
        incoming.visibility = VISIBLE
        // The fading view still takes taps, so the one being revealed must sit on top of it.
        incoming.bringToFront()
        incoming.animate().alpha(1f).setDuration(FADE_MS).start()
        outgoing.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
            outgoing.visibility = GONE
            outgoing.alpha = 1f
        }.start()
    }

    /**
     * A sideways swipe flips words and tools, while the toggle offers both. It waits for a strip that
     * scrolls to reach its end, so scrolling it still works.
     */
    private fun startsSwipe(dx: Float, dy: Float): Boolean {
        if (abs(dx) <= ViewConfiguration.get(context).scaledTouchSlop || abs(dx) < abs(dy) * 1.5f) return false
        if (toggle?.visibility != VISIBLE) return false
        val shown = if (showsWords == true) words else tools
        return shown?.canScrollHorizontally(if (dx > 0) -1 else 1) == false
    }

    private inner class SwipeRow(context: Context) : LinearLayout(context) {
        private var downX = 0f
        private var downY = 0f
        private var swiping = false

        override fun onInterceptTouchEvent(ev: MotionEvent) = trackSwipe(ev)

        // Also swallows taps in the gaps around the toggle, which would otherwise reach the
        // nearest key through findKeyIndexAt's slop.
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            trackSwipe(ev)
            return true
        }

        private fun trackSwipe(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    swiping = false
                }
                MotionEvent.ACTION_MOVE -> if (!swiping) swiping = startsSwipe(ev.x - downX, ev.y - downY)
                MotionEvent.ACTION_UP -> if (swiping && abs(ev.x - downX) >= dp(32)) flip()
            }
            return swiping
        }
    }

    companion object {
        /** What the button that brings up the tools takes of the row. */
        const val TOGGLE_DP = 38
        private const val FADE_MS = 150L
        private const val TIP_MS = 6000L
        private const val TIP_MIN_MS = 1500L
    }
}
