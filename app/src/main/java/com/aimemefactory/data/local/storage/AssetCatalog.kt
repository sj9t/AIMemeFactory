package com.aimemefactory.data.local.storage

import android.content.Context
import com.aimemefactory.R
import com.aimemefactory.data.local.db.TemplateEntity
import com.aimemefactory.domain.model.BundledSticker
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class BundledTemplateManifestItem(
    val id: String,
    val title: String,
    val category: String,
    val tags: String,
    val assetPath: String,
    val aspectRatio: Float,
    val license: String,
)

/**
 * Loads bundled CC0 templates and original CC0 stickers from app assets and resources.
 */
class AssetCatalog(
    private val context: Context,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun loadBundledTemplateEntities(nowEpochMs: Long = System.currentTimeMillis()): List<TemplateEntity> {
        val raw = context.assets.open("templates/templates_manifest.json")
            .bufferedReader()
            .use { it.readText() }
        val items = json.decodeFromString<List<BundledTemplateManifestItem>>(raw)
        return items.mapIndexed { index, item ->
            TemplateEntity(
                id = item.id,
                title = item.title,
                category = item.category,
                tags = item.tags,
                assetPath = item.assetPath,
                isBundled = true,
                isFavorite = false,
                aspectRatio = item.aspectRatio,
                license = item.license,
                createdAtEpochMs = nowEpochMs - index * 1000L,
            )
        }
    }

    val bundledStickers: List<BundledSticker> = listOf(
        BundledSticker("laugh_cry", "Haha", "sticker_laugh_cry"),
        BundledSticker("mind_blown", "Boom!", "sticker_mind_blown"),
        BundledSticker("fire", "Fire", "sticker_fire"),
        BundledSticker("heart_eyes", "Love", "sticker_heart_eyes"),
        BundledSticker("sunglasses", "Swag", "sticker_sunglasses"),
        BundledSticker("hundred", "100%", "sticker_100"),
        BundledSticker("speech", "Bubble", "sticker_speech_bubble"),
        BundledSticker("arrow_red", "Arrow", "sticker_arrow_red"),
        BundledSticker("crown", "King", "sticker_crown"),
        BundledSticker("chai_cup", "Chai", "sticker_chai_cup"),
    )

    fun resolveStickerDrawableRes(stickerId: String): Int = when (stickerId) {
        "laugh_cry" -> R.drawable.sticker_laugh_cry
        "mind_blown" -> R.drawable.sticker_mind_blown
        "fire" -> R.drawable.sticker_fire
        "heart_eyes" -> R.drawable.sticker_heart_eyes
        "sunglasses" -> R.drawable.sticker_sunglasses
        "hundred" -> R.drawable.sticker_100
        "speech" -> R.drawable.sticker_speech_bubble
        "arrow_red" -> R.drawable.sticker_arrow_red
        "crown" -> R.drawable.sticker_crown
        "chai_cup" -> R.drawable.sticker_chai_cup
        else -> R.drawable.sticker_laugh_cry
    }
}
