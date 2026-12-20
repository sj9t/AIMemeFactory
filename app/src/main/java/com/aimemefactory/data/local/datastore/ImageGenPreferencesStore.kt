package com.aimemefactory.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aimemefactory.data.security.KeystoreCryptoManager
import com.aimemefactory.domain.ai.ImageGenBackend
import com.aimemefactory.domain.ai.ImageGenPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.imageGenPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ai_meme_factory_image_gen_prefs",
)

/**
 * Stores Phase 4 experimental Stable Diffusion feature toggle, backend choice, and
 * Keystore-encrypted API token.
 */
class ImageGenPreferencesStore(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager = KeystoreCryptoManager("ai_meme_factory_sd_token_v1"),
) {
    private object Keys {
        val FEATURE_ENABLED = booleanPreferencesKey("sd_feature_enabled")
        val BACKEND = stringPreferencesKey("sd_backend")
        val MODEL_ID = stringPreferencesKey("sd_model_id")
        val CUSTOM_BASE_URL = stringPreferencesKey("sd_custom_base_url")
        val ENCRYPTED_TOKEN = stringPreferencesKey("sd_encrypted_token")
        val CLOUD_OPT_IN = booleanPreferencesKey("sd_cloud_opt_in")
    }

    val preferences: Flow<ImageGenPreferences> = context.imageGenPrefsDataStore.data.map { prefs ->
        val backend = prefs[Keys.BACKEND]?.let { raw ->
            ImageGenBackend.entries.firstOrNull { it.name == raw }
        } ?: ImageGenBackend.HUGGING_FACE_ROUTER

        ImageGenPreferences(
            isFeatureEnabled = prefs[Keys.FEATURE_ENABLED] ?: false,
            backend = backend,
            modelId = prefs[Keys.MODEL_ID]?.takeIf { it.isNotBlank() }
                ?: ImageGenPreferences.DEFAULT_HF_MODEL_ID,
            customBaseUrl = prefs[Keys.CUSTOM_BASE_URL]?.takeIf { it.isNotBlank() }
                ?: ImageGenPreferences.DEFAULT_A1111_URL,
            hasApiToken = !prefs[Keys.ENCRYPTED_TOKEN].isNullOrBlank(),
            isCloudOptedIn = prefs[Keys.CLOUD_OPT_IN] ?: false,
        )
    }

    suspend fun setFeatureEnabled(enabled: Boolean) {
        context.imageGenPrefsDataStore.edit { it[Keys.FEATURE_ENABLED] = enabled }
    }

    suspend fun setBackend(backend: ImageGenBackend) {
        context.imageGenPrefsDataStore.edit { it[Keys.BACKEND] = backend.name }
    }

    suspend fun setModelId(modelId: String) {
        val clean = modelId.trim().ifEmpty { ImageGenPreferences.DEFAULT_HF_MODEL_ID }
        context.imageGenPrefsDataStore.edit { it[Keys.MODEL_ID] = clean }
    }

    suspend fun setCustomBaseUrl(url: String) {
        val clean = url.trim().trimEnd('/').ifEmpty { ImageGenPreferences.DEFAULT_A1111_URL }
        context.imageGenPrefsDataStore.edit { it[Keys.CUSTOM_BASE_URL] = clean }
    }

    suspend fun setCloudOptIn(optedIn: Boolean) {
        context.imageGenPrefsDataStore.edit { it[Keys.CLOUD_OPT_IN] = optedIn }
    }

    suspend fun saveToken(rawToken: String) {
        val trimmed = rawToken.trim()
        if (trimmed.isEmpty()) {
            clearToken()
            return
        }
        val encrypted = cryptoManager.encryptToBase64(trimmed)
        context.imageGenPrefsDataStore.edit { it[Keys.ENCRYPTED_TOKEN] = encrypted }
    }

    suspend fun readDecryptedToken(): String? {
        val encrypted = context.imageGenPrefsDataStore.data.first()[Keys.ENCRYPTED_TOKEN] ?: return null
        return cryptoManager.decryptFromBase64(encrypted)
    }

    suspend fun clearToken() {
        context.imageGenPrefsDataStore.edit { it.remove(Keys.ENCRYPTED_TOKEN) }
        cryptoManager.deleteKey()
    }
}
