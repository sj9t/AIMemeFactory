package com.aimemefactory.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AnimatedGifEncoderTest {

    @Test
    fun `encodes valid GIF89a header loop extension frames and trailer`() {
        val out = ByteArrayOutputStream()
        val width = 16
        val height = 16
        val encoder = AnimatedGifEncoder(out, width, height)
        encoder.start()

        val frame1 = IntArray(width * height) { 0xFFFF0000.toInt() }
        val frame2 = IntArray(width * height) { 0xFF00FF00.toInt() }
        encoder.addFrame(frame1, delayMs = 100)
        encoder.addFrame(frame2, delayMs = 100)
        encoder.finish()

        val bytes = out.toByteArray()
        assertTrue(bytes.size > 800)
        assertEquals("GIF89a", String(bytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, bytes.last().toInt() and 0xFF)
    }
}
