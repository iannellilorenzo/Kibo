package com.iannox.kibo

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView

/** What the suggestion bar needs from the keyboard around it. */
internal interface SuggestionBarHost {
    val palette: KeyboardPalette
    val keyFont: Typeface
    val boldFont: Typeface
    val accentColor: Int
    val animationsEnabled: Boolean
    val canRemoveWords: Boolean
    fun haptic(constant: Int)
    fun pick(word: String)
    fun remove(word: String)
    fun undoRemove(word: String)
    fun revertAutoCorrect(word: String)
    fun dismissAutoCorrect()
    /** The bar's own state changed, which may decide whether its row shows it at all. */
    fun refresh()
}

/**
 * The row of three suggestions, top match in the middle. In their place it shows the pill that
 * undoes an autocorrection, or the question before removing a word from suggestions.
 */
internal class SuggestionBar(private val context: Context, private val host: SuggestionBarHost) {
    private val palette get() = host.palette
    private val handler = Handler(Looper.getMainLooper())
    private val slots = ArrayList<TextView>(3)
    private val dividers = ArrayList<View>(2)

    var view: LinearLayout? = null
        private set
    var candidates: List<String> = emptyList()
        private set
    var willAutoReplace = false
        private set

    private var revertWord: String? = null
    private var revertAlternatives: List<String> = emptyList()
    private lateinit var revertPill: LinearLayout
    private lateinit var revertLabel: TextView
    private lateinit var revertClose: TextView

    // Long-press asks before removing: a slightly slow tap must not silently drop a word.
    // Dragging a suggestion up removes it at once, as on Gboard; the pill then offers Undo.
    private var pendingRemoval: String? = null
    private var removalDone = false
    private lateinit var removalPill: LinearLayout
    private lateinit var removalLabel: TextView
    private lateinit var removalConfirm: TextView
    private lateinit var removalCancel: TextView
    private val cancelPendingRemoval = Runnable { setPendingRemoval(null) }

    /** Whether there is anything to show: words, the undo pill or the removal question. */
    val hasContent: Boolean
        get() = pendingRemoval != null || !revertWord.isNullOrEmpty() || candidates.any { it.isNotBlank() }

    fun setCandidates(words: List<String>, autoReplace: Boolean) {
        // New suggestions mean the user moved on: the removal question no longer applies.
        if (words != candidates && pendingRemoval != null) {
            handler.removeCallbacks(cancelPendingRemoval)
            pendingRemoval = null
            removalDone = false
        }
        candidates = words
        willAutoReplace = autoReplace
    }

    /** The pill that restores [original], beside other readings of it to pick instead. */
    fun setRevert(original: String?, alternatives: List<String>) {
        revertWord = original
        revertAlternatives = if (original == null) emptyList() else alternatives
    }

    private fun setPendingRemoval(word: String?, done: Boolean = false) {
        handler.removeCallbacks(cancelPendingRemoval)
        pendingRemoval = word
        removalDone = done
        if (word != null) handler.postDelayed(cancelPendingRemoval, if (done) 4_000L else 6_000L)
        host.refresh()
    }

    private fun removeNow(word: String) {
        host.remove(word)
        // After the callback, whose fresh suggestions would dismiss the pill.
        setPendingRemoval(word, done = true)
    }

    private fun isRemovable(word: String) = word.any(Char::isLetter) && host.canRemoveWords

    // Material 3 error tones: palettes carry no error color, and the bar's brightness (light or
    // Dynamic-light vs dark, AMOLED, Dynamic-dark) decides which tone stays legible on it.
    private fun barIsLight() = Color.luminance(palette.background) > 0.5f
    private fun removalColor() = Color.parseColor(if (barIsLight()) "#B3261E" else "#F2B8B5")
    private fun onRemovalColor() = Color.parseColor(if (barIsLight()) "#FFFFFF" else "#601410")
    private fun withAlpha(color: Int, alpha: Float) = (color and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)

    private fun dp(value: Int) = context.dp(value)

