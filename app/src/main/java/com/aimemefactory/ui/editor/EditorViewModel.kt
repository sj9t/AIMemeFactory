package com.aimemefactory.ui.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.data.ai.GeminiVisionClient
import com.aimemefactory.data.ai.MemeCaptionGenerator
import com.aimemefactory.data.local.datastore.GeminiPreferencesStore
import com.aimemefactory.domain.ai.CaptionLanguage
import com.aimemefactory.domain.ai.CaptionPlacementPlanner
import com.aimemefactory.domain.ai.CaptionStyleMood
import com.aimemefactory.domain.ai.CaptionSuggestion
import com.aimemefactory.domain.ai.GeminiPreferences
import com.aimemefactory.domain.ai.ImageAnalysisResult
import com.aimemefactory.domain.ai.MemePromptBuilder
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.ModelManagerStatus
import com.aimemefactory.domain.editor.EditorHistoryManager
import com.aimemefactory.domain.editor.LayerGeometry
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.model.MemeTextAlignment
import com.aimemefactory.domain.model.StickerSource
import com.aimemefactory.domain.model.TextStyleSpec
import com.aimemefactory.domain.repository.ProjectRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class EditorToolTab(val label: String) {
    TEXT("Text"),
    AI("AI"),
    STICKERS("Stickers"),
    LAYERS("Layers"),
    CANVAS("Canvas"),
}

data class EditorUiState(
    val projectId: String = "",
    val projectTitle: String = "",
    val document: MemeDocument = MemeDocument(),
    val selectedLayerId: String? = null,
    val activeTab: EditorToolTab = EditorToolTab.TEXT,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val showHorizontalCenterGuide: Boolean = false,
    val showVerticalCenterGuide: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val statusMessage: String? = null,
    val aiAnalysis: ImageAnalysisResult? = null,
    val isAnalyzingImage: Boolean = false,
    val aiLanguage: CaptionLanguage = CaptionLanguage.ENGLISH,
    val aiMood: CaptionStyleMood = CaptionStyleMood.WITTY,
    val aiTopicHint: String = "",
    val isGeneratingCaptions: Boolean = false,
    val streamingPreview: String = "",
    val generatedCaptions: List<CaptionSuggestion> = emptyList(),
    val modelStatus: ModelManagerStatus = ModelManagerStatus(),
    val geminiPreferences: GeminiPreferences = GeminiPreferences(),
    val geminiSceneContext: String? = null,
    val showGeminiConsentDialog: Boolean = false,
) {
    val selectedLayer: MemeLayer?
        get() = document.layers.firstOrNull { it.id == selectedLayerId }
}

