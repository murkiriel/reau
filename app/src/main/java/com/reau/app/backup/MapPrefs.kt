package com.reau.app.backup

import android.content.SharedPreferences

/** Preferences in memory alone, where a file's settings go through the rules of [com.reau.app.settings.SettingsStore] before any of them is this phone's. Nobody listens to them, and there are no sets, which no setting has. */
@Suppress("TooManyFunctions") // what the interface asks for
internal class MapPrefs(start: Map<String, Any> = emptyMap()) : SharedPreferences {
    private val values = HashMap<String, Any>(start)

    override fun getAll(): MutableMap<String, *> = HashMap(values)
    override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
    override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
    override fun contains(key: String): Boolean = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun edit(): SharedPreferences.Editor = Changes()

    private inner class Changes : SharedPreferences.Editor {
        private val put = HashMap<String, Any?>()
        private var cleared = false

        private fun with(key: String, value: Any?): SharedPreferences.Editor {
            put[key] = value
            return this
        }

        override fun putString(key: String, value: String?) = with(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?) = this
        override fun putInt(key: String, value: Int) = with(key, value)
        override fun putLong(key: String, value: Long) = with(key, value)
        override fun putFloat(key: String, value: Float) = with(key, value)
        override fun putBoolean(key: String, value: Boolean) = with(key, value)
        override fun remove(key: String) = with(key, null)

        override fun clear(): SharedPreferences.Editor {
            cleared = true
            return this
        }

        override fun commit(): Boolean {
            if (cleared) values.clear()
            for ((key, value) in put) if (value == null) values.remove(key) else values[key] = value
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
