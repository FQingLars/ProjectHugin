package dev.fqinglars.hugin.settings

import android.content.SharedPreferences

interface SettingsStorage {
    fun getStringSet(key: String): Set<String>?
    fun putStringSet(key: String, values: Set<String>)
    fun getInt(key: String): Int?
    fun putInt(key: String, value: Int?)
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

class SharedPreferencesSettingsStorage(private val prefs: SharedPreferences) : SettingsStorage {
    override fun getStringSet(key: String): Set<String>? = prefs.getStringSet(key, null)?.toSet()

    override fun putStringSet(key: String, values: Set<String>) {
        prefs.edit().putStringSet(key, HashSet(values)).apply()
    }

    override fun getInt(key: String): Int? = if (prefs.contains(key)) prefs.getInt(key, 0) else null

    override fun putInt(key: String, value: Int?) {
        val editor = prefs.edit()
        if (value == null) editor.remove(key) else editor.putInt(key, value)
        editor.apply()
    }

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String?) {
        val editor = prefs.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.apply()
    }
}
