package com.shieldstream.tv.domain

import com.shieldstream.tv.model.StreamSource

/** TorBox: consulta caché y resuelve exclusivamente torrents o enlaces hoster ya cacheados. */
interface TorBoxLinkResolver {
    suspend fun cachedHashes(infoHashes: List<String>): Set<String>
    suspend fun resolve(source: StreamSource): String

    /** URLs hoster cuya huella MD5 aparece en la caché WebDL de TorBox. */
    suspend fun cachedHosterLinks(urls: List<String>): Set<String>

    /** Resuelve un hoster usando WebDL con add_only_if_cached=true; nunca inicia una descarga nueva. */
    suspend fun resolveHoster(url: String, source: StreamSource): String
}
