package com.aimemefactory.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aimemefactory.data.security.KeystoreCryptoManager
import com.aimemefactory.domain.ai.GeminiPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.geminiPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ai_meme_factory_gemini_prefs",
)

/**
 * Stores opt-in Gemini cloud settings and the Keystore-encrypted API key.
 */
class GeminiPreferencesStore(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager = KeystoreCryptoManager(),
) {
    private object Keys {
        val ENCRYPTED_API_KEY = stringPreferencesKey("encrypted_gemini_api_key")
        val CLOUD_VISION_OPT_IN = booleanPreferencesKey("gemini_cloud_opt_in")
        val MODEL_ID = stringPreferencesKey("gemini_model_id")
    }

    val preferences: Flow<GeminiPreferences> = context.geminiPrefsDataStore.data.map { prefs ->
        val encrypted = prefs[Keys.ENCRYPTED_API_KEY]
        GeminiPreferences(
            hasApiKey = !encrypted.isNullOrBlank(),
            isCloudOptedIn = prefs[Keys.CLOUD_VISION_OPT_IN] ?: false,
            modelId = prefs[Keys.MODEL_ID]?.takeIf { it.isNotBlank() } ?: GeminiPreferences.DEFAULT_MODEL_ID,
        )
    }

    suspend fun saveApiKey(rawApiKey: String) {
        val trimmed = rawApiKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey()
            return
        }
        val encrypted = cryptoManager.encryptToBase64(trimmed)
        context.geminiPrefsDataStore.edit { it[Keys.ENCRYPTED_API_KEY] = encrypted }
    }

    suspend fun readDecryptedApiKey(): String? {
        val encrypted = context.geminiPrefsDataStore.data.first()[Keys.ENCRYPTED_API_KEY] ?: return null
        return cryptoManager.decryptFromBase64(encrypted)
    }

    suspend fun clearApiKey() {
        context.geminiPrefsDataStore.edit { it.remove(Keys.ENCRYPTED_API_KEY) }
        cryptoManager.deleteKey()
    }

    suspend fun setCloudOptIn(optedIn: Boolean) {
        context.geminiPrefsDataStore.edit { it[Keys.CLOUD_VISION_OPT_IN] = optedIn }
    }

    suspend fun setModelId(modelId: String) {
        val clean = modelId.trim().ifEmpty { GeminiPreferences.DEFAULT_MODEL_ID }
        context.geminiPrefsDataStore.edit { it[Keys.MODEL_ID] = clean }
    }
}
