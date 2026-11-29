package com.iannox.kibo

import android.content.Context
import android.content.SharedPreferences

object KiboPrefs {
    private const val PREFS_NAME = "kibo_prefs"
    private const val KEY_APPEARANCE_LOCKED = "appearance_locked"
    private const val KEY_TOOLBAR_LOCKED = "toolbar_locked"
    private const val KEY_LAYOUT_LOCKED = "layout_locked"
    private const val KEY_TYPING_LOCKED = "typing_locked"

    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_KEY_BORDERS = "key_borders"
    private const val KEY_KEY_PREVIEW = "key_preview"

    private const val KEY_TOOLBAR_ENABLED = "toolbar_enabled"
    private const val KEY_TOOLBAR_MULTI_ROW = "toolbar_multi_row"
    private const val KEY_TOOLBAR_ITEMS = "toolbar_items_v1"

    private const val KEY_AUTO_CAPS = "auto_caps"
    private const val KEY_NUMBER_ROW = "number_row"
    private const val KEY_KEY_HEIGHT_DP = "key_height_dp"
    private const val KEY_SPLIT_LANDSCAPE = "split_landscape"
    private const val KEY_BACKSPACE_CHAR_SPEED_MS = "backspace_char_speed_ms"
    private const val KEY_BACKSPACE_BY_WORD = "backspace_by_word"
    private const val KEY_BACKSPACE_WORD_SPEED_MS = "backspace_word_speed_ms"
    private const val KEY_LONG_PRESS_DELAY_MS = "long_press_delay_ms"

    private const val KEY_HAPTIC_ENABLED = "haptic_enabled"
    private const val KEY_HAPTIC_MUTE_DND = "haptic_mute_dnd"
    private const val KEY_HAPTIC_MUTE_VIBRATE = "haptic_mute_vibrate"
    private const val KEY_HAPTIC_MUTE_SILENT = "haptic_mute_silent"

    const val THEME_DARK = 0
    const val THEME_AMOLED = 1
    const val THEME_LIGHT = 2
    const val THEME_DYNAMIC = 3

    const val MIN_KEY_HEIGHT_DP = 38
    const val MAX_KEY_HEIGHT_DP = 66
    const val DEFAULT_KEY_HEIGHT_DP = 52

    const val MIN_LONG_PRESS_MS = 50
    const val MAX_LONG_PRESS_MS = 300
    const val DEFAULT_LONG_PRESS_MS = 220

    const val MIN_CHAR_DELETE_MS = 15
    const val MAX_CHAR_DELETE_MS = 120
    const val DEFAULT_CHAR_DELETE_MS = 45

    const val MIN_WORD_DELETE_MS = 40
    const val MAX_WORD_DELETE_MS = 250
    const val DEFAULT_WORD_DELETE_MS = 90

    data class ToolbarTool(
        val id: String,
        val cmd: Int,
        val title: String,
        val iconRes: Int = 0,
        val textLabel: String? = null,
        val repeater: Boolean = false
    )

    data class ToolbarItemConfig(
        val tool: ToolbarTool,
        var enabled: Boolean
    )

