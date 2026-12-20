package com.aimemefactory.ui.video

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.data.ai.GeminiVisionClient
import com.aimemefactory.data.ai.MemeCaptionGenerator
import com.aimemefactory.data.local.datastore.GeminiPreferencesStore
import com.aimemefactory.data.media.GifExportEngine
import com.aimemefactory.data.media.Media3VideoProcessor
import com.aimemefactory.domain.ai.CaptionLanguage
import com.aimemefactory.domain.ai.CaptionStyleMood
import com.aimemefactory.domain.ai.CaptionSuggestion
import com.aimemefactory.domain.ai.GeminiPreferences
import com.aimemefactory.domain.ai.ImageAnalysisResult
import com.aimemefactory.domain.ai.MemePromptBuilder
import com.aimemefactory.domain.ai.ModelLifecycleState
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.ModelManagerStatus
import com.aimemefactory.domain.media.GifExportConfig
import com.aimemefactory.domain.media.SubtitlePosition
import com.aimemefactory.domain.media.SubtitleSegment
import com.aimemefactory.domain.model.TextStyleSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class VideoStudioUiState(
    val sourceUri: Uri? = null,
    val durationMs: Long = 0L,
    val videoWidth: Int = 720,
    val videoHeight: Int = 1280,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val currentPlaybackMs: Long = 0L,
    val subtitles: List<SubtitleSegment> = emptyList(),
    val selectedSubtitleId: String? = null,
    val gifConfig: GifExportConfig = GifExportConfig(),
    val isExporting: Boolean = false,
    val exportProgress: Int = 0,
    val exportLabel: String = "",
    val lastOutputFile: File? = null,
    val lastOutputMimeType: String = "video/mp4",
    val statusMessage: String? = null,
    val aiLanguage: CaptionLanguage = CaptionLanguage.ENGLISH,
    val aiMood: CaptionStyleMood = CaptionStyleMood.WITTY,
    val aiTopicHint: String = "",
    val isGeneratingAi: Boolean = false,
    val streamingPreview: String = "",
    val aiSuggestions: List<CaptionSuggestion> = emptyList(),
    val geminiSceneContext: String? = null,
    val modelStatus: ModelManagerStatus = ModelManagerStatus(),
    val geminiPreferences: GeminiPreferences = GeminiPreferences(),
    val showGeminiConsentDialog: Boolean = false,
) {
    val selectedSubtitle: SubtitleSegment?
        get() = subtitles.firstOrNull { it.id == selectedSubtitleId }
}

