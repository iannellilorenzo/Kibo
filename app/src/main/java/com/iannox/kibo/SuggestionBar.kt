package com.iannox.kibo

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** What the suggestion bar needs from the keyboard around it. */
internal interface SuggestionBarHost {
    val palette: KeyboardPalette
    val keyFont: Typeface
    val boldFont: Typeface
    val accentColor: Int
    val animationsEnabled: Boolean
    val canRemoveWords: Boolean
    fun haptic(constant: Int)
    fun pick(word: String)
    fun paste(command: EditorCommand)
    fun send(sticker: String)
    fun format(style: TextFormat.Style)
    fun decorate(style: FancyText.Style)
    fun tidy(action: TextLines.Action)
    fun remove(word: String)
    fun undoRemove(word: String)
    fun revertAutoCorrect(word: String)
    fun dismissAutoCorrect()
    /** The bar's own state changed, which may decide whether its row shows it at all. */
    fun refresh()
}

/**
 * The row of three suggestions, top match in the middle. In their place it shows the pill that
 * undoes an autocorrection, a [Notice], or the offers: the styles for selected text, what other apps
 * have for the field, a text its app lost and one just copied.
 */
internal class SuggestionBar(private val context: Context, private val host: SuggestionBarHost) {
    private val palette get() = host.palette
    private val handler = Handler(Looper.getMainLooper())
    private val slots = ArrayList<TextView>(3)
    private val dividers = ArrayList<View>(2)

    var view: LinearLayout? = null
        private set
    var candidates: List<String> = emptyList()
        private set
    var willAutoReplace = false
        private set

    private var offers: List<View> = emptyList()
    private lateinit var offerStrip: InlineSuggestionStrip
    // The user typed on past the offers: words, once there are any, matter more.
    private var wordsFirst = false

    private var formatting = false
    private var decorating = false
    private var lines = emptyList<TextLines.Action>()
    private val hasSelectionButtons get() = formatting || decorating || lines.isNotEmpty()

    private var copied: ClipOffer.Copied? = null
    /** What it was likely copied for, then all of it. */
    private var copiedPieces: List<String> = emptyList()
    /** For the calendar or the clock. */
    private var copiedMoment: ClipAction? = null
    // Written on without pasting it: not what this field was waiting for.
    private var copiedPassed = false

    private var lost: String? = null

    /** What the last word offers besides words. */
    private var stickers: List<String> = emptyList()
    private var reminder: Reminders.Reminder? = null
    // Handing it to the clock may start the field over, with its text still asking for it.
    private var handedReminder: Reminders.Reminder? = null
    private val hasBeside get() = stickers.isNotEmpty() || reminder != null
    private lateinit var stickerRow: LinearLayout
    private val thumbnails = Thumbnails(Stickers.folder(context), kept = 8)

    private var revertWord: String? = null
    private var revertAlternatives: List<String> = emptyList()
    private lateinit var revertPill: LinearLayout
    private lateinit var revertLabel: TextView
    private lateinit var revertClose: TextView

    /**
     * A message over the whole bar with one button: the question before removing a word, or what
     * Kibo just did, with Undo. [readMs] is how long it stays though new suggestions arrive.
     */
    private class Notice(
        val message: CharSequence,
        val button: Int,
        val buttonDescription: String,
        val isQuestion: Boolean,
        val icon: Int = 0,
        val readMs: Long = 0L,
        val onButton: () -> Unit
    ) {
        val shownAt = SystemClock.uptimeMillis()
    }

    private var notice: Notice? = null
    private lateinit var noticePill: LinearLayout
    private lateinit var noticeLabel: TextView
    private lateinit var noticeButton: TextView
    private lateinit var noticeClose: TextView
    private val closeNotice = Runnable { show(null) }

    /** Whether there is anything to show: words, offers, the undo pill or a notice. */
    val hasContent: Boolean
        get() = notice != null || !revertWord.isNullOrEmpty() || hasSelectionButtons || offers.isNotEmpty() || lost != null || showsCopied || hasWords || hasBeside

    private val hasWords: Boolean
        get() = candidates.any { it.isNotBlank() }

