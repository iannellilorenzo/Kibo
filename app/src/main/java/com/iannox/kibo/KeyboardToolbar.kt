package com.iannox.kibo

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView

/** The buttons of the user's tools, in a strip that scrolls or in rows that show them all. */
internal class KeyboardToolbar(
    private val host: PanelHost,
    private val isActive: (ToolAction) -> Boolean,
    private val onTap: (ToolAction) -> Unit
) {
    private val context = host.view.context
    private val handler = Handler(Looper.getMainLooper())

    var tools: List<ToolbarTool> = emptyList()
        private set
    private var repeatMs = 0L

    /** Whether the selection tool shows as switched on. */
    var selecting = false
        set(value) {
            field = value
            selectButton?.let { paint(it, value) }
        }
    private var selectButton: View? = null

    private var repeatingTool: EditorTool? = null
    private val repeater = object : Runnable {
        override fun run() {
            val tool = repeatingTool ?: return
            perform(tool)
            handler.postDelayed(this, repeatMs)
        }
    }

    fun reloadPreferences() {
        tools = ToolbarConfig.visibleTools(context)
        repeatMs = KiboPrefs.BACKSPACE_CHAR_SPEED_MS.get(context).toLong().coerceAtLeast(35L)
    }

    private var strip: HorizontalScrollView? = null

    /** Kept over a rebuild, or the button just tapped could jump out of view. */
    private var scrolledTo = 0

    /** The buttons on show are about to go. */
    fun detach() {
        selectButton = null
        strip?.let { if (it.isLaidOut) scrolledTo = it.scrollX }
        strip = null
    }

    fun scrollToStart() {
        scrolledTo = 0
        strip?.scrollX = 0
    }

    fun buildStrip(heightPx: Int, contentWidthDp: Float): View {
        val buttons = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        }
        val width = context.dp(if (contentWidthDp < 360f) 38 else 42)
        for (tool in tools) buttons.addView(button(tool, LayoutParams(width, buttonHeight(heightPx))))

        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, heightPx).apply { bottomMargin = dp(2) }
            addView(buttons)
            addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    v.removeOnLayoutChangeListener(this)
                    v.scrollX = scrolledTo
                }
            })
            strip = this
        }
    }

    fun buildRows(rowHeightPx: Int, rowCount: Int): View {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(2) }
        }
        for (r in 0 until rowCount) {
            val rowTools = tools.subList(r * tools.size / rowCount, (r + 1) * tools.size / rowCount)
            if (rowTools.isEmpty()) continue
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, rowHeightPx)
            }
            for (tool in rowTools) row.addView(button(tool, LayoutParams(0, buttonHeight(rowHeightPx), 1f)))
            container.addView(row)
        }
        return container
    }

    private fun buttonHeight(rowHeightPx: Int) = (rowHeightPx - context.dp(4)).coerceAtLeast(context.dp(26))

    // Bare icons with a round highlight, as on Gboard: key-like tiles made the toolbar read as a
    // second row of keys.
    fun buttonBackground(active: Boolean): Drawable = StateListDrawable().apply {
        val palette = host.palette
        fun pill(color: Int) = GradientDrawable().apply {
            cornerRadius = context.dp(100).toFloat()
            setColor(color)
        }
        addState(intArrayOf(android.R.attr.state_pressed), pill(if (active) palette.keyEnterPressed else palette.keyActionPressed))
        if (active) addState(intArrayOf(), pill(palette.keyEnterBg))
    }

    private fun paint(button: View, active: Boolean) {
        val color = if (active) host.palette.keyEnterText else host.palette.keyText
        when (button) {
            is ImageButton -> button.imageTintList = ColorStateList.valueOf(color)
            is TextView -> button.setTextColor(color)
        }
        button.background = buttonBackground(active)
        button.isSelected = active
    }

    private fun button(tool: ToolbarTool, params: LayoutParams): View {
        val action = tool.action
        val button = if (tool.textLabel != null) {
            TextView(context).apply {
                text = tool.textLabel
                gravity = Gravity.CENTER
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                isClickable = true
                isFocusable = true
            }
        } else {
            ImageButton(context).apply {
                setImageResource(tool.iconRes)
                scaleType = ImageView.ScaleType.CENTER
                minimumWidth = 0
                minimumHeight = 0
            }
        }
        val name = context.getString(tool.title)
        button.contentDescription = name
        button.layoutParams = params.apply { setMargins(context.dp(2), 0, context.dp(2), 0) }
        if (action == EditorTool.TOGGLE_SELECT) {
            selectButton = button
            paint(button, selecting)
        } else {
            paint(button, isActive(action))
        }

        // On a tool that repeats this only serves screen readers, whose taps are no touches.
        button.setOnClickListener { onTap(action) }
        if (action is EditorTool && action.repeats) {
            button.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        perform(action)
                        startRepeat(action)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        stopRepeat()
                    }
                }
                true
            }
        } else {
            button.setOnLongClickListener {
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                host.tooltip.show(it, name)
                true
            }
            button.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) host.tooltip.hideSoon()
                false
            }
        }
        return button
    }

    private fun perform(tool: EditorTool) {
        if (host.perform(tool)) host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun startRepeat(tool: EditorTool) {
        repeatingTool = tool
        handler.removeCallbacks(repeater)
        handler.postDelayed(repeater, 380L)
    }

    fun stopRepeat() {
        repeatingTool = null
        handler.removeCallbacks(repeater)
    }
}
