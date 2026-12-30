package com.iannox.kibo.bar

import android.annotation.SuppressLint
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fittingTextPx
import com.iannox.kibo.ui.onHeld
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.withAlpha

/**
 * One of the three words of the suggestion bar. A tap picks it. A long press opens its menu, or the skin tones of an
 * emoji, and dragging it up shows more words; where the user prefers, a long press shows them too, or the first asks
 * whether to remove it and the second does, as on Gboard. [onTouched] is told of the word under the finger as it lands.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class SuggestionSlot(
    private val pieces: BarPieces,
    private val isPrimary: Boolean,
    private val notice: BarNotice,
    private val onTouched: (String) -> Unit,
    onPick: (shown: String) -> Unit
) : TextView(pieces.context) {
    private val host get() = pieces.host
    private val word get() = text.toString().trim()

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val dragBackground = GradientDrawable().apply { cornerRadius = context.dp(16).toFloat() }
    private var downY = 0f
    // Fixed as the drag starts: new suggestions may reach the slot before the finger lifts.
    private var draggedWord = ""
    private var dragging = false
    private var armed = false
    private var restingBackground: Drawable? = null
    private var restingColor = 0

    init {
        gravity = Gravity.CENTER
        maxLines = 1
        // Words this long often differ only in how they end.
        ellipsize = TextUtils.TruncateAt.MIDDLE
        setPadding(context.dp(8), context.dp(4), context.dp(8), context.dp(4))
        fitWordTo(sizeSp)
        showPlain()
        setOnClickListener { onPick(word) }
        onHeld(KeyboardSettings.BAR_HOLD_MS.get(context).toLong(), follow = ::drag) {
            val chosen = word
            if (host.showTones(chosen, this)) {
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                return@onHeld true
            }
            if (!isDraggable(chosen)) return@onHeld false
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            when (onHold) {
                SuggestionSettings.HOLD_REMOVES -> notice.askToRemove(chosen)
                SuggestionSettings.HOLD_SHOWS_MORE -> host.showMore(chosen)
                else -> host.showMenu(chosen, this)
            }
            true
        }
    }

    /** The top match, in the middle, is a little larger. */
    private val sizeSp get() = if (isPrimary) BarPieces.PRIMARY_SP else BarPieces.SECONDARY_SP

    private val onHold get() = SuggestionSettings.SUGGESTION_HOLD.get(context)
    private val removes get() = onHold == SuggestionSettings.HOLD_REMOVES

    private fun isDraggable(word: String) = if (removes) isWord(word) else word.isNotEmpty()

    fun fill(word: String, sizeSp: Float = this.sizeSp, weight: Float = 1f) {
        text = word
        fitWordTo(sizeSp)
        val params = layoutParams as LinearLayout.LayoutParams
        if (params.weight != weight) {
            params.weight = weight
            requestLayout()
        }
        isClickable = word.isNotEmpty()
        // An empty slot is a button without a name to a screen reader.
        importantForAccessibility = if (word.isEmpty()) View.IMPORTANT_FOR_ACCESSIBILITY_NO else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    /** A long word is written smaller before it is cut. */
    private fun fitWordTo(sizeSp: Float) {
        val largest = context.fittingTextPx(sizeSp).toInt()
        if (autoSizeMaxTextSize == largest) return
        val smallest = minOf(context.fittingTextPx(SMALLEST_SP).toInt(), largest - 1)
        setAutoSizeTextTypeUniformWithConfiguration(smallest, largest, 1, TypedValue.COMPLEX_UNIT_PX)
    }

    fun showPlain() {
        stateDescription = null
        typeface = host.keyFont
        setTextColor(pieces.palette.barText)
        background = null
    }

    /** Space will write it in place of what was typed. */
    fun showReplacing(color: Int) {
        stateDescription = context.getString(R.string.space_writes_it)
        typeface = host.boldFont
        setTextColor(color)
        background = context.roundedBox(pieces.palette.keyBg, 100)
    }

    /** Lifting it a bar's height above where it was touched is as good as holding it, or removes it. */
    private fun drag(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            downY = event.rawY
            endDrag()
            onTouched(word)
            false
        }
        MotionEvent.ACTION_MOVE -> {
            val lift = (downY - event.rawY).coerceAtLeast(0f)
            if (!dragging && lift > slop * 2 && isDraggable(word)) startDrag()
            if (dragging) showLifted(lift)
            dragging
        }
        MotionEvent.ACTION_UP -> {
            val wasDragging = dragging
            val wasArmed = armed
            endDrag()
            if (wasArmed) {
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                if (removes) notice.remove(draggedWord) else host.showMore(draggedWord)
            }
            wasDragging
        }
        MotionEvent.ACTION_CANCEL -> {
            endDrag()
            false
        }
        else -> dragging
    }

    private fun startDrag() {
        dragging = true
        draggedWord = word
        restingBackground = background
        restingColor = currentTextColor
        background = dragBackground
        isPressed = false
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun showLifted(lift: Float) {
        val threshold = height.coerceAtLeast(context.dp(32)).toFloat()
        val progress = (lift / threshold).coerceAtMost(1f)
        val nowArmed = lift >= threshold
        if (nowArmed != armed) {
            armed = nowArmed
            host.haptic(HapticFeedbackConstants.CLOCK_TICK)
            showArmed(armed)
        }
        // The bar clips anything above it, so the word only rises a little; the
        // fill growing under it is what tells how close the release is.
        translationY = -progress * height * 0.2f
        dragBackground.setColor(withAlpha(dragColor, if (armed) 0.24f else 0.14f * progress))
    }

    private fun endDrag() {
        if (dragging) {
            showArmed(false)
            background = restingBackground
        }
        dragging = false
        armed = false
        translationY = 0f
    }

    private val dragColor get() = if (removes) pieces.removalColor else host.accentColor

    private fun showArmed(on: Boolean) {
        setTextColor(if (on) dragColor else restingColor)
        paintFlags = if (on && removes) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
    }

    companion object {
        private const val SMALLEST_SP = 11f

        /** Emoji and sums are offered too, and there is nothing to remove of those. */
        fun isWord(shown: String) = shown.any(Char::isLetter)
    }
}