    private val showsOffers: Boolean
        get() = notice == null && revertWord.isNullOrEmpty() &&
            (hasSelectionButtons || lost != null || showsCopied || offers.isNotEmpty() && !(wordsFirst && hasWords))

    private val showsCopied: Boolean
        get() = copied != null && !copiedPassed

    /** Views other apps draw for the field, each a tap away from filling it. */
    fun setOffers(views: List<View>) {
        offers = views
        wordsFirst = false
        fillOffers()
    }

    /** True when that changes what the bar shows. */
    fun offerFormatting(marks: Boolean, letters: Boolean, lines: List<TextLines.Action>): Boolean {
        if (marks == formatting && letters == decorating && lines == this.lines) return false
        this.lines = lines
        formatting = marks
        decorating = letters
        fillOffers()
        return true
    }

    /** A text just copied, a tap away from being pasted; null takes it away. */
    fun offerCopied(next: ClipOffer.Copied?) {
        if (next === copied) return
        copied = next
        val pieces = if (next != null && KiboPrefs.CLIPBOARD_PIECES.get(context)) ClipPieces.of(next.text) else emptyList()
        copiedPieces = pieces.take(MAX_PIECES) + listOfNotNull(next?.text)
        copiedMoment = next?.let { ClipAction.timely(context, it.text, it.copiedAtMs, inBar = true) }
        copiedPassed = false
        fillOffers()
    }

    /** What was being written here before the app lost it; null takes it away. True when that changes what the bar shows. */
    fun offerLost(text: String?): Boolean {
        if (text == lost) return false
        lost = text
        fillOffers()
        return true
    }

    /** [names] of their files. True when that changes what the bar shows. */
    fun offerStickers(names: List<String>): Boolean {
        if (names == stickers) return false
        stickers = names
        fillStickers()
        return true
    }

    /** For the clock: what was just written asks for it. True when that changes what the bar shows. */
    fun offerReminder(asked: Reminders.Reminder?): Boolean {
        if (asked == null) handedReminder = null
        val next = asked.takeIf { it != handedReminder }
        if (next == reminder) return false
        reminder = next
        fillStickers()
        return true
    }