    val ALL_TOOLBAR_TOOLS: List<ToolbarTool> = listOf(
        ToolbarTool("clipboard", KeyboardView.CMD_CLIPBOARD_PANEL, "Clipboard history", R.drawable.ic_tb_clipboard),
        ToolbarTool("undo", KiboImeService.CMD_UNDO, "Undo", R.drawable.ic_tb_undo),
        ToolbarTool("redo", KiboImeService.CMD_REDO, "Redo", R.drawable.ic_tb_redo),
        ToolbarTool("cursor_left", KiboImeService.CMD_CURSOR_LEFT, "Move cursor left", R.drawable.ic_tb_left, repeater = true),
        ToolbarTool("cursor_right", KiboImeService.CMD_CURSOR_RIGHT, "Move cursor right", R.drawable.ic_tb_right, repeater = true),
        ToolbarTool("select_mode", KiboImeService.CMD_TOGGLE_SELECT, "Selection anchor mode", R.drawable.ic_tb_select_mode),
        ToolbarTool("select_word", KiboImeService.CMD_SELECT_WORD, "Select current word", R.drawable.ic_tb_select_word),
        ToolbarTool("select_all", KiboImeService.CMD_SELECT_ALL, "Select all", R.drawable.ic_tb_select_all),
        ToolbarTool("cut", KiboImeService.CMD_CUT, "Cut", R.drawable.ic_tb_cut),
        ToolbarTool("copy", KiboImeService.CMD_COPY, "Copy", R.drawable.ic_tb_copy),
        ToolbarTool("paste", KiboImeService.CMD_PASTE, "Paste", R.drawable.ic_tb_paste),
        ToolbarTool("forward_delete", KiboImeService.CMD_FORWARD_DELETE, "Forward delete", textLabel = "Del", repeater = true),
        ToolbarTool("word_left", KiboImeService.CMD_WORD_LEFT, "Previous word", R.drawable.ic_tb_word_left),
        ToolbarTool("word_right", KiboImeService.CMD_WORD_RIGHT, "Next word", R.drawable.ic_tb_word_right),
        ToolbarTool("line_start", KiboImeService.CMD_LINE_START, "Start of line", R.drawable.ic_tb_line_start),
        ToolbarTool("line_end", KiboImeService.CMD_LINE_END, "End of line", R.drawable.ic_tb_line_end),
        ToolbarTool("settings", KiboImeService.CMD_OPEN_SETTINGS, "Kibo settings", R.drawable.ic_tb_settings)
    )

    private val TOOL_BY_ID: Map<String, ToolbarTool> = ALL_TOOLBAR_TOOLS.associateBy { it.id }

    private fun prefs(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAppearanceGroupLocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APPEARANCE_LOCKED, false)

    fun setAppearanceGroupLocked(context: Context, locked: Boolean) {
        prefs(context).edit().putBoolean(KEY_APPEARANCE_LOCKED, locked).apply()
    }

