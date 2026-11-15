package com.shieldstream.tv.model

/** Plataforma que ofrece contenido en España según el catálogo de disponibilidad de TMDB. */
data class WatchPlatform(
    val id: Int,
    val name: String,
    val logoUrl: String? = null,
    val hasMovies: Boolean = true,
    val hasTv: Boolean = true,
)

/** Destacados y filas de catálogo de una plataforma. */
data class WatchPlatformCatalog(
    val platform: WatchPlatform,
    val featured: List<FeaturedItem>,
    val rows: List<CatalogRow>,
)
