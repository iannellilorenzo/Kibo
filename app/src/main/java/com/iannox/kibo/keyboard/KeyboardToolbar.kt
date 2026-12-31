package com.iannox.kibo.keyboard

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.cancelTap
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.onHeld
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.wrapped
import com.iannox.kibo.writing.EditHistory
import kotlin.math.abs

/** The buttons of the user's tools, in a strip that scrolls or in rows that show them all. */
internal class KeyboardToolbar(
    private val host: PanelHost,
    private val isActive: (ToolAction) -> Boolean,
    private val run: (tool: ToolAction, haptic: Int) -> Unit
) {
    private val context = host.view.context
    private val handler = Handler(Looper.getMainLooper())

    var tools: List<ToolbarTool> = emptyList()
        private set
    private var heldTools: Map<String, ToolbarTool> = emptyMap()
    private var holdMs = 0L
    private var repeatMs = 0L

    /** Whether the selection tool shows as switched on. */
    var selecting = false
        set(value) {
            field = value
            for ((action, face) in changing) if (action == EditorTool.TOGGLE_SELECT) paint(face, value)
        }

    /** The buttons on show that look different as the text changes. */
    private val changing = ArrayList<Pair<ToolAction, View>>()

    private var repeatingTool: EditorTool? = null
    private var repeatingButton: View? = null
    private var repeated = false
    private val repeater = object : Runnable {
        override fun run() {
            val tool = repeatingTool ?: return
            repeated = true
            // The finger stays on the tool from now on, instead of scrolling what it is in.
            repeatingButton?.parent?.requestDisallowInterceptTouchEvent(true)
            perform(tool)
            handler.postDelayed(this, repeatMs)
        }
    }

    /** What there is to undo and to redo, null where it is not told. */
    var undoSteps: () -> EditHistory.Steps? = { null }

    /** Whether undoing gives back what the app took away, with no step of the user's to undo. */
    var canPutBackEmptied: () -> Boolean = { false }
    private var slidesUndo = false
    private val slide = UndoSlide(
        stepPx = context.dp(16).toFloat(), slopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat(), edgePx = context.dp(20).toFloat()
    )
    private val slideOn = object : Runnable {
        override fun run() {
            val step = slide.stepAtEdge(context.resources.displayMetrics.widthPixels)
            if (step != 0) moveBack(step)
            if (slide.isActive) handler.postDelayed(this, EDGE_STEP_MS)
        }
    }

    fun reloadPreferences() {
        slidesUndo = KeyboardSettings.TOOLBAR_UNDO_SLIDE.get(context)
        tools = ToolbarConfig.visibleTools(context)
        heldTools = ToolbarConfig.heldTools(context)
        holdMs = KeyboardSettings.BAR_HOLD_MS.get(context).toLong()
        repeatMs = FeedbackSettings.BACKSPACE_CHAR_SPEED_MS.get(context).toLong().coerceAtLeast(35L)
    }

    private var strip: HorizontalScrollView? = null

    /** Kept over a rebuild, or the button just tapped could jump out of view. */
    private var scrolledTo = 0

    /** The buttons on show are about to go. */
    fun detach() {
        endSlide()
        changing.clear()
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
            layoutParams = wrapped(MATCH)
        }
        val hasTray = host.palette.look.style != UiStyle.MATERIAL
        val width = context.dp(slotDp(if (hasTray) contentWidthDp - 2 * TRAY_SIDE_DP else contentWidthDp).toInt() - 2 * BUTTON_MARGIN_DP)
        for (tool in tools) buttons.addView(button(tool, LayoutParams(width, buttonHeight(heightPx))))

        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = fullWidth(heightPx).apply { bottomMargin = dp(BOTTOM_MARGIN_DP) }
            layInTray()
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

    /** A little less than usual where that is enough to have all the tools in sight, the last one whole. */
    private fun slotDp(contentWidthDp: Float): Float {
        val usual = if (contentWidthDp < 360f) 42f else 46f
        val even = (contentWidthDp - 8f) / tools.size.coerceAtLeast(1)
        return if (even in MIN_SLOT_DP..usual) even else usual
    }

    fun buildRows(rowHeightPx: Int, rowCount: Int): View {
        val container = context.column {
            layoutParams = fullWidth().apply { bottomMargin = dp(BOTTOM_MARGIN_DP) }
            layInTray()
        }
        for (r in 0 until rowCount) {
            val rowTools = tools.subList(r * tools.size / rowCount, (r + 1) * tools.size / rowCount)
            if (rowTools.isEmpty()) continue
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = fullWidth(rowHeightPx)
            }
            for (tool in rowTools) row.addView(button(tool, stretched(buttonHeight(rowHeightPx))))
            container.addView(row)
        }
        return container
    }

    private fun View.layInTray() {
        val tray = host.palette.tray(host.keyCornerRadiusPx) ?: return
        background = InsetDrawable(tray, dp(TRAY_OUT_DP), dp(1), dp(TRAY_OUT_DP), dp(1))
        // After the background, which sets its own.
        setPadding(dp(TRAY_SIDE_DP), 0, dp(TRAY_SIDE_DP), 0)
    }

    private fun buttonHeight(rowHeightPx: Int) = (rowHeightPx - context.dp(4)).coerceAtLeast(context.dp(26))

    // Bare icons with a round highlight, as on Gboard: key-like tiles made the toolbar read as a
    // second row of keys.
    fun buttonBackground(active: Boolean): Drawable = StateListDrawable().apply {
        val palette = host.palette
        fun pill(color: Int) = context.roundedBox(color, 100)
        addState(intArrayOf(android.R.attr.state_pressed), pill(if (active) palette.keyEnterPressed else palette.keyActionPressed))
        if (active) addState(intArrayOf(), pill(palette.keyEnterBg))
    }

    private fun paint(button: View, active: Boolean) {
        val color = if (active) host.palette.keyEnterText else host.palette.barText
        when (button) {
            is ImageButton -> button.imageTintList = ColorStateList.valueOf(color)
            is TextView -> button.setTextColor(color)
        }
        button.background = buttonBackground(active)
        button.isSelected = active
    }

    /**
     * Undo and redo are dimmed with nothing to go back or forward to. Only dimmed: the app may have
     * steps of its own, which they ask it for.
     */
    fun refreshUndo() {
        if (changing.isEmpty()) return
        val steps = undoSteps()
        for ((action, face) in changing) face.alpha = when {
            steps == null -> 1f
            action == EditorTool.UNDO && steps.done.isEmpty() && !canPutBackEmptied() -> DIMMED
            action == EditorTool.REDO && steps.undone.isEmpty() -> DIMMED
            else -> 1f
        }
    }

    private fun button(tool: ToolbarTool, params: LayoutParams): View {
        val button = face(tool)
        button.layoutParams = params.apply { setMargins(context.dp(BUTTON_MARGIN_DP), 0, context.dp(BUTTON_MARGIN_DP), 0) }
        bind(button, tool)
        return button
    }

    /** The icon of [tool], or its short label, lit up while it is on. */
    fun face(tool: ToolbarTool): View {
        val action = tool.action
        val face = if (tool.textLabel != null) labelButton(tool.textLabel) else iconButton(tool.iconRes)
        paint(face, if (action == EditorTool.TOGGLE_SELECT) selecting else isActive(action))
        if (action == EditorTool.TOGGLE_SELECT || action == EditorTool.UNDO || action == EditorTool.REDO) {
            changing += action to face
            refreshUndo()
        }
        return face
    }

    /** Has [button] do what [tool] does, tapped or held. */
    fun bind(button: View, tool: ToolbarTool) {
        val action = tool.action
        button.contentDescription = context.getString(tool.title)
        // On a tool that repeats this only serves screen readers, whose taps are no touches.
        button.setOnClickListener { run(action, HapticFeedbackConstants.KEYBOARD_TAP) }
        val held = heldTools[tool.id]
        if (held == null && action is EditorTool && action.repeats) repeatWhileHeld(button, action) else actWhenHeld(button, held, slides = action == EditorTool.UNDO)
    }

    private fun labelButton(label: String) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        isAllCaps = false
        setFittingTextSize(13f)
        typeface = host.labelFont
        isClickable = true
        isFocusable = true
    }

    private fun iconButton(icon: Int) = ImageButton(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        minimumWidth = 0
        minimumHeight = 0
    }

    private fun repeatWhileHeld(button: View, tool: EditorTool) = button.setOnTouchListener { v, ev ->
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.isPressed = true
                startRepeat(tool, v)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                stopRepeat()
                // Not at the first touch: it may be the start of a scroll.
                if (ev.actionMasked == MotionEvent.ACTION_UP && !repeated) perform(tool)
            }
        }
        true
    }

    /** Runs [tool], or shows the name of the [button] without one. */
    private fun actWhenHeld(button: View, tool: ToolbarTool?, slides: Boolean) {
        val follow = { ev: MotionEvent ->
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) host.tooltip.hideSoon()
            slides && slideUndo(button, ev)
        }
        button.onHeld(holdMs, follow) {
            // Its name takes nothing away: the finger can still slide.
            if (tool != null) endSlide()
            // Its name tells what was done; one of the keyboard's own tools shows it, and may take the button away.
            if (tool?.action !is KeyboardTool) host.tooltip.show(button, tool?.let { context.getString(it.title) } ?: button.contentDescription.toString())
            if (tool == null) host.haptic(HapticFeedbackConstants.LONG_PRESS) else run(tool.action, HapticFeedbackConstants.LONG_PRESS)
            true
        }
    }

    /** Whether the finger on the undo [button] slides, and does not tap it. */
    private fun slideUndo(button: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endSlide()
                if (!slidesUndo || undoSteps()?.run { done.isEmpty() && undone.isEmpty() } != false) return false
                slide.start(event.rawX, event.rawY)
                // What it is in would scroll before the button could tell.
                button.parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val began = !slide.isActive
                if (!slide.follows(event.rawX, event.rawY)) return false
                if (began) {
                    button.cancelTap()
                    host.tooltip.hideSoon()
                    handler.postDelayed(slideOn, EDGE_STEP_MS)
                }
                moveBack(slide.takeSteps())
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return slide.isActive.also { endSlide() }
        }
        return slide.isActive
    }

    /** Undoes as many [steps], or redoes them if negative. */
    private fun moveBack(steps: Int) = repeat(abs(steps)) {
        val now = undoSteps() ?: return
        val towards = if (steps > 0) now.done.getOrNull(now.done.size - 2) else now.undone.lastOrNull() ?: return
        if (host.perform(MoveTowards(towards))) host.haptic(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun endSlide() {
        slide.end()
        handler.removeCallbacks(slideOn)
    }

    private fun perform(tool: EditorTool) {
        if (host.perform(tool)) host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun startRepeat(tool: EditorTool, button: View) {
        repeatingTool = tool
        repeatingButton = button
        repeated = false
        handler.removeCallbacks(repeater)
        handler.postDelayed(repeater, holdMs)
    }

    fun stopRepeat() {
        repeatingTool = null
        repeatingButton = null
        handler.removeCallbacks(repeater)
    }

    companion object {
        const val BOTTOM_MARGIN_DP = 2
        private const val BUTTON_MARGIN_DP = 2
        private const val TRAY_OUT_DP = 4
        private const val TRAY_SIDE_DP = 8
        private const val MIN_SLOT_DP = 38f
        private const val DIMMED = 0.35f
        private const val EDGE_STEP_MS = 140L
    }
}
