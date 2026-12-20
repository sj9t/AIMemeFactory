package com.aimemefactory.nativellama

fun interface TokenStreamCallback {
    fun onToken(piece: String)
}

/**
 * Thin JNI wrapper around `libllama_jni.so` (`llama.cpp` C API).
 */
class NativeLlamaBridge {

    val isNativeLibraryLoaded: Boolean

    init {
        isNativeLibraryLoaded = runCatching {
            System.loadLibrary("llama_jni")
            true
        }.getOrDefault(false)
    }

    fun isCompiledWithLlama(): Boolean =
        isNativeLibraryLoaded && nativeIsCompiledWithLlama()

    fun isModelLoaded(): Boolean =
        isNativeLibraryLoaded && nativeIsModelLoaded()

    fun loadModel(modelPath: String): Result<Unit> {
        if (!isNativeLibraryLoaded) {
            return Result.failure(IllegalStateException("Native library llama_jni failed to load"))
        }
        val err = nativeLoadModel(modelPath)
        return if (err.isEmpty()) Result.success(Unit) else Result.failure(IllegalStateException(err))
    }

    fun unloadModel() {
        if (isNativeLibraryLoaded) {
            nativeUnloadModel()
        }
    }

    fun cancelGeneration() {
        if (isNativeLibraryLoaded) {
            nativeCancel()
        }
    }

    fun generate(
        prompt: String,
        maxTokens: Int = 180,
        temperature: Float = 0.78f,
        threads: Int = 4,
        onToken: TokenStreamCallback? = null,
    ): String {
        if (!isNativeLibraryLoaded) return ""
        return nativeGenerate(prompt, maxTokens, temperature, threads, onToken)
    }

    private external fun nativeIsCompiledWithLlama(): Boolean
    private external fun nativeIsModelLoaded(): Boolean
    private external fun nativeLoadModel(modelPath: String): String
    private external fun nativeUnloadModel()
    private external fun nativeCancel()
    private external fun nativeGenerate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        threads: Int,
        callback: TokenStreamCallback?,
    ): String
}
