package com.shieldstream.tv.domain

import com.shieldstream.tv.model.StreamSource

/** Offcloud: resuelve magnets y enlaces directos mediante caché o Cloud. */
interface OffcloudLinkResolver {
    suspend fun cachedHashes(infoHashes: List<String>): Set<String>
    suspend fun resolve(source: StreamSource): String
    suspend fun resolveHoster(url: String, source: StreamSource): String
}
