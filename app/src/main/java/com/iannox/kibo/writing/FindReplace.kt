package com.iannox.kibo.writing

import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.panels.KeysTarget
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.SearchQuery
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped

/** The text of the field being written in. */
internal interface WrittenText {
    /** [text] is all of it, or what is around the cursor of a long one, and starts at [start] of the whole. */
    class Part(val text: String, val start: Int, val selection: TextSelection)

    /** Null when the field does not tell, or is not to be read. */
    fun read(): Part?
    fun select(start: Int, end: Int)

    /** Puts [text] in the place of [current], which starts at [start]. False if it is no longer there. */
    fun replace(start: Int, current: String, text: String): Boolean
}

/**
 * Finds words in what is written, or what a pattern describes, and changes them, one at a time or all at once.
 * The keys write in its two fields ([Panel.FIND_REPLACE]), and the place found is selected in the app.
 */
internal class FindReplace(private val host: PanelHost, private val written: () -> WrittenText?) : KeysTarget {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    private val words = StringBuilder()
    private val replacement = StringBuilder()
    private var replacing = false
    private var options = TextFind.Options()

    /** Where the search goes on from, in the whole text. */
    private var from = 0
    private var part: WrittenText.Part? = null
    private var places = emptyList<TextFind.Place>()
    private var current = -1

    /** Whether what is written to find is a pattern that says nothing, or not in time. */
    private var isWrong = false

    private var wordsField: TextView? = null
    private var replacementField: TextView? = null
    private var count: TextView? = null

    override val query get() = words.toString()
    override val stripDp get() = 2 * ROW_DP

    /** Without a [text], for what is selected, if it is as short as something to look for. */
    override fun start(text: String) {
        replacing = false
        words.setLength(0)
        replacement.setLength(0)
        val read = written()?.read()
        val selected = read?.run { this.text.substring(selection.start - start, selection.end - start) }.orEmpty()
        words.append(text.ifEmpty { selected.takeIf { it.length <= MAX_SELECTED && '\n' !in it }.orEmpty() })
        // They are words, not a pattern.
        if (words.isNotEmpty()) options = options.copy(regex = false)
        from = read?.selection?.start ?: 0
        find()
    }

    /** Leaves the cursor after the place on show. */
    fun finish() {
        val shown = placeShown() ?: return
        written()?.select(shown.last + 1, shown.last + 1)
    }

    override fun edit(action: Int, payload: Int): Boolean {
        val field = if (replacing) replacement else words
        when (SearchQuery.edit(field, action, payload)) {
            SearchQuery.Edit.CHANGED -> if (replacing) showFields() else find()
            SearchQuery.Edit.DONE -> if (replacing) replaceOne() else step(1)
            SearchQuery.Edit.IGNORED -> return false
        }
        return true
    }

    /** In the whole text. */
    private fun placeShown(): IntRange? {
        val part = part ?: return null
        return places.getOrNull(current)?.let { part.start + it.start until part.start + it.end }
    }

    /** Looks again, as the text may have changed, and shows the first place [from] there on. */
    private fun find() {
        val read = written()?.read()
        part = read
        val found = if (read == null) emptyList() else TextFind.places(read.text, query, options)
        isWrong = found == null
        places = found.orEmpty()
        current = if (read == null || places.isEmpty()) -1 else places.indexOfFirst { it.start + read.start >= from }.coerceAtLeast(0)
        val shown = placeShown()
        when {
            shown != null -> written()?.select(shown.first, shown.last + 1)
            // Or the last thing found would still look so.
            read != null && read.selection.cursor == null -> written()?.select(from, from)
        }
        showFields()
    }

