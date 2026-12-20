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
 * Verified Hugging Face GGUF models & quantizations (all Apache-2.0):
 * - Multimodal Vision-Language Models (`isVisionModel == true`): download both the base GGUF and
 *   its `mmproj` projector so `llama.cpp` `libmtmd` sees actual image pixels offline.
 * - Text-only Qwen2.5-1.5B options (`isVisionModel == false`): rely on OCR + ML Kit tags.
 */
enum class ModelQuantization(
    val id: String,
    val displayName: String,
    val fileName: String,
    val expectedSizeBytes: Long,
    val sha256: String,
    val minRecommendedFreeRamMb: Long,
    val summary: String,
    val repoBaseUrl: String,
    val licenseName: String,
    val mmprojFileName: String? = null,
    val mmprojExpectedSizeBytes: Long = 0L,
    val mmprojSha256: String? = null,
) {
    SMOLVLM_500M_Q8_0(
        id = "smolvlm_500m_q8_0",
        displayName = "SmolVLM-500M Vision (Recommended)",
        fileName = "SmolVLM-500M-Instruct-Q8_0.gguf",
        expectedSizeBytes = 436_806_912L,
        sha256 = "9d4612de6a42214499e301494a3ecc2be0abdd9de44e663bda63f1152fad1bf4",
        minRecommendedFreeRamMb = 900L,
        summary = "~520 MB total (Model + Vision Projector) • Sees real pixels on 8 GB RAM phones",
        repoBaseUrl = "https://huggingface.co/ggml-org/SmolVLM-500M-Instruct-GGUF/resolve/main",
        licenseName = "Apache-2.0 (HuggingFaceTB/SmolVLM-500M-Instruct)",
        mmprojFileName = "mmproj-SmolVLM-500M-Instruct-Q8_0.gguf",
        mmprojExpectedSizeBytes = 108_783_360L,
        mmprojSha256 = "d1eb8b6b23979205fdf63703ed10f788131a3f812c7b1f72e0119d5d81295150",
    ),
    QWEN2_VL_2B_Q4_K_M(
        id = "qwen2_vl_2b_q4_k_m",
        displayName = "Qwen2-VL-2B Vision (High Quality)",
        fileName = "Qwen2-VL-2B-Instruct-Q4_K_M.gguf",
        expectedSizeBytes = 986_046_944L,
        sha256 = "5745685d2e607a82a0696c1118e56a2a1ae0901da450fd9cd4f161c6b62867d7",
        minRecommendedFreeRamMb = 1_750L,
        summary = "~1.58 GB total (Model + Vision Projector) • Better scene & Hinglish nuance; needs more free RAM",
        repoBaseUrl = "https://huggingface.co/ggml-org/Qwen2-VL-2B-Instruct-GGUF/resolve/main",
        licenseName = "Apache-2.0 (Qwen/Qwen2-VL-2B-Instruct)",
        mmprojFileName = "mmproj-Qwen2-VL-2B-Instruct-Q8_0.gguf",
        mmprojExpectedSizeBytes = 709_883_360L,
        mmprojSha256 = "a0ad91f00a7a80dcf84d719a61b00ee2e07b71794f4ee2dfa81a254621a8c418",
    ),
    Q4_K_M(
        id = "q4_k_m",
        displayName = "Qwen2.5-1.5B Q4_K_M (Text-Only)",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        expectedSizeBytes = 1_117_320_736L,
        sha256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
        minRecommendedFreeRamMb = 1_200L,
        summary = "~1.04 GB • Text-only LLM (uses OCR/tags, cannot see image pixels)",
        repoBaseUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main",
        licenseName = "Apache-2.0 (Qwen2.5-1.5B-Instruct)",
    ),
    Q3_K_M(
        id = "q3_k_m",
        displayName = "Qwen2.5-1.5B Q3_K_M (Text-Only Compact)",
        fileName = "qwen2.5-1.5b-instruct-q3_k_m.gguf",
        expectedSizeBytes = 924_455_968L,
        sha256 = "58cb5c05ecef48e82961f1a2be6544145ea26136f69dddda4bbbd092f0e4b993",
        minRecommendedFreeRamMb = 1_000L,
        summary = "~882 MB • Text-only compact LLM",
        repoBaseUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main",
        licenseName = "Apache-2.0 (Qwen2.5-1.5B-Instruct)",
    ),
    Q2_K(
        id = "q2_k",
        displayName = "Qwen2.5-1.5B Q2_K (Text-Only Low-RAM)",
        fileName = "qwen2.5-1.5b-instruct-q2_k.gguf",
        expectedSizeBytes = 752_880_160L,
        sha256 = "5ede348e91ce1e7a330926ec5b202c27b864d065149dc463257fde1f98865b3a",
        minRecommendedFreeRamMb = 800L,
        summary = "~718 MB • Smallest text-only footprint",
        repoBaseUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main",
        licenseName = "Apache-2.0 (Qwen2.5-1.5B-Instruct)",
    );

    val isVisionModel: Boolean
        get() = mmprojFileName != null && mmprojSha256 != null && mmprojExpectedSizeBytes > 0L

    val totalExpectedBytes: Long
        get() = expectedSizeBytes + mmprojExpectedSizeBytes

    val downloadUrl: String
        get() = "$repoBaseUrl/$fileName?download=true"

    val mmprojDownloadUrl: String?
        get() = mmprojFileName?.let { "$repoBaseUrl/$it?download=true" }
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
    val isVisionModelLoaded: Boolean = false,
    val deviceResources: DeviceMemoryStatus = DeviceMemoryStatus(0L, 0L, false, 0L),
    val errorMessage: String? = null,
)

enum class CaptionSource(val label: String) {
    VISION_LOCAL("Offline Vision AI"),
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
