package com.iannox.kibo

import android.content.res.ColorStateList
import android.graphics.Color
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
import android.widget.LinearLayout.HORIZONTAL
import android.widget.LinearLayout.LayoutParams
import android.widget.LinearLayout.VERTICAL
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
    private val keyboardLoc = IntArray(2)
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
        val recent = KiboPrefs.getRecentEmoji(context)
        // Recent emoji follow the tone picked for them, or the default one, like the rest of the grid.
        val recentForms = recent.map { EmojiData.formsOf(context, it) }.distinctBy { it[0] }
        val sections = listOf(EmojiData.Category(R.string.recent, "\uD83D\uDD58", recentForms)) +
            EmojiData.categories(context)
        val panel = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, totalHeightPx)
        }
        val grid = EmojiGridView(context).apply {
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
        val scroller = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            addView(grid)
        }

        val tabs = ArrayList<TextView>(sections.size)
        val tabColor = if (KiboPrefs.THEME_MODE.get(context) == KiboPrefs.THEME_DYNAMIC) {
            palette.keyEnterBg
        } else {
            KiboPrefs.EMOJI_TAB_COLOR.get(context)
        }
        fun highlightTab(index: Int) {
            for ((i, tab) in tabs.withIndex()) {
                tab.background = if (i == index) {
                    GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(tabColor)
                    }
                } else {
                    null
                }
            }
        }
        scroller.setOnScrollChangeListener { _, _, y, _, _ ->
            dismissVariants()
            highlightTab(grid.sectionAt(y + 1))
        }

        val barHeight = dp(44)
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, barHeight)
            setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        val abcColor = KiboPrefs.EMOJI_ABC_COLOR.get(context)
        bar.addView(TextView(context).apply {
            text = "ABC"
            contentDescription = context.getString(R.string.letters)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = host.labelFont
            setTextColor(if (Color.luminance(abcColor) < 0.5f) Color.WHITE else Color.BLACK)
            background = palette.buildKeyBackground(abcColor, lighten(abcColor), host.keyCornerRadiusPx, 0)
            layoutParams = LayoutParams(dp(56), LayoutParams.MATCH_PARENT).apply { marginEnd = dp(4) }
            setOnClickListener { switchTo(Panel.NONE) }
        })
        bar.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_key_enter_search)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.search_emoji)
            layoutParams = LayoutParams(dp(40), LayoutParams.MATCH_PARENT)
            setOnClickListener { openSearch() }
        })
        val tabStrip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }
        for ((i, section) in sections.withIndex()) {
            tabStrip.addView(TextView(context).apply {
                text = section.icon
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                contentDescription = context.getString(section.name)
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    scroller.scrollTo(0, grid.sectionTop(i))
                    highlightTab(i)
                }
            }.also { tabs.add(it) })
        }
        bar.addView(tabStrip)
        bar.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_key_backspace)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.delete)
            background = host.keyBackground(STYLE_ACTION)
            layoutParams = LayoutParams(dp(56), LayoutParams.MATCH_PARENT).apply { marginStart = dp(4) }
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
        })

        panel.addView(scroller)
        panel.addView(bar)
        highlightTab(0)
        return panel
    }

    /** The forms of a held emoji, one per row with its name, above it; a tap writes one. */
    private fun showVariants(grid: EmojiGridView, variants: List<String>, cell: Rect) {
        dismissVariants()
        val lang = KiboPrefs.getActiveLanguage(context)
        val pad = dp(4)
        val rowH = cell.height().coerceAtMost(dp(44))
        val list = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = (rowH / 2f + pad)
                setColor(palette.popupBg)
                setStroke(dp(1), palette.borderColor)
            }
            elevation = dp(4).toFloat()
        }
        for (variant in variants) {
            list.addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, dp(12), 0)
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                        cornerRadius = rowH / 2f
                        setColor(palette.keyBg)
                    })
                }
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, rowH)
                addView(TextView(context).apply {
                    text = variant
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, rowH * 0.55f)
                    layoutParams = LayoutParams(rowH, rowH)
                })
                addView(TextView(context).apply {
                    text = EmojiData.nameOf(context, lang, variant).orEmpty()
                    setTextColor(palette.keyText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                setOnClickListener {
                    host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    commitForm(grid, variants, variant)
                    dismissVariants()
                }
            })
        }
        list.measure(
            View.MeasureSpec.makeMeasureSpec(host.view.width - dp(8), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val popupW = list.measuredWidth
        val popupH = list.measuredHeight
        host.view.getLocationInWindow(keyboardLoc)
        val minX = keyboardLoc[0] + dp(4)
        val maxX = (keyboardLoc[0] + host.view.width - popupW - dp(4)).coerceAtLeast(minX)
        val gridLoc = IntArray(2).also { grid.getLocationInWindow(it) }
        val x = (gridLoc[0] + cell.centerX() - popupW / 2).coerceIn(minX, maxX)
        // Six rows are taller than the space above most cells: they cover the grid, not leave the keyboard.
        val y = (gridLoc[1] + cell.top - popupH).coerceAtLeast(keyboardLoc[1])
        variantPopup = PopupWindow(list, popupW, popupH, false).apply {
            isTouchable = true
            isOutsideTouchable = true
            isClippingEnabled = false
            showAtLocation(host.view, Gravity.NO_GRAVITY, x, y)
        }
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
        val strip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(4), dp(3), dp(6), dp(3))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(heightDp))
        }
        strip.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_tb_left)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.back_to_emoji)
            layoutParams = LayoutParams(dp(36), LayoutParams.MATCH_PARENT)
            setOnClickListener { switchTo(Panel.EMOJI) }
        })
        val label = TextView(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            maxWidth = (context.resources.displayMetrics.widthPixels * 0.35f).toInt()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = host.keyFont
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.keyBg)
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { marginEnd = dp(6) }
        }
        val results = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        strip.addView(label)
        strip.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            addView(results, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        })
        searchLabel = label
        searchResults = results
        updateSearch()
        return strip
    }

    private fun updateSearch() {
        val query = query.toString()
        searchLabel?.apply {
            text = query.ifEmpty { context.getString(R.string.search_emoji) }
            setTextColor(if (query.isEmpty()) palette.keyText and 0x80FFFFFF.toInt() else palette.keyText)
        }
        val results = searchResults ?: return
        results.removeAllViews()
        val found = if (query.isBlank()) {
            KiboPrefs.getRecentEmoji(context).map { EmojiData.toned(context, it) }.distinct()
        } else {
            EmojiData.search(context, KiboPrefs.getActiveLanguage(context), query).map { EmojiData.toned(context, it) }
        }
        for (emoji in found) {
            results.addView(TextView(context).apply {
                text = emoji
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                layoutParams = LayoutParams(dp(42), LayoutParams.MATCH_PARENT)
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
            })
        }
        (results.parent as? HorizontalScrollView)?.scrollTo(0, 0)
    }
}
