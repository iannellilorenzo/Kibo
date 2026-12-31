package com.iannox.kibo.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import com.iannox.kibo.R
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.withAlpha
import kotlin.math.roundToInt

/**
 * Holds the keyboard along the bottom of the screen or, while it floats, as a card anywhere on it.
 * The frame then covers the whole screen, and [cardBounds] is all of it that takes touches.
 */
@SuppressLint("ViewConstructor")
internal class KeyboardFrame(
    context: Context,
    private val keyboard: KeyboardView,
    private val dock: () -> Unit,
    /** Shows the keyboard as the settings now have it. */
    private val reload: () -> Unit
) : FrameLayout(context) {
    private var resizer: KeyboardResizer? = null

    /** The left and bottom of the floating card, which stay where they are while it is resized. */
    private var corner: PointF? = null
    private val grip = View(context)
    private val dockButton = ImageView(context).apply {
        setImageResource(R.drawable.ic_one_handed_exit)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(R.string.full_width_keyboard)
        setOnClickListener {
            keyboard.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            stopResizing()
            dock()
        }
    }
    private val handle = FrameLayout(context).apply {
        contentDescription = context.getString(R.string.move_keyboard)
        addView(grip, LayoutParams(dp(56), dp(5), Gravity.CENTER))
        addView(dockButton, LayoutParams(dp(48), MATCH, Gravity.END))
        setOnTouchListener(Drag())
    }
    /** The keyboard and, over it, what resizes it. */
    private val stack = FrameLayout(context).apply { addView(keyboard, LayoutParams(MATCH, WRAP)) }
    private val card = context.column {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                // Along the bottom of the screen the lower corners are left out of it.
                if (isFloating) outline.setRoundRect(0, 0, view.width, view.height, dp(RADIUS_DP).toFloat())
                else outline.setRoundRect(0, 0, view.width, view.height + dp(PLATE_RADIUS_DP), dp(PLATE_RADIUS_DP).toFloat())
        }
        addView(stack, fullWidth())
        addView(handle, fullWidth(dp(HANDLE_DP)))
    }

    val isFloating get() = keyboard.floatingWidthPx > 0

    init {
        addView(card, LayoutParams(MATCH, WRAP, Gravity.TOP))
        reloadPreferences()
    }

    /** Until the user is [onDone], or [stopResizing]. */
    fun startResizing(onDone: () -> Unit = {}) {
        if (resizer != null) return
        keyboard.resetTransientModes()
        keyboard.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (isFloating) corner = cardCorner()
        resizer = KeyboardResizer(keyboard, reload) {
            stopResizing()
            onDone()
        }.also { stack.addView(it, LayoutParams(MATCH, MATCH)) }
    }

    fun stopResizing() {
        stack.removeView(resizer ?: return)
        resizer = null
        keyboard.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
        if (corner == null) return
        corner = null
        keepPlace()
    }

    private fun cardCorner() = PointF(card.translationX, card.translationY + card.height)

    /** Follows the keyboard, which has just read its own. */
    fun reloadPreferences() {
        handle.isVisible = isFloating
        val palette = keyboard.palette
        val isGlass = palette.look.style == UiStyle.GLASS
        card.clipToOutline = isFloating || isGlass
        card.invalidateOutline()
        card.elevation = if (isFloating) dp(8).toFloat() else 0f
        fun line(radiusDp: Int, color: Int) = context.roundedBox(Color.TRANSPARENT, radiusDp).apply { setStroke(dp(1), color) }
        card.foreground = when {
            // A black card on a black app would have no edge.
            isFloating -> line(RADIUS_DP, palette.borderColor)
            // Along the top alone: the other sides are out of the card.
            isGlass -> InsetDrawable(line(PLATE_RADIUS_DP, withAlpha(Color.WHITE, 0.3f)), -dp(1), 0, -dp(1), -dp(PLATE_RADIUS_DP))
            else -> null
        }
        handle.setBackgroundColor(palette.background)
        grip.background = context.roundedBox(withAlpha(palette.barText, 0x66), 3)
        dockButton.imageTintList = ColorStateList.valueOf(palette.barText)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = keyboard.floatingWidthPx
        card.layoutParams.width = if (width > 0) width else MATCH
        val wholeScreen = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightMeasureSpec), MeasureSpec.EXACTLY)
        super.onMeasure(widthMeasureSpec, if (width > 0) wholeScreen else heightMeasureSpec)
    }

    // A keyboard is laid out as it opens or changes size, not at every frame.
    @SuppressLint("DrawAllocation")
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Android keeps its back gesture off a keyboard along the bottom by itself, but not off this one.
        card.systemGestureExclusionRects = if (isFloating) listOf(Rect(0, 0, card.width, card.height)) else emptyList()
        if (!isFloating) return moveTo(0f, 0f)
        val room = room()
        corner?.let { return moveWithin(room, it.x, it.y - card.height) }
        moveTo(
            room.left + room.width() * KeyboardSettings.FLOATING_X.get(context) / PLACES,
            room.top + room.height() * KeyboardSettings.FLOATING_Y.get(context) / PLACES
        )
    }

    private fun moveWithin(room: Rect, x: Float, y: Float) =
        moveTo(x.coerceIn(room.left.toFloat(), room.right.toFloat()), y.coerceIn(room.top.toFloat(), room.bottom.toFloat()))

    private fun moveTo(x: Float, y: Float) {
        // Between two pixels the app would show through where the parts of the card meet.
        card.translationX = x.roundToInt().toFloat()
        card.translationY = y.roundToInt().toFloat()
    }

    /** Where the card's top left corner may be, for all of it to stay clear of the system's bars. */
    private fun room(): Rect {
        val bars = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        val insets = rootWindowInsets?.getInsetsIgnoringVisibility(bars)
        val left = insets?.left ?: 0
        return Rect(
            left,
            0,
            (width - (insets?.right ?: 0) - card.width).coerceAtLeast(left),
            (height - (insets?.bottom ?: 0) - card.height).coerceAtLeast(0)
        )
    }

    /** The floating card in the window. */
    fun cardBounds(): Rect {
        val at = IntArray(2).also(card::getLocationInWindow)
        return Rect(at[0], at[1], at[0] + card.width, at[1] + card.height)
    }

    private inner class Drag : OnTouchListener {
        // From the finger to the card's corner, on the screen: the handle moves under the finger.
        private var toCardX = 0f
        private var toCardY = 0f

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    toCardX = card.translationX - event.rawX
                    toCardY = card.translationY - event.rawY
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                MotionEvent.ACTION_MOVE -> moveWithin(room(), event.rawX + toCardX, event.rawY + toCardY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (corner != null) corner = cardCorner()
                    keepPlace()
                }
            }
            return true
        }
    }

    /** As a share of the room there is, which holds when the screen turns. */
    private fun keepPlace() {
        val room = room()
        if (room.width() > 0) {
            KeyboardSettings.FLOATING_X.set(context, ((card.translationX - room.left) * PLACES / room.width()).roundToInt())
        }
        if (room.height() > 0) {
            KeyboardSettings.FLOATING_Y.set(context, ((card.translationY - room.top) * PLACES / room.height()).roundToInt())
        }
        // Android asks again where touches are taken.
        requestLayout()
    }

    companion object {
        /** The private options of the field that asks for the grips as it opens the keyboard. */
        const val RESIZE_OPTION = "com.iannox.kibo.resize"

        private const val PLACES = 1000f
        private const val HANDLE_DP = 26
        private const val RADIUS_DP = 18
        private const val PLATE_RADIUS_DP = 26
    }
}
