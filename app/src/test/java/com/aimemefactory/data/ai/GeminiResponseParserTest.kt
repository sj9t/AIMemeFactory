package com.aimemefactory.data.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiResponseParserTest {

    @Test
    fun `parseGenerateContentResponse extracts fenced JSON scene context and captions`() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "```json\n{\"sceneContext\": \"A person staring at a laptop over chai\", \"captions\": [\"Subah ki chai aur production bug\", \"Everything is fine\"]}\n```"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiResponseParser.parseGenerateContentResponse(raw)
        assertEquals("A person staring at a laptop over chai", parsed.sceneContext)
        assertEquals(2, parsed.captions.size)
        assertEquals("Subah ki chai aur production bug", parsed.captions.first())
    }

    @Test
    fun `parseGenerateContentResponse falls back to numbered lines when model omits JSON`() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "1. First fallback line\n2. Second fallback line" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiResponseParser.parseGenerateContentResponse(raw)
        assertEquals(listOf("First fallback line", "Second fallback line"), parsed.captions)
    }

    @Test
    fun `parseGenerateContentResponse ignores thought parts and handles snake_case scene_context`() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "thought": true, "text": "Let me think about this image..." },
                      { "text": "{\"scene_context\": \"Anime character brooding at night\", \"captions\": [\"Monday 9 AM vibe\"]}" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiResponseParser.parseGenerateContentResponse(raw)
        assertEquals("Anime character brooding at night", parsed.sceneContext)
        assertEquals(listOf("Monday 9 AM vibe"), parsed.captions)
    }

    @Test(expected = IllegalStateException::class)
    fun `parseGenerateContentResponse throws descriptive error on empty MAX_TOKENS candidate`() {
        val raw = """
            {
              "candidates": [
                {
                  "finishReason": "MAX_TOKENS",
                  "content": { "role": "model" }
                }
              ]
            }
        """.trimIndent()

        GeminiResponseParser.parseGenerateContentResponse(raw)
    }
}
