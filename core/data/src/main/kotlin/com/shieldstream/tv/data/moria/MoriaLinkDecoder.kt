package com.shieldstream.tv.data.moria

import java.net.URI
import okio.ByteString.Companion.decodeBase64

/**
 * Convierte un enlace Moria en URL HTTP(S).
 *
 * Los enlaces ya claros se conservan. Los cifrados usan el material AES
 * suministrado por la configuración de compilación, nunca una clave embebida
 * en el código fuente.
 */
object MoriaLinkDecoder {

    fun decodeUrl(value: String, materialBase64: String): String? {
        val input = value.trim()
        if (isHttpUrl(input)) return input

        val material = materialBase64.decodeBase64()?.toByteArray()
            ?: return null
        if (material.size != 48) return null

        val iv = material.copyOfRange(0, 16)
        val key = material.copyOfRange(16, 48)

        val decoded = runCatching {
            AesOfbDecoder.decryptBase64(input, key, iv)
        }.getOrNull() ?: return null

        return decoded.takeIf(::isHttpUrl)
    }

    private fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        (uri.scheme.equals("http", ignoreCase = true) ||
            uri.scheme.equals("https", ignoreCase = true)) &&
            !uri.host.isNullOrBlank()
    }.getOrDefault(false)
}
