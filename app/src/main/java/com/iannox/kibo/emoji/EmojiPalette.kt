package com.iannox.kibo.emoji

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeProvider
import com.iannox.kibo.R
import com.iannox.kibo.ui.SearchQuery
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fittingTextPx
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** Emoji from assets/emoji.txt, generated from Unicode's emoji-test.txt in the order keyboards use. */
object EmojiData {

    private val CATEGORY_NAMES = mapOf(
        "Smileys & people" to R.string.emoji_smileys,
        "Animals & nature" to R.string.emoji_animals,
        "Food & drink" to R.string.emoji_food,
        "Activities" to R.string.emoji_activities,
        "Travel & places" to R.string.emoji_travel,
        "Objects" to R.string.emoji_objects,
        "Symbols" to R.string.emoji_symbols,
        "Flags" to R.string.emoji_flags
    )

    /** Each emoji is its default form followed by its skin tones, if it has any. */
    class Category(val name: Int, val icon: String, val emoji: List<List<String>>)

    @Volatile
    private var loaded: List<Category>? = null

    /** Parsed once; emoji the system font cannot draw yet are left out rather than shown as boxes. */
    fun categories(context: Context): List<Category> = loaded ?: synchronized(this) {
        loaded ?: load(context.applicationContext).also { loaded = it }
    }

    private fun load(context: Context): List<Category> {
        val paint = Paint()
        return try {
            context.assets.open("emoji.txt").bufferedReader().useLines { lines ->
                lines.mapNotNull { line ->
                    val cols = line.split('\t')
                    if (cols.size != 3) return@mapNotNull null
                    val name = CATEGORY_NAMES[cols[0]] ?: return@mapNotNull null
                    val emoji = cols[2].split(' ').map { it.split(',') }.filter { paint.hasGlyph(it[0]) }
                    Category(name, cols[1], emoji)
                }.toList()
            }
        } catch (_: IOException) {
            emptyList()
        }
    }

    @Volatile
    private var formsByEmoji: Map<String, List<String>>? = null

    /** All forms of [emoji], default first, whichever of them it is; just itself if it has no tones. */
    fun formsOf(context: Context, emoji: String): List<String> {
        val forms = formsByEmoji ?: synchronized(this) {
            formsByEmoji ?: HashMap<String, List<String>>().also { map ->
                for (category in categories(context)) for (forms in category.emoji) {
                    if (forms.size > 1) forms.forEach { map[it] = forms }
                }
                formsByEmoji = map
            }
        }
        return forms[emoji] ?: listOf(emoji)
    }

    /**
     * The form of an emoji to show and write: the tone last picked for it, else the default
     * tone (an index into its forms, 0 for none). [forms] are the emoji's forms, default first.
     */
    fun toned(forms: List<String>, picked: Map<String, String>, defaultTone: Int): String =
        picked[forms[0]] ?: forms.getOrNull(defaultTone) ?: forms[0]

    fun toned(context: Context, emoji: String): String =
        toned(formsOf(context, emoji), EmojiSettings.getEmojiTones(context), EmojiSettings.EMOJI_DEFAULT_TONE.get(context))

    private val toneModifiers = 0x1F3FB..0x1F3FF

    /** The CLDR name of [emoji] in [lang], or in English, with its skin tone after a colon. */
    fun nameOf(context: Context, lang: String, emoji: String): String? {
        val base = formsOf(context, emoji)[0]
        val tone = emoji.codePoints().filter { it in toneModifiers }.findFirst()
        for (l in listOf(lang, "EN").distinct()) {
            val names = index(context, l).names
            val name = names[base] ?: continue
            if (!tone.isPresent) return name
            val toneName = names[String(Character.toChars(tone.asInt))] ?: return name
            return "$name: $toneName"
        }
        return null
    }

    /** Names and keywords of every emoji in one language, from CLDR, folded for matching. */
    private class Index(
        val emoji: List<String>,
        val terms: List<List<String>>,
        val exact: Map<String, String>,
        val names: Map<String, String>,
    )