    private fun fillStickers() {
        if (view == null) return
        stickerRow.removeAllViews()
        reminder?.let { asked ->
            val action = ClipAction.of(asked)
            stickerRow.addView(buildChip(action.moment(context), action.kind.label, action.kind.icon) {
                host.paste(Start(action))
                handedReminder = asked
                if (offerReminder(asked)) host.refresh()
            }.apply { setPadding(dp(10), 0, dp(10), 0) }, wrapped(dp(InlineAutofill.CHIP_HEIGHT_DP)).apply { marginStart = dp(4) })
        }
        for (name in stickers) stickerRow.addView(ImageView(context).apply {
            contentDescription = context.getString(R.string.sticker)
            thumbnails.show(name, this)
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.send(name)
            }
        }, LinearLayout.LayoutParams(dp(40), MATCH).apply { marginStart = dp(4) })
    }

    /** Another field may be the one the copied text is for. */
    fun startField() {
        if (!copiedPassed) return
        copiedPassed = false
        fillOffers()
    }

    /** Something was written. */
    fun preferWords() {
        wordsFirst = true
        if (!showsCopied && lost == null) return
        copiedPassed = true
        lost = null
        fillOffers()
        host.refresh()
    }

    private fun fillOffers() {
        if (view == null) return
        val styles = if (formatting) TextFormat.Style.entries.map(::buildStyleButton) else emptyList()
        val lost = listOfNotNull(lost).map { buildTextChip(it, CommitText(it), R.string.recover_text, R.drawable.ic_sugg_recover) }
        val copied = if (showsCopied) copiedPieces.map {
            buildTextChip(KiboPrefs.cleanLinks(context, it), PasteCopied(it), R.string.paste_copied, R.drawable.ic_tb_clipboard)
        } else emptyList()
        val moment = listOfNotNull(copiedMoment.takeIf { showsCopied }).map { buildTextChip(it.moment(context), Start(it), it.kind.label, it.kind.icon) }
        val tidying = lines.map(::buildLinesButton)
        val letters = if (decorating) FancyText.Style.entries.map(::buildLettersButton) else emptyList()
        // The many letters come last: text is also selected to paste over it.
        offerStrip.setOffers(styles + tidying + lost + offers + moment + copied + letters)
    }

    private fun buildStyleButton(style: TextFormat.Style): TextView {
        val (letter, name, look) = when (style) {
            TextFormat.Style.BOLD -> Triple(R.string.format_bold_letter, R.string.format_bold, StyleSpan(Typeface.BOLD))
            TextFormat.Style.ITALIC -> Triple(R.string.format_italic_letter, R.string.format_italic, StyleSpan(Typeface.ITALIC))
            TextFormat.Style.STRIKETHROUGH ->
                Triple(R.string.format_strikethrough_letter, R.string.format_strikethrough, StrikethroughSpan())
        }
        val shown = SpannableString(context.getString(letter)).apply { setSpan(look, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        return buildSelectionButton(shown, name) { host.format(style) }
    }

    private fun buildLettersButton(style: FancyText.Style) =
        buildSelectionButton(FancyText.toggle("Aa", style), style.label) { host.decorate(style) }

    private fun buildLinesButton(action: TextLines.Action) =
        buildSelectionButton(context.getString(action.label), action.description) { host.tidy(action) }.apply {
            minWidth = dp(56)
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = wrapped(dp(InlineAutofill.CHIP_HEIGHT_DP))
        }

    private fun buildSelectionButton(shown: CharSequence, name: Int, onPick: () -> Unit) =
        context.textView("", PRIMARY_SP, Typeface.DEFAULT, palette.keyText) {
            text = shown
            setFittingTextSize(PRIMARY_SP)
            contentDescription = context.getString(name)
            gravity = Gravity.CENTER
            background = context.roundedBox(palette.keyBg, 16)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(InlineAutofill.CHIP_HEIGHT_DP))
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                onPick()
            }
        }

    /** Shows the start of [fullText], which [command] writes at a tap. */
    private fun buildTextChip(fullText: String, command: EditorCommand, action: Int, icon: Int) = buildChip(fullText, action, icon) {
        host.paste(command)
        // One piece is likely all this field wants: the others wait for the next.
        preferWords()
    }

    private fun buildChip(fullText: String, action: Int, icon: Int, onPick: () -> Unit) = TextView(context).apply {
        // Only its start fits, and a copied book must not be laid out to show it.
        val shown = fullText.take(CHIP_CHARS).trim().replace(LINE_BREAKS, " ")
        text = shown
        contentDescription = context.getString(action, shown)
        setFittingTextSize(PRIMARY_SP)
        typeface = host.keyFont
        setTextColor(palette.keyText)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = dp(260)
        setPadding(dp(12), 0, dp(12), 0)
        compoundDrawablePadding = dp(8)
        setLeadingIcon(icon, host.accentColor)
        background = context.roundedBox(palette.keyBg, 16)
        layoutParams = wrapped(dp(InlineAutofill.CHIP_HEIGHT_DP))
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            onPick()
        }
    }

    /** The [icon] of a pill, before its text; 0 for none. */
    private fun TextView.setLeadingIcon(icon: Int, color: Int) {
        val drawable = if (icon == 0) null else context.getDrawable(icon)?.mutate()?.apply {
            setTint(color)
            setBounds(0, 0, dp(18), dp(18))
        }
        setCompoundDrawablesRelative(drawable, null, null, null)
    }

    fun setCandidates(words: List<String>, autoReplace: Boolean) {
        // New suggestions mean the user moved on, unless they come with the notice itself.
        val showing = notice
        if (showing != null && words != candidates && SystemClock.uptimeMillis() - showing.shownAt >= showing.readMs) {
            handler.removeCallbacks(closeNotice)
            notice = null
        }
        candidates = words
        willAutoReplace = autoReplace
    }

    /** The pill that restores [original], beside other readings of it to pick instead. */
    fun setRevert(original: String?, alternatives: List<String>) {
        revertWord = original
        revertAlternatives = if (original == null) emptyList() else alternatives
    }

    private fun show(next: Notice?) {
        handler.removeCallbacks(closeNotice)
        notice = next
        if (next != null) handler.postDelayed(closeNotice, if (next.isQuestion) 6_000L else 4_000L)
        host.refresh()
    }

    /** [message] about [words], which it puts in bold, with a button that runs [onUndo]. */
    fun announce(message: Int, vararg words: String, onUndo: () -> Unit) =
        show(
            Notice(
                quoting(message, *words),
                R.string.undo,
                context.getString(R.string.undo),
                isQuestion = false,
                readMs = READ_MS,
                onButton = onUndo
            )
        )

    // Long-press asks before removing: a slightly slow tap must not silently drop a word.
    private fun askToRemove(word: String) = show(
        Notice(
            quoting(R.string.never_suggest, word),
            R.string.remove,
            context.getString(R.string.remove_from_suggestions, word),
            isQuestion = true,
            icon = R.drawable.ic_sugg_remove
        ) { removeNow(word) }
    )

    // Dragging a suggestion up removes it at once, as on Gboard; the notice then offers Undo.
    private fun removeNow(word: String) {
        host.remove(word)
        // After the callback, whose fresh suggestions would dismiss the notice.
        show(
            Notice(
                quoting(R.string.wont_be_suggested, word),
                R.string.undo,
                context.getString(R.string.undo_removing, word),
                isQuestion = false,
                icon = R.drawable.ic_sugg_remove
            ) { host.undoRemove(word) }
        )
    }

    private fun quoting(message: Int, vararg words: String): CharSequence {
        val quoted = words.map { "“$it”" }
        return SpannableString(context.getString(message, *quoted.toTypedArray())).apply {
            for (word in quoted) {
                val start = indexOf(word)
                setSpan(StyleSpan(Typeface.BOLD), start, start + word.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun isRemovable(word: String) = word.any(Char::isLetter) && host.canRemoveWords

    // Material 3 error tones: palettes carry no error color, and the bar's brightness (light or
    // Dynamic-light vs dark, AMOLED, Dynamic-dark) decides which tone stays legible on it.
    private fun barIsLight() = Color.luminance(palette.background) > 0.5f
    private fun removalColor() = Color.parseColor(if (barIsLight()) "#B3261E" else "#F2B8B5")
    private fun onRemovalColor() = Color.parseColor(if (barIsLight()) "#FFFFFF" else "#601410")
    private fun withAlpha(color: Int, alpha: Float) = (color and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)

    private fun dp(value: Int) = context.dp(value)

    fun build(visible: Boolean): LinearLayout {
        slots.clear()
        dividers.clear()
        val strip = InlineSuggestionStrip(context).apply {
            isVisible = false
            layoutParams = stretched(dp(InlineAutofill.CHIP_HEIGHT_DP))
        }
        offerStrip = strip
        val bar = object : LinearLayout(context) {
            // Lets the row it shares with the toolbar tell a scroll of the offers from its own swipe.
            override fun canScrollHorizontally(direction: Int) =
                strip.isVisible && strip.canScrollHorizontally(direction)
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.strip)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            layoutParams = fullWidth(dp(KeyboardView.SUGGESTION_STRIP_DP))
            isVisible = visible
        }
        buildRevertPill(bar)
        buildNoticePill(bar)
        bar.addView(strip)
        for (slotIdx in 0 until 3) {
            if (slotIdx > 0) {
                bar.addView(View(context).apply {
                    setBackgroundColor(palette.barText)
                    alpha = 0.14f
                    layoutParams = LinearLayout.LayoutParams(dp(1), dp(18))
                }.also { dividers.add(it) })
            }
            val slot = buildSlot(isPrimary = slotIdx == 1, first = slotIdx == 0)
            slots.add(slot)
            bar.addView(slot)
        }
        stickerRow = context.row { isVisible = false }
        bar.addView(stickerRow, wrapped(MATCH))
        view = bar
        fillOffers()
        fillStickers()
        return bar
    }

    private fun buildRevertPill(bar: LinearLayout) {
        val pill = context.row {
            isVisible = false
            setPadding(dp(12), 0, dp(4), 0)
            layoutParams = wrapped(MATCH)
        }
        val label = TextView(context).apply {
            setFittingTextSize(PRIMARY_SP)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            compoundDrawablePadding = dp(6)
            setPadding(0, 0, dp(8), 0)
            // Its weight only takes width away, when a long word would push the ✕ out of the pill.
            layoutParams = LinearLayout.LayoutParams(WRAP, MATCH, 1f)
            setOnClickListener {
                val word = revertWord ?: return@setOnClickListener
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.revertAutoCorrect(word)
            }
        }
        val close = TextView(context).apply {
            text = "✕"
            setFittingTextSize(PRIMARY_SP)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.dismiss)
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = wrapped(MATCH)
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.dismissAutoCorrect()
            }
        }
        pill.addView(label)
        pill.addView(close)
        bar.addView(pill)
        revertPill = pill
        revertLabel = label
        revertClose = close
    }

    private fun buildNoticePill(bar: LinearLayout) {
        val pill = context.row {
            isVisible = false
            setPadding(dp(12), dp(3), dp(3), dp(3))
            // Full width, so a long word ellipsizes in the label instead of pushing the buttons out.
            layoutParams = fullWidth(MATCH)
        }
        val label = TextView(context).apply {
            setAutoSizeTextTypeUniformWithConfiguration(11, PRIMARY_SP.toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(8)
            // Read out by a screen reader as it appears: it is gone again in a few seconds.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, 0, dp(8), 0)
            layoutParams = stretched(MATCH)
        }
        val button = TextView(context).apply {
            setFittingTextSize(13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = wrapped(MATCH)
            setOnClickListener {
                val answered = notice ?: return@setOnClickListener
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                if (!answered.isQuestion) show(null)
                answered.onButton()
            }
        }
        val close = TextView(context).apply {
            text = "✕"
            setFittingTextSize(13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.dismiss)
            setPadding(dp(12), 0, dp(10), 0)
            layoutParams = wrapped(MATCH)
            setOnClickListener {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                show(null)
            }
        }
        pill.addView(label)
        pill.addView(button)
        pill.addView(close)
        bar.addView(pill)
        noticePill = pill
        noticeLabel = label
        noticeButton = button
        noticeClose = close
    }

    /**
     * The word under the finger as it landed: the letter another finger still held may be written,
     * and change the slot, before this one lifts.
     */
    var touchedWord: String? = null

    private fun buildSlot(isPrimary: Boolean, first: Boolean) = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setFittingTextSize(if (isPrimary) PRIMARY_SP else SECONDARY_SP)
        typeface = host.keyFont
        setTextColor(palette.barText)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        layoutParams = stretched(MATCH).apply {
            if (!first) marginStart = dp(4)
        }
        setOnClickListener {
            val chosen = touchedWord ?: text?.toString()?.trim().orEmpty()
            if (chosen.isNotEmpty()) {
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                host.pick(chosen)
            }
        }
        setOnLongClickListener {
            val chosen = text?.toString()?.trim().orEmpty()
            if (!isRemovable(chosen)) return@setOnLongClickListener false
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            askToRemove(chosen)
            true
        }
        enableDragToRemove(this)
    }

    /** Lifting a suggestion a bar's height above where it was touched removes it. */
    private fun enableDragToRemove(slot: TextView) {
        var downY = 0f
        // Fixed as the drag starts: new suggestions may reach the slot before the finger lifts.
        var word = ""
        var dragging = false
        var armed = false
        var restingBg: Drawable? = null
        var restingColor = 0
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        val dragBg = GradientDrawable().apply { cornerRadius = dp(16).toFloat() }
        fun showArmed(on: Boolean) {
            slot.setTextColor(if (on) removalColor() else restingColor)
            slot.paintFlags = if (on) {
                slot.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                slot.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
        }
        fun reset() {
            if (dragging) {
                showArmed(false)
                slot.background = restingBg
            }
            dragging = false
            armed = false
            slot.translationY = 0f
        }
        slot.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    reset()
                    touchedWord = slot.text.toString().trim()
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val lift = (downY - event.rawY).coerceAtLeast(0f)
                    if (!dragging && lift > slop * 2 && isRemovable(slot.text.toString().trim())) {
                        dragging = true
                        word = slot.text.toString().trim()
                        restingBg = slot.background
                        restingColor = slot.currentTextColor
                        slot.background = dragBg
                        slot.cancelLongPress()
                        slot.isPressed = false
                        slot.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) {
                        val threshold = slot.height.coerceAtLeast(dp(32)).toFloat()
                        val progress = (lift / threshold).coerceAtMost(1f)
                        val nowArmed = lift >= threshold
                        if (nowArmed != armed) {
                            armed = nowArmed
                            host.haptic(HapticFeedbackConstants.CLOCK_TICK)
                            showArmed(armed)
                        }
                        // The bar clips anything above it, so the word only rises a little; the
                        // red fill growing under it is what tells how close the release is.
                        slot.translationY = -progress * slot.height * 0.2f
                        dragBg.setColor(withAlpha(removalColor(), if (armed) 0.24f else 0.14f * progress))
                    }
                    dragging
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) return@setOnTouchListener false
                    val remove = armed
                    reset()
                    if (remove) {
                        host.haptic(HapticFeedbackConstants.LONG_PRESS)
                        removeNow(word)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    reset()
                    false
                }
                else -> dragging
            }
        }
    }

    /** Fills the bar from its state; the row decides beforehand whether the bar shows at all. */
    fun render() {
        val bar = view ?: return
        val accentColor = host.accentColor
        val notice = notice
        offerStrip.isVisible = showsOffers
        stickerRow.isVisible = hasBeside && notice == null && revertWord.isNullOrEmpty() && !showsOffers
        if (notice != null) {
            renderNotice(bar, notice, accentColor)
            return
        }
        noticePill.isVisible = false
        val revert = revertWord
        if (!revert.isNullOrEmpty()) {
            renderRevert(bar, revert, accentColor)
            return
        }

        bar.gravity = Gravity.CENTER_VERTICAL
        revertPill.isVisible = false
        if (showsOffers) {
            for (slot in slots) slot.isVisible = false
            for (divider in dividers) divider.isVisible = false
            return
        }
        for (divider in dividers) divider.isVisible = true
        val accentHighlight = KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.get(context) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT
        // Top match in the middle, the second on the left and the third on the right.
        val slotOrder = arrayOf(
            candidates.getOrNull(1).orEmpty(),
            candidates.getOrNull(0).orEmpty(),
            candidates.getOrNull(2).orEmpty()
        )
        val chars = slotOrder.sumOf { it.length }
        // A date is of several words, whose end tells the most. Single words keep to their places as they are written.
        val isUneven = slotOrder.any { ' ' in it && it.length > EVEN_CHARS }
        for ((i, slot) in slots.withIndex()) {
            val word = slotOrder[i]
            slot.isVisible = true
            val sizeSp = if (isUneven && chars > SMALLER_FROM_CHARS) 12.5f else sizeOf(i)
            fill(slot, word, sizeSp, weight = if (isUneven) word.length + PADDING_CHARS else 1f)
            val replaces = i == 1 && word.isNotEmpty() && willAutoReplace
            slot.stateDescription = if (replaces) context.getString(R.string.space_writes_it) else null
            if (replaces) {
                slot.typeface = host.boldFont
                slot.setTextColor(if (accentHighlight) accentColor else palette.keyText)
                slot.background = context.roundedBox(palette.keyBg, 100)
            } else {
                slot.typeface = host.keyFont
                slot.setTextColor(palette.barText)
                slot.background = null
            }
        }
    }

    /** The top match, in the middle, is a little larger. */
    private fun sizeOf(slot: Int) = if (slot == 1) PRIMARY_SP else SECONDARY_SP

    private fun fill(slot: TextView, word: String, sizeSp: Float, weight: Float = 1f) {
        slot.text = word
        slot.setFittingTextSize(sizeSp)
        val params = slot.layoutParams as LinearLayout.LayoutParams
        if (params.weight != weight) {
            params.weight = weight
            slot.requestLayout()
        }
        slot.isClickable = word.isNotEmpty()
        // An empty slot is a button without a name to a screen reader.
        slot.importantForAccessibility =
            if (word.isEmpty()) View.IMPORTANT_FOR_ACCESSIBILITY_NO else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    private fun renderNotice(bar: LinearLayout, notice: Notice, accentColor: Int) {
        bar.gravity = Gravity.CENTER
        for (slot in slots) slot.isVisible = false
        for (divider in dividers) divider.isVisible = false
        revertPill.isVisible = false
        if (!noticePill.isVisible) {
            noticePill.isVisible = true
            if (host.animationsEnabled) {
                noticePill.alpha = 0f
                noticePill.animate().alpha(1f).setDuration(140L).start()
            }
        }
        val danger = removalColor()
        noticePill.background = context.roundedBox(palette.keyBg, 17).apply {
            if (notice.isQuestion) setStroke(dp(1), withAlpha(danger, 0.5f))
        }
        noticeLabel.apply {
            // Set once: each time counts as news to a screen reader.
            if (text.toString() != notice.message.toString()) text = notice.message
            setTextColor(palette.keyText)
            setLeadingIcon(notice.icon, if (notice.isQuestion) danger else withAlpha(palette.keyText, 0.59f))
        }
        noticeButton.apply {
            text = context.getString(notice.button)
            contentDescription = notice.buttonDescription
            setTextColor(if (notice.isQuestion) onRemovalColor() else accentColor)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                if (notice.isQuestion) setColor(danger) else setStroke(dp(1), accentColor)
            }
        }
        noticeClose.setTextColor(withAlpha(palette.keyText, 0.7f))
    }

    // The pill leads; the two slots after it hold the alternatives, when there are any.
    private fun renderRevert(bar: LinearLayout, word: String, accentColor: Int) {
        val alternatives = revertAlternatives
        bar.gravity = if (alternatives.isEmpty()) Gravity.CENTER else Gravity.CENTER_VERTICAL
        for ((i, slot) in slots.withIndex()) {
            val alternative = if (i == 0) null else alternatives.getOrNull(i - 1)
            slot.isVisible = alternative != null
            fill(slot, alternative.orEmpty(), sizeOf(i))
            slot.stateDescription = null
            slot.typeface = host.keyFont
            slot.setTextColor(palette.barText)
            slot.background = null
        }
        for ((i, divider) in dividers.withIndex()) {
            divider.isVisible = alternatives.size > 1 && i == 1
        }
        revertPill.apply {
            isVisible = true
            background = context.roundedBox(withAlpha(accentColor, 0.15f), 16).apply { setStroke(dp(1), accentColor) }
        }
        revertLabel.apply {
            text = "\"$word\""
            setLeadingIcon(R.drawable.ic_tb_undo, accentColor)
            maxWidth = if (alternatives.isEmpty()) Int.MAX_VALUE else dp(REVERT_BESIDE_OTHERS_DP)
            contentDescription = context.getString(R.string.restore_word, word)
            setTextColor(accentColor)
        }
        revertClose.setTextColor(accentColor)
    }

    private companion object {
        /** Time to notice an announcement while typing on. */
        const val READ_MS = 2_000L
        const val CHIP_CHARS = 80
        const val MAX_PIECES = 3
        /** The size of the top suggestion, for whatever takes its place to be as easy to read. */
        const val PRIMARY_SP = 16f
        const val SECONDARY_SP = 15f
        /** The room around a text takes about as much as these. */
        const val PADDING_CHARS = 4f
        /** What fits in a third of the bar. */
        const val EVEN_CHARS = 13
        /** Three texts longer than this together are written smaller, to fit whole. */
        const val SMALLER_FROM_CHARS = 40
        /** Leaves the alternatives beside the undo pill room to be read. */
        const val REVERT_BESIDE_OTHERS_DP = 150
        val LINE_BREAKS = Regex("\\s+")
    }
}
