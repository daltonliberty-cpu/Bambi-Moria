package com.shieldstream.tv.domain

import com.shieldstream.tv.model.CatalogItem

data class PelisCatalogSnapshot(
    val newMovies: List<CatalogItem>,
    val newSeries: List<CatalogItem>,
    val addedMovies: List<CatalogItem>,
    val addedSeries: List<CatalogItem>,
    val available: List<CatalogItem>,
)

interface PelisCatalogRepository {
    /** Consulta por separado los cuatro catálogos publicados por PeLis. */
    suspend fun loadCatalogs(): PelisCatalogSnapshot
}
