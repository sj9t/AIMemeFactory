package com.aimemefactory.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionPlacementPlannerTest {

    @Test
    fun `suggestAnchor avoids existing OCR text block in top band`() {
        val analysis = ImageAnalysisResult(
            ocrBlocks = listOf(
                OcrBlock(
                    text = "EXISTING HEADER",
                    box = NormalizedBox(0.1f, 0.05f, 0.9f, 0.22f),
                ),
            ),
        )
        val (_, y) = CaptionPlacementPlanner.suggestAnchor(analysis, slotIndex = 0)
        assertTrue("Expected bottom placement when top is occupied, got y=$y", y > 0.7f)
    }

    @Test
    fun `planPositionsForCount returns distinct positions for multiple captions`() {
        val analysis = ImageAnalysisResult()
        val positions = CaptionPlacementPlanner.planPositionsForCount(analysis, 2)
        assertEquals(2, positions.size)
        assertTrue(positions[0].second != positions[1].second)
    }
}
