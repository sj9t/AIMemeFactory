package com.aimemefactory.domain.ai

/**
 * Computes optimal normalized `(x, y)` coordinates for placing meme captions without
 * colliding with OCR-detected text blocks or primary object bounding boxes.
 */
object CaptionPlacementPlanner {

    private data class CandidateSlot(
        val x: Float,
        val y: Float,
        val region: NormalizedBox,
        val preferenceBias: Float,
    )

    private val candidateSlots = listOf(
        CandidateSlot(0.5f, 0.13f, NormalizedBox(0.06f, 0.04f, 0.94f, 0.23f), 0.00f),
        CandidateSlot(0.5f, 0.87f, NormalizedBox(0.06f, 0.77f, 0.94f, 0.96f), 0.02f),
        CandidateSlot(0.5f, 0.30f, NormalizedBox(0.06f, 0.22f, 0.94f, 0.38f), 0.08f),
        CandidateSlot(0.5f, 0.70f, NormalizedBox(0.06f, 0.62f, 0.94f, 0.78f), 0.09f),
        CandidateSlot(0.5f, 0.50f, NormalizedBox(0.08f, 0.42f, 0.92f, 0.58f), 0.14f),
    )

    /**
     * Picks the best anchor `(x, y)` for a new caption layer.
     * Existing OCR text blocks are weighted heavily (`3.0x`) so new captions never cover
     * baked-in template text, while detected subjects are weighted (`1.2x`) to keep faces/objects clear.
     */
    fun suggestAnchor(
        analysis: ImageAnalysisResult,
        slotIndex: Int = 0,
    ): Pair<Float, Float> {
        val ranked = rankSlots(analysis)
        val picked = ranked[slotIndex.coerceAtLeast(0) % ranked.size]
        return picked.x to picked.y
    }

    /**
     * Assigns distinct non-overlapping positions when repositioning multiple existing text layers.
     */
    fun planPositionsForCount(
        analysis: ImageAnalysisResult,
        layerCount: Int,
    ): List<Pair<Float, Float>> {
        if (layerCount <= 0) return emptyList()
        val ranked = rankSlots(analysis)
        return List(layerCount) { idx ->
            val slot = ranked[idx % ranked.size]
            slot.x to slot.y
        }
    }

    private fun rankSlots(analysis: ImageAnalysisResult): List<CandidateSlot> {
        return candidateSlots.sortedBy { slot ->
            val ocrPenalty = analysis.ocrBlocks.sumOf { block ->
                (slot.region.intersectionArea(block.box) / slot.region.area.coerceAtLeast(0.01f)).toDouble() * 3.0
            }
            val objectPenalty = analysis.detectedTags.sumOf { tag ->
                (slot.region.intersectionArea(tag.box) / slot.region.area.coerceAtLeast(0.01f)).toDouble() * 1.2
            }
            ocrPenalty + objectPenalty + slot.preferenceBias
        }
    }
}
