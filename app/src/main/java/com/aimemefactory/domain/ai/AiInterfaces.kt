package com.aimemefactory.domain.ai

import android.graphics.Bitmap
import com.aimemefactory.domain.model.MemeDocument
import kotlinx.coroutines.flow.StateFlow

interface VisionAnalyzer {
    suspend fun analyzeDocumentImage(document: MemeDocument): ImageAnalysisResult
    suspend fun analyzeBitmap(bitmap: Bitmap): ImageAnalysisResult = ImageAnalysisResult()
    suspend fun decodeScaledBitmap(document: MemeDocument, maxEdge: Int = 448): Bitmap? = null
}

interface LocalLlmEngine {
    val isCompiledWithLlama: Boolean
    val isModelLoaded: Boolean
    val isVisionLoaded: Boolean
        get() = false

    suspend fun loadModel(modelFilePath: String): Result<Unit>
    suspend fun loadModel(modelFilePath: String, mmprojFilePath: String? = null): Result<Unit> =
        loadModel(modelFilePath)

    suspend fun unloadModel()
    suspend fun generate(
        prompt: String,
        maxTokens: Int = 180,
        temperature: Float = 0.78f,
        onToken: (String) -> Unit = {},
    ): String

    suspend fun generateWithImage(
        systemPrompt: String,
        userPrompt: String,
        rgbBytes: ByteArray,
        width: Int,
        height: Int,
        maxTokens: Int = 140,
        temperature: Float = 0.72f,
        onToken: (String) -> Unit = {},
    ): String = ""

    fun cancelGeneration()
}

interface ModelManager {
    val status: StateFlow<ModelManagerStatus>
    fun refreshStatus()
    fun selectQuantization(quantization: ModelQuantization)
    fun startDownload(quantization: ModelQuantization)
    fun cancelDownload()
    suspend fun loadSelectedModel(): Result<Unit>
    suspend fun unloadModel()
    suspend fun deleteModel(quantization: ModelQuantization)
    fun getDownloadedModelPath(quantization: ModelQuantization): String?
    fun getDownloadedMmprojPath(quantization: ModelQuantization): String? = null
}