    private fun step(by: Int) {
        val shown = placeShown()
        // Beyond the one on show, wherever it is once looked for again.
        if (shown != null) from = shown.first
        find()
        val part = part
        if (part == null || places.isEmpty()) return host.haptic(HapticFeedbackConstants.REJECT)
        if (shown == placeShown()) {
            from = part.start + places[(current + by).mod(places.size)].start
            find()
        }
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun replaceOne() {
        val place = places.getOrNull(current) ?: return host.haptic(HapticFeedbackConstants.REJECT)
        val part = part ?: return
        val start = part.start + place.start
        val put = TextFind.put(part.text, place, replacement.toString(), options)
        val done = written()?.replace(start, part.text.substring(place.start, place.end), put) == true
        if (done) from = start + put.length
        find()
        host.haptic(if (done) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.REJECT)
    }

    /** As one change, for one Undo to take back. */
    private fun replaceAll(button: View) {
        find()
        val part = part
        if (part == null || places.isEmpty()) return host.haptic(HapticFeedbackConstants.REJECT)
        val changed = places.size
        val first = places.first().start
        val put = TextFind.replaced(part.text, places, replacement.toString(), options)
        val done = written()?.replace(part.start + first, part.text.substring(first, places.last().end), put) == true
        if (done) from = part.start + first + put.length
        find()
        host.haptic(if (done) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.REJECT)
        if (done) host.tooltip.flash(button, context.resources.getQuantityString(R.plurals.replaced, changed, changed), 2000L)
    }

    override fun buildStrip(heightDp: Int): View = context.column {
        setBackgroundColor(palette.strip)
        layoutParams = fullWidth(dp(heightDp))
        addView(context.row {
            setPadding(dp(4), dp(3), dp(6), dp(3))
            addView(icon(R.drawable.ic_set_close, R.string.done) { host.switchTo(Panel.NONE) }, square(dp(36)))
            addView(option(".*", R.string.find_regex, { it.regex }) { copy(regex = !regex) }, square(dp(36)).apply { marginEnd = dp(4) })
            addView(field(replaces = false).also { wordsField = it }, stretched(MATCH))
            count = context.textView("", 12f, host.labelFont, palette.barText) {
                setFittingTextSize(12f)
                gravity = Gravity.CENTER
                minWidth = dp(44)
            }
            addView(count, wrapped(MATCH))
            addView(icon(R.drawable.ic_tb_up, R.string.find_previous) { step(-1) }, square(dp(36)))
            addView(icon(R.drawable.ic_tb_down, R.string.find_next) { step(1) }, square(dp(36)))
        }, fullWidth(dp(heightDp / 2)))
        addView(context.row {
            setPadding(dp(4), dp(3), dp(6), dp(3))
            addView(option("Aa", R.string.find_exact, { it.exact }) { copy(exact = !exact) }, square(dp(36)))
            addView(option("[ab]", R.string.find_whole, { it.whole }) { copy(whole = !whole) }, square(dp(36)).apply { marginEnd = dp(4) })
            addView(field(replaces = true).also { replacementField = it }, stretched(MATCH))
            addView(button(R.string.replace_one, STYLE_ACTION) { replaceOne() }, wrapped(MATCH).apply { marginStart = dp(6) })
            addView(button(R.string.replace_all, STYLE_ENTER, ::replaceAll), wrapped(MATCH).apply { marginStart = dp(4) })
        }, fullWidth(dp(heightDp / 2)))
        showFields()
    }

    private fun icon(icon: Int, name: Int, onClick: () -> Unit) =
        context.panelIcon(icon, name, palette.barText).apply { setOnClickListener { onClick() } }

    private fun field(replaces: Boolean) = context.textView("", 15f, host.keyFont, palette.keyText) {
        setFittingTextSize(15f)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPadding(dp(12), 0, dp(12), 0)
        onTap(host) {
            replacing = replaces
            showFields()
        }
    }

    private fun option(sign: String, name: Int, isOn: (TextFind.Options) -> Boolean, change: TextFind.Options.() -> TextFind.Options) =
        context.textView(sign, 13f, host.labelFont) {
            setFittingTextSize(13f)
            gravity = Gravity.CENTER
            contentDescription = context.getString(name)
            fun paint() {
                isSelected = isOn(options)
                setTextColor(if (isSelected) palette.keyEnterText else palette.barText)
                background = if (isSelected) context.roundedBox(palette.keyEnterBg, 16) else null
            }
            paint()
            onTap(host) {
                options = options.change()
                paint()
                host.tooltip.flash(this, context.getString(name), 1200L)
                find()
            }
        }

    private fun button(name: Int, style: Int, onClick: (View) -> Unit) = context.textView(context.getString(name), 13f, host.labelFont) {
        setFittingTextSize(13f)
        gravity = Gravity.CENTER
        setTextColor(if (style == STYLE_ENTER) palette.keyEnterText else palette.keyText)
        background = host.keyBackground(style)
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { onClick(it) }
    }

    private fun showFields() {
        wordsField?.show(words, R.string.find_hint, isActive = !replacing)
        replacementField?.show(replacement, if (options.regex) R.string.replace_hint_regex else R.string.replace_hint, isActive = replacing)
        count?.run {
            text = when {
                words.isEmpty() -> ""
                isWrong -> "!"
                else -> "${current + 1}/${places.size}"
            }
            contentDescription = if (isWrong) context.getString(R.string.find_regex_wrong) else null
        }
    }

    private fun TextView.show(typed: CharSequence, hint: Int, isActive: Boolean) {
        // What was typed last stays in sight.
        ellipsize = if (typed.isEmpty()) TextUtils.TruncateAt.END else TextUtils.TruncateAt.START
        text = typed.ifEmpty { context.getString(hint) }
        setTextColor(if (typed.isEmpty()) withAlpha(palette.keyText, 0x80) else palette.keyText)
        background = context.roundedBox(palette.keyBg, 16).apply { if (isActive) setStroke(dp(2), palette.keyEnterBg) }
    }

    private companion object {
        const val ROW_DP = 44
        const val MAX_SELECTED = 60
    }
}
