package com.aimemefactory.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportPresetTest {

    @Test
    fun `fixed presets return exact platform dimensions`() {
        assertEquals(1080 to 1080, ExportPreset.INSTAGRAM_SQUARE.resolveDimensions(1.5f))
        assertEquals(1080 to 1350, ExportPreset.INSTAGRAM_PORTRAIT.resolveDimensions(1f))
        assertEquals(1080 to 1920, ExportPreset.YOUTUBE_SHORTS.resolveDimensions(1f))
        assertEquals(1200 to 675, ExportPreset.X_LANDSCAPE.resolveDimensions(1f))
        assertEquals(512 to 512, ExportPreset.WHATSAPP_STICKER.resolveDimensions(1f))
        assertTrue(ExportPreset.WHATSAPP_STICKER.supportsTransparency)
        assertFalse(ExportPreset.INSTAGRAM_SQUARE.supportsTransparency)
    }

    @Test
    fun `original preset scales to 1440px max edge preserving document aspect`() {
        val landscape = ExportPreset.ORIGINAL.resolveDimensions(16f / 9f)
        assertEquals(1440, landscape.first)
        assertEquals(810, landscape.second)

        val portrait = ExportPreset.ORIGINAL.resolveDimensions(0.5f)
        assertEquals(720, portrait.first)
        assertEquals(1440, portrait.second)
    }
}
