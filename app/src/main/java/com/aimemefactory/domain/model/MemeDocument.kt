package com.aimemefactory.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Immutable representation of an entire meme canvas and its ordered layers.
 *
 * Coordinates across all layers are normalized to `[0f..1f]` relative to the canvas
 * dimensions so previews, thumbnails, and high-resolution exports stay 1:1 aligned.
 */
@Serializable
data class MemeDocument(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val canvasAspectRatio: Float = 1f,
    val backgroundColorArgb: Long = 0xFF181A20L,
    val baseImageRelativePath: String? = null,
    val bundledTemplateAssetPath: String? = null,
    val layers: List<MemeLayer> = emptyList(),
) {
    val orderedLayers: List<MemeLayer>
        get() = layers.sortedBy { it.zIndex }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Image source for a [MemeLayer.StickerLayer].
 */
@Serializable
sealed interface StickerSource {
    @Serializable
    @SerialName("bundled")
    data class Bundled(val stickerId: String) : StickerSource

    @Serializable
    @SerialName("local_file")
    data class LocalFile(val relativePath: String) : StickerSource
}

/**
 * Base contract for interactive layers rendered on top of the meme canvas.
 */
@Serializable
sealed interface MemeLayer {
    val id: String
    val x: Float
    val y: Float
    val scale: Float
    val rotationDegrees: Float
    val opacity: Float
    val zIndex: Int
    val isLocked: Boolean
    val isVisible: Boolean

    fun withTransform(
        x: Float = this.x,
        y: Float = this.y,
        scale: Float = this.scale,
        rotationDegrees: Float = this.rotationDegrees,
    ): MemeLayer

    fun withZIndex(zIndex: Int): MemeLayer
    fun withLocked(isLocked: Boolean): MemeLayer
    fun withVisible(isVisible: Boolean): MemeLayer
    fun withOpacity(opacity: Float): MemeLayer

    @Serializable
    @SerialName("text")
    data class TextLayer(
        override val id: String,
        override val x: Float = 0.5f,
        override val y: Float = 0.14f,
        override val scale: Float = 1f,
        override val rotationDegrees: Float = 0f,
        override val opacity: Float = 1f,
        override val zIndex: Int = 0,
        override val isLocked: Boolean = false,
        override val isVisible: Boolean = true,
        val text: String = "TOP TEXT",
        val maxWidthFraction: Float = 0.88f,
        val style: TextStyleSpec = TextStyleSpec(),
    ) : MemeLayer {
        override fun withTransform(
            x: Float,
            y: Float,
            scale: Float,
            rotationDegrees: Float,
        ): TextLayer = copy(
            x = x.coerceIn(-0.25f, 1.25f),
            y = y.coerceIn(-0.25f, 1.25f),
            scale = scale.coerceIn(0.25f, 4.5f),
            rotationDegrees = normalizeAngle(rotationDegrees),
        )

        override fun withZIndex(zIndex: Int): TextLayer = copy(zIndex = zIndex)
        override fun withLocked(isLocked: Boolean): TextLayer = copy(isLocked = isLocked)
        override fun withVisible(isVisible: Boolean): TextLayer = copy(isVisible = isVisible)
        override fun withOpacity(opacity: Float): TextLayer = copy(opacity = opacity.coerceIn(0.05f, 1f))
    }

    @Serializable
    @SerialName("sticker")
    data class StickerLayer(
        override val id: String,
        override val x: Float = 0.5f,
        override val y: Float = 0.5f,
        override val scale: Float = 1f,
        override val rotationDegrees: Float = 0f,
        override val opacity: Float = 1f,
        override val zIndex: Int = 0,
        override val isLocked: Boolean = false,
        override val isVisible: Boolean = true,
        val source: StickerSource,
        val baseSizeFraction: Float = 0.24f,
        val aspectRatio: Float = 1f,
        val flipHorizontal: Boolean = false,
    ) : MemeLayer {
        override fun withTransform(
            x: Float,
            y: Float,
            scale: Float,
            rotationDegrees: Float,
        ): StickerLayer = copy(
            x = x.coerceIn(-0.25f, 1.25f),
            y = y.coerceIn(-0.25f, 1.25f),
            scale = scale.coerceIn(0.2f, 5f),
            rotationDegrees = normalizeAngle(rotationDegrees),
        )

        override fun withZIndex(zIndex: Int): StickerLayer = copy(zIndex = zIndex)
        override fun withLocked(isLocked: Boolean): StickerLayer = copy(isLocked = isLocked)
        override fun withVisible(isVisible: Boolean): StickerLayer = copy(isVisible = isVisible)
        override fun withOpacity(opacity: Float): StickerLayer = copy(opacity = opacity.coerceIn(0.05f, 1f))
    }
}

private fun normalizeAngle(degrees: Float): Float {
    var d = degrees % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}
