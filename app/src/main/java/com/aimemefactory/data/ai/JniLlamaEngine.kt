package com.aimemefactory.data.ai

import com.aimemefactory.domain.ai.LocalLlmEngine
import com.aimemefactory.nativellama.NativeLlamaBridge
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * [LocalLlmEngine] backed by `llama.cpp` + `libmtmd` via `:native-llama`.
 * Runs inference on a dedicated single-thread executor to avoid thread contention and keep
 * CPU caches hot on mobile ARM64 cores.
 */
class JniLlamaEngine(
    private val bridge: NativeLlamaBridge = NativeLlamaBridge(),
) : LocalLlmEngine {

    private val inferenceDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "llama-inference").apply { priority = Thread.NORM_PRIORITY }
    }.asCoroutineDispatcher()

    override val isCompiledWithLlama: Boolean
        get() = bridge.isCompiledWithLlama()

    override val isModelLoaded: Boolean
        get() = bridge.isModelLoaded()

    override val isVisionLoaded: Boolean
        get() = bridge.isVisionLoaded()

    override suspend fun loadModel(modelFilePath: String): Result<Unit> =
        loadModel(modelFilePath, mmprojFilePath = null)

    override suspend fun loadModel(modelFilePath: String, mmprojFilePath: String?): Result<Unit> =
        withContext(inferenceDispatcher) {
            bridge.loadModel(modelFilePath, mmprojFilePath)
        }

    override suspend fun unloadModel() {
        withContext(inferenceDispatcher) {
            bridge.unloadModel()
        }
    }

    override suspend fun generate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        onToken: (String) -> Unit,
    ): String = withContext(inferenceDispatcher) {
        val threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        bridge.generate(
            prompt = prompt,
            maxTokens = maxTokens,
            temperature = temperature,
            threads = threadCount,
            onToken = { piece -> onToken(piece) },
        )
    }

    override suspend fun generateWithImage(
        systemPrompt: String,
        userPrompt: String,
        rgbBytes: ByteArray,
        width: Int,
        height: Int,
        maxTokens: Int,
        temperature: Float,
        onToken: (String) -> Unit,
    ): String = withContext(inferenceDispatcher) {
        val threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        bridge.generateWithImage(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            rgbBytes = rgbBytes,
            width = width,
            height = height,
            maxTokens = maxTokens,
            temperature = temperature,
            threads = threadCount,
            onToken = { piece -> onToken(piece) },
        )
    }

    override fun cancelGeneration() {
        bridge.cancelGeneration()
    }
}
