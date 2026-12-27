package com.shieldstream.tv.domain

import com.shieldstream.tv.model.StreamSource

/** TorBox: consulta caché y resuelve exclusivamente torrents ya cacheados. */
interface TorBoxLinkResolver {
    suspend fun cachedHashes(infoHashes: List<String>): Set<String>
    suspend fun resolve(source: StreamSource): String
}