    fun isToolbarGroupLocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TOOLBAR_LOCKED, false)

    fun setToolbarGroupLocked(context: Context, locked: Boolean) {
        prefs(context).edit().putBoolean(KEY_TOOLBAR_LOCKED, locked).apply()
    }

    fun isLayoutGroupLocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LAYOUT_LOCKED, false)

    fun setLayoutGroupLocked(context: Context, locked: Boolean) {
        prefs(context).edit().putBoolean(KEY_LAYOUT_LOCKED, locked).apply()
    }

    fun isTypingGroupLocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TYPING_LOCKED, false)

    fun setTypingGroupLocked(context: Context, locked: Boolean) {
        prefs(context).edit().putBoolean(KEY_TYPING_LOCKED, locked).apply()
    }

    fun getThemeMode(context: Context): Int =
        prefs(context).getInt(KEY_THEME_MODE, THEME_DYNAMIC)
            .coerceIn(THEME_DARK, THEME_DYNAMIC)

    fun setThemeMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_THEME_MODE, mode.coerceIn(THEME_DARK, THEME_DYNAMIC)).apply()
    }

    fun isKeyBordersEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_KEY_BORDERS, false)

    fun setKeyBordersEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEY_BORDERS, enabled).apply()
    }

    fun isKeyPreviewEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_KEY_PREVIEW, true)

    fun setKeyPreviewEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEY_PREVIEW, enabled).apply()
    }

    fun isToolbarEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TOOLBAR_ENABLED, true)

    fun setToolbarEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TOOLBAR_ENABLED, enabled).apply()
    }

    fun isToolbarMultiRowEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TOOLBAR_MULTI_ROW, false)

    fun setToolbarMultiRowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TOOLBAR_MULTI_ROW, enabled).apply()
    }

    fun getToolbarConfig(context: Context): MutableList<ToolbarItemConfig> {
        val raw = prefs(context).getString(KEY_TOOLBAR_ITEMS, null)
        if (raw.isNullOrBlank()) {
            return ALL_TOOLBAR_TOOLS.map { ToolbarItemConfig(it, true) }.toMutableList()
        }
        val result = ArrayList<ToolbarItemConfig>(ALL_TOOLBAR_TOOLS.size)
        val seenIds = HashSet<String>(ALL_TOOLBAR_TOOLS.size)
        for (token in raw.split(',')) {
            val parts = token.split(':')
            if (parts.size != 2) continue
            val id = parts[0]
            val tool = TOOL_BY_ID[id] ?: continue
            if (seenIds.add(id)) {
                result.add(ToolbarItemConfig(tool, parts[1] == "1"))
            }
        }
        for (tool in ALL_TOOLBAR_TOOLS) {
            if (seenIds.add(tool.id)) {
                result.add(ToolbarItemConfig(tool, true))
            }
        }
        return result
    }

    fun saveToolbarConfig(context: Context, items: List<ToolbarItemConfig>) {
        val serialized = items.joinToString(",") { "${it.tool.id}:${if (it.enabled) "1" else "0"}" }
        prefs(context).edit().putString(KEY_TOOLBAR_ITEMS, serialized).apply()
    }

    fun resetToolbarConfig(context: Context): MutableList<ToolbarItemConfig> {
        prefs(context).edit().remove(KEY_TOOLBAR_ITEMS).apply()
        return getToolbarConfig(context)
    }

    fun isAutoCapsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CAPS, false)

    fun setAutoCapsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CAPS, enabled).apply()
        syncToRust(context)
    }

    fun isNumberRowEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NUMBER_ROW, false)

    fun setNumberRowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NUMBER_ROW, enabled).apply()
    }

    fun getKeyHeightDp(context: Context): Int =
        prefs(context).getInt(KEY_KEY_HEIGHT_DP, DEFAULT_KEY_HEIGHT_DP)
            .coerceIn(MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP)

    fun setKeyHeightDp(context: Context, heightDp: Int) {
        val clamped = heightDp.coerceIn(MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP)
        prefs(context).edit().putInt(KEY_KEY_HEIGHT_DP, clamped).apply()
    }

    fun isSplitLandscapeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPLIT_LANDSCAPE, true)

    fun setSplitLandscapeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPLIT_LANDSCAPE, enabled).apply()
    }

    fun getBackspaceCharSpeedMs(context: Context): Int =
        prefs(context).getInt(KEY_BACKSPACE_CHAR_SPEED_MS, DEFAULT_CHAR_DELETE_MS)
            .coerceIn(MIN_CHAR_DELETE_MS, MAX_CHAR_DELETE_MS)

    fun setBackspaceCharSpeedMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_CHAR_DELETE_MS, MAX_CHAR_DELETE_MS)
        prefs(context).edit().putInt(KEY_BACKSPACE_CHAR_SPEED_MS, clamped).apply()
    }

    fun isBackspaceByWordEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BACKSPACE_BY_WORD, false)

    fun setBackspaceByWordEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BACKSPACE_BY_WORD, enabled).apply()
        syncToRust(context)
    }

    fun getBackspaceWordSpeedMs(context: Context): Int =
        prefs(context).getInt(KEY_BACKSPACE_WORD_SPEED_MS, DEFAULT_WORD_DELETE_MS)
            .coerceIn(MIN_WORD_DELETE_MS, MAX_WORD_DELETE_MS)

    fun setBackspaceWordSpeedMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_WORD_DELETE_MS, MAX_WORD_DELETE_MS)
        prefs(context).edit().putInt(KEY_BACKSPACE_WORD_SPEED_MS, clamped).apply()
    }

    fun getLongPressDelayMs(context: Context): Int =
        prefs(context).getInt(KEY_LONG_PRESS_DELAY_MS, DEFAULT_LONG_PRESS_MS)
            .coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS)

    fun setLongPressDelayMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS)
        prefs(context).edit().putInt(KEY_LONG_PRESS_DELAY_MS, clamped).apply()
    }

    fun isHapticEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_ENABLED, true)

    fun setHapticEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_ENABLED, enabled).apply()
    }

    fun isHapticMuteDndEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_MUTE_DND, true)

    fun setHapticMuteDndEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_MUTE_DND, enabled).apply()
    }

    fun isHapticMuteVibrateEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_MUTE_VIBRATE, false)

    fun setHapticMuteVibrateEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_MUTE_VIBRATE, enabled).apply()
    }

    fun isHapticMuteSilentEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_MUTE_SILENT, true)

    fun setHapticMuteSilentEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_MUTE_SILENT, enabled).apply()
    }

    fun syncToRust(context: Context) {
        KrustBridge.updateConfig(
            autoCaps = isAutoCapsEnabled(context),
            backspaceByWord = isBackspaceByWordEnabled(context),
            density = context.resources.displayMetrics.density
        )
    }
}