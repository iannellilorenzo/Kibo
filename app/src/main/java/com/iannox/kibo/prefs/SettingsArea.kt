package com.iannox.kibo.prefs

import android.content.Context

/** The settings of one area of Kibo, each declared once with all there is to know of it. New areas go in [KiboPrefs.areas] too. */
internal abstract class SettingsArea {
    private class Kept(val key: String, val group: SettingsGroup?, val portable: Boolean)

    private val declared = ArrayList<Setting<*>>()
    private val kept = ArrayList<Kept>()

    /** In declaration order. */
    val settings: List<Setting<*>> get() = declared

    /** What a backup carries, with the type it is stored as: 'b'oolean, 'i'nt or 's'tring. */
    val portable: Map<String, Char>
        get() = declared.filter { it.portable }.associate { it.key to it.type } +
            kept.filter { it.portable }.associate { it.key to 's' }

    /** What the reset of [group] clears. */
    fun keysOf(group: SettingsGroup): List<String> =
        declared.filter { it.group == group }.map { it.key } + kept.filter { it.group == group }.map { it.key }

    protected fun bool(
        key: String,
        default: Boolean,
        group: SettingsGroup?,
        portable: Boolean = true,
        onChange: ((Context, Boolean) -> Unit)? = null
    ) = BoolSetting(key, default, group, portable, onChange).also(declared::add)

    protected fun int(
        key: String,
        default: Int,
        range: IntRange = Int.MIN_VALUE..Int.MAX_VALUE,
        group: SettingsGroup?,
        portable: Boolean = true,
        onChange: ((Context, Int) -> Unit)? = null
    ) = IntSetting(key, default, range.first, range.last, group, portable, onChange).also(declared::add)

    /** Returns [key], of something that is no [Setting] but goes with them: a [portable] one is stored as a string. */
    protected fun kept(key: String, group: SettingsGroup? = null, portable: Boolean = true): String {
        kept.add(Kept(key, group, portable))
        return key
    }
}
