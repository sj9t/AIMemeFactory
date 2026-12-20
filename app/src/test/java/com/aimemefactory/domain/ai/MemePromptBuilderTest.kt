package com.aimemefactory.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemePromptBuilderTest {

    @Test
    fun `buildBatchPrompt includes ChatML tags OCR text and object tags`() {
        val analysis = ImageAnalysisResult(
            ocrBlocks = listOf(OcrBlock("MONDAY", NormalizedBox(0.1f, 0.1f, 0.8f, 0.2f))),
            detectedTags = listOf(DetectedTag("Food", 0.9f, NormalizedBox(0.2f, 0.3f, 0.7f, 0.8f))),
        )
        val prompt = MemePromptBuilder.buildBatchPrompt(
            analysis = analysis,
            language = CaptionLanguage.HINGLISH,
            mood = CaptionStyleMood.DESI_PUNCHLINE,
            userTopic = "office chai",
            batchCount = 5,
        )
        assertTrue(prompt.contains("<|im_start|>system"))
        assertTrue(prompt.contains("Food"))
        assertTrue(prompt.contains("MONDAY"))
        assertTrue(prompt.contains("office chai"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun `parseBatchOutput strips numbering quotes hashtags and duplicates`() {
        val raw = """
            1. "Me pretending to work on Friday" #meme
            2) Brain at 2 AM vs 9 AM
            2) Brain at 2 AM vs 9 AM
            - Coffee is my only friend right now
            Here are some captions:
            <|im_end|>
        """.trimIndent()

        val parsed = MemePromptBuilder.parseBatchOutput(raw, maxCount = 5)
        assertEquals(
            listOf(
                "Me pretending to work on Friday",
                "Brain at 2 AM vs 9 AM",
                "Coffee is my only friend right now",
            ),
            parsed,
        )
    }

    @Test
    fun `hasDevanagariScript detects Hindi script and rejects pure Latin`() {
        assertTrue(MemePromptBuilder.hasDevanagariScript("चाय और मीम"))
        assertFalse(MemePromptBuilder.hasDevanagariScript("Chai aur meme"))
    }

    @Test
    fun `generateFallbackBatch produces Hindi Devanagari captions when requested`() {
        val captions = MemePromptBuilder.generateFallbackBatch(
            analysis = ImageAnalysisResult(),
            language = CaptionLanguage.HINDI_DEVANAGARI,
            mood = CaptionStyleMood.RELATABLE,
            userTopic = "",
            maxCount = 4,
        )
        assertEquals(4, captions.size)
        assertTrue(captions.all { MemePromptBuilder.hasDevanagariScript(it) })
    }

    @Test
    fun `buildVisionPromptParts includes mtmd media marker and strips end_of_utterance`() {
        val parts = MemePromptBuilder.buildVisionPromptParts(
            analysis = ImageAnalysisResult(),
            language = CaptionLanguage.HINGLISH,
            mood = CaptionStyleMood.SARCASTIC,
            userTopic = "exam night",
            batchCount = 5,
        )
        assertTrue(parts.userPrompt.contains("<__media__>"))
        assertTrue(parts.userPrompt.contains("exam night"))
        assertTrue(parts.systemPrompt.contains("looking directly at an image"))

        val parsed = MemePromptBuilder.parseBatchOutput(
            "1. Neend gayab aur syllabus baaki hai\n2. Subah dekha jayega<end_of_utterance>",
            maxCount = 5,
        )
        assertEquals(
            listOf(
                "Neend gayab aur syllabus baaki hai",
                "Subah dekha jayega",
            ),
            parsed,
        )
    }
}
