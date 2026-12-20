package com.aimemefactory.data.media

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Pure Kotlin/JVM GIF89a animated GIF encoder using a fixed 256-color palette
 * (6×6×6 RGB cube + 40 grayscale shades) and standard variable-width LZW compression.
 *
 * Designed for fast offline meme GIF creation with zero native dependencies.
 */
class AnimatedGifEncoder(
    private val output: OutputStream,
    private val width: Int,
    private val height: Int,
    private val loopCount: Int = 0, // 0 = infinite loop
) {
    private var headerWritten = false
    private val globalPaletteBytes = buildGlobalPaletteBytes()

    fun start() {
        require(!headerWritten) { "GIF header already written" }
        require(width in 1..65535 && height in 1..65535) { "Invalid GIF dimensions: ${width}x${height}" }

        // Signature + Version
        output.write("GIF89a".toByteArray(Charsets.US_ASCII))

        // Logical Screen Descriptor: Global Color Table flag (1), color res (7), sort (0), size (7 -> 256 colors)
        writeShortLE(width)
        writeShortLE(height)
        output.write(0xF7)
        output.write(0x00) // Background color index
        output.write(0x00) // Pixel aspect ratio

        // Global Color Table (256 * 3 bytes)
        output.write(globalPaletteBytes)

        // NETSCAPE2.0 looping application extension
        output.write(0x21)
        output.write(0xFF)
        output.write(11)
        output.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        output.write(3)
        output.write(1)
        writeShortLE(loopCount.coerceIn(0, 65535))
        output.write(0)

        headerWritten = true
    }

    /**
     * Appends one ARGB_8888 frame with size `width * height` and display duration [delayMs].
     */
    fun addFrame(argbPixels: IntArray, delayMs: Int) {
        check(headerWritten) { "Call start() before addFrame()" }
        require(argbPixels.size == width * height) {
            "Expected ${width * height} pixels, got ${argbPixels.size}"
        }

        val delayCentiseconds = (delayMs / 10).coerceIn(2, 65535)

        // Graphic Control Extension
        output.write(0x21)
        output.write(0xF9)
        output.write(4)
        output.write(0x04) // Disposal method 1 (do not dispose), no transparent color
        writeShortLE(delayCentiseconds)
        output.write(0x00)
        output.write(0x00)

        // Image Descriptor
        output.write(0x2C)
        writeShortLE(0)
        writeShortLE(0)
        writeShortLE(width)
        writeShortLE(height)
        output.write(0x00) // Use Global Color Table, not interlaced

        val indexed = ByteArray(argbPixels.size)
        for (i in argbPixels.indices) {
            indexed[i] = mapRgbToPaletteIndex(argbPixels[i]).toByte()
        }

        // LZW Minimum Code Size = 8
        output.write(8)
        writeLzwCompressedBlocks(indexed)
        output.write(0x00) // Block terminator
    }

    fun finish() {
        if (headerWritten) {
            output.write(0x3B) // GIF Trailer
            output.flush()
        }
    }

    private fun writeLzwCompressedBlocks(pixels: ByteArray) {
        val minCodeSize = 8
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        val maxTableSize = 4096

        val codeMap = IntArray(maxTableSize * 256) { -1 }
        var nextCode = eoiCode + 1
        var codeSize = minCodeSize + 1
        var maxCodeForSize = (1 shl codeSize) - 1

        val bitStream = GifBitSubBlockWriter(output)

        fun resetTable() {
            codeMap.fill(-1)
            nextCode = eoiCode + 1
            codeSize = minCodeSize + 1
            maxCodeForSize = (1 shl codeSize) - 1
        }

        bitStream.writeBits(clearCode, codeSize)
        if (pixels.isEmpty()) {
            bitStream.writeBits(eoiCode, codeSize)
            bitStream.flush()
            return
        }

        var prefix = pixels[0].toInt() and 0xFF
        for (i in 1 until pixels.size) {
            val k = pixels[i].toInt() and 0xFF
            val tableIdx = (prefix shl 8) or k
            val existing = codeMap[tableIdx]
            if (existing != -1) {
                prefix = existing
            } else {
                bitStream.writeBits(prefix, codeSize)
                if (nextCode < maxTableSize) {
                    codeMap[tableIdx] = nextCode++
                    if (nextCode - 1 > maxCodeForSize && codeSize < 12) {
                        codeSize++
                        maxCodeForSize = (1 shl codeSize) - 1
                    }
                } else {
                    bitStream.writeBits(clearCode, codeSize)
                    resetTable()
                }
                prefix = k
            }
        }
        bitStream.writeBits(prefix, codeSize)
        bitStream.writeBits(eoiCode, codeSize)
        bitStream.flush()
    }

    private fun writeShortLE(value: Int) {
        output.write(value and 0xFF)
        output.write((value ushr 8) and 0xFF)
    }

    private class GifBitSubBlockWriter(private val out: OutputStream) {
        private var bitBuf = 0
        private var bitCount = 0
        private val block = ByteArrayOutputStream(255)

        fun writeBits(code: Int, codeSize: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                emitByte(bitBuf and 0xFF)
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        fun flush() {
            if (bitCount > 0) {
                emitByte(bitBuf and 0xFF)
                bitBuf = 0
                bitCount = 0
            }
            if (block.size() > 0) {
                val bytes = block.toByteArray()
                out.write(bytes.size)
                out.write(bytes)
                block.reset()
            }
        }

        private fun emitByte(b: Int) {
            block.write(b)
            if (block.size() == 255) {
                out.write(255)
                out.write(block.toByteArray())
                block.reset()
            }
        }
    }

    companion object {
        private fun buildGlobalPaletteBytes(): ByteArray {
            val table = ByteArray(256 * 3)
            var idx = 0
            // 0..215: 6x6x6 RGB cube
            for (r in 0..5) {
                for (g in 0..5) {
                    for (b in 0..5) {
                        table[idx++] = (r * 51).toByte()
                        table[idx++] = (g * 51).toByte()
                        table[idx++] = (b * 51).toByte()
                    }
                }
            }
            // 216..255: 40 grayscale shades
            for (i in 0 until 40) {
                val v = ((i * 255) / 39).toByte()
                table[idx++] = v
                table[idx++] = v
                table[idx++] = v
            }
            return table
        }

        /**
         * O(1) mapping of ARGB pixel to nearest index in the 216-color cube or 40-shade grayscale ramp.
         */
        fun mapRgbToPaletteIndex(argb: Int): Int {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF

            val maxDiff = maxOf(kotlin.math.abs(r - g), kotlin.math.abs(g - b), kotlin.math.abs(r - b))
            if (maxDiff <= 10) {
                val lum = (r * 30 + g * 59 + b * 11) / 100
                val grayIdx = (lum * 39 + 127) / 255
                return 216 + grayIdx.coerceIn(0, 39)
            }

            val rq = (r + 25) / 51
            val gq = (g + 25) / 51
            val bq = (b + 25) / 51
            return rq * 36 + gq * 6 + bq
        }
    }
}
