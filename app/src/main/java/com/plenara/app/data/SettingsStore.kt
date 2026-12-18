package com.plenara.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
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
        const val DEFAULT_BASE_URL = "https://api.deepseek.com"
        const val DEFAULT_MODEL = "deepseek-flash"
    }
}

/**
 * Persists [AppPreferences] as one JSON string. On first read, legacy
 * single-provider keys (base_url / model / api_key_encrypted) are migrated
 * into a default profile; the migration is written back on the next update.
 */
class SettingsStore(private val context: Context) {

    private val prefsJsonKey = stringPreferencesKey("app_prefs_json")
    private val legacyBaseUrlKey = stringPreferencesKey("base_url")
    private val legacyModelKey = stringPreferencesKey("model")
    private val legacyEncryptedApiKeyKey = stringPreferencesKey("api_key_encrypted")

    val prefs: Flow<AppPreferences> = context.dataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { decode(it) }

    suspend fun currentPrefs(): AppPreferences = prefs.first()

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        mutate(transform)
    }

    /** Settings of the active profile with its key decrypted, for API calls. */
    suspend fun activeSettings(): ProviderSettings {
        val profile = currentPrefs().activeProfile()
            ?: return ProviderSettings(apiKey = "")
        return ProviderSettings(
            baseUrl = profile.baseUrl,
            model = profile.modelList().firstOrNull() ?: profile.model,
            apiKey = profile.encryptedKey
                .takeIf { it.isNotBlank() }
                ?.let { KeystoreCrypto.decrypt(it) }
                ?: "",
        )
    }

    /**
     * Inserts or replaces [profile]. A blank [apiKey] keeps the stored key
     * for the same profile id. The first profile (or any save while no
     * profile is active) becomes the active one. Returns the saved profile.
     */
    suspend fun saveProfile(profile: ProviderProfile, apiKey: String): ProviderProfile =
        saveInternal(profile, apiKey, poolPlainKeys = null)

    /**
     * Like [saveProfile] for a full model configuration. A blank [apiKey]
     * keeps the stored main key. [poolPlainKeys] runs parallel to
     * profile.keyPool: a non-null, non-blank entry is encrypted and stored;
     * a null or blank entry keeps that entry's encryptedKey as passed. The
     * normalised endpoint is recorded in endpointHistory (distinct, most
     * recent first, capped at 8). Returns the saved profile.
     */
    suspend fun saveConfig(
        profile: ProviderProfile,
        apiKey: String,
        poolPlainKeys: List<String?>,
    ): ProviderProfile = saveInternal(profile, apiKey, poolPlainKeys)

    private suspend fun saveInternal(
        profile: ProviderProfile,
        apiKey: String,
        poolPlainKeys: List<String?>?,
    ): ProviderProfile {
        var saved = profile
        mutate { current ->
            val existing = current.profiles.firstOrNull { it.id == profile.id }
            val encryptedKey = when {
                apiKey.isNotBlank() -> KeystoreCrypto.encrypt(apiKey.trim())
                existing != null -> existing.encryptedKey
                else -> profile.encryptedKey
            }
            val keyPool = if (poolPlainKeys == null) {
                profile.keyPool
            } else {
                profile.keyPool.mapIndexed { index, entry ->
                    val plain = poolPlainKeys.getOrNull(index)
                    if (!plain.isNullOrBlank()) {
                        entry.copy(encryptedKey = KeystoreCrypto.encrypt(plain.trim()))
                    } else {
                        entry
                    }
                }
            }
            saved = profile.copy(
                name = profile.name.trim(),
                baseUrl = normalizeBaseUrl(profile.baseUrl),
                model = profile.model.trim(),
                encryptedKey = encryptedKey,
                keyPool = keyPool,
            )
            val profiles = if (existing != null) {
                current.profiles.map { if (it.id == profile.id) saved else it }
            } else {
                current.profiles + saved
            }
            val activeId = if (current.activeProfileId.isBlank() || current.profiles.isEmpty()) {
                saved.id
            } else {
                current.activeProfileId
            }
            val endpointHistory = if (poolPlainKeys != null &&
                saved.baseUrl.isNotBlank()
            ) {
                (listOf(saved.baseUrl) +
                    current.endpointHistory.filterNot { it == saved.baseUrl })
                    .take(8)
            } else {
                current.endpointHistory
            }
            current.copy(
                profiles = profiles,
                activeProfileId = activeId,
                endpointHistory = endpointHistory,
            )
        }
        return saved
    }

    /** Applies [transform] to the stored profile with [id], if it exists. */
    suspend fun updateProfile(
        id: String,
        transform: (ProviderProfile) -> ProviderProfile,
    ) {
        mutate { current ->
            if (current.profiles.none { it.id == id }) {
                current
            } else {
                current.copy(
                    profiles = current.profiles.map { profile ->
                        if (profile.id == id) transform(profile) else profile
                    },
                )
            }
        }
    }

    suspend fun deleteProfile(id: String) {
        mutate { current ->
            val profiles = current.profiles.filterNot { it.id == id }
            val activeId = if (current.activeProfileId == id) {
                profiles.firstOrNull()?.id ?: ""
            } else {
                current.activeProfileId
            }
            current.copy(profiles = profiles, activeProfileId = activeId)
        }
    }

    suspend fun setActiveProfile(id: String) {
        mutate { current ->
            if (current.profiles.any { it.id == id }) {
                current.copy(activeProfileId = id)
            } else {
                current
            }
        }
    }

    /** Clears every stored preference, including provider profiles and keys. */
    suspend fun resetAll() {
        context.dataStore.edit { it.clear() }
    }

    private suspend fun mutate(transform: (AppPreferences) -> AppPreferences) {
        context.dataStore.edit { stored ->
            val next = transform(decode(stored))
            stored[prefsJsonKey] = next.toJson()
            // Legacy keys are superseded once the JSON form exists.
            stored.remove(legacyBaseUrlKey)
            stored.remove(legacyModelKey)
            stored.remove(legacyEncryptedApiKeyKey)
        }
    }

    private fun decode(stored: Preferences): AppPreferences {
        stored[prefsJsonKey]?.let { return appPreferencesFromJson(it) }
        val legacyBaseUrl = stored[legacyBaseUrlKey]
        val legacyModel = stored[legacyModelKey]
        val legacyKey = stored[legacyEncryptedApiKeyKey]
        if (legacyBaseUrl == null && legacyModel == null && legacyKey == null) {
            return AppPreferences()
        }
        val legacyUrl = legacyBaseUrl ?: ProviderSettings.DEFAULT_BASE_URL
        val profile = ProviderProfile(
            id = "default",
            name = "默认服务商",
            baseUrl = legacyUrl,
            model = legacyModel ?: ProviderSettings.DEFAULT_MODEL,
            encryptedKey = legacyKey ?: "",
            providerId = ProviderTemplates.inferId(legacyUrl),
        )
        return AppPreferences(profiles = listOf(profile), activeProfileId = profile.id)
    }
}
