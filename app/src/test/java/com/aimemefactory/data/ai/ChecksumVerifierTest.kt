package com.aimemefactory.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChecksumVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `verifySha256 validates known digest and rejects mismatch`() {
        val file = tempFolder.newFile("sample.bin")
        file.writeText("hello-qwen-gguf")
        val digest = ChecksumVerifier.computeSha256(file)

        assertEquals(64, digest.length)
        assertTrue(ChecksumVerifier.verifySha256(file, digest.uppercase()))
        assertFalse(ChecksumVerifier.verifySha256(file, "0".repeat(64)))
    }
}
