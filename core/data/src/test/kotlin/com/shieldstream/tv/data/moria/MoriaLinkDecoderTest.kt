package com.shieldstream.tv.data.moria

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoriaLinkDecoderTest {

    private val iv = ByteArray(16) { (it + 1).toByte() }
    private val key = ByteArray(32) { (it + 11).toByte() }
    private val materialBase64 = Base64.getEncoder()
        .encodeToString(iv + key)

    private fun encryptUrl(url: String): String {
        val cipher = Cipher.getInstance("AES/OFB/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(iv),
        )
        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(cipher.doFinal(url.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun decryptsEncryptedMoriaUrl() {
        val expected = "https://files.example.invalid/video"
        assertEquals(expected, MoriaLinkDecoder.decodeUrl(encryptUrl(expected), materialBase64))
    }

    @Test
    fun preservesAlreadyClearHttpUrl() {
        val expected = "https://files.example.invalid/video"
        assertEquals(expected, MoriaLinkDecoder.decodeUrl(expected, ""))
    }

    @Test
    fun rejectsDecodedNonHttpContent() {
        assertNull(MoriaLinkDecoder.decodeUrl(encryptUrl("not-a-url"), materialBase64))
    }

    @Test
    fun rejectsMissingOrInvalidCryptoMaterial() {
        val encrypted = encryptUrl("https://files.example.invalid/x")
        assertNull(MoriaLinkDecoder.decodeUrl(encrypted, ""))
        assertNull(MoriaLinkDecoder.decodeUrl(encrypted, "YWJj"))
    }
}
