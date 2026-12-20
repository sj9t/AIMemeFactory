package com.aimemefactory.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.data.local.datastore.GeminiPreferencesStore
import com.aimemefactory.data.local.datastore.ImageGenPreferencesStore
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.domain.ai.GeminiPreferences
import com.aimemefactory.domain.ai.ImageGenBackend
import com.aimemefactory.domain.ai.ImageGenPreferences
import com.aimemefactory.domain.model.BackupConflictResolution
import com.aimemefactory.domain.model.ExportFormat
import com.aimemefactory.domain.model.ThemeMode
import com.aimemefactory.domain.model.UserPreferences
import com.aimemefactory.domain.repository.BackupRepository
import com.aimemefactory.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val geminiPreferences: GeminiPreferences = GeminiPreferences(),
    val imageGenPreferences: ImageGenPreferences = ImageGenPreferences(),
    val storageUsedMb: String = "0.0 MB",
    val statusMessage: String? = null,
    val pendingRestoreUri: Uri? = null,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val backupRepository: BackupRepository,
    private val mediaStorage: PrivateMediaStorage,
    private val geminiStore: GeminiPreferencesStore? = null,
    private val imageGenStore: ImageGenPreferencesStore? = null,
) : ViewModel() {

    private val storageUsedMb = MutableStateFlow("Calculating...")
    private val statusMessage = MutableStateFlow<String?>(null)
    private val pendingRestoreUri = MutableStateFlow<Uri?>(null)

    private val geminiPrefsFlow = geminiStore?.preferences ?: MutableStateFlow(GeminiPreferences())
    private val imageGenPrefsFlow = imageGenStore?.preferences ?: MutableStateFlow(ImageGenPreferences())

    private val combinedAiPrefs = combine(geminiPrefsFlow, imageGenPrefsFlow) { g, img -> g to img }

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.preferences,
        combinedAiPrefs,
        storageUsedMb,
        statusMessage,
        pendingRestoreUri,
    ) { prefs, (geminiPrefs, imgPrefs), storage, msg, restoreUri ->
        SettingsUiState(
            preferences = prefs,
            geminiPreferences = geminiPrefs,
            imageGenPreferences = imgPrefs,
            storageUsedMb = storage,
            statusMessage = msg,
            pendingRestoreUri = restoreUri,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    init {
        refreshStorageUsage()
    }

    fun refreshStorageUsage() {
        viewModelScope.launch {
            val bytes = mediaStorage.calculateTotalStorageBytes()
            val mb = bytes / (1024.0 * 1024.0)
            storageUsedMb.value = String.format(java.util.Locale.US, "%.2f MB", mb)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setUseDynamicColor(enabled) }
    }

    fun setDefaultExportFormat(format: ExportFormat) {
        viewModelScope.launch { settingsRepository.setDefaultExportFormat(format) }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            runCatching { backupRepository.exportBackupZip(uri) }
                .onSuccess { count -> statusMessage.value = "Exported $count project(s) to ZIP" }
                .onFailure { err -> statusMessage.value = "Backup failed: ${err.message}" }
        }
    }

    fun requestRestore(uri: Uri) {
        pendingRestoreUri.value = uri
    }

    fun cancelRestore() {
        pendingRestoreUri.value = null
    }

    fun confirmRestore(resolution: BackupConflictResolution) {
        val uri = pendingRestoreUri.value ?: return
        pendingRestoreUri.value = null
        viewModelScope.launch {
            runCatching { backupRepository.restoreBackupZip(uri, resolution) }
                .onSuccess { summary ->
                    refreshStorageUsage()
                    statusMessage.value = "Restored ${summary.importedProjects} project(s)"
                }
                .onFailure { err -> statusMessage.value = "Restore failed: ${err.message}" }
        }
    }

    fun consumeStatusMessage() {
        statusMessage.update { null }
    }

    fun saveGeminiApiKey(rawKey: String) {
        val store = geminiStore ?: return
        viewModelScope.launch {
            runCatching { store.saveApiKey(rawKey) }
                .onSuccess { statusMessage.value = "Gemini API key encrypted with Android Keystore" }
                .onFailure { err -> statusMessage.value = "Keystore save failed: ${err.message}" }
        }
    }

    fun clearGeminiApiKey() {
        val store = geminiStore ?: return
        viewModelScope.launch {
            store.clearApiKey()
            store.setCloudOptIn(false)
            statusMessage.value = "Cleared Gemini API key and revoked cloud opt-in"
        }
    }

    fun setGeminiCloudOptIn(optedIn: Boolean) {
        val store = geminiStore ?: return
        viewModelScope.launch {
            store.setCloudOptIn(optedIn)
        }
    }

    fun setGeminiModelId(modelId: String) {
        val store = geminiStore ?: return
        viewModelScope.launch {
            store.setModelId(modelId)
            statusMessage.value = "Gemini model set to ${modelId.trim()}"
        }
    }

    fun setSdFeatureEnabled(enabled: Boolean) {
        val store = imageGenStore ?: return
        viewModelScope.launch { store.setFeatureEnabled(enabled) }
    }

    fun setSdBackend(backend: ImageGenBackend) {
        val store = imageGenStore ?: return
        viewModelScope.launch { store.setBackend(backend) }
    }

    fun setSdModelId(modelId: String) {
        val store = imageGenStore ?: return
        viewModelScope.launch {
            store.setModelId(modelId)
            statusMessage.value = "SD model updated"
        }
    }

    fun setSdBaseUrl(url: String) {
        val store = imageGenStore ?: return
        viewModelScope.launch {
            store.setCustomBaseUrl(url)
            statusMessage.value = "SD server URL updated"
        }
    }

    fun saveSdToken(rawToken: String) {
        val store = imageGenStore ?: return
        viewModelScope.launch {
            runCatching { store.saveToken(rawToken) }
                .onSuccess { statusMessage.value = "Hugging Face token encrypted with Android Keystore" }
                .onFailure { err -> statusMessage.value = "Token save failed: ${err.message}" }
        }
    }

    fun clearSdToken() {
        val store = imageGenStore ?: return
        viewModelScope.launch {
            store.clearToken()
            store.setCloudOptIn(false)
            statusMessage.value = "Cleared Hugging Face token"
        }
    }
}
