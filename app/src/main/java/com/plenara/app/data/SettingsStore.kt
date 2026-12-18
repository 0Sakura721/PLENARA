package com.plenara.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "plenara_settings")

data class ProviderSettings(
    val baseUrl: String = DEFAULT_BASE_URL,
    val model: String = DEFAULT_MODEL,
    /** Decrypted API key, or empty if none configured. Held only in memory. */
    val apiKey: String = "",
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://api.deepseek.com/v1"
        const val DEFAULT_MODEL = "deepseek-chat"
    }
}

class SettingsStore(private val context: Context) {

    private val baseUrlKey = stringPreferencesKey("base_url")
    private val modelKey = stringPreferencesKey("model")
    private val encryptedApiKeyKey = stringPreferencesKey("api_key_encrypted")

    val settings: Flow<ProviderSettings> = context.dataStore.data.map { prefs ->
        ProviderSettings(
            baseUrl = prefs[baseUrlKey] ?: ProviderSettings.DEFAULT_BASE_URL,
            model = prefs[modelKey] ?: ProviderSettings.DEFAULT_MODEL,
            apiKey = prefs[encryptedApiKeyKey]?.let { KeystoreCrypto.decrypt(it) } ?: "",
        )
    }

    suspend fun current(): ProviderSettings = settings.first()

    /** A blank [apiKey] keeps the previously stored key. */
    suspend fun save(baseUrl: String, model: String, apiKey: String) {
        context.dataStore.edit { prefs ->
            prefs[baseUrlKey] = baseUrl.trim()
            prefs[modelKey] = model.trim()
            if (apiKey.isNotBlank()) {
                prefs[encryptedApiKeyKey] = KeystoreCrypto.encrypt(apiKey.trim())
            }
        }
    }

    suspend fun clearApiKey() {
        context.dataStore.edit { prefs -> prefs.remove(encryptedApiKeyKey) }
    }
}