    private val indexes = ConcurrentHashMap<String, Index>()
    private val loading = ConcurrentHashMap.newKeySet<String>()

    private fun index(context: Context, lang: String): Index =
        indexes[lang] ?: synchronized(indexes) {
            indexes.getOrPut(lang) { loadIndex(context.applicationContext, lang) }
        }

    private fun loadIndex(context: Context, lang: String): Index {
        val drawable = categories(context).flatMapTo(HashSet()) { cat -> cat.emoji.map { it[0] } }
        val emoji = ArrayList<String>()
        val terms = ArrayList<List<String>>()
        val names = HashMap<String, String>()
        try {
            context.assets.open("emoji_keywords/${lang.lowercase()}.txt").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val cols = line.split('\t')
                    if (cols.size != 3) continue
                    // Skin tone modifiers are named for the tooltips but never offered on their own.
                    names[cols[0]] = cols[1]
                    if (cols[0] !in drawable) continue
                    emoji.add(cols[0])
                    terms.add((listOf(cols[1]) + cols[2].split('|')).filter { it.isNotEmpty() }.map(SearchQuery::fold))
                }
            }
        } catch (_: IOException) {
        }
        // A word names an emoji when it is its name; failing that, when it is one of its keywords.
        val exact = HashMap<String, String>()
        for (i in emoji.indices) terms[i].firstOrNull()?.let { exact.putIfAbsent(it, emoji[i]) }
        for (i in emoji.indices) terms[i].drop(1).forEach { exact.putIfAbsent(it, emoji[i]) }
        return Index(emoji, terms, exact, names)
    }

    /** Loads [lang]'s keywords off the main thread, for [emojiFor] to answer from then on. */
    fun preload(context: Context, lang: String) {
        if (indexes.containsKey(lang) || !loading.add(lang)) return
        val app = context.applicationContext
        Thread {
            index(app, lang)
            loading.remove(lang)
        }.start()
    }

    /** The emoji a whole typed [word] names, if its language's keywords are loaded yet. */
    fun emojiFor(context: Context, lang: String, word: String): String? {
        if (word.length < 3) return null
        val index = indexes[lang] ?: run {
            preload(context, lang)
            return null
        }
        return index.exact[SearchQuery.fold(word)]
    }

    /**
     * Emoji whose name or keywords start with [query], exact matches first, then in keyboard
     * order. English keywords follow the language's own, as many people search in English.
     */
    fun search(context: Context, lang: String, query: String, limit: Int = 48): List<String> {
        val q = SearchQuery.fold(query.trim())
        if (q.isEmpty()) return emptyList()
        val found = LinkedHashSet<String>()
        for (l in listOf(lang, "EN").distinct()) {
            val index = index(context, l)
            val ranked = index.emoji.indices.mapNotNull { i ->
                val rank = index.terms[i].minOfOrNull { term ->
                    when {
                        term == q -> 0
                        term.startsWith(q) -> 1
                        term.split(' ').any { it.startsWith(q) } -> 2
                        else -> 3
                    }
                } ?: 3
                if (rank < 3) rank to i else null
            }.sortedWith(compareBy({ it.first }, { it.second }))
            ranked.mapTo(found) { index.emoji[it.second] }
            if (found.size >= limit) break
        }
        return found.take(limit)
    }
}

/**
 * All categories as one tall grid inside a ScrollView, drawn only where it is visible: two
 * thousand emoji as TextViews would make the panel slow to open.
 */
class EmojiGridView(context: Context) : View(context) {

    var onPick: ((String) -> Unit)? = null

    /** One of an emoji's forms was picked by name, rather than the one shown. */
    var onPickForm: ((forms: List<String>, form: String) -> Unit)? = null

    /** Long press on an emoji: its forms (just itself without skin tones) and the cell, in this view's coordinates. */
    var onLongPress: ((List<String>, Rect) -> Unit)? = null

