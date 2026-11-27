package com.iannox.kibo

import android.content.Context
import android.content.SharedPreferences

object KiboPrefs {
    private const val PREFS_NAME = "kibo_prefs"
    private const val KEY_AUTO_CAPS = "auto_caps"

    // Device-protected storage keeps preferences readable during Direct Boot before unlock.
    private fun prefs(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoCapsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CAPS, false)

    fun setAutoCapsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CAPS, enabled).apply()
        syncToRust(context)
    }

    fun syncToRust(context: Context) {
        KrustBridge.updateConfig(isAutoCapsEnabled(context))
    }
}