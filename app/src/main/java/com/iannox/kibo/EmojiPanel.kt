package com.iannox.kibo

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.KeySpec.Companion.STYLE_ACTION

/**
 * The emoji grid in place of the keys ([Panel.EMOJI]), and the search that borrows the letter keys
 * ([Panel.EMOJI_SEARCH]): while it runs, the keyboard routes keys and glides into [editQuery].
 */
internal class EmojiPanel(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)
    private var variantPopup: PopupWindow? = null

    private val query = StringBuilder()

    /** The query, for the panel that takes this one's place to [searchFor]. */
    val searched: String get() = query.toString()

    private var searchLabel: TextView? = null
    private var searchResults: LinearLayout? = null

    private fun switchTo(panel: Panel) {
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        host.switchTo(panel)
    }

    private fun commit(emoji: String) {
        if (host.perform(CommitText(emoji))) KiboPrefs.recordRecentEmoji(context, emoji)
    }

    private fun commitForm(grid: EmojiGridView, forms: List<String>, form: String) {
        commit(form)
        KiboPrefs.setEmojiTone(context, forms[0], form)
        grid.tones = KiboPrefs.getEmojiTones(context)
    }

    fun build(totalHeightPx: Int): View {
        // Recent emoji follow the tone picked for them, or the default one, like the rest of the grid.
        val recent = KiboPrefs.getRecentEmoji(context).map { EmojiData.formsOf(context, it) }.distinctBy { it[0] }
        val sections = listOf(EmojiData.Category(R.string.recent, "\uD83D\uDD58", recent)) + EmojiData.categories(context)
        val grid = createGrid(sections)
        val scroller = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(grid)
        }
        val tabs = SectionTabs(sections) { section ->
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            scroller.scrollTo(0, grid.sectionTop(section))
        }
        scroller.setOnScrollChangeListener { _, _, y, _, _ ->
            dismissVariants()
            tabs.highlight(grid.sectionAt(y + 1))
        }
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(scroller, LayoutParams(MATCH, 0, 1f))
            addView(createBar(tabs.view), fullWidth(dp(44)))
        }
    }

    private fun createGrid(sections: List<EmojiData.Category>) = EmojiGridView(context).apply {
        setContent(sections, palette.keyText, palette.keyBg, context.getString(R.string.recent_emoji_empty))
        tones = KiboPrefs.getEmojiTones(context)
        defaultTone = KiboPrefs.EMOJI_DEFAULT_TONE.get(context)
        onPick = { commit(it) }
        onPickForm = { forms, form -> commitForm(this, forms, form) }
        onLongPress = { forms, cell ->
            if (forms.size > 1) showVariants(this, forms, cell) else showName(this, cell, forms[0])
        }
        onLongPressEnd = { host.tooltip.hideSoon() }
    }

    /** One tab per section of the grid, the one on show filled in. */
    private inner class SectionTabs(sections: List<EmojiData.Category>, onPick: (Int) -> Unit) {
        private val color =
            if (KiboPrefs.isDynamicTheme(context)) palette.keyEnterBg else KiboPrefs.EMOJI_TAB_COLOR.get(context)
        private val tabs = sections.mapIndexed { i, section ->
            emojiView(section.icon, dp(16)).apply {
                contentDescription = context.getString(section.name)
                setOnClickListener {
                    onPick(i)
                    highlight(i)
                }
            }
        }
        val view = LinearLayout(context).apply { tabs.forEach { addView(it, stretched(MATCH)) } }

        init {
            highlight(0)
        }

        fun highlight(section: Int) {
            for ((i, tab) in tabs.withIndex()) {
                tab.background = if (i == section) context.roundedBox(color, 10) else null
            }
        }
    }

    /** Back to the letters, the search, the sections and backspace. */
    private fun createBar(tabs: View) = context.row {
        setPadding(dp(4), dp(3), dp(4), dp(3))
        val abcColor = KiboPrefs.EMOJI_ABC_COLOR.get(context)
        val abcInk = if (Color.luminance(abcColor) < 0.5f) Color.WHITE else Color.BLACK
        addView(context.textView("ABC", 13f, host.labelFont, abcInk) {
            setFittingTextSize(13f)
            contentDescription = context.getString(R.string.letters)
            gravity = Gravity.CENTER
            background = palette.buildKeyBackground(abcColor, lighten(abcColor), host.keyCornerRadiusPx, 0)
            setOnClickListener { switchTo(Panel.NONE) }
        }, LayoutParams(dp(56), MATCH).apply { marginEnd = dp(4) })
        addView(createIcon(R.drawable.ic_key_enter_search, R.string.search_emoji).apply {
            setOnClickListener { openSearch() }
        }, LayoutParams(dp(40), MATCH))
        addView(tabs, stretched(MATCH))
        addView(createBackspace(), LayoutParams(dp(56), MATCH).apply { marginStart = dp(4) })
    }

    private fun createIcon(icon: Int, description: Int) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(palette.keyText)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(description)
    }

    private fun createBackspace() = createIcon(R.drawable.ic_key_backspace, R.string.delete).apply {
        background = host.keyBackground(STYLE_ACTION)
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    host.pressBackspace()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    host.releaseBackspace()
                }
            }
            true
        }
        // For screen readers, whose taps are no touches.
        setOnClickListener {
            host.pressBackspace()
            host.releaseBackspace()
        }
    }

    /** Emoji bring their own colors, and fill a cell of a fixed size whatever the system's font size. */
    private fun emojiView(emoji: String, sizePx: Int) = TextView(context).apply {
        text = emoji
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx.toFloat())
        gravity = Gravity.CENTER
    }

    /** The forms of a held emoji, one per row with its name, above it; a tap writes one. */
    private fun showVariants(grid: EmojiGridView, forms: List<String>, cell: Rect) {
        dismissVariants()
        val rowHeight = cell.height().coerceAtMost(dp(44))
        val list = context.column {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = rowHeight / 2f + dp(4)
                setColor(palette.popupBg)
                setStroke(dp(1), palette.borderColor)
            }
            elevation = dp(4).toFloat()
            for (form in forms) {
                addView(createVariantRow(form, rowHeight).apply {
                    setOnClickListener {
                        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        commitForm(grid, forms, form)
                        dismissVariants()
                    }
                }, fullWidth(rowHeight))
            }
        }
        list.measure(
            View.MeasureSpec.makeMeasureSpec(host.view.width - dp(8), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val at = placeAbove(grid, cell, list.measuredWidth, list.measuredHeight)
        variantPopup = PopupWindow(list, list.measuredWidth, list.measuredHeight, false).apply {
            isTouchable = true
            isOutsideTouchable = true
            isClippingEnabled = false
            showAtLocation(host.view, Gravity.NO_GRAVITY, at.x, at.y)
        }
    }

    private fun createVariantRow(form: String, height: Int) = context.row {
        setPadding(0, 0, dp(12), 0)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                cornerRadius = height / 2f
                setColor(palette.keyBg)
            })
        }
        addView(emojiView(form, (height * 0.55f).toInt()), square(height))
        val name = EmojiData.nameOf(context, KiboPrefs.getActiveLanguage(context), form).orEmpty()
        addView(context.textView(name, 13f, color = palette.keyText) {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
    }

    /** Where a popup of this size goes in the window: over the middle of [cell], within the keyboard's sides. */
    private fun placeAbove(grid: View, cell: Rect, width: Int, height: Int): Point {
        val keyboard = IntArray(2).also(host.view::getLocationInWindow)
        val origin = IntArray(2).also(grid::getLocationInWindow)
        val minX = keyboard[0] + dp(4)
        val maxX = (keyboard[0] + host.view.width - width - dp(4)).coerceAtLeast(minX)
        return Point(
            (origin[0] + cell.centerX() - width / 2).coerceIn(minX, maxX),
            // Six rows are taller than the space above most cells: they cover the grid, not leave the keyboard.
            (origin[1] + cell.top - height).coerceAtLeast(keyboard[1])
        )
    }

    private fun showName(anchor: View, area: Rect, emoji: String) {
        val name = EmojiData.nameOf(context, KiboPrefs.getActiveLanguage(context), emoji) ?: return
        host.tooltip.show(anchor, name, area)
    }

    fun dismissVariants() {
        variantPopup?.dismiss()
        variantPopup = null
        host.tooltip.hide()
    }

    /** The pressed shade of a custom key color. */
    private fun lighten(color: Int): Int = Color.rgb(
        (Color.red(color) + 40).coerceAtMost(255),
        (Color.green(color) + 40).coerceAtMost(255),
        (Color.blue(color) + 40).coerceAtMost(255)
    )

    /** While searching, keys and glides edit the query instead of the app's text. */
    fun editQuery(action: Int, payload: Int): Boolean = when (EmojiQuery.edit(query, action, payload)) {
        EmojiQuery.Edit.CHANGED -> {
            updateSearch()
            true
        }
        EmojiQuery.Edit.DONE -> {
            host.switchTo(Panel.NONE)
            true
        }
        EmojiQuery.Edit.IGNORED -> false
    }

    private fun openSearch() {
        dismissVariants()
        searchFor("")
        switchTo(Panel.EMOJI_SEARCH)
    }

    /** Starts the query over with [text]. */
    fun searchFor(text: String) {
        query.setLength(0)
        query.append(text)
        // Parsed while the first letters are typed, not on the first keystroke.
        EmojiData.preload(context, KiboPrefs.getActiveLanguage(context))
        EmojiData.preload(context, "EN")
    }

    /** Takes the suggestion bar's place: back to the panel, the query, and what it finds. */
    fun buildSearchStrip(heightDp: Int): View {
        val label = context.textView("", 15f, host.keyFont, palette.keyText) {
            setFittingTextSize(15f)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            maxWidth = (resources.displayMetrics.widthPixels * 0.35f).toInt()
            setPadding(dp(12), 0, dp(12), 0)
            background = context.roundedBox(palette.keyBg, 16)
        }
        val results = context.row()
        searchLabel = label
        searchResults = results
        updateSearch()
        return context.row {
            setBackgroundColor(palette.background)
            setPadding(dp(4), dp(3), dp(6), dp(3))
            layoutParams = fullWidth(dp(heightDp))
            addView(createIcon(R.drawable.ic_tb_left, R.string.back_to_emoji).apply {
                setOnClickListener { switchTo(Panel.EMOJI) }
            }, LayoutParams(dp(36), MATCH))
            addView(label, wrapped(MATCH).apply { marginEnd = dp(6) })
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(results, wrapped(MATCH))
            }, stretched(MATCH))
        }
    }

    private fun updateSearch() {
        val query = searched
        searchLabel?.apply {
            text = query.ifEmpty { context.getString(R.string.search_emoji) }
            setTextColor(if (query.isEmpty()) palette.keyText and 0x80FFFFFF.toInt() else palette.keyText)
        }
        val results = searchResults ?: return
        results.removeAllViews()
        val found = if (query.isBlank()) KiboPrefs.getRecentEmoji(context)
        else EmojiData.search(context, KiboPrefs.getActiveLanguage(context), query)
        val toned = found.map { EmojiData.toned(context, it) }
        // Two recent emoji can come out as one in the tone they now take.
        for (emoji in if (query.isBlank()) toned.distinct() else toned) {
            results.addView(createResult(emoji), LayoutParams(dp(42), MATCH))
        }
        (results.parent as? HorizontalScrollView)?.scrollTo(0, 0)
    }

    private fun createResult(emoji: String) = emojiView(emoji, dp(22)).apply {
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            commit(emoji)
        }
        setOnLongClickListener {
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            showName(it, Rect(0, 0, it.width, it.height), emoji)
            true
        }
        setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) host.tooltip.hideSoon()
            false
        }
    }
}
