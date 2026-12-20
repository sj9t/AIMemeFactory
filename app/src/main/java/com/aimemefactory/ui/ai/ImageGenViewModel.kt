package com.aimemefactory.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.data.ai.StableDiffusionClient
import com.aimemefactory.data.local.datastore.ImageGenPreferencesStore
import com.aimemefactory.domain.ai.ImageGenAspect
import com.aimemefactory.domain.ai.ImageGenBackend
import com.aimemefactory.domain.ai.ImageGenPreferences
import com.aimemefactory.domain.ai.ImageGenRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImageGenUiState(
    val preferences: ImageGenPreferences = ImageGenPreferences(),
    val request: ImageGenRequest = ImageGenRequest(prompt = ""),
    val isGenerating: Boolean = false,
    val showConsentDialog: Boolean = false,
    val statusMessage: String? = null,
)

class ImageGenViewModel(
    private val prefsStore: ImageGenPreferencesStore,
    private val client: StableDiffusionClient,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalFormState())

    private data class LocalFormState(
        val request: ImageGenRequest = ImageGenRequest(prompt = ""),
        val isGenerating: Boolean = false,
        val showConsentDialog: Boolean = false,
        val statusMessage: String? = null,
    )

    val uiState: StateFlow<ImageGenUiState> = combine(
        prefsStore.preferences,
        localState,
    ) { prefs, form ->
        ImageGenUiState(
            preferences = prefs,
            request = form.request,
            isGenerating = form.isGenerating,
            showConsentDialog = form.showConsentDialog,
            statusMessage = form.statusMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ImageGenUiState(),
    )

    fun setPrompt(prompt: String) {
        localState.update { it.copy(request = it.request.copy(prompt = prompt)) }
    }

    fun setNegativePrompt(negative: String) {
        localState.update { it.copy(request = it.request.copy(negativePrompt = negative)) }
    }

    fun setAspect(aspect: ImageGenAspect) {
        localState.update { it.copy(request = it.request.copy(aspect = aspect)) }
    }

    fun setSteps(steps: Int) {
        localState.update { it.copy(request = it.request.copy(steps = steps.coerceIn(8, 40))) }
    }

    fun setGuidance(guidance: Float) {
        localState.update { it.copy(request = it.request.copy(guidanceScale = guidance.coerceIn(1f, 15f))) }
    }

    fun requestGenerate(onProjectCreated: (String) -> Unit) {
        val state = uiState.value
        if (state.request.prompt.isBlank()) {
            localState.update { it.copy(statusMessage = "Enter a prompt describing the meme scene") }
            return
        }
        if (state.preferences.backend == ImageGenBackend.HUGGING_FACE_ROUTER &&
            (!state.preferences.isCloudOptedIn || !state.preferences.hasApiToken)
        ) {
            localState.update { it.copy(showConsentDialog = true) }
            return
        }
        executeGeneration(onProjectCreated)
    }

    fun dismissConsentDialog() {
        localState.update { it.copy(showConsentDialog = false) }
    }

    fun acceptConsentAndGenerate(tokenDraft: String?, onProjectCreated: (String) -> Unit) {
        viewModelScope.launch {
            if (!tokenDraft.isNullOrBlank()) {
                prefsStore.saveToken(tokenDraft)
            }
            prefsStore.setCloudOptIn(true)
            localState.update { it.copy(showConsentDialog = false) }
            executeGeneration(onProjectCreated)
        }
    }

    private fun executeGeneration(onProjectCreated: (String) -> Unit) {
        val req = localState.value.request
        viewModelScope.launch {
            localState.update { it.copy(isGenerating = true, statusMessage = null) }
            runCatching { client.generateMemeProject(req) }
                .onSuccess { project ->
                    localState.update { it.copy(isGenerating = false) }
                    onProjectCreated(project.id)
                }
                .onFailure { err ->
                    localState.update {
                        it.copy(isGenerating = false, statusMessage = err.message ?: "Generation failed")
                    }
                }
        }
    }

    fun consumeStatusMessage() {
        localState.update { it.copy(statusMessage = null) }
    }
}
