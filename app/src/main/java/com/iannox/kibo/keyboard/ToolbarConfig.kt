package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.R
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.PerApp

data class ToolbarTool(
    val id: String,
    val action: ToolAction,
    val title: Int,
    val iconRes: Int = 0,
    val textLabel: String? = null,
    /** Whether the toolbar shows it before the user says so. */
    val startsOn: Boolean = false
)

data class ToolbarItem(
    val tool: ToolbarTool,
    var enabled: Boolean
)

/** The toolbar's tools: which ones show, and in what order. An app can have a toolbar of its own. */
object ToolbarConfig {
    internal const val KEY = "toolbar_items_v1"
    internal const val KEY_BY_APP = "toolbar_items_by_app"
    internal const val KEY_HELD = "toolbar_held_tools"

    private const val MORE = "more"

    val ALL_TOOLS: List<ToolbarTool> = listOf(
        ToolbarTool("emoji", KeyboardTool.EMOJI, R.string.emoji, R.drawable.ic_key_emoji, startsOn = true),
        ToolbarTool("clipboard", KeyboardTool.CLIPBOARD, R.string.tool_clipboard, R.drawable.ic_tb_clipboard, startsOn = true),
        ToolbarTool("voice", KeyboardTool.VOICE, R.string.tool_voice, R.drawable.ic_tb_voice, startsOn = true),
        ToolbarTool("one_handed", KeyboardTool.ONE_HANDED, R.string.one_handed_mode, R.drawable.ic_tb_one_handed),
        ToolbarTool("floating", KeyboardTool.FLOATING, R.string.floating_keyboard, R.drawable.ic_tb_floating),
        ToolbarTool("resize", KeyboardTool.RESIZE, R.string.tool_resize, R.drawable.ic_tb_resize),
        ToolbarTool("incognito", KeyboardTool.INCOGNITO, R.string.incognito, R.drawable.ic_tb_incognito),
        ToolbarTool("themes", KeyboardTool.THEMES, R.string.tool_themes, R.drawable.ic_tb_theme),
        ToolbarTool("undo", EditorTool.UNDO, R.string.undo, R.drawable.ic_tb_undo, startsOn = true),
        ToolbarTool("redo", EditorTool.REDO, R.string.tool_redo, R.drawable.ic_tb_redo, startsOn = true),
        ToolbarTool("undo_history", KeyboardTool.UNDO_HISTORY, R.string.tool_undo_history, R.drawable.ic_tb_undo_history),
        ToolbarTool("stickers", KeyboardTool.STICKERS, R.string.stickers, R.drawable.ic_tb_stickers),
        ToolbarTool("symbols", KeyboardTool.SYMBOLS, R.string.tool_symbols, R.drawable.ic_tb_symbols),
        ToolbarTool("cursor_left", EditorTool.CURSOR_LEFT, R.string.tool_cursor_left, R.drawable.ic_tb_left),
        ToolbarTool("cursor_right", EditorTool.CURSOR_RIGHT, R.string.tool_cursor_right, R.drawable.ic_tb_right),
        ToolbarTool("line_up", EditorTool.LINE_UP, R.string.tool_line_up, R.drawable.ic_tb_up),
        ToolbarTool("line_down", EditorTool.LINE_DOWN, R.string.tool_line_down, R.drawable.ic_tb_down),
        ToolbarTool("select_mode", EditorTool.TOGGLE_SELECT, R.string.tool_select_mode, R.drawable.ic_tb_select_mode),
        ToolbarTool("select_word", EditorTool.SELECT_WORD, R.string.tool_select_word, R.drawable.ic_tb_select_word),
        ToolbarTool("select_all", EditorTool.SELECT_ALL, R.string.tool_select_all, R.drawable.ic_tb_select_all, startsOn = true),
        ToolbarTool("cut", EditorTool.CUT, R.string.tool_cut, R.drawable.ic_tb_cut),
        ToolbarTool("copy", EditorTool.COPY, R.string.copy, R.drawable.ic_tb_copy, startsOn = true),
        ToolbarTool("paste", EditorTool.PASTE, R.string.tool_paste, R.drawable.ic_tb_paste),
        ToolbarTool("forward_delete", EditorTool.FORWARD_DELETE, R.string.tool_forward_delete, textLabel = "del"),
        ToolbarTool("word_left", EditorTool.WORD_LEFT, R.string.tool_word_left, R.drawable.ic_tb_word_left),
        ToolbarTool("word_right", EditorTool.WORD_RIGHT, R.string.tool_word_right, R.drawable.ic_tb_word_right),
        ToolbarTool("line_start", EditorTool.LINE_START, R.string.tool_line_start, R.drawable.ic_tb_line_start),
        ToolbarTool("line_end", EditorTool.LINE_END, R.string.tool_line_end, R.drawable.ic_tb_line_end),
        ToolbarTool("find_replace", KeyboardTool.FIND_REPLACE, R.string.tool_find_replace, R.drawable.ic_tb_find),
        ToolbarTool("qr_code", KeyboardTool.QR_CODE, R.string.tool_qr, R.drawable.ic_tb_qr),
        ToolbarTool("bold", EditorTool.BOLD, R.string.format_bold, R.drawable.ic_tb_bold),
        ToolbarTool("italic", EditorTool.ITALIC, R.string.format_italic, R.drawable.ic_tb_italic),
        ToolbarTool("strikethrough", EditorTool.STRIKETHROUGH, R.string.format_strikethrough, R.drawable.ic_tb_strikethrough),
        ToolbarTool("settings", KeyboardTool.SETTINGS, R.string.tool_settings, R.drawable.ic_tb_settings),
        ToolbarTool(MORE, KeyboardTool.MORE, R.string.tool_more, R.drawable.ic_tb_more, startsOn = true)
    )

