package com.aimemefactory.data.ai

import com.aimemefactory.domain.ai.CaptionLanguage
import com.aimemefactory.domain.ai.CaptionSource
import com.aimemefactory.domain.ai.CaptionStyleMood
import com.aimemefactory.domain.ai.DeviceMemoryStatus
import com.aimemefactory.domain.ai.ImageAnalysisResult
import com.aimemefactory.domain.ai.LocalLlmEngine
import com.aimemefactory.domain.ai.ModelLifecycleState
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.ModelManagerStatus
import com.aimemefactory.domain.ai.ModelQuantization
import com.aimemefactory.domain.ai.VisionAnalyzer
import com.aimemefactory.domain.model.MemeDocument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemeCaptionGeneratorTest {

    private class NoOpVisionAnalyzer : VisionAnalyzer {
        override suspend fun analyzeDocumentImage(document: MemeDocument) = ImageAnalysisResult()
    }

    private class FakeLlmEngine(
        override var isModelLoaded: Boolean,
        private val response: String,
    ) : LocalLlmEngine {
        override val isCompiledWithLlama = true
        override suspend fun loadModel(modelFilePath: String) = Result.success(Unit)
        override suspend fun unloadModel() { isModelLoaded = false }
        override suspend fun generate(prompt: String, maxTokens: Int, temperature: Float, onToken: (String) -> Unit): String {
            onToken(response)
            return response
        }
        override fun cancelGeneration() {}
    }

    private class FakeModelManager(initial: ModelManagerStatus) : ModelManager {
        private val _status = MutableStateFlow(initial)
        override val status: StateFlow<ModelManagerStatus> = _status
        override fun refreshStatus() {}
        override fun selectQuantization(quantization: ModelQuantization) {}
        override fun startDownload(quantization: ModelQuantization) {}
        override fun cancelDownload() {}
        override suspend fun loadSelectedModel() = Result.success(Unit)
        override suspend fun unloadModel() {}
        override suspend fun deleteModel(quantization: ModelQuantization) {}
        override fun getDownloadedModelPath(quantization: ModelQuantization): String? = null
    }

    @Test
    fun `uses Qwen local output when model is loaded and RAM is sufficient`() = runTest {
        val status = ModelManagerStatus(
            selectedQuantization = ModelQuantization.Q4_K_M,
            lifecycleState = ModelLifecycleState.LOADED,
            deviceResources = DeviceMemoryStatus(availableRamMb = 3500L, totalRamMb = 8192L, isLowMemorySystem = false, availableStorageMb = 10000L),
        )
        val gen = MemeCaptionGenerator(
            visionAnalyzer = NoOpVisionAnalyzer(),
            llmEngine = FakeLlmEngine(
                isModelLoaded = true,
                response = "1. First meme line\n2. Second punchline",
            ),
            modelManager = FakeModelManager(status),
        )

        val result = gen.generateBatch(
            analysis = ImageAnalysisResult(),
            language = CaptionLanguage.ENGLISH,
            mood = CaptionStyleMood.WITTY,
            userTopic = "coding",
        )
        assertEquals(2, result.size)
        assertTrue(result.all { it.source == CaptionSource.QWEN_LOCAL })
    }

    @Test
    fun `falls back automatically on low memory or when Qwen returns non-Devanagari for Hindi`() = runTest {
        val lowMemStatus = ModelManagerStatus(
            selectedQuantization = ModelQuantization.Q4_K_M,
            lifecycleState = ModelLifecycleState.LOADED,
            deviceResources = DeviceMemoryStatus(availableRamMb = 900L, totalRamMb = 4096L, isLowMemorySystem = true, availableStorageMb = 5000L),
        )
        val genLowMem = MemeCaptionGenerator(
            visionAnalyzer = NoOpVisionAnalyzer(),
            llmEngine = FakeLlmEngine(isModelLoaded = true, response = "1. Should not run"),
            modelManager = FakeModelManager(lowMemStatus),
        )

        val lowMemRes = genLowMem.generateBatch(
            analysis = ImageAnalysisResult(),
            language = CaptionLanguage.ENGLISH,
            mood = CaptionStyleMood.WITTY,
            userTopic = "Monday",
        )
        assertTrue(lowMemRes.isNotEmpty())
        assertTrue(lowMemRes.all { it.source == CaptionSource.LOW_MEM_FALLBACK })

        // Healthy RAM, but Qwen slips into English when Hindi Devanagari is requested -> falls back to Devanagari
        val healthyStatus = lowMemStatus.copy(
            deviceResources = DeviceMemoryStatus(availableRamMb = 3500L, totalRamMb = 8192L, isLowMemorySystem = false, availableStorageMb = 10000L),
        )
        val genBadHindi = MemeCaptionGenerator(
            visionAnalyzer = NoOpVisionAnalyzer(),
            llmEngine = FakeLlmEngine(isModelLoaded = true, response = "1. English only output by mistake"),
            modelManager = FakeModelManager(healthyStatus),
        )
        val hindiRes = genBadHindi.generateBatch(
            analysis = ImageAnalysisResult(),
            language = CaptionLanguage.HINDI_DEVANAGARI,
            mood = CaptionStyleMood.RELATABLE,
            userTopic = "",
        )
        assertTrue(hindiRes.all { it.source == CaptionSource.LOW_MEM_FALLBACK })
        assertTrue(hindiRes.all { com.aimemefactory.domain.ai.MemePromptBuilder.hasDevanagariScript(it.text) })
    }
}
