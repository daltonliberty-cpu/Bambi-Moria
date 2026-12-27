package com.shieldstream.tv.domain

import com.shieldstream.tv.model.StreamSource

/** Resuelve magnets y enlaces directos: aprovecha caché y crea una transferencia si hace falta. */
interface PremiumizeLinkResolver {
    suspend fun cachedHashes(infoHashes: List<String>): Set<String>
    suspend fun resolve(source: StreamSource): String
    suspend fun resolveHoster(url: String, source: StreamSource): String
}
