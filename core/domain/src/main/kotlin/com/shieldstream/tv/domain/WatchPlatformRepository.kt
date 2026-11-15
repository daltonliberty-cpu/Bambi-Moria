package com.shieldstream.tv.domain

import com.shieldstream.tv.model.WatchPlatform
import com.shieldstream.tv.model.WatchPlatformCatalog
import com.shieldstream.tv.model.HomeFilter

/** Navegación por plataformas disponibles en el catálogo de España. No resuelve fuentes de reproducción. */
interface WatchPlatformRepository {
    suspend fun getPlatforms(region: String = "ES"): List<WatchPlatform>
    suspend fun getPlatformCatalog(platform: WatchPlatform, filter: HomeFilter): WatchPlatformCatalog
}
