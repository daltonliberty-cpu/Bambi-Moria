package com.shieldstream.tv.domain
import com.shieldstream.tv.model.CatalogItem
interface PelisCatalogRepository {
    suspend fun latest(): List<CatalogItem>
    /** Combina los catálogos new y added publicados; no implica que sea el histórico completo. */
    suspend fun availableForDiscovery(): List<CatalogItem>
}
