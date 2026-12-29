package com.iannox.kibo.prefs

import android.content.Context
import android.content.SharedPreferences

/**
 * A stored setting. Its declaration holds the key and default, the Settings page whose reset
 * clears it ([group]; null when no reset should touch it) and whether exported settings carry it
 * ([portable]), so adding a setting cannot forget either list.
 */
sealed class Setting<T>(
    val key: String,
    val default: T,
    val group: SettingsGroup?,
    val portable: Boolean,
    private val onChange: ((Context, T) -> Unit)?
) {
    /** How exported settings store it: 'b'oolean or 'i'nt. */
    internal abstract val type: Char

    abstract fun get(context: Context): T

    protected abstract fun SharedPreferences.Editor.put(value: T): SharedPreferences.Editor

    /** Stores [value], then runs what has to follow the change at once. */
    fun set(context: Context, value: T) {
        KiboPrefs.prefs(context).edit().put(value).apply()
        onChange?.invoke(context, get(context))
    }
}

class BoolSetting internal constructor(
    key: String,
    default: Boolean,
    group: SettingsGroup?,
    portable: Boolean,
    onChange: ((Context, Boolean) -> Unit)?
) : Setting<Boolean>(key, default, group, portable, onChange) {
    override val type = 'b'
    override fun get(context: Context): Boolean = KiboPrefs.prefs(context).getBoolean(key, default)
    override fun SharedPreferences.Editor.put(value: Boolean): SharedPreferences.Editor = putBoolean(key, value)
}

/** A number a slider can show and change. */
interface IntValue {
    val min: Int
    val max: Int
    val default: Int
    fun get(context: Context): Int
    fun set(context: Context, value: Int)
}

/** Clamped to [min]..[max] both ways, so an old or imported value never escapes the range. */
class IntSetting internal constructor(
    key: String,
    default: Int,
    override val min: Int,
    override val max: Int,
    group: SettingsGroup?,
    portable: Boolean,
    onChange: ((Context, Int) -> Unit)?
) : Setting<Int>(key, default, group, portable, onChange), IntValue {
    override val type = 'i'
    override fun get(context: Context): Int = KiboPrefs.prefs(context).getInt(key, default).coerceIn(min, max)
    override fun SharedPreferences.Editor.put(value: Int): SharedPreferences.Editor =
        putInt(key, value.coerceIn(min, max))
}

/** A Settings page that locks and resets as a whole. */
enum class SettingsGroup(private val lockKey: String) {
    APPEARANCE("appearance_locked"),
    TOOLBAR("toolbar_locked"),
    LAYOUT("layout_locked"),
    CLIPBOARD("clipboard_locked"),
    TYPING("typing_locked"),
    GLIDE("glide_locked"),
    FEEDBACK("feedback_locked"),
    GESTURES("gestures_locked"),
    HELPERS("helpers_locked"),
    EMOJI("emoji_locked"),
    STICKERS("stickers_locked");

    fun isLocked(context: Context): Boolean = KiboPrefs.prefs(context).getBoolean(lockKey, false)

    fun setLocked(context: Context, locked: Boolean) {
        KiboPrefs.prefs(context).edit().putBoolean(lockKey, locked).apply()
    }

    fun reset(context: Context) {
        KiboPrefs.prefs(context).edit().apply {
            for (area in KiboPrefs.areas) area.keysOf(this@SettingsGroup).forEach(::remove)
        }.apply()
    }

    internal companion object {
        val lockKeys get() = entries.map { it.lockKey }
    }
}