    private val TOOL_BY_ID: Map<String, ToolbarTool> = ALL_TOOLS.associateBy { it.id }

    /** All the others started on before there was [MORE] to find them in: who chose their tools back then keeps them. */
    private val STARTED_OFF = setOf("resize", "themes", "undo_history", "line_up", "line_down", "bold", "italic", "strikethrough")

    /** What is stored for each app with tools of its own. */
    private fun byApp(context: Context): Map<String, String> = PerApp.read(context, KEY_BY_APP) { it.ifEmpty { null } }

    fun apps(context: Context): Set<String> = byApp(context).keys

    /**
     * Every tool in the user's order, for [app] if it has its own; those an update added come last,
     * on if they start so.
     */
    fun items(context: Context, app: String? = null): MutableList<ToolbarItem> {
        // An app's are apart by a sign that does not end what is stored for it.
        val stored = app?.let { byApp(context)[it] }?.split(APP_SEP)
            ?: KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(',')
        val result = ArrayList<ToolbarItem>(ALL_TOOLS.size)
        val seenIds = HashSet<String>(ALL_TOOLS.size)
        for (token in stored) {
            val parts = token.split(':')
            if (parts.size != 2) continue
            val tool = TOOL_BY_ID[parts[0]] ?: continue
            if (seenIds.add(tool.id)) result.add(ToolbarItem(tool, parts[1] == "1"))
        }
        val chosenBeforeMore = seenIds.isNotEmpty() && MORE !in seenIds
        for (tool in ALL_TOOLS) {
            if (seenIds.add(tool.id)) result.add(ToolbarItem(tool, if (chosenBeforeMore) tool.id !in STARTED_OFF else tool.startsOn))
        }
        return result
    }

    /** The tools the toolbar shows in the app in front, in the user's order. */
    fun visibleTools(context: Context): List<ToolbarTool> = items(context, PerApp.front).filter { it.enabled }.map { it.tool }

    /** What [KeyboardTool.MORE] shows: all the others in the user's order, those the toolbar lacks first. */
    fun moreTools(context: Context): List<ToolbarTool> =
        items(context, PerApp.front).filter { it.tool.id != MORE }.sortedBy { it.enabled }.map { it.tool }

    /** For [app] alone, or for all those without tools of their own. */
    fun save(context: Context, items: List<ToolbarItem>, app: String? = null) {
        val serialized = items.map { "${it.tool.id}:${if (it.enabled) "1" else "0"}" }
        if (app == null) KiboPrefs.prefs(context).edit().putString(KEY, serialized.joinToString(",")).apply()
        else PerApp.write(context, KEY_BY_APP, byApp(context) + (app to serialized.joinToString(APP_SEP)))
    }

    /** [app] goes back to the tools of all the others. */
    fun forget(context: Context, app: String) = PerApp.write(context, KEY_BY_APP, byApp(context) - app)

    private val held = GivenTools(
        KEY_HELD,
        mapOf(
            "copy" to "cut", "cut" to "copy", "clipboard" to "paste", "paste" to "clipboard", "undo" to "redo", "redo" to "undo",
            "word_left" to "line_start", "word_right" to "line_end", "select_word" to "select_all"
        )
    )

    /** What each button does when held, by its id, in every app. Those left out show their name, or go on if they repeat. */
    fun heldTools(context: Context): Map<String, ToolbarTool> =
        if (KeyboardSettings.TOOLBAR_HOLD.get(context)) held.all(context) else emptyMap()

    fun changesHeld(context: Context): Boolean = held.isChanged(context)

    /** Null for nothing of its own. */
    fun hold(context: Context, button: ToolbarTool, tool: ToolbarTool?) = held.give(context, button.id, tool)

    private const val APP_SEP = ";"
}
