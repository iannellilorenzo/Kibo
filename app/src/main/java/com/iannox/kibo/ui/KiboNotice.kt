package com.iannox.kibo.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.accessibility.AccessibilityManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.iannox.kibo.R
import kotlin.math.abs

enum class NoticeTone { INFO, SUCCESS, ERROR }

/**
 * Kibo's own replacement for toasts on its screens: drawn in the screen's colors (AMOLED too),
 * long messages wrap instead of being cut, and it can carry a title and one action.
 * It stays longer the more there is to read, waits while touched, and leaves with a swipe
 * sideways or its close button. Only one is shown at a time: a new one replaces the last.
 */
fun Activity.showNotice(
    message: String,
    tone: NoticeTone = NoticeTone.INFO,
    title: String? = null,
    actionLabel: String? = null,
    action: (() -> Unit)? = null
) {
    if (isFinishing || isDestroyed) return
    val host = findViewById<FrameLayout>(android.R.id.content) ?: return
    host.findViewWithTag<NoticeView>(NoticeView.TAG)?.dismiss(animate = false)
    val notice = NoticeView(this, message, tone, title, actionLabel, action)
    host.addView(notice, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
    notice.enter()
}

private class NoticeView(
    context: Context,
    message: String,
    tone: NoticeTone,
    title: String?,
    actionLabel: String?,
    action: (() -> Unit)?
) : FrameLayout(context) {

    companion object {
        const val TAG = "kibo_notice"
        private const val MIN_MS = 4_000L
        private const val MAX_MS = 12_000L
        // Roughly a slow reading pace, so a long explanation is not gone mid-sentence.
        private const val MS_PER_CHAR = 55L
        private const val RESUME_MS = 2_500L
    }

    private val card = Card()
    private val timeoutMs = timeToRead(message.length + (title?.length ?: 0), tone, hasAction = action != null)
    private var leaving = false
    private val dismissLater = Runnable { dismiss(animate = true) }

    init {
        tag = TAG
        clipChildren = false
        clipToPadding = false
        val margin = dp(16)
        setPadding(margin, 0, margin, margin)

        card.addView(createBadge(tone), square(dp(28)).apply { marginEnd = dp(12) })
        val texts = createTexts(title, message).apply { layoutParams = stretched() }
        val maxWidth = minOf(resources.displayMetrics.widthPixels - 2 * margin, dp(560))
        val body = if (actionLabel == null || action == null) texts else {
            val button = createAction(actionLabel, action)
            val room = maxWidth - card.paddingLeft - card.paddingRight - dp(28 + 12 + 40)
            // Side by side, a longer one is left so little that its words are broken.
            context.withButton(texts, button, isUnder = widthOf(texts) + widthOf(button) + dp(4) > room)
        }
        card.addView(body, stretched())
        card.addView(createCloseButton(), square(dp(40)))
        addView(card, LayoutParams(maxWidth, WRAP, Gravity.CENTER_HORIZONTAL))

        // Above the navigation bar and the keyboard, which the screen behind may be drawn under.
        setOnApplyWindowInsetsListener { _, insets ->
            val bottom = maxOf(
                insets.getInsets(WindowInsets.Type.systemBars()).bottom,
                insets.getInsets(WindowInsets.Type.ime()).bottom
            )
            setPadding(margin, 0, margin, margin + bottom)
            insets
        }
    }

    /** On one line. */
    private fun widthOf(view: View): Int {
        view.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        return view.measuredWidth
    }

    private fun timeToRead(chars: Int, tone: NoticeTone, hasAction: Boolean): Long {
        var ms = (MIN_MS + chars * MS_PER_CHAR).coerceAtMost(MAX_MS)
        if (hasAction) ms += 3_000L
        if (tone == NoticeTone.ERROR) ms += 2_000L
        val content = AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_ICONS or
            if (hasAction) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
        return context.getSystemService(AccessibilityManager::class.java)
            ?.getRecommendedTimeoutMillis(ms.toInt(), content)?.toLong() ?: ms
    }

    private fun createBadge(tone: NoticeTone): View {
        val accent = context.uiColor(R.color.key_enter_bg)
        val onAccent = context.uiColor(R.color.key_enter_text)
        val error = context.errorColor()
        // Material 3 on-error for each of the two error reds.
        val onError = if (error == 0xFFF2B8B5.toInt()) 0xFF601410.toInt() else Color.WHITE
        val (glyph, fill, ink) = when (tone) {
            NoticeTone.INFO -> Triple("i", accent, onAccent)
            NoticeTone.SUCCESS -> Triple("✓", accent, onAccent)
            NoticeTone.ERROR -> Triple("!", error, onError)
        }
        return context.textView(glyph, 15f, Typeface.DEFAULT_BOLD, ink) {
            gravity = Gravity.CENTER
            background = oval(fill)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    private fun createTexts(title: String?, message: String) = context.column {
        if (title != null) addView(context.textView(title, 15f, MEDIUM_FONT))
        addView(context.textView(message, 14f) {
            setLineSpacing(dp(2).toFloat(), 1f)
            if (title != null) {
                alpha = 0.8f
                setPadding(0, dp(2), 0, 0)
            }
        })
    }

    private fun createAction(label: String, action: () -> Unit) =
        context.textView(label, 14f, Typeface.DEFAULT_BOLD, context.uiColor(R.color.key_enter_bg)) {
            layoutParams = wrapped().apply { marginStart = dp(4) }
            gravity = Gravity.CENTER
            minHeight = dp(40)
            setPadding(dp(12), 0, dp(12), 0)
            background = context.rippleBackground(20)
            setOnClickListener {
                action()
                dismiss(animate = true)
            }
        }

    private fun createCloseButton() =
        context.iconButton(R.drawable.ic_set_close, context.getString(R.string.dismiss)) { dismiss(animate = true) }.apply {
            alpha = 0.7f
            background = context.rippleBackground(20)
        }

    fun enter() {
        requestApplyInsets()
        card.alpha = 0f
        card.translationY = dp(24).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        postDelayed(dismissLater, timeoutMs)
    }

    fun dismiss(animate: Boolean) {
        if (leaving) return
        leaving = true
        removeCallbacks(dismissLater)
        if (!animate) {
            (parent as? FrameLayout)?.removeView(this)
            return
        }
        card.animate().alpha(0f).translationY(dp(16).toFloat()).setDuration(180)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { (parent as? FrameLayout)?.removeView(this) }
            .start()
    }

    /** Swallows touches so nothing under it reacts, and follows a sideways swipe away. */
    private inner class Card : LinearLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false

        init {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(6), dp(12))
            // AMOLED keeps it near-black like its dialogs, set apart from the black screen by an
            // outline: the control grey other themes use would read as plain dark mode there.
            val amoled = ScreenSettings.SETTINGS_AMOLED.get(context)
            background = context.roundedBox(context.uiColor(if (amoled) R.color.key_bg else R.color.key_action_bg), 20, isFloating = true).apply {
                setStroke(
                    dp(1),
                    if (amoled) context.uiColor(R.color.key_action_bg) else withAlpha(context.uiColor(R.color.key_text), 0x1F)
                )
            }
            elevation = dp(6).toFloat()
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) this@NoticeView.removeCallbacks(dismissLater)
            val handled = super.dispatchTouchEvent(event)
            val lifted = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
            if (lifted && !leaving) this@NoticeView.postDelayed(dismissLater, RESUME_MS.coerceAtLeast(timeoutMs / 2))
            return handled
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    if (abs(dx) > slop && abs(dx) > abs(event.rawY - downY)) dragging = true
                }
            }
            return dragging
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    if (!dragging && abs(dx) > slop) dragging = true
                    if (dragging) {
                        translationX = dx
                        alpha = (1f - abs(dx) / width).coerceIn(0.2f, 1f)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging && abs(translationX) > width * 0.35f) {
                        leaving = true
                        this@NoticeView.removeCallbacks(dismissLater)
                        animate().translationX(if (translationX > 0) width.toFloat() else -width.toFloat())
                            .alpha(0f).setDuration(160)
                            .withEndAction { (this@NoticeView.parent as? FrameLayout)?.removeView(this@NoticeView) }
                            .start()
                    } else if (dragging) {
                        animate().translationX(0f).alpha(1f).setDuration(160).start()
                    }
                    dragging = false
                }
            }
            return true
        }
    }
}
