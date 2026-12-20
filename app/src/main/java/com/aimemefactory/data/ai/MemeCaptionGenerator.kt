package com.aimemefactory.data.ai

import android.graphics.Bitmap
import com.aimemefactory.domain.ai.CaptionLanguage
import com.aimemefactory.domain.ai.CaptionPlacementPlanner
import com.aimemefactory.domain.ai.CaptionSource
import com.aimemefactory.domain.ai.CaptionStyleMood
import com.aimemefactory.domain.ai.CaptionSuggestion
import com.aimemefactory.domain.ai.ImageAnalysisResult
import com.aimemefactory.domain.ai.LocalLlmEngine
import com.aimemefactory.domain.ai.MemePromptBuilder
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.VisionAnalyzer
import com.aimemefactory.domain.model.MemeDocument

/**
 * Generates batch meme captions with automatic OCR-aware placement.
 *
 * Uses local Qwen2.5-1.5B via [LocalLlmEngine] when loaded and RAM permits; automatically
 * falls back to [MemePromptBuilder.generateFallbackBatch] when low memory prevents loading,
 * no GGUF model is loaded, or Qwen 1.5B fails Hindi/Devanagari validation.
 */
class MemeCaptionGenerator(
    private val visionAnalyzer: VisionAnalyzer,
    private val llmEngine: LocalLlmEngine,
    private val modelManager: ModelManager,
) {
    suspend fun analyzeImage(document: MemeDocument): ImageAnalysisResult =
        visionAnalyzer.analyzeDocumentImage(document)

    suspend fun analyzeBitmap(bitmap: Bitmap): ImageAnalysisResult =
        visionAnalyzer.analyzeBitmap(bitmap)

    suspend fun generateBatch(
        analysis: ImageAnalysisResult,
        language: CaptionLanguage,
        mood: CaptionStyleMood,
        userTopic: String,
        batchCount: Int = 5,
        preferFallback: Boolean = false,
        onStreamUpdate: (String) -> Unit = {},
    ): List<CaptionSuggestion> {
        val status = modelManager.status.value
        val canRunLocalLlm = !preferFallback &&
            llmEngine.isModelLoaded &&
            status.deviceResources.canSafelyLoad(status.selectedQuantization)

        if (canRunLocalLlm) {
            val prompt = MemePromptBuilder.buildBatchPrompt(
                analysis = analysis,
                language = language,
                mood = mood,
                userTopic = userTopic,
                batchCount = batchCount,
            )
            val streamBuffer = StringBuilder()
            val rawOutput = llmEngine.generate(
                prompt = prompt,
                maxTokens = 136,
                temperature = if (language == CaptionLanguage.ENGLISH) 0.80f else 0.65f,
                onToken = { piece ->
                    streamBuffer.append(piece)
                    onStreamUpdate(streamBuffer.toString())
                },
            )

            var parsed = MemePromptBuilder.parseBatchOutput(rawOutput, batchCount)
            if (language == CaptionLanguage.HINDI_DEVANAGARI) {
                parsed = parsed.filter { MemePromptBuilder.hasDevanagariScript(it) }
            }

            if (parsed.isNotEmpty()) {
                return parsed.mapIndexed { idx, caption ->
                    val (x, y) = CaptionPlacementPlanner.suggestAnchor(analysis, idx)
                    CaptionSuggestion(
                        text = caption,
                        suggestedX = x,
                        suggestedY = y,
                        source = CaptionSource.QWEN_LOCAL,
                    )
                }
            }
        }

        val fallback = MemePromptBuilder.generateFallbackBatch(
            analysis = analysis,
            language = language,
            mood = mood,
            userTopic = userTopic,
            maxCount = batchCount,
        )
        return fallback.mapIndexed { idx, caption ->
            val (x, y) = CaptionPlacementPlanner.suggestAnchor(analysis, idx)
            CaptionSuggestion(
                text = caption,
                suggestedX = x,
                suggestedY = y,
                source = CaptionSource.LOW_MEM_FALLBACK,
            )
        }
    }

    fun cancelGeneration() {
        llmEngine.cancelGeneration()
    }
}
