package com.shieldstream.tv.domain

import com.shieldstream.tv.model.CatalogItem

data class PelisCatalogSnapshot(
    val latest: List<CatalogItem>,
    val available: List<CatalogItem>,
)

interface PelisCatalogRepository {
    /** Consulta los cuatro catálogos publicados una sola vez. */
    suspend fun loadCatalogs(): PelisCatalogSnapshot
}
