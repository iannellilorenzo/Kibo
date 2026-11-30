package com.iannox.kibo

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

object KiboPrefs {
    private const val PREFS_NAME = "kibo_prefs"
    private const val SEP = "\u001F"
    private const val ENTRY_SEP = "\u001E"

    private const val KEY_APPEARANCE_LOCKED = "appearance_locked"
    private const val KEY_TOOLBAR_LOCKED = "toolbar_locked"
    private const val KEY_CLIPBOARD_LOCKED = "clipboard_locked"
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
    private const val KEY_SYMBOLS_NUMBER_ROW = "symbols_number_row"
    private const val KEY_KEY_HEIGHT_DP = "key_height_dp"
    private const val KEY_SPLIT_LANDSCAPE = "split_landscape"
    private const val KEY_BACKSPACE_CHAR_SPEED_MS = "backspace_char_speed_ms"
    private const val KEY_BACKSPACE_BY_WORD = "backspace_by_word"
    private const val KEY_BACKSPACE_WORD_SPEED_MS = "backspace_word_speed_ms"
    private const val KEY_LONG_PRESS_DELAY_MS = "long_press_delay_ms"
    private const val KEY_NUMPAD_LONG_PRESS_MS = "numpad_long_press_ms"

    private const val KEY_HAPTIC_ENABLED = "haptic_enabled"
    private const val KEY_HAPTIC_MUTE_DND = "haptic_mute_dnd"
    private const val KEY_HAPTIC_MUTE_VIBRATE = "haptic_mute_vibrate"
    private const val KEY_HAPTIC_MUTE_SILENT = "haptic_mute_silent"

    private const val KEY_CUSTOM_SYM1_CHARS = "custom_sym1_chars_v1"
    private const val KEY_CUSTOM_SYM2_CHARS = "custom_sym2_chars_v1"
    private const val KEY_CUSTOM_LETTER_CHARS = "custom_letter_chars_v1"

    private const val KEY_CLIPBOARD_HISTORY = "clipboard_history_v4"
    private const val KEY_CLIPBOARD_MAX_ITEMS = "clipboard_max_items"
    private const val KEY_CLIPBOARD_TTL_MINUTES = "clipboard_ttl_minutes"
    private const val KEY_CLIPBOARD_PINNED_TTL_MINUTES = "clipboard_pinned_ttl_minutes"

    const val MIN_CLIPBOARD_ITEMS = 1
    const val MAX_CLIPBOARD_ITEMS = 50
    const val DEFAULT_CLIPBOARD_ITEMS = 20

    const val MIN_CLIPBOARD_TTL_MIN = 1
    const val MAX_CLIPBOARD_TTL_MIN = 120
    const val DEFAULT_CLIPBOARD_TTL_MIN = 10

    const val MIN_CLIPBOARD_PINNED_TTL_MIN = 15
    const val MAX_CLIPBOARD_PINNED_TTL_MIN = 1440
    const val DEFAULT_CLIPBOARD_PINNED_TTL_MIN = 120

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

    const val MIN_NUMPAD_LONG_PRESS_MS = 100
    const val MAX_NUMPAD_LONG_PRESS_MS = 600
    const val DEFAULT_NUMPAD_LONG_PRESS_MS = 280

    const val MIN_CHAR_DELETE_MS = 15
    const val MAX_CHAR_DELETE_MS = 120
    const val DEFAULT_CHAR_DELETE_MS = 45

    const val MIN_WORD_DELETE_MS = 40
    const val MAX_WORD_DELETE_MS = 250
    const val DEFAULT_WORD_DELETE_MS = 90

    const val DEFAULT_SYM1_CHARS = "@#€_&-+()*\"':;!?,.";
    const val DEFAULT_SYM2_CHARS = "~`|•√π÷×§Δ£¢¥^°={}\\%©®™✓[]<>";
    const val DEFAULT_LETTER_CHARS = "qwertyuiopasdfghjklzxcvbnm"

