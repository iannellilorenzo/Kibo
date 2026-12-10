package com.iannox.kibo

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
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
import com.iannox.kibo.KeyboardView.Companion.STYLE_ACTION

/**
 * The emoji grid in place of the keys, and the search that borrows the letter keys:
 * while it runs, [KeyboardView] routes keys and glides into [editQuery] instead of the app.
 */
internal class EmojiPanel(private val keyboard: KeyboardView) {
    private val context = keyboard.context
    private val palette get() = keyboard.palette
    private val handler = Handler(Looper.getMainLooper())
    private val keyboardLoc = IntArray(2)

    var isOpen = false
    private var variantPopup: PopupWindow? = null

    // Non-null while searching emoji: the letter keys type into this query, not into the app.
    private var query: StringBuilder? = null
    private var searchLabel: TextView? = null
    private var searchResults: LinearLayout? = null

    val isSearching: Boolean get() = query != null

    /** Closes the panel and the search without rebuilding: the caller is about to. */
    fun reset() {
        isOpen = false
        query = null
        dismissVariants()
    }

    private fun dp(value: Int) = keyboard.dp(value)

    fun show(open: Boolean) {
        isOpen = open
        query = null
        if (open) keyboard.clipboardPanel.isOpen = false
        dismissVariants()
        keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
        // Rebuilding inside a child's click would remove that child mid-dispatch.
        handler.post { keyboard.renderLayout() }
    }

    private fun commit(emoji: String) {
        if (keyboard.onToolbarCommand(KiboImeService.CMD_COMMIT_TEXT, emoji)) KiboPrefs.recordRecentEmoji(context, emoji)
    }

