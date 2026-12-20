package com.aimemefactory.domain.ai

/**
 * Supported caption generation languages.
 * Note: Qwen2.5-1.5B-Instruct is noticeably weaker at Hindi (Devanagari) and Hinglish than English,
 * so the UI surfaces an explicit quality notice and supplements with rule-based fallbacks.
 */
enum class CaptionLanguage(val label: String) {
    ENGLISH("English"),
    HINGLISH("Hinglish (Roman)"),
    HINDI_DEVANAGARI("Hindi (देवनागरी)"),
}

enum class CaptionStyleMood(val label: String, val instructionHint: String) {
    WITTY("Witty", "clever observational humor and snappy setup-punchline"),
    RELATABLE("Relatable", "everyday life struggle, student/office/weekend vibes"),
    SARCASTIC("Sarcastic", "dry ironic deadpan humor"),
    DESI_PUNCHLINE("Desi Punchline", "Indian everyday humor, chai, traffic, hostel, family vibes"),
    WHOLESOME("Wholesome", "warm lighthearted funny caption"),
}

/**
 * Verified Hugging Face GGUF quantizations from `Qwen/Qwen2.5-1.5B-Instruct-GGUF` (Apache-2.0).
 */
enum class ModelQuantization(
    val id: String,
    val displayName: String,
    val fileName: String,
    val expectedSizeBytes: Long,
    val sha256: String,
    val minRecommendedFreeRamMb: Long,
    val summary: String,
) {
    Q4_K_M(
        id = "q4_k_m",
        displayName = "Q4_K_M (Recommended)",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        expectedSizeBytes = 1_117_320_736L,
        sha256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
        minRecommendedFreeRamMb = 1_900L,
        summary = "~1.04 GB • Best caption quality for 8 GB RAM devices",
    ),
    Q3_K_M(
        id = "q3_k_m",
        displayName = "Q3_K_M (Compact)",
        fileName = "qwen2.5-1.5b-instruct-q3_k_m.gguf",
        expectedSizeBytes = 924_455_968L,
        sha256 = "58cb5c05ecef48e82961f1a2be6544145ea26136f69dddda4bbbd092f0e4b993",
        minRecommendedFreeRamMb = 1_650L,
        summary = "~882 MB • Balanced storage & memory footprint",
    ),
    Q2_K(
        id = "q2_k",
        displayName = "Q2_K (Low-RAM Fallback)",
        fileName = "qwen2.5-1.5b-instruct-q2_k.gguf",
        expectedSizeBytes = 752_880_160L,
        sha256 = "5ede348e91ce1e7a330926ec5b202c27b864d065149dc463257fde1f98865b3a",
        minRecommendedFreeRamMb = 1_350L,
        summary = "~718 MB • Smallest RAM footprint; lower fluency",
    );

    val downloadUrl: String
        get() = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/$fileName?download=true"

    val licenseName: String
        get() = "Apache-2.0 (Qwen2.5-1.5B-Instruct)"
}

data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height

    fun intersectionArea(other: NormalizedBox): Float {
        val il = maxOf(left, other.left)
        val it = maxOf(top, other.top)
        val ir = minOf(right, other.right)
        val ib = minOf(bottom, other.bottom)
        if (ir <= il || ib <= it) return 0f
        return (ir - il) * (ib - it)
    }
}

data class OcrBlock(
    val text: String,
    val box: NormalizedBox,
)

data class DetectedTag(
    val label: String,
    val confidence: Float,
    val box: NormalizedBox,
)

data class ImageAnalysisResult(
    val ocrBlocks: List<OcrBlock> = emptyList(),
    val detectedTags: List<DetectedTag> = emptyList(),
) {
    val fullOcrText: String
        get() = ocrBlocks.joinToString(" | ") { it.text.trim() }.take(320)

    val uniqueTagLabels: List<String>
        get() = detectedTags.map { it.label.trim() }.filter { it.isNotEmpty() }.distinct()
}

data class DeviceMemoryStatus(
    val availableRamMb: Long,
    val totalRamMb: Long,
    val isLowMemorySystem: Boolean,
    val availableStorageMb: Long,
) {
    fun canSafelyLoad(quantization: ModelQuantization): Boolean =
        !isLowMemorySystem && availableRamMb >= quantization.minRecommendedFreeRamMb
}

enum class ModelLifecycleState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    VERIFYING,
    READY_UNLOADED,
    LOADING,
    LOADED,
    ERROR,
}

data class ModelManagerStatus(
    val selectedQuantization: ModelQuantization = ModelQuantization.Q4_K_M,
    val downloadedQuantizations: Set<ModelQuantization> = emptySet(),
    val lifecycleState: ModelLifecycleState = ModelLifecycleState.NOT_DOWNLOADED,
    val downloadProgressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val isCompiledWithLlama: Boolean = false,
    val deviceResources: DeviceMemoryStatus = DeviceMemoryStatus(0L, 0L, false, 0L),
    val errorMessage: String? = null,
)

enum class CaptionSource(val label: String) {
    QWEN_LOCAL("Qwen2.5-1.5B Local"),
    LOW_MEM_FALLBACK("Offline Smart Fallback"),
    GEMINI_FLASH_VISION("Gemini Flash Vision (Cloud)"),
}

data class CaptionSuggestion(
    val text: String,
    val suggestedX: Float,
    val suggestedY: Float,
    val source: CaptionSource,
)

data class GeminiPreferences(
    val hasApiKey: Boolean = false,
    val isCloudOptedIn: Boolean = false,
    val modelId: String = DEFAULT_MODEL_ID,
) {
    companion object {
        const val DEFAULT_MODEL_ID = "gemini-3.8-flash"
    }
}

data class GeminiVisionResponse(
    val sceneContext: String,
    val suggestions: List<CaptionSuggestion>,
)
