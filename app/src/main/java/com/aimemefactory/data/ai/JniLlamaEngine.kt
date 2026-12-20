package com.aimemefactory.data.ai

import com.aimemefactory.domain.ai.LocalLlmEngine
import com.aimemefactory.nativellama.NativeLlamaBridge
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * [LocalLlmEngine] backed by `llama.cpp` via `:native-llama`.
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

    override suspend fun loadModel(modelFilePath: String): Result<Unit> =
        withContext(inferenceDispatcher) {
            bridge.loadModel(modelFilePath)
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

    override fun cancelGeneration() {
        bridge.cancelGeneration()
    }
}