    data class ClipboardEntry(
        val id: Long,
        val text: String,
        val imageFileName: String? = null,
        val imageFingerprint: String? = null,
        val pinned: Boolean,
        val createdAtMs: Long
    ) {
        val isImage: Boolean get() = !imageFileName.isNullOrEmpty()
        val dedupeKey: String get() = if (isImage) "IMG:${imageFingerprint ?: imageFileName}" else "TXT:$text"
    }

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
        ToolbarTool("forward_delete", KiboImeService.CMD_FORWARD_DELETE, "Forward delete", textLabel = "del", repeater = true),
        ToolbarTool("word_left", KiboImeService.CMD_WORD_LEFT, "Previous word", R.drawable.ic_tb_word_left),
        ToolbarTool("word_right", KiboImeService.CMD_WORD_RIGHT, "Next word", R.drawable.ic_tb_word_right),
        ToolbarTool("line_start", KiboImeService.CMD_LINE_START, "Start of line", R.drawable.ic_tb_line_start),
        ToolbarTool("line_end", KiboImeService.CMD_LINE_END, "End of line", R.drawable.ic_tb_line_end),
        ToolbarTool("settings", KiboImeService.CMD_OPEN_SETTINGS, "Kibo settings", R.drawable.ic_tb_settings)
    )

    private val TOOL_BY_ID: Map<String, ToolbarTool> = ALL_TOOLBAR_TOOLS.associateBy { it.id }
    private var idSeed = System.nanoTime()

    @Synchronized
    private fun nextClipboardId(): Long {
        idSeed += 1L
        return idSeed
    }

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

    fun isClipboardGroupLocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLIPBOARD_LOCKED, false)

    fun setClipboardGroupLocked(context: Context, locked: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLIPBOARD_LOCKED, locked).apply()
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

    fun isSymbolsNumberRowEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SYMBOLS_NUMBER_ROW, true)

    fun setSymbolsNumberRowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYMBOLS_NUMBER_ROW, enabled).apply()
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

    fun getNumpadLongPressMs(context: Context): Int =
        prefs(context).getInt(KEY_NUMPAD_LONG_PRESS_MS, DEFAULT_NUMPAD_LONG_PRESS_MS)
            .coerceIn(MIN_NUMPAD_LONG_PRESS_MS, MAX_NUMPAD_LONG_PRESS_MS)

    fun setNumpadLongPressMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_NUMPAD_LONG_PRESS_MS, MAX_NUMPAD_LONG_PRESS_MS)
        prefs(context).edit().putInt(KEY_NUMPAD_LONG_PRESS_MS, clamped).apply()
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

    // --- Custom Key Layout with Automatic Swap ---

    fun getCustomSym1Chars(context: Context): String {
        val raw = prefs(context).getString(KEY_CUSTOM_SYM1_CHARS, null)
        return if (raw != null && raw.length == DEFAULT_SYM1_CHARS.length) raw else DEFAULT_SYM1_CHARS
    }

    fun getCustomSym2Chars(context: Context): String {
        val raw = prefs(context).getString(KEY_CUSTOM_SYM2_CHARS, null)
        return if (raw != null && raw.length == DEFAULT_SYM2_CHARS.length) raw else DEFAULT_SYM2_CHARS
    }

    fun getCustomLetterChars(context: Context): String {
        val raw = prefs(context).getString(KEY_CUSTOM_LETTER_CHARS, null)
        return if (raw != null && raw.length == DEFAULT_LETTER_CHARS.length) raw else DEFAULT_LETTER_CHARS
    }

    fun assignSymbolWithSwap(context: Context, page: Int, slotIndex: Int, newChar: Char) {
        val s1 = getCustomSym1Chars(context).toCharArray()
        val s2 = getCustomSym2Chars(context).toCharArray()
        val targetArr = if (page == 1) s1 else s2
        if (slotIndex !in targetArr.indices) return
        val oldChar = targetArr[slotIndex]
        if (oldChar == newChar) return

        val idxInS1 = s1.indexOf(newChar)
        val idxInS2 = s2.indexOf(newChar)
        if (idxInS1 != -1) {
            s1[idxInS1] = oldChar
        } else if (idxInS2 != -1) {
            s2[idxInS2] = oldChar
        }
        targetArr[slotIndex] = newChar

        prefs(context).edit()
            .putString(KEY_CUSTOM_SYM1_CHARS, String(s1))
            .putString(KEY_CUSTOM_SYM2_CHARS, String(s2))
            .apply()
    }

    fun assignLetterWithSwap(context: Context, slotIndex: Int, newChar: Char) {
        val lower = newChar.lowercaseChar()
        val arr = getCustomLetterChars(context).toCharArray()
        if (slotIndex !in arr.indices) return
        val oldChar = arr[slotIndex]
        if (oldChar == lower) return

        val existingIdx = arr.indexOf(lower)
        if (existingIdx != -1) {
            arr[existingIdx] = oldChar
        }
        arr[slotIndex] = lower

        prefs(context).edit()
            .putString(KEY_CUSTOM_LETTER_CHARS, String(arr))
            .apply()
    }

    fun resetCustomLayouts(context: Context) {
        prefs(context).edit()
            .remove(KEY_CUSTOM_SYM1_CHARS)
            .remove(KEY_CUSTOM_SYM2_CHARS)
            .remove(KEY_CUSTOM_LETTER_CHARS)
            .apply()
    }

    // --- Clipboard History (Text + Private Image Copies), Custom Limit & Auto-Expiry ---

    fun getClipboardMaxItems(context: Context): Int =
        prefs(context).getInt(KEY_CLIPBOARD_MAX_ITEMS, DEFAULT_CLIPBOARD_ITEMS)
            .coerceIn(MIN_CLIPBOARD_ITEMS, MAX_CLIPBOARD_ITEMS)

    fun setClipboardMaxItems(context: Context, maxItems: Int) {
        val clamped = maxItems.coerceIn(MIN_CLIPBOARD_ITEMS, MAX_CLIPBOARD_ITEMS)
        prefs(context).edit().putInt(KEY_CLIPBOARD_MAX_ITEMS, clamped).apply()
        getClipboardEntries(context)
    }

    fun getClipboardTtlMinutes(context: Context): Int =
        prefs(context).getInt(KEY_CLIPBOARD_TTL_MINUTES, DEFAULT_CLIPBOARD_TTL_MIN)
            .coerceIn(MIN_CLIPBOARD_TTL_MIN, MAX_CLIPBOARD_TTL_MIN)

    fun setClipboardTtlMinutes(context: Context, minutes: Int) {
        val clamped = minutes.coerceIn(MIN_CLIPBOARD_TTL_MIN, MAX_CLIPBOARD_TTL_MIN)
        prefs(context).edit().putInt(KEY_CLIPBOARD_TTL_MINUTES, clamped).apply()
        getClipboardEntries(context)
    }

    fun getClipboardPinnedTtlMinutes(context: Context): Int =
        prefs(context).getInt(KEY_CLIPBOARD_PINNED_TTL_MINUTES, DEFAULT_CLIPBOARD_PINNED_TTL_MIN)
            .coerceIn(MIN_CLIPBOARD_PINNED_TTL_MIN, MAX_CLIPBOARD_PINNED_TTL_MIN)

    fun setClipboardPinnedTtlMinutes(context: Context, minutes: Int) {
        val clamped = minutes.coerceIn(MIN_CLIPBOARD_PINNED_TTL_MIN, MAX_CLIPBOARD_PINNED_TTL_MIN)
        prefs(context).edit().putInt(KEY_CLIPBOARD_PINNED_TTL_MINUTES, clamped).apply()
        getClipboardEntries(context)
    }

    @Synchronized
    fun getClipboardEntries(context: Context): MutableList<ClipboardEntry> {
        val sp = prefs(context)
        if (sp.contains("clipboard_history_v2") || sp.contains("clipboard_history_v3")) {
            sp.edit()
                .remove("clipboard_history_v2")
                .remove("clipboard_history_v3")
                .apply()
        }

        val raw = sp.getString(KEY_CLIPBOARD_HISTORY, null)
        if (raw.isNullOrEmpty()) {
            pruneOrphanPrivateCopies(context, emptyList())
            return mutableListOf()
        }

        val imagesDir = KiboClipboardProvider.getImagesDir(context)
        val parsed = ArrayList<ClipboardEntry>()
        var dirty = false

        for (chunk in raw.split(ENTRY_SEP)) {
            val parts = chunk.split(SEP, limit = 6)
            if (parts.size != 6) {
                dirty = true
                continue
            }
            val id = parts[0].toLongOrNull()
            val pinned = parts[1] == "1"
            val createdAt = parts[2].toLongOrNull()
            val kind = parts[3]
            val meta = parts[4]
            val payload = parts[5]

            if (id == null || createdAt == null) {
                dirty = true
                continue
            }

            if (kind == "I") {
                val imgFile = File(imagesDir, payload)
                if (payload.isEmpty() || !imgFile.exists()) {
                    dirty = true
                    continue
                }
                parsed.add(
                    ClipboardEntry(
                        id = id,
                        text = "",
                        imageFileName = payload,
                        imageFingerprint = meta.ifEmpty { payload },
                        pinned = pinned,
                        createdAtMs = createdAt
                    )
                )
            } else {
                if (payload.isEmpty()) {
                    dirty = true
                    continue
                }
                parsed.add(
                    ClipboardEntry(
                        id = id,
                        text = payload,
                        pinned = pinned,
                        createdAtMs = createdAt
                    )
                )
            }
        }

        val normalized = normalizeAndPurge(context, parsed)
        if (dirty || normalized.size != parsed.size) {
            persistClipboardEntries(context, sp, normalized)
        }
        return normalized
    }

    private fun normalizeAndPurge(
        context: Context,
        entries: List<ClipboardEntry>
    ): MutableList<ClipboardEntry> {
        val now = System.currentTimeMillis()
        val unpinnedTtlMs = getClipboardTtlMinutes(context) * 60_000L
        val pinnedTtlMs = getClipboardPinnedTtlMinutes(context) * 60_000L
        val maxItems = getClipboardMaxItems(context)

        val valid = entries.filter { entry ->
            val maxAgeMs = if (entry.pinned) pinnedTtlMs else unpinnedTtlMs
            (now - entry.createdAtMs) < maxAgeMs
        }

        val dedupedMap = LinkedHashMap<String, ClipboardEntry>(valid.size)
        for (item in valid) {
            val key = item.dedupeKey
            val existing = dedupedMap[key]
            if (existing == null) {
                dedupedMap[key] = item
            } else if (item.pinned && !existing.pinned) {
                dedupedMap[key] = item
            }
        }

        val pinned = ArrayList<ClipboardEntry>()
        val unpinned = ArrayList<ClipboardEntry>()
        for (item in dedupedMap.values) {
            if (item.pinned) pinned.add(item) else unpinned.add(item)
        }

        val merged = ArrayList<ClipboardEntry>(maxItems)
        for (p in pinned) {
            if (merged.size >= maxItems) break
            merged.add(p)
        }
        for (u in unpinned) {
            if (merged.size >= maxItems) break
            merged.add(u)
        }
        return merged
    }

    private fun persistClipboardEntries(
        context: Context,
        sp: SharedPreferences,
        entries: List<ClipboardEntry>
    ) {
        if (entries.isEmpty()) {
            sp.edit().remove(KEY_CLIPBOARD_HISTORY).apply()
            pruneOrphanPrivateCopies(context, emptyList())
            return
        }
        val serialized = entries.joinToString(ENTRY_SEP) { entry ->
            val kind = if (entry.isImage) "I" else "T"
            val meta = if (entry.isImage) (entry.imageFingerprint ?: "") else ""
            val payload = if (entry.isImage) (entry.imageFileName ?: "") else entry.text
            "${entry.id}$SEP${if (entry.pinned) "1" else "0"}$SEP${entry.createdAtMs}$SEP$kind$SEP$meta$SEP$payload"
        }
        sp.edit().putString(KEY_CLIPBOARD_HISTORY, serialized).apply()
        pruneOrphanPrivateCopies(context, entries)
    }

    // Only deletes Kibo's own private sandboxed cache files; never touches Gallery or DCIM
    private fun pruneOrphanPrivateCopies(context: Context, activeEntries: List<ClipboardEntry>) {
        val dir = KiboClipboardProvider.getImagesDir(context)
        val activeFiles = activeEntries.mapNotNullTo(HashSet()) { it.imageFileName }
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in activeFiles) {
                file.delete()
            }
        }
    }

    @Synchronized
    fun recordClipboardText(context: Context, rawText: String): Boolean {
        val text = rawText.trim('\u0000')
        if (text.isBlank()) return false

        val now = System.currentTimeMillis()
        val current = getClipboardEntries(context)

        val existingIdx = current.indexOfFirst { !it.isImage && it.text == text }
        if (existingIdx != -1) {
            val existing = current[existingIdx]
            if ((now - existing.createdAtMs) < 2500L && existingIdx == 0) {
                return false
            }
        }

        val wasPinned = if (existingIdx != -1) current.removeAt(existingIdx).pinned else false
        current.add(
            0,
            ClipboardEntry(
                id = nextClipboardId(),
                text = text,
                pinned = wasPinned,
                createdAtMs = now
            )
        )

        val normalized = normalizeAndPurge(context, current)
        persistClipboardEntries(context, prefs(context), normalized)
        return true
    }

    fun findRecentScreenshotUri(context: Context): Uri? {
        return try {
            val cutoffSec = (System.currentTimeMillis() - 15_000L) / 1000L
            val projection = arrayOf(
                android.provider.MediaStore.Images.Media._ID,
                android.provider.MediaStore.Images.Media.DATE_ADDED,
                android.provider.MediaStore.Images.Media.RELATIVE_PATH
            )
            context.contentResolver.query(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${android.provider.MediaStore.Images.Media.DATE_ADDED} >= ?",
                arrayOf(cutoffSec.toString()),
                "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media._ID)
                val pathCol = cursor.getColumnIndex(android.provider.MediaStore.Images.Media.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val relPath = if (pathCol != -1) cursor.getString(pathCol) ?: "" else ""
                    if (relPath.contains("Screenshot", ignoreCase = true) ||
                        relPath.contains("Pictures", ignoreCase = true) ||
                        relPath.contains("DCIM", ignoreCase = true)
                    ) {
                        val id = cursor.getLong(idCol)
                        return android.content.ContentUris.withAppendedId(
                            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    fun recordClipboardImage(context: Context, sourceUri: Uri): Boolean {
        val bitmap = decodeBoundedBitmapWithRetry(context, sourceUri, 1080) ?: return false
        try {
            val fingerprint = computeBitmapFingerprint(bitmap)
            val now = System.currentTimeMillis()

            synchronized(this) {
                val current = getClipboardEntries(context)
                val existingIdx = current.indexOfFirst { it.isImage && it.imageFingerprint == fingerprint }
                if (existingIdx != -1) {
                    val existing = current[existingIdx]
                    if ((now - existing.createdAtMs) < 3500L && existingIdx == 0) {
                        return false
                    }
                }

                val newId = nextClipboardId()
                val fileName = "clip_$newId.png"
                val outFile = File(KiboClipboardProvider.getImagesDir(context), fileName)
                FileOutputStream(outFile).use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)) {
                        outFile.delete()
                        return false
                    }
                }

                val wasPinned = if (existingIdx != -1) {
                    current.removeAt(existingIdx).pinned
                } else {
                    false
                }

                current.add(
                    0,
                    ClipboardEntry(
                        id = newId,
                        text = "",
                        imageFileName = fileName,
                        imageFingerprint = fingerprint,
                        pinned = wasPinned,
                        createdAtMs = now
                    )
                )

                val normalized = normalizeAndPurge(context, current)
                persistClipboardEntries(context, prefs(context), normalized)
                return true
            }
        } catch (_: Throwable) {
            return false
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeBoundedBitmapWithRetry(context: Context, uri: Uri, maxDimPx: Int): Bitmap? {
        for (attempt in 0..2) {
            val bmp = decodeBoundedBitmapOnce(context, uri, maxDimPx)
            if (bmp != null) return bmp
            if (attempt < 2) {
                try {
                    Thread.sleep(220L)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
    }

    private fun openImageBytes(context: Context, uri: Uri): ByteArray? {
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                if (bytes.isNotEmpty()) return bytes
            }
        } catch (_: Throwable) {
        }
        try {
            context.contentResolver.openTypedAssetFileDescriptor(uri, "image/*", null)?.use { afd ->
                afd.createInputStream().use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.isNotEmpty()) return bytes
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun decodeBoundedBitmapOnce(context: Context, uri: Uri, maxDimPx: Int): Bitmap? {
        val rawBytes = openImageBytes(context, uri) ?: return null
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
            val w = boundsOpts.outWidth
            val h = boundsOpts.outHeight
            if (w <= 0 || h <= 0) return null

            var sampleSize = 1
            while (w / sampleSize > maxDimPx || h / sampleSize > maxDimPx) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun computeBitmapFingerprint(bitmap: Bitmap): String {
        val thumb = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        return try {
            val pixels = IntArray(256)
            thumb.getPixels(pixels, 0, 16, 0, 0, 16, 16)
            val md = MessageDigest.getInstance("SHA-256")
            md.update("${bitmap.width}x${bitmap.height}:".toByteArray())
            for (p in pixels) {
                md.update((p ushr 24).toByte())
                md.update((p ushr 16).toByte())
                md.update((p ushr 8).toByte())
                md.update(p.toByte())
            }
            md.digest().take(12).joinToString("") { "%02x".format(it) }
        } finally {
            if (thumb !== bitmap) thumb.recycle()
        }
    }

    @Synchronized
    fun toggleClipboardPin(context: Context, id: Long) {
        val current = getClipboardEntries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return
        val item = current.removeAt(idx)
        val nowPinned = !item.pinned
        current.add(
            0,
            item.copy(
                pinned = nowPinned,
                createdAtMs = System.currentTimeMillis()
            )
        )
        val normalized = normalizeAndPurge(context, current)
        persistClipboardEntries(context, prefs(context), normalized)
    }

    @Synchronized
    fun deleteClipboardEntry(context: Context, id: Long) {
        val current = getClipboardEntries(context)
        if (current.removeAll { it.id == id }) {
            persistClipboardEntries(context, prefs(context), current)
        }
    }

    @Synchronized
    fun clearUnpinnedClipboard(context: Context) {
        val pinnedOnly = getClipboardEntries(context).filter { it.pinned }
        persistClipboardEntries(context, prefs(context), pinnedOnly)
    }

    fun syncToRust(context: Context) {
        KrustBridge.updateConfig(
            autoCaps = isAutoCapsEnabled(context),
            backspaceByWord = isBackspaceByWordEnabled(context),
            density = context.resources.displayMetrics.density
        )
    }
}