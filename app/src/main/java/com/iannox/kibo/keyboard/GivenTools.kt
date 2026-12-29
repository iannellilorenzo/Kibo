package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.prefs.KiboPrefs

/** The tools the user gave to some places, stored under [key] as "place:tool" pairs. [defaults] has those given from the start. */
internal class GivenTools(private val key: String, private val defaults: Map<String, String>) {
    private fun stored(context: Context): Map<String, String> =
        KiboPrefs.prefs(context).getString(key, null).orEmpty().split(',').map { it.split(':') }
            .filter { it.size == 2 }.associate { (place, tool) -> place to tool }

    /** By place, leaving out those with none. */
    fun all(context: Context): Map<String, ToolbarTool> =
        (defaults + stored(context)).mapNotNull { (place, id) -> KeyGestures.TOOLS.find { it.id == id }?.let { place to it } }.toMap()

    /** Whether some place has another tool than from the start. */
    fun isChanged(context: Context): Boolean = stored(context).any { (place, id) -> id != (defaults[place] ?: NOTHING) }

    /** A null [tool] leaves the [place] without any. */
    fun give(context: Context, place: String, tool: ToolbarTool?) {
        val all = stored(context) + (place to (tool?.id ?: NOTHING))
        KiboPrefs.prefs(context).edit().putString(key, all.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
    }

    private companion object {
        const val NOTHING = "none"
    }
}