    /** The finger that long pressed an emoji is lifted. */
    var onLongPressEnd: (() -> Unit)? = null

    /** The skin tone last picked for an emoji, shown and written in place of its default form. */
    var tones: Map<String, String> = emptyMap()
        set(value) {
            field = value
            invalidate()
        }

    /** The skin tone, as an index into an emoji's forms, of emoji no tone was picked for. */
    var defaultTone = 0
        set(value) {
            field = value
            invalidate()
        }

    /** How many rows the first section, of the recent ones, may take; 0 for as many as it needs. */
    var recentRows = 0
        set(value) {
            field = value
            requestLayout()
        }

    private class Section(val title: String, private val all: List<List<String>>) {
        var top = 0
        var rows = 0
            private set
        /** Those on show. */
        var emoji = all
            private set

        fun layOut(cols: Int, maxRows: Int) {
            emoji = if (maxRows > 0) all.take(cols * maxRows) else all
            // An empty section keeps one row, for the hint saying what will fill it.
            rows = ((emoji.size + cols - 1) / cols).coerceAtLeast(1)
        }
    }

    private var sections: List<Section> = emptyList()
    private var emptyHint = ""
    private var cols = 9
    private var cellPx = 1
    private val headerPx = dp(30)
    private val minCellPx = dp(44)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.fittingTextPx(12f)
        isFakeBoldText = true
        letterSpacing = 0.05f
    }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellRect = RectF()
    private val clip = Rect()

    private var pressedSection = -1
    private var pressedIndex = -1
    private var downX = 0f
    private var downY = 0f
    private var longPressFired = false
    private val longPress = Runnable {
        val forms = sections.getOrNull(pressedSection)?.emoji?.getOrNull(pressedIndex) ?: return@Runnable
        longPressFired = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress?.invoke(if (forms.size > 1) forms else listOf(toned(forms)), cellBounds(pressedSection, pressedIndex))
    }

    fun setContent(categories: List<EmojiData.Category>, textColor: Int, pressColor: Int, emptyHint: String) {
        sections = categories.map { Section(context.getString(it.name), it.emoji) }
        this.emptyHint = emptyHint
        headerPaint.color = textColor
        headerPaint.alpha = 160
        pressPaint.color = pressColor
        requestLayout()
        invalidate()
    }

    fun toned(forms: List<String>): String = EmojiData.toned(forms, tones, defaultTone)

    fun sectionTop(index: Int): Int = sections.getOrNull(index)?.top ?: 0

    /** The section showing at [y], counting one whose header has scrolled out as still showing. */
    fun sectionAt(y: Int): Int = sections.indexOfLast { it.top <= y }.coerceAtLeast(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        cols = (width / minCellPx).coerceIn(6, 12)
        cellPx = (width / cols).coerceAtLeast(1)
        emojiPaint.textSize = cellPx * 0.62f
        var y = 0
        for ((i, section) in sections.withIndex()) {
            section.top = y
            section.layOut(cols, maxRows = if (i == 0) recentRows else 0)
            y += headerPx + section.rows * cellPx
        }
        setMeasuredDimension(width, y)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.getClipBounds(clip)
        val emojiBaseline = cellPx / 2f - (emojiPaint.ascent() + emojiPaint.descent()) / 2f
        for ((s, section) in sections.withIndex()) {
            val gridTop = section.top + headerPx
            if (gridTop + section.rows * cellPx < clip.top || section.top > clip.bottom) continue
            canvas.drawText(section.title.uppercase(), dp(10).toFloat(), section.top + headerPx * 0.68f, headerPaint)
            if (section.emoji.isEmpty()) {
                canvas.drawText(emptyHint, dp(10).toFloat(), gridTop + cellPx / 2f, headerPaint)
                continue
            }
            val firstRow = ((clip.top - gridTop) / cellPx).coerceAtLeast(0)
            val lastRow = ((clip.bottom - gridTop) / cellPx).coerceAtMost(section.rows - 1)
            for (row in firstRow..lastRow) {
                for (col in 0 until cols) {
                    val i = row * cols + col
                    val emoji = section.emoji.getOrNull(i) ?: break
                    val left = col * cellPx.toFloat()
                    val top = (gridTop + row * cellPx).toFloat()
                    if (s == pressedSection && i == pressedIndex) {
                        cellRect.set(left + dp(2), top + dp(2), left + cellPx - dp(2), top + cellPx - dp(2))
                        canvas.drawRoundRect(cellRect, dp(10).toFloat(), dp(10).toFloat(), pressPaint)
                    }
                    canvas.drawText(toned(emoji), left + cellPx / 2f, top + emojiBaseline, emojiPaint)
                }
            }
        }
    }

    // The parent ScrollView steals drags and cancels this gesture; taps and holds stay here.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                longPressFired = false
                setPressedCell(event.x, event.y)
                if (pressedSection >= 0) {
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) clearPressed()
            }
            MotionEvent.ACTION_UP -> {
                val emoji = sections.getOrNull(pressedSection)?.emoji?.getOrNull(pressedIndex)
                if (emoji != null && !longPressFired) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onPick?.invoke(toned(emoji))
                }
                if (longPressFired) onLongPressEnd?.invoke()
                clearPressed()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (longPressFired) onLongPressEnd?.invoke()
                clearPressed()
            }
        }
        return true
    }

    private fun setPressedCell(x: Float, y: Float) {
        val cell = cellAt(x, y)
        pressedSection = cell?.let(::sectionOf) ?: -1
        pressedIndex = cell?.let(::indexOf) ?: -1
        if (cell != null) invalidate()
    }

    // A cell is named by its section and its place there, packed in an int as a virtual view id.
    private fun cellId(section: Int, index: Int) = (section shl 16) or index
    private fun sectionOf(cell: Int) = cell shr 16
    private fun indexOf(cell: Int) = cell and 0xFFFF

    /** The emoji at ([x], [y]), if there is one. */
    internal fun cellAt(x: Float, y: Float): Int? {
        val s = sections.indexOfLast { it.top <= y }
        val section = sections.getOrNull(s) ?: return null
        val gridY = y.toInt() - section.top - headerPx
        if (gridY < 0) return null
        val i = (gridY / cellPx) * cols + (x.toInt() / cellPx).coerceIn(0, cols - 1)
        return if (i < section.emoji.size) cellId(s, i) else null
    }

    internal fun formsAt(cell: Int): List<String>? = sections.getOrNull(sectionOf(cell))?.emoji?.getOrNull(indexOf(cell))

    internal fun cellBounds(cell: Int): Rect = cellBounds(sectionOf(cell), indexOf(cell))

    internal fun visibleCells(): List<Int> {
        val visible = Rect()
        if (!getLocalVisibleRect(visible)) return emptyList()
        return sections.flatMapIndexed { s, section ->
            val gridTop = section.top + headerPx
            val first = ((visible.top - gridTop) / cellPx).coerceAtLeast(0) * cols
            val end = (((visible.bottom - gridTop + cellPx - 1) / cellPx) * cols).coerceAtMost(section.emoji.size)
            (first until end).map { cellId(s, it) }
        }
    }

    private val accessibility = EmojiGridAccessibility(this)

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = accessibility

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        accessibility.onHover(event) || super.dispatchHoverEvent(event)

    private fun clearPressed() {
        removeCallbacks(longPress)
        if (pressedSection >= 0) invalidate()
        pressedSection = -1
        pressedIndex = -1
    }

    private fun cellBounds(s: Int, i: Int): Rect {
        val left = (i % cols) * cellPx
        val top = sections[s].top + headerPx + (i / cols) * cellPx
        return Rect(left, top, left + cellPx, top + cellPx)
    }
}
