package com.iannox.kibo.keyboard

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.ui.dp

/** One-handed mode: the keys on one side, with what is above them if the user wants, and buttons to change side or leave it on the other. */
internal class OneHandedFrame(private val host: PanelHost, private val rebuild: () -> Unit) {
    private val context = host.view.context
    var onRight = true
        private set
    private var widthPct = 82

    /** What is above the keys goes in the column too, and so do the panels. */
    var takesAll = false
        private set

    var enabled = false
        private set

    /** The buttons beside the keys, whose touches are not the keys'. */
    var controls: View? = null
        private set

    fun reloadPreferences() {
        enabled = KeyboardSettings.ONE_HANDED.get(context)
        onRight = KeyboardSettings.ONE_HANDED_RIGHT.get(context)
        takesAll = KeyboardSettings.ONE_HANDED_WHOLE.get(context)
        widthPct = KeyboardSettings.ONE_HANDED_WIDTH_PCT.get(context)
    }

    /** How much of [width] is left to the column. */
    fun columnOf(width: Float) = width * widthPct / 100

    fun toggle() = enable(!enabled)

    private fun enable(on: Boolean) {
        enabled = on
        KeyboardSettings.ONE_HANDED.set(context, enabled)
        rebuild()
    }

    fun detach() {
        controls = null
    }

    /** Adds the frame to [parent] and returns the column the keys go in. */
    fun addTo(parent: LinearLayout): LinearLayout {
        val keysColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, widthPct.toFloat())
        }
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, (100 - widthPct).toFloat())
            addView(button(if (onRight) R.drawable.ic_tb_left else R.drawable.ic_tb_right, R.string.one_handed_switch_side) {
                onRight = !onRight
                KeyboardSettings.ONE_HANDED_RIGHT.set(context, onRight)
                rebuild()
            })
            addView(button(R.drawable.ic_one_handed_exit, R.string.full_width_keyboard) { enable(false) })
        }
        controls = buttons
        parent.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addView(if (onRight) buttons else keysColumn)
            addView(if (onRight) keysColumn else buttons)
        })
        return keysColumn
    }

    private fun button(icon: Int, description: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(host.palette.keyText)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(description)
        background = host.keyBackground(KeySpec.STYLE_ACTION)
        layoutParams = LayoutParams(dp(40), dp(40)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
    }
}
