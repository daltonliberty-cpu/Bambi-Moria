package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.PelisCatalogRepository
import com.shieldstream.tv.domain.PelisCatalogSnapshot
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.network.api.PelisApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PelisCatalogRepositoryImpl @Inject constructor(private val api: PelisApi) : PelisCatalogRepository {
    override suspend fun loadCatalogs(): PelisCatalogSnapshot = coroutineScope {
        val catalogs = listOf(
            Catalog("movie", "added-movies"),
            Catalog("series", "added-series"),
            Catalog("movie", "new-movies"),
            Catalog("series", "new-series"),
        )
        val results = catalogs.map { catalog -> async { runCatching { fetchAll(catalog) } } }.map { it.await() }
        val successful = results.filter { it.isSuccess }
        val all = successful.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.key }
        if (all.isEmpty() && successful.isEmpty()) throw IOException("No se pudieron consultar los catálogos de PeLis")
        val latest = results.take(2).flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.key }
        PelisCatalogSnapshot(latest = latest, available = all)
    }

    /**
     * Recorre páginas Stremio usando skip. Si el addon no admite paginación y
     * devuelve siempre la misma página, se detiene al detectar que no hay IDs nuevos.
     */
    private suspend fun fetchAll(catalog: Catalog): List<CatalogItem> {
        val collected = linkedMapOf<String, CatalogItem>()
        var skip = 0
        repeat(MAX_PAGES) {
            val page = api.catalog(CONFIG_ID, catalog.type, catalog.id, skip).metas
                .mapNotNull { meta ->
                    val posterQuery = meta.poster.orEmpty().substringAfter('?', "")
                        .split('&').mapNotNull { part ->
                            part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
                        }.toMap()
                    val tmdbId = meta.id.removePrefix("tmdb:").toLongOrNull()
                        ?: posterQuery["tmdb_id"]?.toLongOrNull()
                        ?: return@mapNotNull null
                    CatalogItem(
                        id = tmdbId.toString(),
                        imdbId = meta.id.takeIf { it.startsWith("tt") } ?: posterQuery["imdb_id"],
                        type = if (catalog.type == "series") MediaType.TV else MediaType.MOVIE,
                        title = meta.name,
                        overview = meta.description.orEmpty(),
                        posterUrl = meta.poster,
                        backdropUrl = meta.background,
                        year = meta.releaseInfo?.take(4)?.toIntOrNull(),
                        rating = meta.imdbRating?.toFloatOrNull(),
                        genres = meta.genres,
                    )
                }
            if (page.isEmpty()) return collected.values.toList()
            val previousSize = collected.size
            page.forEach { collected.putIfAbsent(it.key, it) }
            if (collected.size == previousSize) return collected.values.toList()
            skip += page.size
        }
        return collected.values.toList()
    }

    private data class Catalog(val type: String, val id: String)
    private companion object {
        const val CONFIG_ID = "ORUxr79P0NDgzbIyp3pveJgC"
        const val MAX_PAGES = 50
    }
}
