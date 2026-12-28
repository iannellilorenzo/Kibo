package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.prefs.KiboPrefs

/** A gesture on a key that types nothing by itself, which the user can give a tool to. [default] is one's id. */
internal enum class KeyGesture(val id: String, val code: Int, val isHold: Boolean, val title: Int, val default: String?) {
    HOLD_SPACE("hold_space", ' '.code, true, R.string.gesture_hold_space, "trackpad"),
    SWIPE_SPACE("swipe_space", ' '.code, false, R.string.gesture_swipe_space, null),
    HOLD_ENTER("hold_enter", KrustBridge.KEY_ENTER, true, R.string.gesture_hold_enter, "new_line"),
    SWIPE_ENTER("swipe_enter", KrustBridge.KEY_ENTER, false, R.string.gesture_swipe_enter, null),
    SWIPE_SYMBOLS("swipe_symbols", KrustBridge.KEY_TO_SYMBOLS, false, R.string.gesture_swipe_symbols, null)
}

/** Which tool each [KeyGesture] runs. */
internal object KeyGestures {
    const val KEY = "key_gestures"
    private const val NOTHING = "none"

    /** Everything a gesture can do: what the toolbar has, and what only makes sense without a button. */
    val TOOLS: List<ToolbarTool> = listOf(
        ToolbarTool("trackpad", KeyboardTool.TRACKPAD, R.string.tool_trackpad),
        ToolbarTool("new_line", EditorTool.NEW_LINE, R.string.tool_new_line),
        ToolbarTool("change_keyboard", KeyboardTool.CHANGE_KEYBOARD, R.string.change_keyboard),
        ToolbarTool("next_language", KeyboardTool.NEXT_LANGUAGE, R.string.tool_next_language),
        ToolbarTool("hide_keyboard", KeyboardTool.HIDE_KEYBOARD, R.string.tool_hide_keyboard)
    ) + ToolbarConfig.ALL_TOOLS

    /** Of the [TOOLS]: the trackpad lasts as long as the key is held. */
    fun toolsFor(gesture: KeyGesture) = if (gesture.isHold) TOOLS else TOOLS.filter { it.action != KeyboardTool.TRACKPAD }

    private fun stored(context: Context): Map<String, String> =
        KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(',').map { it.split(':') }
            .filter { it.size == 2 }.associate { (gesture, tool) -> gesture to tool }

    fun toolOf(context: Context, gesture: KeyGesture): ToolbarTool? = toolOf(stored(context), gesture)

    private fun toolOf(stored: Map<String, String>, gesture: KeyGesture): ToolbarTool? {
        val id = stored[gesture.id] ?: gesture.default
        return TOOLS.find { it.id == id }
    }

    /** Only the gestures that do something. */
    fun assigned(context: Context): Map<KeyGesture, ToolbarTool> {
        val stored = stored(context)
        return KeyGesture.entries.mapNotNull { gesture -> toolOf(stored, gesture)?.let { gesture to it } }.toMap()
    }

    /** A null [tool] leaves the gesture without any. */
    fun assign(context: Context, gesture: KeyGesture, tool: ToolbarTool?) {
        val all = stored(context) + (gesture.id to (tool?.id ?: NOTHING))
        KiboPrefs.prefs(context).edit().putString(KEY, all.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
    }
}
