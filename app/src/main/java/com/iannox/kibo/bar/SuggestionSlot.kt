package com.iannox.kibo.bar

import android.annotation.SuppressLint
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.withAlpha

/**
 * One of the three words of the suggestion bar. A tap picks it, a long press asks whether to remove
 * it, and dragging it up removes it at once, as on Gboard. [onTouched] is told of the word under the
 * finger as it lands.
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
        ellipsize = TextUtils.TruncateAt.END
        setPadding(context.dp(8), context.dp(4), context.dp(8), context.dp(4))
        setFittingTextSize(sizeSp)
        showPlain()
        setOnClickListener { onPick(word) }
        setOnLongClickListener {
            val chosen = word
            if (!isRemovable(chosen)) return@setOnLongClickListener false
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            notice.askToRemove(chosen)
            true
        }
        setOnTouchListener { _, event -> drag(event) }
    }

    /** The top match, in the middle, is a little larger. */
    private val sizeSp get() = if (isPrimary) BarPieces.PRIMARY_SP else BarPieces.SECONDARY_SP

    private fun isRemovable(word: String) = word.any(Char::isLetter) && host.canRemoveWords

    fun fill(word: String, sizeSp: Float = this.sizeSp, weight: Float = 1f) {
        text = word
        setFittingTextSize(sizeSp)
        val params = layoutParams as LinearLayout.LayoutParams
        if (params.weight != weight) {
            params.weight = weight
            requestLayout()
        }
        isClickable = word.isNotEmpty()
        // An empty slot is a button without a name to a screen reader.
        importantForAccessibility = if (word.isEmpty()) View.IMPORTANT_FOR_ACCESSIBILITY_NO else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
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

    /** Lifting it a bar's height above where it was touched removes it. */
    private fun drag(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            downY = event.rawY
            endDrag()
            onTouched(word)
            false
        }
        MotionEvent.ACTION_MOVE -> {
            val lift = (downY - event.rawY).coerceAtLeast(0f)
            if (!dragging && lift > slop * 2 && isRemovable(word)) startDrag()
            if (dragging) showLifted(lift)
            dragging
        }
        MotionEvent.ACTION_UP -> {
            val wasDragging = dragging
            val remove = armed
            endDrag()
            if (remove) {
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                notice.remove(draggedWord)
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
        cancelLongPress()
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
        // red fill growing under it is what tells how close the release is.
        translationY = -progress * height * 0.2f
        dragBackground.setColor(withAlpha(pieces.removalColor, if (armed) 0.24f else 0.14f * progress))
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

    private fun showArmed(on: Boolean) {
        setTextColor(if (on) pieces.removalColor else restingColor)
        paintFlags = if (on) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
    }
}
