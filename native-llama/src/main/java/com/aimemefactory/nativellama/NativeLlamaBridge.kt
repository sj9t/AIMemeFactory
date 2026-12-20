package com.aimemefactory.nativellama

fun interface TokenStreamCallback {
    fun onToken(piece: String)
}

internal interface NativeBytesCallback {
    fun onTokenBytes(bytes: ByteArray)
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
        maxTokens: Int = 140,
        temperature: Float = 0.78f,
        threads: Int = 4,
        onToken: TokenStreamCallback? = null,
    ): String {
        if (!isNativeLibraryLoaded) return ""
        val bytesCallback = if (onToken != null) {
            object : NativeBytesCallback {
                override fun onTokenBytes(bytes: ByteArray) {
                    onToken.onToken(String(bytes, Charsets.UTF_8))
                }
            }
        } else {
            null
        }
        val outBytes = nativeGenerateBytes(prompt, maxTokens, temperature, threads, bytesCallback)
        return String(outBytes, Charsets.UTF_8)
    }

    private external fun nativeIsCompiledWithLlama(): Boolean
    private external fun nativeIsModelLoaded(): Boolean
    private external fun nativeLoadModel(modelPath: String): String
    private external fun nativeUnloadModel()
    private external fun nativeCancel()
    private external fun nativeGenerateBytes(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        threads: Int,
        callback: NativeBytesCallback?,
    ): ByteArray
}