class VideoStudioViewModel(
    private val appContext: Context,
    private val videoProcessor: Media3VideoProcessor,
    private val gifExporter: GifExportEngine,
    private val captionGenerator: MemeCaptionGenerator? = null,
    private val modelManager: ModelManager? = null,
    private val geminiVisionClient: GeminiVisionClient? = null,
    private val geminiStore: GeminiPreferencesStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(VideoStudioUiState())
    val uiState: StateFlow<VideoStudioUiState> = _uiState.asStateFlow()

    init {
        modelManager?.let { mgr ->
            viewModelScope.launch {
                mgr.status.collect { st -> _uiState.update { it.copy(modelStatus = st) } }
            }
        }
        geminiStore?.let { store ->
            viewModelScope.launch {
                store.preferences.collect { gPrefs -> _uiState.update { it.copy(geminiPreferences = gPrefs) } }
            }
        }
    }

    fun loadVideo(uri: Uri) {
        viewModelScope.launch {
            runCatching { videoProcessor.inspectVideo(uri) }
                .onSuccess { meta ->
                    val defaultEnd = minOf(meta.durationMs, 15_000L)
                    _uiState.update {
                        it.copy(
                            sourceUri = uri,
                            durationMs = meta.durationMs,
                            videoWidth = meta.width,
                            videoHeight = meta.height,
                            trimStartMs = 0L,
                            trimEndMs = defaultEnd,
                            subtitles = listOf(
                                SubtitleSegment(
                                    id = UUID.randomUUID().toString(),
                                    text = "WHEN THE CODE COMPILES",
                                    startMs = 0L,
                                    endMs = minOf(defaultEnd, 3_000L),
                                ),
                            ),
                            selectedSubtitleId = null,
                            lastOutputFile = null,
                        )
                    }
                    _uiState.update { state ->
                        state.copy(selectedSubtitleId = state.subtitles.firstOrNull()?.id)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Failed to inspect video: ${err.message}") }
                }
        }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val dur = _uiState.value.durationMs.coerceAtLeast(500L)
        val safeStart = startMs.coerceIn(0L, (dur - 400L).coerceAtLeast(0L))
        val safeEnd = endMs.coerceIn((safeStart + 400L).coerceAtMost(dur), dur)
        _uiState.update { it.copy(trimStartMs = safeStart, trimEndMs = safeEnd) }
    }

    fun updatePlaybackPosition(positionMs: Long) {
        _uiState.update { it.copy(currentPlaybackMs = positionMs) }
    }

    fun addSubtitleSegment() {
        val state = _uiState.value
        val start = state.currentPlaybackMs.coerceIn(state.trimStartMs, state.trimEndMs)
        val end = (start + 2_500L).coerceAtMost(state.trimEndMs)
        val seg = SubtitleSegment(
            id = UUID.randomUUID().toString(),
            text = "नया सबटाइटल / NEW LINE",
            startMs = start,
            endMs = end.coerceAtLeast(start + 300L),
            fontId = TextStyleSpec.DEFAULT_FONT_ID,
        )
        _uiState.update {
            it.copy(
                subtitles = it.subtitles + seg,
                selectedSubtitleId = seg.id,
            )
        }
    }

    fun selectSubtitle(id: String) {
        _uiState.update { it.copy(selectedSubtitleId = id) }
    }

    fun updateSelectedSubtitle(transform: (SubtitleSegment) -> SubtitleSegment) {
        val targetId = _uiState.value.selectedSubtitleId ?: return
        _uiState.update { state ->
            state.copy(
                subtitles = state.subtitles.map { seg ->
                    if (seg.id == targetId) transform(seg) else seg
                },
            )
        }
    }

    fun deleteSelectedSubtitle() {
        val targetId = _uiState.value.selectedSubtitleId ?: return
        _uiState.update { state ->
            val remaining = state.subtitles.filterNot { it.id == targetId }
            state.copy(
                subtitles = remaining,
                selectedSubtitleId = remaining.lastOrNull()?.id,
            )
        }
    }

    fun setGifFps(fps: Int) {
        _uiState.update { it.copy(gifConfig = it.gifConfig.copy(fps = fps)) }
    }

    fun setGifWidth(widthPx: Int) {
        _uiState.update { it.copy(gifConfig = it.gifConfig.copy(maxWidthPx = widthPx)) }
    }

    fun exportTrimmedMp4(saveToGallery: Boolean) {
        val state = _uiState.value
        val uri = state.sourceUri ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isExporting = true, exportProgress = 0, exportLabel = "Exporting MP4 (Media3)...")
            }
            val outDir = File(appContext.cacheDir, "shared_videos").apply { mkdirs() }
            val outFile = File(outDir, "meme_clip_${System.currentTimeMillis()}.mp4")
            runCatching {
                videoProcessor.exportTrimmedVideo(
                    sourceUri = uri,
                    startMs = state.trimStartMs,
                    endMs = state.trimEndMs,
                    videoWidth = state.videoWidth,
                    videoHeight = state.videoHeight,
                    subtitles = state.subtitles,
                    outputFile = outFile,
                    onProgress = { pct -> _uiState.update { it.copy(exportProgress = pct) } },
                )
                if (saveToGallery) {
                    videoProcessor.saveVideoToGallery(outFile, "meme_clip")
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        lastOutputFile = outFile,
                        lastOutputMimeType = "video/mp4",
                        statusMessage = if (saveToGallery) {
                            "Saved MP4 to Movies/AI Meme Factory"
                        } else {
                            "MP4 ready to share"
                        },
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isExporting = false, statusMessage = "MP4 export failed: ${err.message}")
                }
            }
        }
    }

    fun exportAnimatedGif(saveToGallery: Boolean) {
        val state = _uiState.value
        val uri = state.sourceUri ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isExporting = true, exportProgress = 0, exportLabel = "Encoding Animated GIF...")
            }
            val outDir = File(appContext.cacheDir, "shared_videos").apply { mkdirs() }
            val outFile = File(outDir, "meme_gif_${System.currentTimeMillis()}.gif")
            runCatching {
                gifExporter.exportGif(
                    sourceUri = uri,
                    startMs = state.trimStartMs,
                    endMs = state.trimEndMs,
                    subtitles = state.subtitles,
                    config = state.gifConfig,
                    outputFile = outFile,
                    onProgress = { pct -> _uiState.update { it.copy(exportProgress = pct) } },
                )
                if (saveToGallery) {
                    gifExporter.saveGifToGallery(outFile, "meme_gif")
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        lastOutputFile = outFile,
                        lastOutputMimeType = "image/gif",
                        statusMessage = if (saveToGallery) {
                            "Saved GIF to Pictures/AI Meme Factory"
                        } else {
                            "GIF ready to share"
                        },
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isExporting = false, statusMessage = "GIF export failed: ${err.message}")
                }
            }
        }
    }

    fun getShareUriForLastOutput(): Pair<Uri, String>? {
        val file = _uiState.value.lastOutputFile ?: return null
        if (!file.exists()) return null
        return videoProcessor.getShareUri(file) to _uiState.value.lastOutputMimeType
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

    fun generateOfflineAiSubtitles() {
        val generator = captionGenerator ?: return
        val state = _uiState.value
        val uri = state.sourceUri ?: return

        viewModelScope.launch {
            val modelStatus = modelManager?.status?.value
            _uiState.update {
                it.copy(
                    isGeneratingAi = true,
                    streamingPreview = when {
                        modelStatus?.isVisionModelLoaded == true ->
                            "Encoding video frame offline (Vision AI)..."
                        modelStatus?.lifecycleState == ModelLifecycleState.LOADED ->
                            "Scanning frame & warming up offline model..."
                        else -> "Scanning frame & generating captions..."
                    },
                    aiSuggestions = emptyList(),
                    geminiSceneContext = null,
                )
            }
            val frames = runCatching {
                videoProcessor.extractSampleFrames(uri, state.trimStartMs, state.trimEndMs, count = 1)
            }.getOrDefault(emptyList())

            try {
                val midFrame = frames.firstOrNull()
                val analysis = if (midFrame != null) generator.analyzeBitmap(midFrame) else ImageAnalysisResult()

                runCatching {
                    generator.generateBatch(
                        analysis = analysis,
                        language = state.aiLanguage,
                        mood = state.aiMood,
                        userTopic = state.aiTopicHint,
                        batchCount = 5,
                        imageBitmap = midFrame,
                        onStreamUpdate = { partial ->
                            _uiState.update { it.copy(streamingPreview = partial) }
                        },
                    )
                }.onSuccess { suggestions ->
                    _uiState.update {
                        it.copy(
                            isGeneratingAi = false,
                            streamingPreview = "",
                            aiSuggestions = suggestions,
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isGeneratingAi = false,
                            streamingPreview = "",
                            statusMessage = "AI caption error: ${err.message}",
                        )
                    }
                }
            } finally {
                frames.forEach { it.recycle() }
            }
        }
    }

    fun cancelAiGeneration() {
        captionGenerator?.cancelGeneration()
        _uiState.update { it.copy(isGeneratingAi = false, streamingPreview = "") }
    }

    fun requestGeminiVideoVision() {
        val prefs = _uiState.value.geminiPreferences
        if (!prefs.isCloudOptedIn || !prefs.hasApiKey) {
            _uiState.update { it.copy(showGeminiConsentDialog = true) }
            return
        }
        runGeminiVideoVision()
    }

    fun dismissGeminiConsentDialog() {
        _uiState.update { it.copy(showGeminiConsentDialog = false) }
    }

    fun acceptGeminiConsentAndRun(apiKeyDraft: String?) {
        val store = geminiStore ?: return
        viewModelScope.launch {
            if (!apiKeyDraft.isNullOrBlank()) {
                store.saveApiKey(apiKeyDraft)
            }
            store.setCloudOptIn(true)
            _uiState.update { it.copy(showGeminiConsentDialog = false) }
            runGeminiVideoVision()
        }
    }

    private fun runGeminiVideoVision() {
        val client = geminiVisionClient ?: return
        val state = _uiState.value
        val uri = state.sourceUri ?: return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGeneratingAi = true,
                    streamingPreview = "Analyzing clip keyframes with Gemini Flash Vision...",
                    aiSuggestions = emptyList(),
                )
            }
            val frames = runCatching {
                videoProcessor.extractSampleFrames(uri, state.trimStartMs, state.trimEndMs, count = 3)
            }.getOrDefault(emptyList())

            try {
                if (frames.isEmpty()) error("Unable to extract video frames for Gemini")
                val result = client.analyzeBitmapsAndSuggestCaptions(
                    bitmaps = frames,
                    analysis = ImageAnalysisResult(),
                    language = state.aiLanguage,
                    mood = state.aiMood,
                    userTopic = state.aiTopicHint,
                    maxEdgePx = 720,
                )
                _uiState.update {
                    it.copy(
                        isGeneratingAi = false,
                        streamingPreview = "",
                        geminiSceneContext = result.sceneContext,
                        aiSuggestions = result.suggestions,
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isGeneratingAi = false,
                        streamingPreview = "",
                        statusMessage = t.message ?: "Gemini Vision failed",
                    )
                }
            } finally {
                frames.forEach { it.recycle() }
            }
        }
    }

    fun applyAiSubtitleSuggestion(suggestion: CaptionSuggestion) {
        val state = _uiState.value
        val start = state.currentPlaybackMs.coerceIn(state.trimStartMs, state.trimEndMs)
        val end = (start + 2_500L).coerceAtMost(state.trimEndMs).coerceAtLeast(start + 300L)
        val fontId = if (MemePromptBuilder.hasDevanagariScript(suggestion.text)) {
            "mukta_extrabold"
        } else {
            TextStyleSpec.DEFAULT_FONT_ID
        }
        val cue = SubtitleSegment(
            id = UUID.randomUUID().toString(),
            text = suggestion.text,
            startMs = start,
            endMs = end,
            fontId = fontId,
        )
        _uiState.update {
            it.copy(
                subtitles = it.subtitles + cue,
                selectedSubtitleId = cue.id,
                statusMessage = "Added AI subtitle cue at ${start / 1000.0}s",
            )
        }
    }
}
