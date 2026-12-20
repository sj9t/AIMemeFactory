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
 * Uses local multimodal vision inference (`llama.cpp` + `libmtmd`) when a vision model + `mmproj`
 * is loaded, or local text-only `Qwen2.5-1.5B` when loaded without `mmproj`, and falls back to
 * [MemePromptBuilder.generateFallbackBatch] when RAM is tight or offline models are unloaded.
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
        document: MemeDocument? = null,
        imageBitmap: Bitmap? = null,
        onStreamUpdate: (String) -> Unit = {},
    ): List<CaptionSuggestion> {
        val status = modelManager.status.value
        val canRunLocalLlm = !preferFallback &&
            llmEngine.isModelLoaded &&
            status.deviceResources.canSafelyLoad(status.selectedQuantization)

        if (canRunLocalLlm) {
            if (llmEngine.isVisionLoaded) {
                val decodedForDoc = if (imageBitmap == null && document != null) {
                    visionAnalyzer.decodeScaledBitmap(document, maxEdge = VLM_MAX_EDGE_PX)
                } else {
                    null
                }
                val sourceBitmap = imageBitmap ?: decodedForDoc
                try {
                    if (sourceBitmap != null) {
                        val rgbPayload = bitmapToScaledRgb24(sourceBitmap, maxEdge = VLM_MAX_EDGE_PX)
                        val promptParts = MemePromptBuilder.buildVisionPromptParts(
                            analysis = analysis,
                            language = language,
                            mood = mood,
                            userTopic = userTopic,
                            batchCount = batchCount,
                        )
                        val streamBuffer = StringBuilder()
                        val rawOutput = llmEngine.generateWithImage(
                            systemPrompt = promptParts.systemPrompt,
                            userPrompt = promptParts.userPrompt,
                            rgbBytes = rgbPayload.bytes,
                            width = rgbPayload.width,
                            height = rgbPayload.height,
                            maxTokens = 148,
                            temperature = if (language == CaptionLanguage.ENGLISH) 0.72f else 0.62f,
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
                                    source = CaptionSource.VISION_LOCAL,
                                )
                            }
                        }
                    }
                } finally {
                    decodedForDoc?.recycle()
                }
            } else {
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

    private data class RgbPayload(
        val bytes: ByteArray,
        val width: Int,
        val height: Int,
    )

    private fun bitmapToScaledRgb24(bitmap: Bitmap, maxEdge: Int): RgbPayload {
        val longest = maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
        val scaled = if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest.toFloat()
            val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        } else {
            bitmap
        }

        return try {
            val w = scaled.width
            val h = scaled.height
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            val rgb = ByteArray(w * h * 3)
            var outIdx = 0
            for (pixel in pixels) {
                rgb[outIdx++] = ((pixel shr 16) and 0xFF).toByte()
                rgb[outIdx++] = ((pixel shr 8) and 0xFF).toByte()
                rgb[outIdx++] = (pixel and 0xFF).toByte()
            }
            RgbPayload(bytes = rgb, width = w, height = h)
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    companion object {
        private const val VLM_MAX_EDGE_PX = 448
    }
}
