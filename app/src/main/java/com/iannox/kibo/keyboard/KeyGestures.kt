package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R

/** A gesture on a key which the user can give a tool to. [default] is one's id. */
internal enum class KeyGesture(val id: String, val code: Int, val isHold: Boolean, val title: Int, val default: String?) {
    HOLD_SPACE("hold_space", ' '.code, true, R.string.gesture_hold_space, "trackpad"),
    SWIPE_SPACE("swipe_space", ' '.code, false, R.string.gesture_swipe_space, null),
    HOLD_ENTER("hold_enter", KrustBridge.KEY_ENTER, true, R.string.gesture_hold_enter, "new_line"),
    SWIPE_ENTER("swipe_enter", KrustBridge.KEY_ENTER, false, R.string.gesture_swipe_enter, null),
    SWIPE_SYMBOLS("swipe_symbols", KrustBridge.KEY_TO_SYMBOLS, false, R.string.gesture_swipe_symbols, null),
    HOLD_COMMA("hold_comma", ','.code, true, R.string.gesture_hold_comma, null),
    HOLD_PERIOD("hold_period", '.'.code, true, R.string.gesture_hold_period, null);

    /** Whether without a tool it offers other signs, after the time the user set for those. */
    val offersSigns get() = this == HOLD_COMMA || this == HOLD_PERIOD
}

/** Which tool each [KeyGesture] runs. */
internal object KeyGestures {
    const val KEY = "key_gestures"

    /** Everything a gesture can do: what the toolbar has, and what only makes sense without a button. */
    val TOOLS: List<ToolbarTool> = listOf(
        ToolbarTool("trackpad", KeyboardTool.TRACKPAD, R.string.tool_trackpad),
        ToolbarTool("new_line", EditorTool.NEW_LINE, R.string.tool_new_line),
        ToolbarTool("change_keyboard", KeyboardTool.CHANGE_KEYBOARD, R.string.change_keyboard),
        ToolbarTool("next_language", KeyboardTool.NEXT_LANGUAGE, R.string.tool_next_language),
        ToolbarTool("hide_keyboard", KeyboardTool.HIDE_KEYBOARD, R.string.tool_hide_keyboard)
    ) + ToolbarConfig.ALL_TOOLS

    /** Those that need no key to be held on. */
    val TOOLS_AT_ONCE = TOOLS.filter { it.action != KeyboardTool.TRACKPAD }

    /** Of the [TOOLS]: the trackpad lasts as long as the key is held. */
    fun toolsFor(gesture: KeyGesture) = if (gesture.isHold) TOOLS else TOOLS_AT_ONCE

    private val given = GivenTools(KEY, KeyGesture.entries.mapNotNull { gesture -> gesture.default?.let { gesture.id to it } }.toMap())

    fun toolOf(context: Context, gesture: KeyGesture): ToolbarTool? = given.all(context)[gesture.id]

    /** What Kibo gives it from the start. */
    fun defaultTool(gesture: KeyGesture): ToolbarTool? = TOOLS.find { it.id == gesture.default }

    /** Only the gestures that do something. */
    fun assigned(context: Context): Map<KeyGesture, ToolbarTool> {
        val tools = given.all(context)
        return KeyGesture.entries.mapNotNull { gesture -> tools[gesture.id]?.let { gesture to it } }.toMap()
    }

    /** A null [tool] leaves the gesture without any. */
    fun assign(context: Context, gesture: KeyGesture, tool: ToolbarTool?) = given.give(context, gesture.id, tool)
}
