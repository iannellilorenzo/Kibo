package com.iannox.kibo.keyboard

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped
import kotlin.math.roundToInt

/**
 * Over the [keyboard], with a grip on each edge that can be dragged: the keys' height, the space under
 * them and, floating or in one hand, their width. They are the sizes of the settings, which [apply] shows.
 */
@SuppressLint("ViewConstructor")
internal class KeyboardResizer(
    private val keyboard: KeyboardView,
    private val apply: () -> Unit,
    onDone: () -> Unit
) : FrameLayout(keyboard.context) {
    private val palette = keyboard.palette
    private fun dp(value: Int) = context.dp(value)

    private val floating = keyboard.floatingWidthPx > 0
    private val oneHandedOnRight = KeyboardSettings.ONE_HANDED_RIGHT.get(context)
    private val width = when {
        floating -> KeyboardSettings.FLOATING_WIDTH_PCT
        keyboard.isOneHanded -> KeyboardSettings.ONE_HANDED_WIDTH_PCT
        else -> null
    }
    private val sizes = listOfNotNull(KeyboardSettings.KEY_HEIGHT_DP, KeyboardSettings.KEYBOARD_BOTTOM_PAD_DP.takeUnless { floating }, width)

    /** Beside the keys, null where they are as wide as the screen. */
    private val side = width?.let { grip(R.string.resize_width, upright = true) { dragWidth(it) } }

    /** Under the keys, null for a floating keyboard: it has nothing there to keep clear of. */
    private val under = if (floating) null else grip(R.string.bottom_padding) { dragBottom() }

    private val buttons = context.row {
        addView(button(R.string.reset, palette.keyBg, palette.keyText) {
            for (size in sizes) size.set(context, size.default)
            apply()
        }, wrapped(dp(BUTTON_DP)))
        addView(button(R.string.done, palette.keyEnterBg, palette.keyEnterText, onDone), wrapped(dp(BUTTON_DP)).apply { marginStart = dp(8) })
    }

    init {
        // Also keeps the touches off the keys.
        isClickable = true
        setBackgroundColor(withAlpha(palette.background, 0.8f))
        side?.let { addView(it, LayoutParams(dp(GRIP_DP), MATCH).apply { setMargins(0, dp(GRIP_DP), 0, dp(GRIP_DP)) }) }
        addView(grip(R.string.resize_height) { dragHeight() }, LayoutParams(MATCH, dp(GRIP_DP), Gravity.TOP))
        under?.let { addView(it, LayoutParams(MATCH, dp(GRIP_DP), Gravity.BOTTOM)) }
        addView(buttons, LayoutParams(WRAP, WRAP, Gravity.CENTER))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // At the end of the keys: lower down the system takes the finger for its own gestures.
        under?.translationY = -keyboard.paddingBottom.toFloat()
        val side = side ?: return
        val whole = right - left
        val keys = whole * KeyboardSettings.ONE_HANDED_WIDTH_PCT.get(context) / 100
        val edge = when {
            floating -> whole
            oneHandedOnRight -> whole - keys
            else -> keys
        }
        // In the middle of the keys, off the grip.
        buttons.translationX = when {
            floating -> -side.width / 4f
            oneHandedOnRight -> edge / 2f
            else -> (edge - whole) / 2f
        }
        side.translationX = (edge - side.width / 2f).coerceIn(0f, (whole - side.width).toFloat())
    }

    /** What a drag from here on does, by how far the finger is from where it landed. */
    private fun dragHeight(): (Float, Float) -> Unit {
        val from = KeyboardSettings.KEY_HEIGHT_DP.get(context)
        val keysPx = keyboard.keysHeightPx.coerceAtLeast(1)
        return { _, dy -> set(KeyboardSettings.KEY_HEIGHT_DP, from * (keysPx - dy) / keysPx) }
    }

    private fun dragBottom(): (Float, Float) -> Unit {
        val from = KeyboardSettings.KEYBOARD_BOTTOM_PAD_DP.get(context)
        return { _, dy -> set(KeyboardSettings.KEYBOARD_BOTTOM_PAD_DP, from - dy / resources.displayMetrics.density) }
    }

    private fun dragWidth(setting: IntSetting): (Float, Float) -> Unit {
        val from = setting.get(context)
        val pxPerPoint = (if (floating) keyboard.floatingWidthPx / from.toFloat() else keyboard.width / 100f).coerceAtLeast(1f)
        val outward = if (floating || !oneHandedOnRight) 1 else -1
        return { dx, _ -> set(setting, from + outward * dx / pxPerPoint) }
    }

    private fun set(setting: IntSetting, value: Float) {
        val size = value.roundToInt().coerceIn(setting.min, setting.max)
        if (size == setting.get(context)) return
        setting.set(context, size)
        apply()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun grip(name: Int, upright: Boolean = false, startDrag: () -> (Float, Float) -> Unit) = FrameLayout(context).apply {
        contentDescription = context.getString(name)
        addView(View(context).apply { background = context.roundedBox(palette.keyEnterBg, 3) },
            LayoutParams(dp(if (upright) 6 else 72), dp(if (upright) 72 else 6), Gravity.CENTER))
        var drag: (Float, Float) -> Unit = { _, _ -> }
        var downX = 0f
        var downY = 0f
        // On the screen: the grip moves under the finger.
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    drag = startDrag()
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                MotionEvent.ACTION_MOVE -> drag(event.rawX - downX, event.rawY - downY)
            }
            true
        }
    }

    private fun button(name: Int, color: Int, ink: Int, onClick: () -> Unit): TextView =
        context.textView(context.getString(name), 15f, color = ink) {
            setFittingTextSize(15f)
            gravity = Gravity.CENTER
            minWidth = dp(76)
            setPadding(dp(14), 0, dp(14), 0)
            background = context.roundedBox(color, BUTTON_DP / 2)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }

    private companion object {
        const val GRIP_DP = 40
        const val BUTTON_DP = 48
    }
}
