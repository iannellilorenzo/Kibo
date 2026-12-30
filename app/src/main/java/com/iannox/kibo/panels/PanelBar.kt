package com.iannox.kibo.panels

import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.readableOn
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView

/** The bar under a panel: back to the letters, the search if it has one, what goes in the [middle], a button to go [across] and backspace, where it [deletes]. */
internal fun PanelHost.panelBar(
    middle: View, searchName: Int = 0, openSearch: (() -> Unit)? = null, across: View? = null, deletes: Boolean = true
): View {
    val context = view.context
    fun dp(value: Int) = context.dp(value)
    return context.row {
        setPadding(dp(4), dp(3), dp(4), dp(3))
        // The user's color, unless it would be lost on this theme.
        val abcColor = EmojiSettings.EMOJI_ABC_COLOR.get(context)
            .takeIf { it != EmojiSettings.AS_THEME && contrast(it, opaque(palette.background)) >= 1.5f }
        addView(context.textView("ABC", 13f, labelFont, abcColor?.let(::readableOn) ?: palette.keyText) {
            setFittingTextSize(13f)
            contentDescription = context.getString(R.string.letters)
            gravity = Gravity.CENTER
            background = abcColor?.let { palette.buildKeyBackground(it, lighten(it), keyCornerRadiusPx, 0) } ?: keyBackground(STYLE_ACTION)
            palette.style.center(this)
            setOnClickListener { tapTo(Panel.NONE) }
        }, LayoutParams(dp(56), MATCH).apply { marginEnd = dp(4) })
        if (openSearch != null) {
            addView(context.panelIcon(R.drawable.ic_key_enter_search, searchName, palette.barText).apply {
                setOnClickListener { openSearch() }
            }, LayoutParams(dp(40), MATCH))
        }
        addView(middle, stretched(MATCH))
        if (across != null) addView(across, LayoutParams(dp(40), MATCH))
        if (deletes) addView(panelBackspace(), LayoutParams(dp(56), MATCH).apply { marginStart = dp(4) })
    }
}

/** From the emoji to the stickers or back, unless the user wants no such button. */
internal fun PanelHost.acrossButton(to: Panel, name: Int, icon: Int): View? {
    if (!EmojiSettings.EMOJI_STICKERS_SWITCH.get(view.context)) return null
    return view.context.panelIcon(icon, name, palette.barText).apply { setOnClickListener { tapTo(to) } }
}

private fun PanelHost.panelBackspace() =
    view.context.panelIcon(R.drawable.ic_key_backspace, R.string.delete, palette.keyText).apply {
        background = keyBackground(STYLE_ACTION)
        palette.style.center(this)
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    pressBackspace()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    releaseBackspace()
                }
            }
            true
        }
        // For screen readers, whose taps are no touches.
        setOnClickListener {
            pressBackspace()
            releaseBackspace()
        }
    }

/** The pressed shade of a custom key color. */
private fun lighten(color: Int): Int = Color.rgb(
    (Color.red(color) + 40).coerceAtMost(255),
    (Color.green(color) + 40).coerceAtMost(255),
    (Color.blue(color) + 40).coerceAtMost(255)
)

/** Behind the tab on show. */
internal val PanelHost.tabColor: Int
    get() = if (ThemePick.current(view.context).setsAccent) palette.keyEnterBg else EmojiSettings.EMOJI_TAB_COLOR.get(view.context)

/**
 * One tab per section of a panel, the one on show filled in. [ink] is for signs: emoji bring their own colors.
 * Tabs that [scroll] are wide enough to hit, the others share the width there is.
 */
internal class SectionTabs(
    host: PanelHost,
    private val tabs: List<TextView>,
    private val ink: Int? = null,
    private val scroll: Boolean = false,
    onPick: (Int) -> Unit
) {
    private val context = host.view.context
    private val color = host.tabColor
    private val row = context.row { tabs.forEach { addView(it, stretched(MATCH)) } }
    val view: View = if (!scroll) row else HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(context.dp(16))
        overScrollMode = View.OVER_SCROLL_NEVER
        isFillViewport = true
        for (tab in tabs) tab.minWidth = context.dp(MIN_WIDTH_DP)
        addView(row)
    }
    private var shown = -1

    init {
        for ((i, tab) in tabs.withIndex()) tab.setOnClickListener {
            onPick(i)
            highlight(i)
        }
        highlight(0)
    }

    fun highlight(section: Int) {
        if (section == shown) return
        shown = section
        for ((i, tab) in tabs.withIndex()) {
            tab.isSelected = i == section
            tab.background = if (i == section) context.roundedBox(color, 10) else null
            if (ink != null) tab.setTextColor(if (i == section) readableOn(color) else ink)
        }
        // In the middle, with those before and after it in reach.
        (view as? HorizontalScrollView)?.apply { smoothScrollTo((tabs[section].left + tabs[section].right - width) / 2, 0) }
    }

    private companion object {
        const val MIN_WIDTH_DP = 34
    }
}
