package com.iannox.kibo

import android.content.Context

data class ToolbarTool(
    val id: String,
    val action: ToolAction,
    val title: Int,
    val iconRes: Int = 0,
    val textLabel: String? = null
)

data class ToolbarItem(
    val tool: ToolbarTool,
    var enabled: Boolean
)

/** The toolbar's tools: which ones show, and in what order. */
object ToolbarConfig {
    internal const val KEY = "toolbar_items_v1"

    val ALL_TOOLS: List<ToolbarTool> = listOf(
        ToolbarTool("emoji", KeyboardTool.EMOJI, R.string.emoji, R.drawable.ic_key_emoji),
        ToolbarTool("clipboard", KeyboardTool.CLIPBOARD, R.string.tool_clipboard, R.drawable.ic_tb_clipboard),
        ToolbarTool("voice", KeyboardTool.VOICE, R.string.tool_voice, R.drawable.ic_tb_voice),
        ToolbarTool("one_handed", KeyboardTool.ONE_HANDED, R.string.one_handed_mode, R.drawable.ic_tb_one_handed),
        ToolbarTool("floating", KeyboardTool.FLOATING, R.string.floating_keyboard, R.drawable.ic_tb_floating),
        ToolbarTool("incognito", KeyboardTool.INCOGNITO, R.string.incognito, R.drawable.ic_tb_incognito),
        ToolbarTool("undo", EditorTool.UNDO, R.string.undo, R.drawable.ic_tb_undo),
        ToolbarTool("redo", EditorTool.REDO, R.string.tool_redo, R.drawable.ic_tb_redo),
        ToolbarTool("stickers", KeyboardTool.STICKERS, R.string.stickers, R.drawable.ic_tb_stickers),
        ToolbarTool("symbols", KeyboardTool.SYMBOLS, R.string.tool_symbols, R.drawable.ic_tb_symbols),
        ToolbarTool("cursor_left", EditorTool.CURSOR_LEFT, R.string.tool_cursor_left, R.drawable.ic_tb_left),
        ToolbarTool("cursor_right", EditorTool.CURSOR_RIGHT, R.string.tool_cursor_right, R.drawable.ic_tb_right),
        ToolbarTool("select_mode", EditorTool.TOGGLE_SELECT, R.string.tool_select_mode, R.drawable.ic_tb_select_mode),
        ToolbarTool("select_word", EditorTool.SELECT_WORD, R.string.tool_select_word, R.drawable.ic_tb_select_word),
        ToolbarTool("select_all", EditorTool.SELECT_ALL, R.string.tool_select_all, R.drawable.ic_tb_select_all),
        ToolbarTool("cut", EditorTool.CUT, R.string.tool_cut, R.drawable.ic_tb_cut),
        ToolbarTool("copy", EditorTool.COPY, R.string.copy, R.drawable.ic_tb_copy),
        ToolbarTool("paste", EditorTool.PASTE, R.string.tool_paste, R.drawable.ic_tb_paste),
        ToolbarTool("forward_delete", EditorTool.FORWARD_DELETE, R.string.tool_forward_delete, textLabel = "del"),
        ToolbarTool("word_left", EditorTool.WORD_LEFT, R.string.tool_word_left, R.drawable.ic_tb_word_left),
        ToolbarTool("word_right", EditorTool.WORD_RIGHT, R.string.tool_word_right, R.drawable.ic_tb_word_right),
        ToolbarTool("line_start", EditorTool.LINE_START, R.string.tool_line_start, R.drawable.ic_tb_line_start),
        ToolbarTool("line_end", EditorTool.LINE_END, R.string.tool_line_end, R.drawable.ic_tb_line_end),
        ToolbarTool("settings", KeyboardTool.SETTINGS, R.string.tool_settings, R.drawable.ic_tb_settings)
    )

    private val TOOL_BY_ID: Map<String, ToolbarTool> = ALL_TOOLS.associateBy { it.id }

    /** Every tool in the user's order; those an update added come last, switched on. */
    fun items(context: Context): MutableList<ToolbarItem> {
        val result = ArrayList<ToolbarItem>(ALL_TOOLS.size)
        val seenIds = HashSet<String>(ALL_TOOLS.size)
        for (token in KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(',')) {
            val parts = token.split(':')
            if (parts.size != 2) continue
            val tool = TOOL_BY_ID[parts[0]] ?: continue
            if (seenIds.add(tool.id)) result.add(ToolbarItem(tool, parts[1] == "1"))
        }
        for (tool in ALL_TOOLS) {
            if (seenIds.add(tool.id)) result.add(ToolbarItem(tool, true))
        }
        return result
    }

    /** The tools the toolbar shows, in the user's order. */
    fun visibleTools(context: Context): List<ToolbarTool> = items(context).filter { it.enabled }.map { it.tool }

    fun save(context: Context, items: List<ToolbarItem>) {
        val serialized = items.joinToString(",") { "${it.tool.id}:${if (it.enabled) "1" else "0"}" }
        KiboPrefs.prefs(context).edit().putString(KEY, serialized).apply()
    }
}
