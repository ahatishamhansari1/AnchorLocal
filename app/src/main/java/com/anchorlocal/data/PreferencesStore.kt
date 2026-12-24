package com.anchorlocal.data

import android.content.Context
import android.content.SharedPreferences
import com.anchorlocal.AppConfig
import com.anchorlocal.llm.ModelSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    var strictOfflineMode: Boolean
        get() = prefs.getBoolean(KEY_STRICT_OFFLINE, AppConfig.STRICT_OFFLINE_DEFAULT)
        set(value) = prefs.edit().putBoolean(KEY_STRICT_OFFLINE, value).apply()

    var lastSelectedChatModelId: String?
        get() = prefs.getString(KEY_LAST_CHAT_MODEL_ID, null)
        set(value) = prefs.edit().putString(KEY_LAST_CHAT_MODEL_ID, value).apply()

    fun loadImportedModels(): List<ModelSpec> {
        val raw = prefs.getString(KEY_IMPORTED_MODELS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ModelSpec>>(raw) }.getOrDefault(emptyList())
    }

    fun saveImportedModels(models: List<ModelSpec>) {
        prefs.edit().putString(KEY_IMPORTED_MODELS, json.encodeToString(models)).apply()
    }

    private companion object {
        const val PREFS_NAME = "anchorlocal_prefs"
        const val KEY_STRICT_OFFLINE = "strict_offline_mode"
        const val KEY_LAST_CHAT_MODEL_ID = "last_chat_model_id"
        const val KEY_IMPORTED_MODELS = "imported_models_json"
    }
}