    fun build(visible: Boolean): LinearLayout {
        slots.clear()
        dividers.clear()
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(KeyboardView.SUGGESTION_STRIP_DP)
            )
            visibility = if (visible) View.VISIBLE else View.GONE
        }
        buildRevertPill(bar)
        buildRemovalPill(bar)
        for (slotIdx in 0 until 3) {
            if (slotIdx > 0) {
                bar.addView(View(context).apply {
                    setBackgroundColor(palette.keyText)
                    alpha = 0.14f
                    layoutParams = LinearLayout.LayoutParams(dp(1), dp(18))
                }.also { dividers.add(it) })
            }
            val slot = buildSlot(isPrimary = slotIdx == 1, first = slotIdx == 0)
            slots.add(slot)
            bar.addView(slot)
        }
        view = bar
        return bar
    }

    private fun buildRevertPill(bar: LinearLayout) {
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(2), dp(6), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT
            )
        }
        val label = TextView(context).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), dp(2), dp(8), dp(2))
            setOnClickListener {
                val word = revertWord ?: return@setOnClickListener
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.revertAutoCorrect(word)
            }
        }
        val close = TextView(context).apply {
            text = "✕"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.dismissAutoCorrect()
            }
        }
        pill.addView(label)
        pill.addView(close)
        bar.addView(pill)
        revertPill = pill
        revertLabel = label
        revertClose = close
    }

    private fun buildRemovalPill(bar: LinearLayout) {
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(3), dp(3), dp(3))
            // Full width, so a long word ellipsizes in the label instead of pushing the buttons out.
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
            )
        }
        val label = TextView(context).apply {
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(8)
            setPadding(0, 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val confirm = TextView(context).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                val word = pendingRemoval ?: return@setOnClickListener
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                if (removalDone) {
                    setPendingRemoval(null)
                    host.undoRemove(word)
                } else {
                    removeNow(word)
                }
            }
        }
        val cancel = TextView(context).apply {
            text = "✕"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.dismiss)
            setPadding(dp(12), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                setPendingRemoval(null)
            }
        }
        pill.addView(label)
        pill.addView(confirm)
        pill.addView(cancel)
        bar.addView(pill)
        removalPill = pill
        removalLabel = label
        removalConfirm = confirm
        removalCancel = cancel
    }

    private fun buildSlot(isPrimary: Boolean, first: Boolean) = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPrimary) 16f else 15f)
        typeface = host.keyFont
        setTextColor(palette.keyText)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
            if (!first) marginStart = dp(4)
        }
        setOnClickListener {
            val chosen = text?.toString()?.trim().orEmpty()
            if (chosen.isNotEmpty()) {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.pick(chosen)
            }
        }
        setOnLongClickListener {
            val chosen = text?.toString()?.trim().orEmpty()
            if (!isRemovable(chosen)) return@setOnLongClickListener false
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            setPendingRemoval(chosen)
            true
        }
        enableDragToRemove(this)
    }

    /** Lifting a suggestion a bar's height above where it was touched removes it. */
    private fun enableDragToRemove(slot: TextView) {
        var downY = 0f
        var dragging = false
        var armed = false
        var restingBg: Drawable? = null
        var restingColor = 0
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        val dragBg = GradientDrawable().apply { cornerRadius = dp(16).toFloat() }
        fun showArmed(on: Boolean) {
            slot.setTextColor(if (on) removalColor() else restingColor)
            slot.paintFlags = if (on) {
                slot.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                slot.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
        }
        fun reset() {
            if (dragging) {
                showArmed(false)
                slot.background = restingBg
            }
            dragging = false
            armed = false
            slot.translationY = 0f
        }
        slot.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    reset()
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val lift = (downY - event.rawY).coerceAtLeast(0f)
                    if (!dragging && lift > slop * 2 && isRemovable(slot.text.toString().trim())) {
                        dragging = true
                        restingBg = slot.background
                        restingColor = slot.currentTextColor
                        slot.background = dragBg
                        slot.cancelLongPress()
                        slot.isPressed = false
                        slot.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) {
                        val threshold = slot.height.coerceAtLeast(dp(32)).toFloat()
                        val progress = (lift / threshold).coerceAtMost(1f)
                        val nowArmed = lift >= threshold
                        if (nowArmed != armed) {
                            armed = nowArmed
                            host.haptic(HapticFeedbackConstants.CLOCK_TICK)
                            showArmed(armed)
                        }
                        // The bar clips anything above it, so the word only rises a little; the
                        // red fill growing under it is what tells how close the release is.
                        slot.translationY = -progress * slot.height * 0.2f
                        dragBg.setColor(withAlpha(removalColor(), if (armed) 0.24f else 0.14f * progress))
                    }
                    dragging
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) return@setOnTouchListener false
                    val remove = armed
                    val word = slot.text.toString().trim()
                    reset()
                    if (remove) {
                        host.haptic(HapticFeedbackConstants.LONG_PRESS)
                        removeNow(word)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    reset()
                    false
                }
                else -> dragging
            }
        }
    }

    /** Fills the bar from its state; the row decides beforehand whether the bar shows at all. */
    fun render() {
        val bar = view ?: return
        val accentColor = host.accentColor
        val removal = pendingRemoval
        if (removal != null) {
            renderRemoval(bar, removal, accentColor)
            return
        }
        removalPill.visibility = View.GONE
        val revert = revertWord
        if (!revert.isNullOrEmpty()) {
            renderRevert(bar, revert, accentColor)
            return
        }

        bar.gravity = Gravity.CENTER_VERTICAL
        revertPill.visibility = View.GONE
        for (divider in dividers) divider.visibility = View.VISIBLE
        val accentHighlight = KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.get(context) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT
        // Top match in the middle, the second on the left and the third on the right.
        val slotOrder = arrayOf(
            candidates.getOrNull(1).orEmpty(),
            candidates.getOrNull(0).orEmpty(),
            candidates.getOrNull(2).orEmpty()
        )
        for ((i, slot) in slots.withIndex()) {
            val word = slotOrder[i]
            slot.visibility = View.VISIBLE
            slot.text = word
            slot.isClickable = word.isNotEmpty()
            if (i == 1 && word.isNotEmpty() && willAutoReplace) {
                slot.typeface = host.boldFont
                slot.setTextColor(if (accentHighlight) accentColor else palette.keyText)
                slot.background = GradientDrawable().apply {
                    cornerRadius = dp(100).toFloat()
                    setColor(palette.keyBg)
                }
            } else {
                slot.typeface = host.keyFont
                slot.setTextColor(palette.keyText)
                slot.background = null
            }
        }
    }

    private fun renderRemoval(bar: LinearLayout, word: String, accentColor: Int) {
        bar.gravity = Gravity.CENTER
        for (slot in slots) slot.visibility = View.GONE
        for (divider in dividers) divider.visibility = View.GONE
        revertPill.visibility = View.GONE
        if (removalPill.visibility != View.VISIBLE) {
            removalPill.visibility = View.VISIBLE
            if (host.animationsEnabled) {
                removalPill.alpha = 0f
                removalPill.animate().alpha(1f).setDuration(140L).start()
            }
        }
        val danger = removalColor()
        removalPill.background = GradientDrawable().apply {
            cornerRadius = dp(17).toFloat()
            setColor(palette.keyBg)
            if (!removalDone) setStroke(dp(1), withAlpha(danger, 0.5f))
        }
        removalLabel.apply {
            val quoted = "“$word”"
            val message = context.getString(if (removalDone) R.string.wont_be_suggested else R.string.never_suggest, quoted)
            val start = message.indexOf(quoted)
            text = SpannableString(message).apply {
                setSpan(StyleSpan(Typeface.BOLD), start, start + quoted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            setTextColor(palette.keyText)
            val icon = context.getDrawable(R.drawable.ic_sugg_remove)?.mutate()?.apply {
                setTint(if (removalDone) palette.keyText else danger)
                alpha = if (removalDone) 150 else 255
                setBounds(0, 0, dp(18), dp(18))
            }
            setCompoundDrawablesRelative(icon, null, null, null)
        }
        removalConfirm.apply {
            text = context.getString(if (removalDone) R.string.undo else R.string.remove)
            contentDescription =
                context.getString(if (removalDone) R.string.undo_removing else R.string.remove_from_suggestions, word)
            setTextColor(if (removalDone) accentColor else onRemovalColor())
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                if (removalDone) setStroke(dp(1), accentColor) else setColor(danger)
            }
        }
        removalCancel.setTextColor(withAlpha(palette.keyText, 0.7f))
    }

    // The pill leads; the two slots after it hold the alternatives, when there are any.
    private fun renderRevert(bar: LinearLayout, word: String, accentColor: Int) {
        val alternatives = revertAlternatives
        bar.gravity = if (alternatives.isEmpty()) Gravity.CENTER else Gravity.CENTER_VERTICAL
        for ((i, slot) in slots.withIndex()) {
            val alternative = if (i == 0) null else alternatives.getOrNull(i - 1)
            slot.visibility = if (alternatives.isEmpty() || i == 0) View.GONE else View.VISIBLE
            slot.text = alternative.orEmpty()
            slot.isClickable = alternative != null
            slot.typeface = host.keyFont
            slot.setTextColor(palette.keyText)
            slot.background = null
        }
        for ((i, divider) in dividers.withIndex()) {
            divider.visibility = if (alternatives.isNotEmpty() && i == 1) View.VISIBLE else View.GONE
        }
        revertPill.apply {
            visibility = View.VISIBLE
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor((accentColor and 0x00FFFFFF) or (38 shl 24))
                setStroke(dp(1), accentColor)
            }
        }
        revertLabel.apply {
            text = "↩ \"$word\""
            setTextColor(accentColor)
        }
        revertClose.setTextColor(accentColor)
    }
}
