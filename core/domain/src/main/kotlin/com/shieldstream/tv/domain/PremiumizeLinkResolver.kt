package com.shieldstream.tv.domain

import com.shieldstream.tv.model.StreamSource

/** Resuelve un magnet que Premiumize confirma previamente en caché, sin crear una transferencia. */
interface PremiumizeLinkResolver {
    suspend fun cachedHashes(infoHashes: List<String>): Set<String>
    suspend fun resolve(source: StreamSource): String
}
