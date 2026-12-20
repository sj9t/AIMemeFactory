package com.aimemefactory.domain.model

/**
 * Domain model representing a bundled CC0 or user-imported meme template.
 */
data class Template(
    val id: String,
    val title: String,
    val category: String,
    val tags: String,
    val assetPath: String,
    val isBundled: Boolean,
    val isFavorite: Boolean,
    val aspectRatio: Float,
    val license: String,
    val createdAtEpochMs: Long,
)

/**
 * Bundled sticker entry displayed in the sticker picker sheet.
 */
data class BundledSticker(
    val id: String,
    val label: String,
    val drawableName: String,
    val license: String = "CC0-1.0 (AI Meme Factory Original)",
)
