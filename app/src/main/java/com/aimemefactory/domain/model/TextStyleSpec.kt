package com.aimemefactory.domain.model

import kotlinx.serialization.Serializable

/**
 * Alignment options for multi-line meme text layers.
 */
@Serializable
enum class MemeTextAlignment {
    START,
    CENTER,
    END,
}

/**
 * Styling specification for a [MemeLayer.TextLayer], including font, outline stroke,
 * drop shadow, optional background pill, and Hindi/English typography options.
 */
@Serializable
data class TextStyleSpec(
    val fontId: String = DEFAULT_FONT_ID,
    val fontSizeFraction: Float = 0.068f,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val strokeColorArgb: Long = 0xFF000000L,
    val strokeWidthFraction: Float = 0.10f,
    val shadowColorArgb: Long = 0xAA000000L,
    val shadowRadius: Float = 6f,
    val shadowOffsetX: Float = 2f,
    val shadowOffsetY: Float = 3f,
    val backgroundColorArgb: Long? = null,
    val backgroundCornerRadiusDp: Float = 12f,
    val alignment: MemeTextAlignment = MemeTextAlignment.CENTER,
    val lineSpacingMultiplier: Float = 1.12f,
    val isAllCaps: Boolean = false,
) {
    companion object {
        const val DEFAULT_FONT_ID = "mukta_extrabold"
    }
}

/**
 * Metadata describing a bundled font available in the editor.
 */
data class MemeFontOption(
    val id: String,
    val displayName: String,
    val assetPath: String?,
    val supportsDevanagari: Boolean,
    val licenseName: String,
)
