package com.iannox.kibo

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.iannox.kibo.prefs.KiboPrefs
import java.io.File

/** A [Context] good for stored preferences and files. A new one starts with none stored. */
internal class FakeContext(private val files: File) : ContextWrapper(null) {
    private val others = HashMap<String, SharedPreferences>()

    init {
        FakePreferences.edit().clear().apply()
    }

    override fun createDeviceProtectedStorageContext(): Context = this
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        if (name == "kibo_prefs") FakePreferences else others.getOrPut(name, ::FakeStorage)
    override fun getFilesDir(): File = files
    override fun getCacheDir(): File = File(files, "cache")
}

/** One for every context: [KiboPrefs] keeps the first it is given for the whole process. */
internal object FakePreferences : FakeStorage()

internal open class FakeStorage : SharedPreferences {
    private val values = HashMap<String, Any?>()

    override fun getAll(): Map<String, *> = HashMap(values)
    override fun contains(key: String) = key in values
    override fun getString(key: String, default: String?) = get(key, default)
    override fun getStringSet(key: String, default: Set<String>?) = get(key, default)
    override fun getInt(key: String, default: Int) = get(key, default)
    override fun getLong(key: String, default: Long) = get(key, default)
    override fun getFloat(key: String, default: Float) = get(key, default)
    override fun getBoolean(key: String, default: Boolean) = get(key, default)

    @Suppress("UNCHECKED_CAST")
    private fun <T> get(key: String, default: T): T = if (key in values) values[key] as T else default

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private var clear = false

        override fun putString(key: String, value: String?) = change(key, value)
        override fun putStringSet(key: String, value: Set<String>?) = change(key, value)
        override fun putInt(key: String, value: Int) = change(key, value)
        override fun putLong(key: String, value: Long) = change(key, value)
        override fun putFloat(key: String, value: Float) = change(key, value)
        override fun putBoolean(key: String, value: Boolean) = change(key, value)
        override fun remove(key: String) = change(key, null)
        override fun clear() = apply { clear = true }

        private fun change(key: String, value: Any?) = apply { changes[key] = value }

        override fun apply() {
            if (clear) values.clear()
            for ((key, value) in changes) if (value == null) values.remove(key) else values[key] = value
        }

        override fun commit(): Boolean {
            apply()
            return true
        }
    }
}
