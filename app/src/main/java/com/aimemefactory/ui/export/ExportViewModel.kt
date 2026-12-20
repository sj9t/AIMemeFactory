package com.aimemefactory.ui.export

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.data.export.MediaExporter
import com.aimemefactory.data.rendering.MemeBitmapRenderer
import com.aimemefactory.domain.model.ExportFormat
import com.aimemefactory.domain.model.ExportPreset
import com.aimemefactory.domain.model.ExportRequest
import com.aimemefactory.domain.model.FramingMode
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.repository.ProjectRepository
import com.aimemefactory.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExportUiState(
    val projectTitle: String = "",
    val request: ExportRequest = ExportRequest(),
    val previewBitmap: Bitmap? = null,
    val outputWidthPx: Int = 1080,
    val outputHeightPx: Int = 1080,
    val isRenderingPreview: Boolean = true,
    val isExporting: Boolean = false,
    val statusMessage: String? = null,
)

class ExportViewModel(
    private val projectId: String,
    private val projectRepository: ProjectRepository,
    private val settingsRepository: SettingsRepository,
    private val bitmapRenderer: MemeBitmapRenderer,
    private val mediaExporter: MediaExporter,
) : ViewModel() {

    private var loadedProject: MemeProject? = null

    private val _uiState = MutableStateFlow(ExportUiState())
    val uiState: StateFlow<ExportUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val prefs = settingsRepository.preferences.first()
            val project = projectRepository.getProject(projectId)
            if (project == null) {
                _uiState.update { it.copy(isRenderingPreview = false, statusMessage = "Project not found") }
                return@launch
            }
            loadedProject = project
            val initialReq = ExportRequest(
                preset = ExportPreset.INSTAGRAM_SQUARE,
                format = prefs.defaultExportFormat,
                backgroundColorArgb = project.document.backgroundColorArgb,
            )
            _uiState.update {
                it.copy(
                    projectTitle = project.title,
                    request = initialReq,
                )
            }
            refreshPreview()
        }
    }

    fun selectPreset(preset: ExportPreset) {
        _uiState.update { state ->
            state.copy(
                request = state.request.copy(
                    preset = preset,
                    format = preset.defaultFormat,
                    transparentBackground = if (preset.supportsTransparency) state.request.transparentBackground else false,
                ),
            )
        }
        refreshPreview()
    }

    fun selectFramingMode(mode: FramingMode) {
        _uiState.update { it.copy(request = it.request.copy(framingMode = mode)) }
        refreshPreview()
    }

    fun selectFormat(format: ExportFormat) {
        _uiState.update { it.copy(request = it.request.copy(format = format)) }
    }

    fun setQuality(quality: Int) {
        _uiState.update { it.copy(request = it.request.copy(quality = quality.coerceIn(50, 100))) }
    }

    fun setTransparentBackground(enabled: Boolean) {
        _uiState.update { it.copy(request = it.request.copy(transparentBackground = enabled)) }
        refreshPreview()
    }

    fun setBackgroundColor(argb: Long) {
        _uiState.update { it.copy(request = it.request.copy(backgroundColorArgb = argb)) }
        refreshPreview()
    }

    fun saveToGallery() {
        val project = loadedProject ?: return
        val req = _uiState.value.request
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            runCatching {
                val bitmap = bitmapRenderer.renderForExport(project.document, req)
                try {
                    mediaExporter.saveToGallery(bitmap, project.title, req.format, req.quality)
                } finally {
                    bitmap.recycle()
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        statusMessage = "Saved to Pictures/AI Meme Factory (${req.preset.platform})",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isExporting = false, statusMessage = "Export failed: ${err.message}")
                }
            }
        }
    }

    fun prepareShare(onUriReady: (Uri, String) -> Unit) {
        val project = loadedProject ?: return
        val req = _uiState.value.request
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            runCatching {
                val bitmap = bitmapRenderer.renderForExport(project.document, req)
                try {
                    mediaExporter.prepareShareUri(bitmap, project.title, req.format, req.quality)
                } finally {
                    bitmap.recycle()
                }
            }.onSuccess { uri ->
                _uiState.update { it.copy(isExporting = false) }
                onUriReady(uri, req.format.mimeType)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isExporting = false, statusMessage = "Share failed: ${err.message}")
                }
            }
        }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun refreshPreview() {
        val project = loadedProject ?: return
        val req = _uiState.value.request
        val (w, h) = req.preset.resolveDimensions(project.document.canvasAspectRatio)
        viewModelScope.launch {
            _uiState.update {
                it.copy(isRenderingPreview = true, outputWidthPx = w, outputHeightPx = h)
            }
            val bmp = runCatching { bitmapRenderer.renderForExport(project.document, req) }.getOrNull()
            _uiState.update { state ->
                state.copy(
                    previewBitmap = bmp,
                    isRenderingPreview = false,
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.value.previewBitmap?.recycle()
    }
}
