package com.iannox.kibo.prefs

import android.content.Context

/** The app being written in, and what each area keeps for each app, by its package name. */
internal object PerApp {
    /** The app in front, null until one is entered. */
    var front: String? = null
        private set

    /** The keyboard was away, and what is to be done in an app may have changed since: the next one is entered anew. */
    fun onKeyboardStarted() {
        front = null
    }

    /** [app] came to the front, whether or not there is anything to write in. */
    fun onEntered(context: Context, app: String) {
        front = app
        Incognito.onEntered(context, app)
    }

    /** What [write] stored, without the apps whose value [parse] makes nothing of. */
    fun <T : Any> read(context: Context, key: String, parse: (String) -> T?): Map<String, T> =
        KiboPrefs.prefs(context).getString(key, null).orEmpty().split(',').mapNotNull { entry ->
            parse(entry.substringAfter('=', ""))?.let { entry.substringBefore('=') to it }
        }.toMap()

    fun write(context: Context, key: String, values: Map<String, String>) =
        KiboPrefs.prefs(context).edit().putString(key, values.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
}
