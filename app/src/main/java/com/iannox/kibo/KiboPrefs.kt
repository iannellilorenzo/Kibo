package com.iannox.kibo

import android.content.Context
import android.content.SharedPreferences

object KiboPrefs {
    private const val PREFS_NAME = "kibo_prefs"
    private const val KEY_AUTO_CAPS = "auto_caps"
    private const val KEY_BACKSPACE_CHAR_SPEED_MS = "backspace_char_speed_ms"
    private const val KEY_BACKSPACE_BY_WORD = "backspace_by_word"
    private const val KEY_BACKSPACE_WORD_SPEED_MS = "backspace_word_speed_ms"
    private const val KEY_LONG_PRESS_DELAY_MS = "long_press_delay_ms"

    const val MIN_LONG_PRESS_MS = 50
    const val MAX_LONG_PRESS_MS = 300
    const val DEFAULT_LONG_PRESS_MS = 220

    const val MIN_CHAR_DELETE_MS = 15
    const val MAX_CHAR_DELETE_MS = 120
    const val DEFAULT_CHAR_DELETE_MS = 45

    const val MIN_WORD_DELETE_MS = 40
    const val MAX_WORD_DELETE_MS = 250
    const val DEFAULT_WORD_DELETE_MS = 90

    private fun prefs(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoCapsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CAPS, false)

    fun setAutoCapsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CAPS, enabled).apply()
        syncToRust(context)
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

    fun syncToRust(context: Context) {
        KrustBridge.updateConfig(
            autoCaps = isAutoCapsEnabled(context),
            backspaceByWord = isBackspaceByWordEnabled(context)
        )
    }
}