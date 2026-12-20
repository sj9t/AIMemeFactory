package com.aimemefactory.domain.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class MemeDocumentSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `MemeDocument roundtrips Hindi Devanagari text and polymorphic layers`() {
        val original = MemeDocument(
            canvasAspectRatio = 0.8f,
            backgroundColorArgb = 0xFF101216L,
            layers = listOf(
                MemeLayer.TextLayer(
                    id = "t1",
                    text = "जब कोड पहली बार में चल जाए!",
                    style = TextStyleSpec(fontId = "mukta_extrabold"),
                ),
                MemeLayer.StickerLayer(
                    id = "s1",
                    source = StickerSource.Bundled("chai_cup"),
                    flipHorizontal = true,
                ),
            ),
        )
        val encoded = json.encodeToString(MemeDocument.serializer(), original)
        val decoded = json.decodeFromString(MemeDocument.serializer(), encoded)
        assertEquals(original, decoded)
    }
}
