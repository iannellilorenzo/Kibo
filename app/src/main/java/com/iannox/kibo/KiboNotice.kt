package com.iannox.kibo

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.accessibility.AccessibilityManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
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
    host.addView(notice, FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM
    ))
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

    private val density = resources.displayMetrics.density
    private val card = Card()
    private val timeoutMs: Long
    private var leaving = false
    private val dismissLater = Runnable { dismiss(animate = true) }

    init {
        tag = TAG
        clipChildren = false
        clipToPadding = false
        val margin = dp(16)
        setPadding(margin, 0, margin, margin)

        val text = context.uiColor(R.color.key_text)
        val accent = context.uiColor(R.color.key_enter_bg)
        val (badgeFill, badgeInk, glyph) = when (tone) {
            NoticeTone.INFO -> Triple(accent, context.uiColor(R.color.key_enter_text), "i")
            NoticeTone.SUCCESS -> Triple(accent, context.uiColor(R.color.key_enter_text), "✓")
            NoticeTone.ERROR -> {
                // Material 3 on-error for each of the two error reds.
                val error = context.errorColor()
                Triple(error, if (error == 0xFFF2B8B5.toInt()) 0xFF601410.toInt() else Color.WHITE, "!")
            }
        }

        card.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(6), dp(12))
            // AMOLED keeps it near-black like its dialogs, set apart from the black screen by an
            // outline: the control grey other themes use would read as plain dark mode there.
            val amoled = KiboPrefs.isSettingsAmoledEnabled(context)
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(context.uiColor(if (amoled) R.color.key_bg else R.color.key_action_bg))
                setStroke(
                    dp(1),
                    if (amoled) context.uiColor(R.color.key_action_bg) else (text and 0x00FFFFFF) or (0x1F shl 24)
                )
            }
            elevation = dp(6).toFloat()
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        card.addView(TextView(context).apply {
            this.text = glyph
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(badgeInk)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(badgeFill)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) })

        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (title != null) {
            texts.addView(TextView(context).apply {
                this.text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(text)
            })
        }
        texts.addView(TextView(context).apply {
            this.text = message
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(text)
            if (title != null) {
                alpha = 0.8f
                setPadding(0, dp(2), 0, 0)
            }
        })
        card.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (actionLabel != null && action != null) {
            card.addView(TextView(context).apply {
                this.text = actionLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(accent)
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(12), 0, dp(12), 0)
                background = ripple(text)
                setOnClickListener {
                    action()
                    dismiss(animate = true)
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4)
            })
        }
        card.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_set_close)
            imageTintList = ColorStateList.valueOf(text)
            alpha = 0.7f
            scaleType = ImageView.ScaleType.CENTER
            background = ripple(text)
            contentDescription = "Dismiss"
            setOnClickListener { dismiss(animate = true) }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))

        val maxWidth = minOf(resources.displayMetrics.widthPixels - 2 * margin, dp(560))
        addView(card, LayoutParams(maxWidth, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))

        val chars = message.length + (title?.length ?: 0)
        var ms = (MIN_MS + chars * MS_PER_CHAR).coerceAtMost(MAX_MS)
        if (action != null) ms += 3_000L
        if (tone == NoticeTone.ERROR) ms += 2_000L
        val a11y = context.getSystemService(AccessibilityManager::class.java)
        timeoutMs = a11y?.getRecommendedTimeoutMillis(
            ms.toInt(),
            AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_ICONS or
                if (action != null) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
        )?.toLong() ?: ms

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

    private fun ripple(ink: Int) = RippleDrawable(
        ColorStateList.valueOf((ink and 0x00FFFFFF) or (0x1F shl 24)),
        null,
        GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(Color.WHITE)
        }
    )

    private fun dp(v: Int) = (v * density).toInt()

    /** Swallows touches so nothing under it reacts, and follows a sideways swipe away. */
    private inner class Card : LinearLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false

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
