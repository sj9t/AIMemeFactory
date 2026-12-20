package com.aimemefactory.data.security

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class EncryptedPayloadCodecTest {

    @Test
    fun `pack and unpack roundtrip 12-byte IV and ciphertext`() {
        val iv = ByteArray(12) { it.toByte() }
        val cipher = byteArrayOf(10, 20, 30, 40, 50)
        val packed = EncryptedPayloadCodec.pack(iv, cipher)
        val (decodedIv, decodedCipher) = EncryptedPayloadCodec.unpack(packed)

        assertArrayEquals(iv, decodedIv)
        assertArrayEquals(cipher, decodedCipher)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `unpack rejects truncated payload`() {
        EncryptedPayloadCodec.unpack(byteArrayOf(12, 1, 2))
    }
}
