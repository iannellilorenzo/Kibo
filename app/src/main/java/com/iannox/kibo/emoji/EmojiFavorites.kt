package com.iannox.kibo.emoji

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.CommitText
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.wrapped
import com.iannox.kibo.writing.TextScan

/** The emoji the user keeps at hand, alone or several in a row. */
internal object EmojiFavorites {
    const val KEY = "favorite_emoji"
    const val MAX_IN_A_ROW = 12
    private const val MAX = 40

    fun all(context: Context): List<String> =
        KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(SEP).filter { it.isNotEmpty() }

    /** Puts [new] in the place of [old], or after all the others for a null one. The words of several in a row go with them. */
    fun put(context: Context, new: String, old: String? = null) {
        val others = all(context) - new
        val at = if (old == null) -1 else others.indexOf(old)
        store(context, if (at == -1) others.takeLast(MAX - 1) + new else others.map { if (it == old) new else it })
        // An emoji alone keeps its words, in this row or not.
        if (old != null && old != new && isSeveral(old)) EmojiWords.move(context, old, new)
    }

    /** Whether [emoji] is more than one. */
    fun isSeveral(emoji: String): Boolean = TextScan.characters(emoji).size > 1

    fun remove(context: Context, emoji: String) = store(context, all(context) - emoji)

    fun moveEarlier(context: Context, emoji: String) {
        val emojis = all(context).toMutableList()
        val at = emojis.indexOf(emoji)
        if (at < 1) return
        emojis.add(at - 1, emojis.removeAt(at))
        store(context, emojis)
    }

    private fun store(context: Context, emojis: List<String>) =
        KiboPrefs.prefs(context).edit().putString(KEY, emojis.joinToString(SEP)).apply()
}

/**
 * The [EmojiFavorites] over the emoji grid: a tap writes one, holding one changes it. While one is
 * being put together, the emoji picked in the grid go to it and not to the app.
 */
internal class EmojiFavoritesRow(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    private sealed interface Mode {
        data object Browsing : Mode
        /** [old] is the one that changes, null for a new one. */
        class Writing(val old: String?, val emojis: MutableList<String>) : Mode
        class Held(val favorite: String) : Mode
    }

    private var mode: Mode = Mode.Browsing
    private var row: LinearLayout? = null

    /** What starts the first favorite, there only while the row has nothing to show. */
    var addButton: View? = null

    fun build(): View {
        mode = Mode.Browsing
        return context.row { setPadding(dp(4), dp(3), dp(4), dp(3)) }.also {
            row = it
            show()
        }
    }

    /** Whether [emoji] went to the favorite being put together. */
    fun takes(emoji: String): Boolean {
        val emojis = (mode as? Mode.Writing)?.emojis ?: return false
        if (emojis.size < EmojiFavorites.MAX_IN_A_ROW) {
            emojis += emoji
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            show()
        } else {
            host.haptic(HapticFeedbackConstants.REJECT)
        }
        return true
    }

    /** The grid goes, and what is picked elsewhere is for the app. */
    fun stopWriting() {
        mode = Mode.Browsing
    }

    private fun switchTo(mode: Mode) {
        this.mode = mode
        show()
    }

    fun startWriting() = switchTo(Mode.Writing(null, ArrayList()))

    private fun show() {
        val row = row ?: return
        row.removeAllViews()
        row.isVisible = mode != Mode.Browsing || EmojiFavorites.all(context).isNotEmpty()
        addButton?.isVisible = !row.isVisible
        when (val mode = mode) {
            Mode.Browsing -> row.addFavorites()
            is Mode.Writing -> row.addWriting(mode)
            is Mode.Held -> row.addHeld(mode.favorite)
        }
    }

    private fun LinearLayout.addFavorites() {
        val favorites = EmojiFavorites.all(context)
        addView(scrolling(favorites.map { favorite ->
            chip(favorite).apply {
                background = context.roundedBox(palette.keyBg, 16)
                onTap(host) { host.perform(CommitText(favorite)) }
                setOnLongClickListener {
                    host.haptic(HapticFeedbackConstants.LONG_PRESS)
                    // Later: the one held is still handling its touch.
                    post { switchTo(Mode.Held(favorite)) }
                    true
                }
            }
        }), stretched(MATCH))
        addIcon(R.drawable.ic_sticker_add, R.string.emoji_favorites_add, ::startWriting)
    }

    private fun LinearLayout.addWriting(writing: Mode.Writing) {
        val emojis = writing.emojis
        addIcon(R.drawable.ic_set_close, R.string.cancel) { switchTo(Mode.Browsing) }
        if (emojis.isEmpty()) {
            addView(hint(R.string.emoji_favorites_pick), stretched(MATCH))
            return
        }
        addView(scrolling(listOf(chip(emojis.joinToString("")))).apply { post { fullScroll(View.FOCUS_RIGHT) } }, stretched(MATCH))
        addIcon(R.drawable.ic_key_backspace, R.string.delete) {
            emojis.removeAt(emojis.lastIndex)
            show()
        }
        addIcon(R.drawable.ic_key_enter_done, R.string.emoji_favorites_keep) {
            EmojiFavorites.put(context, emojis.joinToString(""), writing.old)
            switchTo(Mode.Browsing)
        }
    }

    private fun LinearLayout.addHeld(favorite: String) {
        addIcon(R.drawable.ic_set_close, R.string.cancel) { switchTo(Mode.Browsing) }
        addView(scrolling(listOf(chip(favorite))), stretched(MATCH))
        addIcon(R.drawable.ic_tb_left, R.string.emoji_favorites_earlier) {
            EmojiFavorites.moveEarlier(context, favorite)
            switchTo(Mode.Browsing)
        }
        addIcon(R.drawable.ic_sticker_words, R.string.emoji_words) { EmojiWordsActivity.open(context, favorite, backToPanel = true) }
        addIcon(R.drawable.ic_sticker_edit, R.string.emoji_favorites_change) { switchTo(Mode.Writing(favorite, TextScan.characters(favorite).toMutableList())) }
        addIcon(R.drawable.ic_sugg_remove, R.string.emoji_favorites_remove) {
            EmojiFavorites.remove(context, favorite)
            switchTo(Mode.Browsing)
        }
    }

    private fun LinearLayout.addIcon(icon: Int, name: Int, onClick: () -> Unit) =
        addView(context.panelIcon(icon, name, palette.barText).apply { onTap(host, onClick) }, LinearLayout.LayoutParams(dp(40), MATCH))

    private fun scrolling(chips: List<View>) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(context.row { for (chip in chips) addView(chip, wrapped(MATCH).apply { marginEnd = dp(6) }) })
    }

    /** As large as in the grid, whatever the system's font size. */
    private fun chip(emojis: String) = context.textView(emojis, 0f, color = palette.keyText) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(20).toFloat())
        gravity = Gravity.CENTER
        maxLines = 1
        setPadding(dp(10), 0, dp(10), 0)
    }

    private fun hint(text: Int) = context.textView(context.getString(text), 13f, color = palette.barText) {
        shrinkToFit(maxSp = 13, lines = 2)
        gravity = Gravity.CENTER_VERTICAL
        ellipsize = TextUtils.TruncateAt.END
        alpha = 0.7f
        setPadding(dp(8), 0, dp(8), 0)
    }

    companion object {
        const val HEIGHT_DP = 42
    }
}
