package dev.haris.smoothzoom.data

import android.content.Context
import dev.haris.smoothzoom.config.AppConfig
import org.json.JSONObject

class ConfigRepository(context: Context) {
    private val prefs = context.getSharedPreferences("smooth_zoom_config", Context.MODE_PRIVATE)

    fun load(): AppConfig = runCatching {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return AppConfig()
        AppConfig.fromJson(JSONObject(raw))
    }.getOrDefault(AppConfig())

    fun save(config: AppConfig) {
        prefs.edit().putString(KEY_CONFIG, config.toJson().toString()).apply()
    }

    fun saveProfile(name: String, config: AppConfig) {
        val key = name.trim().take(40)
        require(key.isNotBlank()) { "Profile name cannot be empty" }
        val profiles = readProfiles()
        profiles.put(key, config.copy(profileName = key).toJson())
        prefs.edit().putString(KEY_PROFILES, profiles.toString()).apply()
    }

    fun profileNames(): List<String> = readProfiles().keys().asSequence().toList().sorted()

    fun loadProfile(name: String): AppConfig? = runCatching {
        readProfiles().optJSONObject(name)?.let(AppConfig::fromJson)
    }.getOrNull()

    /** Removes only the named snapshot. The currently applied config is stored separately. */
    fun deleteProfile(name: String): Boolean {
        val profiles = readProfiles()
        if (!profiles.has(name)) return false
        profiles.remove(name)
        prefs.edit().putString(KEY_PROFILES, profiles.toString()).apply()
        return true
    }

    private fun readProfiles(): JSONObject = runCatching {
        JSONObject(prefs.getString(KEY_PROFILES, "{}") ?: "{}")
    }.getOrDefault(JSONObject())

    companion object {
        private const val KEY_CONFIG = "config_json"
        private const val KEY_PROFILES = "profiles_json"
    }
}
