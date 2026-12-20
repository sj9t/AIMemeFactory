package com.aimemefactory.domain.model

/**
 * Target platform preset dimensions for exported memes.
 * When [widthPx] and [heightPx] are 0, the exporter preserves the document's aspect ratio.
 */
enum class ExportPreset(
    val id: String,
    val platform: String,
    val label: String,
    val widthPx: Int,
    val heightPx: Int,
    val defaultFormat: ExportFormat,
    val supportsTransparency: Boolean = false,
) {
    INSTAGRAM_SQUARE(
        id = "ig_square",
        platform = "Instagram",
        label = "Square (1:1)",
        widthPx = 1080,
        heightPx = 1080,
        defaultFormat = ExportFormat.PNG,
    ),
    INSTAGRAM_PORTRAIT(
        id = "ig_portrait",
        platform = "Instagram",
        label = "Feed Portrait (4:5)",
        widthPx = 1080,
        heightPx = 1350,
        defaultFormat = ExportFormat.PNG,
    ),
    INSTAGRAM_STORY(
        id = "ig_story",
        platform = "Instagram",
        label = "Story / Reels (9:16)",
        widthPx = 1080,
        heightPx = 1920,
        defaultFormat = ExportFormat.PNG,
    ),
    YOUTUBE_SHORTS(
        id = "yt_shorts",
        platform = "YouTube Shorts",
        label = "Shorts Vertical (9:16)",
        widthPx = 1080,
        heightPx = 1920,
        defaultFormat = ExportFormat.PNG,
    ),
    WHATSAPP_STATUS(
        id = "wa_status",
        platform = "WhatsApp",
        label = "Status / Chat (1:1)",
        widthPx = 1080,
        heightPx = 1080,
        defaultFormat = ExportFormat.JPEG,
    ),
    WHATSAPP_STICKER(
        id = "wa_sticker",
        platform = "WhatsApp",
        label = "Sticker (512×512 WebP)",
        widthPx = 512,
        heightPx = 512,
        defaultFormat = ExportFormat.WEBP,
        supportsTransparency = true,
    ),
    X_LANDSCAPE(
        id = "x_landscape",
        platform = "X",
        label = "Timeline (16:9)",
        widthPx = 1200,
        heightPx = 675,
        defaultFormat = ExportFormat.PNG,
    ),
    X_SQUARE(
        id = "x_square",
        platform = "X",
        label = "Square (1:1)",
        widthPx = 1200,
        heightPx = 1200,
        defaultFormat = ExportFormat.PNG,
    ),
    ORIGINAL(
        id = "original",
        platform = "Original",
        label = "Canvas Aspect (HD)",
        widthPx = 0,
        heightPx = 0,
        defaultFormat = ExportFormat.PNG,
    );

    fun resolveDimensions(documentAspectRatio: Float): Pair<Int, Int> {
        if (widthPx > 0 && heightPx > 0) return widthPx to heightPx
        val safeRatio = documentAspectRatio.coerceIn(0.25f, 4f)
        val maxEdge = 1440
        return if (safeRatio >= 1f) {
            maxEdge to (maxEdge / safeRatio).toInt().coerceAtLeast(320)
        } else {
            (maxEdge * safeRatio).toInt().coerceAtLeast(320) to maxEdge
        }
    }
}

enum class FramingMode(val label: String) {
    FIT_SOLID("Fit (Solid Bg)"),
    FIT_BLUR("Fit (Blurred Bg)"),
    FILL_CROP("Fill (Crop)"),
}

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    PNG("png", "image/png", "PNG (Lossless)"),
    JPEG("jpg", "image/jpeg", "JPEG"),
    WEBP("webp", "image/webp", "WebP"),
}

data class ExportRequest(
    val preset: ExportPreset = ExportPreset.INSTAGRAM_SQUARE,
    val framingMode: FramingMode = FramingMode.FIT_SOLID,
    val format: ExportFormat = ExportFormat.PNG,
    val quality: Int = 92,
    val transparentBackground: Boolean = false,
    val backgroundColorArgb: Long = 0xFF121318L,
)
