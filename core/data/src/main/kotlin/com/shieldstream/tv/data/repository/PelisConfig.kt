package com.shieldstream.tv.data.repository

import java.net.URI

/** Extrae el identificador de configuración de la URL personal /{configId}/manifest.json de PeLis. */
internal object PelisConfig {
    fun configId(manifestUrl: String): String? {
        val uri = runCatching { URI(manifestUrl.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host !in setOf("pelis-addon.com", "www.pelis-addon.com")) return null
        val parts = uri.path.trim('/').split('/')
        if (parts.size < 2 || parts.last() != "manifest.json") return null
        return parts[parts.lastIndex - 1].takeIf { it.matches(Regex("[A-Za-z0-9_-]{8,128}")) }
    }
}
