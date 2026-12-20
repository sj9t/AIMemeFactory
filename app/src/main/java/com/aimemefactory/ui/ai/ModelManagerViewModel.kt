package com.aimemefactory.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.ModelManagerStatus
import com.aimemefactory.domain.ai.ModelQuantization
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelManagerUiState(
    val status: ModelManagerStatus = ModelManagerStatus(),
    val statusMessage: String? = null,
)

class ModelManagerViewModel(
    private val modelManager: ModelManager,
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ModelManagerUiState> = combine(
        modelManager.status,
        statusMessage,
    ) { status, msg ->
        ModelManagerUiState(status = status, statusMessage = msg)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ModelManagerUiState(),
    )

    init {
        modelManager.refreshStatus()
    }

    fun refresh() = modelManager.refreshStatus()

    fun selectQuantization(quantization: ModelQuantization) {
        modelManager.selectQuantization(quantization)
    }

    fun startDownload(quantization: ModelQuantization) {
        modelManager.startDownload(quantization)
    }

    fun cancelDownload() {
        modelManager.cancelDownload()
        statusMessage.value = "Download paused/cancelled (.part file kept for resume)"
    }

    fun loadSelectedModel() {
        viewModelScope.launch {
            modelManager.loadSelectedModel()
                .onSuccess { statusMessage.value = "Model loaded into RAM" }
                .onFailure { err -> statusMessage.value = err.message ?: "Load failed" }
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            modelManager.unloadModel()
            statusMessage.value = "Model unloaded from RAM"
        }
    }

    fun deleteModel(quantization: ModelQuantization) {
        viewModelScope.launch {
            modelManager.deleteModel(quantization)
            statusMessage.value = "Deleted ${quantization.fileName}"
        }
    }

    fun consumeStatusMessage() {
        statusMessage.value = null
    }
}
