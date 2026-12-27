package com.shieldstream.tv.domain

import com.shieldstream.tv.model.StreamSource

/** Offcloud: consulta y reproduce únicamente magnets que ya estén en caché. */
interface OffcloudLinkResolver {
    suspend fun cachedHashes(infoHashes: List<String>): Set<String>
    suspend fun resolve(source: StreamSource): String
}
