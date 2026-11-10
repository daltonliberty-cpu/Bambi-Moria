package com.shieldstream.tv.data.moria

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okio.ByteString.Companion.decodeBase64

object AesOfbDecoder {

    fun decryptBase64(
        ciphertext: String,
        key: ByteArray,
        iv: ByteArray
    ): String {
        require(key.size == 32) {
            "AES-256 requires a 32-byte key"
        }
        require(iv.size == 16) {
            "AES requires a 16-byte IV"
        }

        val input = ciphertext.trim()

        require(input.isNotEmpty()) {
            "Ciphertext cannot be empty"
        }
        require(input.matches(Regex("[A-Za-z0-9+/_-]*={0,2}"))) {
            "Invalid Base64 characters"
        }

        val unpadded = input.trimEnd('=')

        require(unpadded.length % 4 != 1) {
            "Invalid Base64 length"
        }

        val normalized = unpadded
            .replace('-', '+')
            .replace('_', '/')

        val padded = normalized +
            "=".repeat((4 - normalized.length % 4) % 4)

        val encrypted = padded.decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid Base64 encoding")

        require(encrypted.isNotEmpty()) {
            "Decoded ciphertext cannot be empty"
        }

        require(encrypted.decodeToStringBase64() == normalized) {
            "Non-canonical Base64 encoding"
        }

        val cipher = Cipher.getInstance("AES/OFB/NoPadding")

        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(iv)
        )

        val plaintext = cipher.doFinal(encrypted)

        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(plaintext))
            .toString()
    }

    private fun ByteArray.decodeToStringBase64(): String {
        return okio.ByteString.of(*this).base64().trimEnd('=')
    }
}