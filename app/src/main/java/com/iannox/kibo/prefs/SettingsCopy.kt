package com.iannox.kibo.prefs

import android.content.Context
import android.content.SharedPreferences
import com.iannox.kibo.settings.BackupSettings

/** The settings as they were before the last reset or import, to go back to: also those no backup carries to another phone. */
internal object SettingsCopy {
    private const val STORAGE_NAME = "kibo_prefs_before"
    private const val KEY_MADE_AT = "copy_made_at"

    /** Read as [KiboPrefs.prefs] is. */
    fun storage(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext().getSharedPreferences(STORAGE_NAME, Context.MODE_PRIVATE)

    /** When it was made, or null if there is none. */
    fun madeAt(context: Context): Long? = storage(context).getLong(KEY_MADE_AT, 0L).takeIf { it > 0L }

    /** Without one the one before goes too: it would bring back more than what is about to be lost. */
    fun keep(context: Context) {
        if (BackupSettings.COPY_BEFORE_RESET.get(context)) write(context, KiboPrefs.prefs(context).all)
        else storage(context).edit().clear().apply()
    }

    /** Brings the copy back. The settings of now take its place, so that this can be undone too. */
    fun swap(context: Context) {
        if (madeAt(context) == null) return
        val prefs = KiboPrefs.prefs(context)
        val before = storage(context).all
        val now = prefs.all
        prefs.edit().apply {
            for (key in keys()) put(key, before[key])
        }.apply()
        write(context, now)
    }

    private fun write(context: Context, values: Map<String, *>) = storage(context).edit().clear().apply {
        for (key in keys()) put(key, values[key])
        putLong(KEY_MADE_AT, System.currentTimeMillis())
    }.apply()

    private fun keys(): Set<String> =
        KiboPrefs.portableSettings().keys + SettingsGroup.entries.flatMap { group -> KiboPrefs.areas.flatMap { it.keysOf(group) } }

    private fun SharedPreferences.Editor.put(key: String, value: Any?) {
        when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is String -> putString(key, value)
            else -> remove(key)
        }
    }
}