    fun build(totalHeightPx: Int): View {
        val recent = KiboPrefs.getRecentEmoji(context)
        // Recent emoji follow the tone picked for them, or the default one, like the rest of the grid.
        val recentForms = recent.map { EmojiData.formsOf(context, it) }.distinctBy { it[0] }
        val sections = listOf(EmojiData.Category("Recent", "\uD83D\uDD58", recentForms)) +
            EmojiData.categories(context)
        val panel = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, totalHeightPx)
        }
        val grid = EmojiGridView(context).apply {
            setContent(sections, palette.keyText, palette.keyBg, "Emoji you use show up here")
            tones = KiboPrefs.getEmojiTones(context)
            defaultTone = KiboPrefs.getDefaultEmojiTone(context)
            onPick = { commit(it) }
            onLongPress = { forms, cell ->
                if (forms.size > 1) showVariants(this, forms, cell) else showName(this, cell, forms[0])
            }
            onLongPressEnd = { keyboard.hideTooltipSoon() }
        }
        val scroller = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            addView(grid)
        }

        val tabs = ArrayList<TextView>(sections.size)
        val tabColor = if (keyboard.themeMode == KiboPrefs.THEME_DYNAMIC) palette.keyEnterBg else KiboPrefs.getEmojiTabColor(context)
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
        val abcColor = KiboPrefs.getEmojiAbcColor(context)
        bar.addView(TextView(context).apply {
            text = "ABC"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = keyboard.labelTypeface
            setTextColor(if (Color.luminance(abcColor) < 0.5f) Color.WHITE else Color.BLACK)
            background = palette.buildKeyBackground(abcColor, lighten(abcColor), dp(keyboard.keyCornerRadiusDp).toFloat(), 0)
            layoutParams = LayoutParams(dp(56), LayoutParams.MATCH_PARENT).apply { marginEnd = dp(4) }
            setOnClickListener { show(false) }
        })
        bar.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_key_enter_search)
            imageTintList = ColorStateList.valueOf(palette.keyText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Search emoji"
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
                contentDescription = section.name
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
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
            contentDescription = "Delete"
            background = keyboard.keyBackgroundForStyle(STYLE_ACTION)
            layoutParams = LayoutParams(dp(56), LayoutParams.MATCH_PARENT).apply { marginStart = dp(4) }
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        if (keyboard.onCommand(KrustBridge.ACTION_BACKSPACE, 0)) keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        keyboard.startBackspaceRepeat()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        keyboard.stopBackspaceRepeat()
                    }
                }
                true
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
                    keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    commit(variant)
                    KiboPrefs.setEmojiTone(context, variants[0], variant)
                    grid.tones = KiboPrefs.getEmojiTones(context)
                    dismissVariants()
                }
            })
        }
        list.measure(
            View.MeasureSpec.makeMeasureSpec(keyboard.width - dp(8), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val popupW = list.measuredWidth
        val popupH = list.measuredHeight
        keyboard.getLocationInWindow(keyboardLoc)
        val minX = keyboardLoc[0] + dp(4)
        val maxX = (keyboardLoc[0] + keyboard.width - popupW - dp(4)).coerceAtLeast(minX)
        val gridLoc = IntArray(2).also { grid.getLocationInWindow(it) }
        val x = (gridLoc[0] + cell.centerX() - popupW / 2).coerceIn(minX, maxX)
        // Six rows are taller than the space above most cells: they cover the grid, not leave the keyboard.
        val y = (gridLoc[1] + cell.top - popupH).coerceAtLeast(keyboardLoc[1])
        variantPopup = PopupWindow(list, popupW, popupH, false).apply {
            isTouchable = true
            isOutsideTouchable = true
            isClippingEnabled = false
            showAtLocation(keyboard, Gravity.NO_GRAVITY, x, y)
        }
    }

    private fun showName(anchor: View, area: Rect, emoji: String) {
        val name = EmojiData.nameOf(context, KiboPrefs.getActiveLanguage(context), emoji) ?: return
        keyboard.showTooltip(anchor, area, name)
    }

    fun dismissVariants() {
        variantPopup?.dismiss()
        variantPopup = null
        keyboard.hideTooltip()
    }

    /** The pressed shade of a custom key color. */
    private fun lighten(color: Int): Int = Color.rgb(
        (Color.red(color) + 40).coerceAtMost(255),
        (Color.green(color) + 40).coerceAtMost(255),
        (Color.blue(color) + 40).coerceAtMost(255)
    )

    /** While searching, keys and glides edit the query instead of the app's text. */
    /** While searching, keys and glides edit the query instead of the app's text. */
    fun editQuery(action: Int, payload: Int): Boolean {
        val text = query ?: return false
        when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> text.appendCodePoint(payload)
            KrustBridge.ACTION_BACKSPACE -> {
                if (text.isEmpty()) return false
                text.setLength(text.offsetByCodePoints(text.length, -1))
            }
            KrustBridge.ACTION_DELETE_WORD -> text.setLength(0)
            KrustBridge.ACTION_ENTER -> {
                query = null
                handler.post { keyboard.renderLayout() }
                return true
            }
            else -> return false
        }
        updateSearch()
        return true
    }

    private fun openSearch() {
        keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
        isOpen = false
        dismissVariants()
        query = StringBuilder()
        // Parsed while the first letters are typed, not on the first keystroke.
        EmojiData.preload(context, KiboPrefs.getActiveLanguage(context))
        EmojiData.preload(context, "EN")
        handler.post { keyboard.renderLayout() }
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
            contentDescription = "Back to emoji"
            layoutParams = LayoutParams(dp(36), LayoutParams.MATCH_PARENT)
            setOnClickListener { show(true) }
        })
        val label = TextView(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            maxWidth = (context.resources.displayMetrics.widthPixels * 0.35f).toInt()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = keyboard.keyFont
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
        val query = query?.toString() ?: return
        searchLabel?.apply {
            text = query.ifEmpty { "Search emoji" }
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
                    keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                    commit(emoji)
                }
                setOnLongClickListener {
                    keyboard.triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                    showName(it, Rect(0, 0, it.width, it.height), emoji)
                    true
                }
                setOnTouchListener { _, ev ->
                    if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) keyboard.hideTooltipSoon()
                    false
                }
            })
        }
        (results.parent as? HorizontalScrollView)?.scrollTo(0, 0)
    }
}