class EditorViewModel(
    private val projectId: String,
    private val projectRepository: ProjectRepository,
    private val captionGenerator: MemeCaptionGenerator? = null,
    private val modelManager: ModelManager? = null,
    private val geminiVisionClient: GeminiVisionClient? = null,
    private val geminiStore: GeminiPreferencesStore? = null,
) : ViewModel() {

    private val historyManager = EditorHistoryManager(MemeDocument())
    private var loadedProject: MemeProject? = null
    private var gestureStartDocument: MemeDocument? = null
    private var autoSaveJob: Job? = null

    private val _uiState = MutableStateFlow(EditorUiState(projectId = projectId))
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    init {
        loadProject()
        observeModelStatus()
        observeGeminiPreferences()
    }

    private fun observeGeminiPreferences() {
        val store = geminiStore ?: return
        viewModelScope.launch {
            store.preferences.collect { gPrefs ->
                _uiState.update { it.copy(geminiPreferences = gPrefs) }
            }
        }
    }

    private fun observeModelStatus() {
        val mgr = modelManager ?: return
        viewModelScope.launch {
            mgr.status.collect { mStatus ->
                _uiState.update { it.copy(modelStatus = mStatus) }
            }
        }
    }

    private fun loadProject() {
        viewModelScope.launch {
            val project = projectRepository.getProject(projectId)
            if (project == null) {
                _uiState.update {
                    it.copy(isLoading = false, statusMessage = "Project not found")
                }
                return@launch
            }
            loadedProject = project
            historyManager.reset(project.document, "Loaded")
            val initialSelected = project.document.orderedLayers.lastOrNull()?.id
            _uiState.update {
                it.copy(
                    projectId = project.id,
                    projectTitle = project.title,
                    document = project.document,
                    selectedLayerId = initialSelected,
                    canUndo = historyManager.canUndo,
                    canRedo = historyManager.canRedo,
                    isLoading = false,
                )
            }
        }
    }

    fun selectTab(tab: EditorToolTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectLayer(layerId: String?) {
        _uiState.update { state ->
            val layer = state.document.layers.firstOrNull { it.id == layerId }
            val nextTab = when (layer) {
                is MemeLayer.TextLayer -> EditorToolTab.TEXT
                is MemeLayer.StickerLayer -> EditorToolTab.STICKERS
                null -> state.activeTab
            }
            state.copy(selectedLayerId = layerId, activeTab = nextTab)
        }
    }

    fun addTextLayer(initialText: String = "NEW CAPTION") {
        val current = _uiState.value.document
        val nextZ = (current.layers.maxOfOrNull { it.zIndex } ?: -1) + 1
        val offsetIndex = current.layers.count { it is MemeLayer.TextLayer }
        val yPos = when (offsetIndex % 3) {
            0 -> 0.14f
            1 -> 0.86f
            else -> 0.50f
        }
        val newLayer = MemeLayer.TextLayer(
            id = UUID.randomUUID().toString(),
            x = 0.5f,
            y = yPos,
            zIndex = nextZ,
            text = initialText,
        )
        val updated = current.copy(layers = current.layers + newLayer)
        commitDocumentChange(updated, "Added text", selectedLayerId = newLayer.id)
        _uiState.update { it.copy(activeTab = EditorToolTab.TEXT) }
    }

    fun addBundledSticker(stickerId: String) {
        val current = _uiState.value.document
        val nextZ = (current.layers.maxOfOrNull { it.zIndex } ?: -1) + 1
        val newLayer = MemeLayer.StickerLayer(
            id = UUID.randomUUID().toString(),
            x = 0.5f,
            y = 0.5f,
            zIndex = nextZ,
            source = StickerSource.Bundled(stickerId),
        )
        val updated = current.copy(layers = current.layers + newLayer)
        commitDocumentChange(updated, "Added sticker", selectedLayerId = newLayer.id)
    }

    fun importStickerImage(uri: Uri) {
        viewModelScope.launch {
            runCatching { projectRepository.importStickerImage(projectId, uri) }
                .onSuccess { relPath ->
                    val current = _uiState.value.document
                    val nextZ = (current.layers.maxOfOrNull { it.zIndex } ?: -1) + 1
                    val newLayer = MemeLayer.StickerLayer(
                        id = UUID.randomUUID().toString(),
                        x = 0.5f,
                        y = 0.5f,
                        zIndex = nextZ,
                        source = StickerSource.LocalFile(relPath),
                    )
                    val updated = current.copy(layers = current.layers + newLayer)
                    commitDocumentChange(updated, "Imported sticker", selectedLayerId = newLayer.id)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Sticker import failed: ${err.message}") }
                }
        }
    }

    fun updateSelectedText(text: String) {
        val selected = _uiState.value.selectedLayer as? MemeLayer.TextLayer ?: return
        if (selected.text == text) return
        val updated = replaceLayer(selected.copy(text = text))
        commitDocumentChange(updated, "Edited text")
    }

    fun updateSelectedTextStyle(transform: (TextStyleSpec) -> TextStyleSpec) {
        val selected = _uiState.value.selectedLayer as? MemeLayer.TextLayer ?: return
        val updated = replaceLayer(selected.copy(style = transform(selected.style)))
        commitDocumentChange(updated, "Styled text")
    }

    fun toggleSelectedStickerFlip() {
        val selected = _uiState.value.selectedLayer as? MemeLayer.StickerLayer ?: return
        val updated = replaceLayer(selected.copy(flipHorizontal = !selected.flipHorizontal))
        commitDocumentChange(updated, "Flipped sticker")
    }

    fun updateSelectedLayerOpacity(opacity: Float) {
        val selected = _uiState.value.selectedLayer ?: return
        val updated = replaceLayer(selected.withOpacity(opacity))
        commitDocumentChange(updated, "Changed opacity")
    }

    fun updateSelectedLayerScale(scale: Float) {
        val selected = _uiState.value.selectedLayer ?: return
        if (selected.isLocked) return
        val updated = replaceLayer(selected.withTransform(scale = scale))
        commitDocumentChange(updated, "Resized layer")
    }

    fun updateSelectedLayerRotation(degrees: Float) {
        val selected = _uiState.value.selectedLayer ?: return
        if (selected.isLocked) return
        val updated = replaceLayer(selected.withTransform(rotationDegrees = degrees))
        commitDocumentChange(updated, "Rotated layer")
    }

    fun centerSelectedLayer() {
        val selected = _uiState.value.selectedLayer ?: return
        if (selected.isLocked) return
        val updated = replaceLayer(selected.withTransform(x = 0.5f, y = 0.5f))
        commitDocumentChange(updated, "Centered layer")
    }

    fun beginTransformGesture() {
        if (gestureStartDocument == null) {
            gestureStartDocument = _uiState.value.document
        }
    }

    fun applyTransformDelta(
        layerId: String,
        dxNorm: Float,
        dyNorm: Float,
        zoomFactor: Float,
        rotationDelta: Float,
    ) {
        val doc = _uiState.value.document
        val layer = doc.layers.firstOrNull { it.id == layerId } ?: return
        if (layer.isLocked) return

        val rawX = layer.x + dxNorm
        val rawY = layer.y + dyNorm
        val snapped = LayerGeometry.snapToCenter(rawX, rawY)

        val transformed = layer.withTransform(
            x = snapped.x,
            y = snapped.y,
            scale = layer.scale * zoomFactor,
            rotationDegrees = layer.rotationDegrees + rotationDelta,
        )
        val updated = doc.copy(
            layers = doc.layers.map { if (it.id == layerId) transformed else it },
        )
        _uiState.update {
            it.copy(
                document = updated,
                showHorizontalCenterGuide = snapped.snappedHorizontalCenter,
                showVerticalCenterGuide = snapped.snappedVerticalCenter,
            )
        }
    }

    fun commitTransformGesture() {
        val startDoc = gestureStartDocument
        gestureStartDocument = null
        val endDoc = _uiState.value.document
        _uiState.update {
            it.copy(showHorizontalCenterGuide = false, showVerticalCenterGuide = false)
        }
        if (startDoc != null && startDoc != endDoc) {
            commitDocumentChange(endDoc, "Moved/Transformed layer")
        }
    }

    fun moveLayerUp(layerId: String) {
        val current = _uiState.value.document
        val updated = current.copy(layers = LayerGeometry.moveLayerUp(current.layers, layerId))
        commitDocumentChange(updated, "Reordered layer")
    }

    fun moveLayerDown(layerId: String) {
        val current = _uiState.value.document
        val updated = current.copy(layers = LayerGeometry.moveLayerDown(current.layers, layerId))
        commitDocumentChange(updated, "Reordered layer")
    }

    fun toggleLayerVisibility(layerId: String) {
        val layer = _uiState.value.document.layers.firstOrNull { it.id == layerId } ?: return
        commitDocumentChange(replaceLayer(layer.withVisible(!layer.isVisible)), "Toggled visibility")
    }

    fun toggleLayerLock(layerId: String) {
        val layer = _uiState.value.document.layers.firstOrNull { it.id == layerId } ?: return
        commitDocumentChange(replaceLayer(layer.withLocked(!layer.isLocked)), "Toggled lock")
    }

    fun duplicateLayer(layerId: String) {
        val current = _uiState.value.document
        val source = current.layers.firstOrNull { it.id == layerId } ?: return
        val nextZ = (current.layers.maxOfOrNull { it.zIndex } ?: -1) + 1
        val copyId = UUID.randomUUID().toString()
        val copyLayer: MemeLayer = when (source) {
            is MemeLayer.TextLayer -> source.copy(
                id = copyId,
                x = (source.x + 0.04f).coerceAtMost(0.92f),
                y = (source.y + 0.04f).coerceAtMost(0.92f),
                zIndex = nextZ,
                isLocked = false,
            )
            is MemeLayer.StickerLayer -> source.copy(
                id = copyId,
                x = (source.x + 0.04f).coerceAtMost(0.92f),
                y = (source.y + 0.04f).coerceAtMost(0.92f),
                zIndex = nextZ,
                isLocked = false,
            )
        }
        val updated = current.copy(layers = current.layers + copyLayer)
        commitDocumentChange(updated, "Duplicated layer", selectedLayerId = copyId)
    }

    fun deleteLayer(layerId: String) {
        val current = _uiState.value.document
        val remaining = LayerGeometry.reindexZOrder(current.layers.filterNot { it.id == layerId })
        val nextSelected = if (_uiState.value.selectedLayerId == layerId) {
            remaining.lastOrNull()?.id
        } else {
            _uiState.value.selectedLayerId
        }
        commitDocumentChange(
            current.copy(layers = remaining),
            "Deleted layer",
            selectedLayerId = nextSelected,
        )
    }

    fun setCanvasAspectRatio(aspectRatio: Float) {
        val current = _uiState.value.document
        commitDocumentChange(current.copy(canvasAspectRatio = aspectRatio), "Changed aspect ratio")
    }

    fun setCanvasBackgroundColor(colorArgb: Long) {
        val current = _uiState.value.document
        commitDocumentChange(current.copy(backgroundColorArgb = colorArgb), "Changed canvas color")
    }

    fun replaceBaseImage(uri: Uri) {
        viewModelScope.launch {
            runCatching { projectRepository.replaceBaseImage(projectId, uri) }
                .onSuccess { (relPath, ratio) ->
                    val current = _uiState.value.document
                    val updated = current.copy(
                        baseImageRelativePath = relPath,
                        bundledTemplateAssetPath = null,
                        canvasAspectRatio = ratio.coerceIn(0.4f, 2.5f),
                    )
                    commitDocumentChange(updated, "Replaced photo")
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Failed to load image: ${err.message}") }
                }
        }
    }

    fun undo() {
        val previous = historyManager.undo() ?: return
        applyHistoryResult(previous)
    }

    fun redo() {
        val next = historyManager.redo() ?: return
        applyHistoryResult(next)
    }

    fun saveSnapshotNow(label: String = "Manual Snapshot") {
        val proj = loadedProject ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                projectRepository.saveProject(
                    proj.copy(document = _uiState.value.document),
                    historyLabel = label,
                    regenerateThumbnail = true,
                )
            }.onSuccess { saved ->
                loadedProject = saved
                _uiState.update { it.copy(isSaving = false, statusMessage = "Revision snapshot saved") }
            }.onFailure { err ->
                _uiState.update { it.copy(isSaving = false, statusMessage = "Save failed: ${err.message}") }
            }
        }
    }

    fun flushSaveBeforeExit(onSaved: () -> Unit) {
        autoSaveJob?.cancel()
        val proj = loadedProject
        if (proj == null) {
            onSaved()
            return
        }
        viewModelScope.launch {
            runCatching {
                projectRepository.saveProject(
                    proj.copy(document = _uiState.value.document),
                    historyLabel = null,
                    regenerateThumbnail = true,
                )
            }.onSuccess { saved ->
                loadedProject = saved
            }
            onSaved()
        }
    }

    fun applyQuickTextStylePreset(presetName: String) {
        when (presetName) {
            "classic" -> updateSelectedTextStyle {
                it.copy(
                    fontId = "anton_regular",
                    textColorArgb = 0xFFFFFFFFL,
                    strokeColorArgb = 0xFF000000L,
                    strokeWidthFraction = 0.12f,
                    backgroundColorArgb = null,
                    isAllCaps = true,
                )
            }
            "hindi_bold" -> updateSelectedTextStyle {
                it.copy(
                    fontId = "mukta_extrabold",
                    textColorArgb = 0xFFFFFFFFL,
                    strokeColorArgb = 0xFF111111L,
                    strokeWidthFraction = 0.10f,
                    backgroundColorArgb = null,
                    isAllCaps = false,
                )
            }
            "desi_yellow" -> updateSelectedTextStyle {
                it.copy(
                    fontId = "poppins_extrabold",
                    textColorArgb = 0xFFFFEB3BL,
                    strokeColorArgb = 0xFF1B1B1BL,
                    strokeWidthFraction = 0.11f,
                    backgroundColorArgb = null,
                    isAllCaps = false,
                )
            }
            "dark_pill" -> updateSelectedTextStyle {
                it.copy(
                    fontId = "hind_bold",
                    textColorArgb = 0xFFFFFFFFL,
                    strokeWidthFraction = 0f,
                    backgroundColorArgb = 0xDD14161DL,
                    isAllCaps = false,
                )
            }
            "breaking_red" -> updateSelectedTextStyle {
                it.copy(
                    fontId = "mukta_extrabold",
                    textColorArgb = 0xFFFFFFFFL,
                    strokeWidthFraction = 0f,
                    backgroundColorArgb = 0xEEC62828L,
                    isAllCaps = false,
                )
            }
        }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun setAiLanguage(language: CaptionLanguage) {
        _uiState.update { it.copy(aiLanguage = language) }
    }

    fun setAiMood(mood: CaptionStyleMood) {
        _uiState.update { it.copy(aiMood = mood) }
    }

    fun setAiTopicHint(hint: String) {
        _uiState.update { it.copy(aiTopicHint = hint) }
    }

    fun runImageAnalysis() {
        val generator = captionGenerator ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingImage = true) }
            runCatching { generator.analyzeImage(_uiState.value.document) }
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            isAnalyzingImage = false,
                            aiAnalysis = result,
                            statusMessage = "Found ${result.ocrBlocks.size} text region(s), ${result.uniqueTagLabels.size} object tag(s)",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isAnalyzingImage = false, statusMessage = "Vision scan failed: ${err.message}")
                    }
                }
        }
    }

    fun autoPositionTextLayers() {
        val generator = captionGenerator ?: return
        viewModelScope.launch {
            val analysis = _uiState.value.aiAnalysis ?: run {
                _uiState.update { it.copy(isAnalyzingImage = true) }
                runCatching { generator.analyzeImage(_uiState.value.document) }
                    .getOrDefault(ImageAnalysisResult())
                    .also { res -> _uiState.update { it.copy(isAnalyzingImage = false, aiAnalysis = res) } }
            }

            val current = _uiState.value.document
            val textLayers = current.layers.filterIsInstance<MemeLayer.TextLayer>().filter { !it.isLocked }
            if (textLayers.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "No unlocked text layers to position") }
                return@launch
            }
            val anchors = CaptionPlacementPlanner.planPositionsForCount(analysis, textLayers.size)
            val positionById = textLayers.mapIndexed { idx, layer -> layer.id to anchors[idx] }.toMap()
            val updated = current.copy(
                layers = current.layers.map { layer ->
                    val target = positionById[layer.id]
                    if (target != null) layer.withTransform(x = target.first, y = target.second) else layer
                },
            )
            commitDocumentChange(updated, "Auto-positioned text (OCR)")
            _uiState.update { it.copy(statusMessage = "Repositioned ${textLayers.size} text layer(s) to clear zones") }
        }
    }

    fun generateBatchCaptions(preferFallback: Boolean = false) {
        val generator = captionGenerator ?: return
        val state = _uiState.value
        viewModelScope.launch {
            val modelStatus = modelManager?.status?.value
            _uiState.update {
                it.copy(
                    isGeneratingCaptions = true,
                    streamingPreview = when {
                        !preferFallback && modelStatus?.isVisionModelLoaded == true ->
                            "Encoding image & thinking offline (Vision AI)..."
                        !preferFallback && modelStatus?.lifecycleState == com.aimemefactory.domain.ai.ModelLifecycleState.LOADED ->
                            "Warming up ${modelStatus.selectedQuantization.displayName} on CPU..."
                        else -> "Generating captions..."
                    },
                    generatedCaptions = emptyList(),
                )
            }
            val analysis = state.aiAnalysis ?: runCatching {
                generator.analyzeImage(state.document)
            }.getOrDefault(ImageAnalysisResult()).also { res ->
                _uiState.update { it.copy(aiAnalysis = res) }
            }

            runCatching {
                generator.generateBatch(
                    analysis = analysis,
                    language = state.aiLanguage,
                    mood = state.aiMood,
                    userTopic = state.aiTopicHint,
                    batchCount = 5,
                    preferFallback = preferFallback,
                    document = state.document,
                    onStreamUpdate = { partial ->
                        _uiState.update { it.copy(streamingPreview = partial) }
                    },
                )
            }.onSuccess { suggestions ->
                _uiState.update {
                    it.copy(
                        isGeneratingCaptions = false,
                        streamingPreview = "",
                        generatedCaptions = suggestions,
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isGeneratingCaptions = false,
                        statusMessage = "Generation failed: ${err.message}",
                    )
                }
            }
        }
    }

    fun cancelCaptionGeneration() {
        captionGenerator?.cancelGeneration()
        _uiState.update { it.copy(isGeneratingCaptions = false, streamingPreview = "") }
    }

    fun applyCaptionSuggestion(suggestion: CaptionSuggestion) {
        val current = _uiState.value.document
        val nextZ = (current.layers.maxOfOrNull { it.zIndex } ?: -1) + 1
        val fontId = if (MemePromptBuilder.hasDevanagariScript(suggestion.text)) {
            "mukta_extrabold"
        } else {
            TextStyleSpec.DEFAULT_FONT_ID
        }
        val newLayer = MemeLayer.TextLayer(
            id = UUID.randomUUID().toString(),
            x = suggestion.suggestedX,
            y = suggestion.suggestedY,
            zIndex = nextZ,
            text = suggestion.text,
            style = TextStyleSpec(fontId = fontId),
        )
        val updated = current.copy(layers = current.layers + newLayer)
        commitDocumentChange(updated, "Applied AI caption", selectedLayerId = newLayer.id)
        _uiState.update { it.copy(activeTab = EditorToolTab.TEXT) }
    }

    fun requestGeminiVision() {
        val prefs = _uiState.value.geminiPreferences
        if (!prefs.isCloudOptedIn || !prefs.hasApiKey) {
            _uiState.update { it.copy(showGeminiConsentDialog = true) }
            return
        }
        runGeminiVisionCall()
    }

    fun dismissGeminiConsentDialog() {
        _uiState.update { it.copy(showGeminiConsentDialog = false) }
    }

    fun acceptGeminiConsentAndRun(optionalNewApiKey: String?) {
        val store = geminiStore ?: return
        viewModelScope.launch {
            if (!optionalNewApiKey.isNullOrBlank()) {
                store.saveApiKey(optionalNewApiKey)
            }
            store.setCloudOptIn(true)
            _uiState.update { it.copy(showGeminiConsentDialog = false) }
            runGeminiVisionCall()
        }
    }

    private fun runGeminiVisionCall() {
        val client = geminiVisionClient ?: return
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingCaptions = true, streamingPreview = "Analyzing image with Gemini Flash Vision...") }
            val analysis = state.aiAnalysis ?: ImageAnalysisResult()
            runCatching {
                client.analyzeAndSuggestCaptions(
                    document = state.document,
                    analysis = analysis,
                    language = state.aiLanguage,
                    mood = state.aiMood,
                    userTopic = state.aiTopicHint,
                )
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isGeneratingCaptions = false,
                        streamingPreview = "",
                        geminiSceneContext = result.sceneContext,
                        generatedCaptions = result.suggestions,
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isGeneratingCaptions = false,
                        streamingPreview = "",
                        statusMessage = err.message ?: "Gemini Vision request failed",
                    )
                }
            }
        }
    }

    private fun replaceLayer(updatedLayer: MemeLayer): MemeDocument {
        val current = _uiState.value.document
        return current.copy(
            layers = current.layers.map { if (it.id == updatedLayer.id) updatedLayer else it },
        )
    }

    private fun commitDocumentChange(
        updated: MemeDocument,
        label: String,
        selectedLayerId: String? = _uiState.value.selectedLayerId,
    ) {
        val pushed = historyManager.push(updated, label)
        _uiState.update {
            it.copy(
                document = updated,
                selectedLayerId = selectedLayerId,
                canUndo = historyManager.canUndo,
                canRedo = historyManager.canRedo,
            )
        }
        if (pushed) {
            scheduleDebouncedSave()
        }
    }

    private fun applyHistoryResult(document: MemeDocument) {
        val currentSelected = _uiState.value.selectedLayerId
        val nextSelected = if (document.layers.any { it.id == currentSelected }) {
            currentSelected
        } else {
            document.orderedLayers.lastOrNull()?.id
        }
        _uiState.update {
            it.copy(
                document = document,
                selectedLayerId = nextSelected,
                canUndo = historyManager.canUndo,
                canRedo = historyManager.canRedo,
            )
        }
        scheduleDebouncedSave()
    }

    private fun scheduleDebouncedSave() {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(800)
            val proj = loadedProject ?: return@launch
            runCatching {
                projectRepository.saveProject(
                    proj.copy(document = _uiState.value.document),
                    historyLabel = null,
                    regenerateThumbnail = false,
                )
            }.onSuccess { saved ->
                loadedProject = saved
            }
        }
    }
}
