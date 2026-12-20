package com.aimemefactory.domain.ai

enum class ImageGenBackend(val label: String) {
    HUGGING_FACE_ROUTER("Hugging Face Inference (Cloud)"),
    AUTOMATIC1111_API("Automatic1111 / Forge WebUI (Self-Hosted)"),
}

data class ImageGenPreferences(
    val isFeatureEnabled: Boolean = false,
    val backend: ImageGenBackend = ImageGenBackend.HUGGING_FACE_ROUTER,
    val modelId: String = DEFAULT_HF_MODEL_ID,
    val customBaseUrl: String = DEFAULT_A1111_URL,
    val hasApiToken: Boolean = false,
    val isCloudOptedIn: Boolean = false,
) {
    companion object {
        const val DEFAULT_HF_MODEL_ID = "stabilityai/stable-diffusion-xl-base-1.0"
        const val DEFAULT_A1111_URL = "http://127.0.0.1:7860"
    }
}

enum class ImageGenAspect(val label: String, val width: Int, val height: Int) {
    SQUARE("1:1 (1024×1024)", 1024, 1024),
    PORTRAIT("4:5 (768×960)", 768, 960),
    LANDSCAPE("16:9 (1024×576)", 1024, 576),
}

data class ImageGenRequest(
    val prompt: String,
    val negativePrompt: String = "blurry, watermark, low quality, deformed text",
    val aspect: ImageGenAspect = ImageGenAspect.SQUARE,
    val steps: Int = 24,
    val guidanceScale: Float = 7.0f,
)
