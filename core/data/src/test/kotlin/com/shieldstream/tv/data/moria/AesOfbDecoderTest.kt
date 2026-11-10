package com.shieldstream.tv.data.moria

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
class AesOfbDecoderTest {

    private val key = ByteArray(32) { it.toByte() }
    private val iv = ByteArray(16) { (it + 1).toByte() }

    private fun encryptForTest(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/OFB/NoPadding")

        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(iv)
        )

        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(encrypted)
    }

    @Test
    fun decryptsSyntheticUrlSafeBase64() {
        val expected = "https://example.invalid/video-test"
        val encrypted = encryptForTest(expected)

        val actual = AesOfbDecoder.decryptBase64(encrypted, key, iv)

        assertEquals(expected, actual)
    }

    @Test
    fun rejectsInvalidKeyLength() {
        assertThrows(IllegalArgumentException::class.java) {
            AesOfbDecoder.decryptBase64("YWJj", ByteArray(16), iv)
        }
    }

    @Test
    fun rejectsInvalidIvLength() {
        assertThrows(IllegalArgumentException::class.java) {
            AesOfbDecoder.decryptBase64("YWJj", key, ByteArray(8))
        }
    }

    @Test
    fun rejectsMalformedBase64() {
        assertThrows(IllegalArgumentException::class.java) {
            AesOfbDecoder.decryptBase64("abcde", key, iv)
        }
    }
    @Test
    fun decryptsStandardBase64WithPadding() {
        val expected = "https://example.invalid/video-test"
        val encrypted = Base64.getEncoder()
            .encodeToString(
                encryptForTest(expected)
                    .let { Base64.getUrlDecoder().decode(it) }
            )

        val actual = AesOfbDecoder.decryptBase64(encrypted, key, iv)

        assertEquals(expected, actual)
    }
}
