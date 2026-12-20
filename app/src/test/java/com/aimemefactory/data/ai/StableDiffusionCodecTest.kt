package com.aimemefactory.data.ai

import com.aimemefactory.domain.ai.ImageGenAspect
import com.aimemefactory.domain.ai.ImageGenRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StableDiffusionCodecTest {

    @Test
    fun `buildHuggingFaceRequestJson and buildAutomatic1111RequestJson serialize parameters`() {
        val req = ImageGenRequest(
            prompt = "Cat wearing sunglasses",
            negativePrompt = "blurry",
            aspect = ImageGenAspect.PORTRAIT,
            steps = 20,
            guidanceScale = 7.5f,
        )

        val hfJson = StableDiffusionCodec.buildHuggingFaceRequestJson(req)
        assertTrue(hfJson.contains("Cat wearing sunglasses"))
        assertTrue(hfJson.contains("768"))
        assertTrue(hfJson.contains("960"))

        val a1111Json = StableDiffusionCodec.buildAutomatic1111RequestJson(req)
        assertTrue(a1111Json.contains("cfg_scale"))
        assertTrue(a1111Json.contains("blurry"))
    }

    @Test
    fun `extractAutomatic1111Base64Image parses first image`() {
        val resp = """{"images": ["iVBORw0KGgoAAAANSUhEUg=="], "info": "{}"}"""
        assertEquals("iVBORw0KGgoAAAANSUhEUg==", StableDiffusionCodec.extractAutomatic1111Base64Image(resp))
    }
}
