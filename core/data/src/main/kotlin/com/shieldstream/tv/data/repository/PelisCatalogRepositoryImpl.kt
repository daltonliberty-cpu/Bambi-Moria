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
        val newMovies = Catalog("movie", "new-movies")
        val newSeries = Catalog("series", "new-series")
        val addedMovies = Catalog("movie", "added-movies")
        val addedSeries = Catalog("series", "added-series")
        val catalogs = listOf(newMovies, newSeries, addedMovies, addedSeries)
        val results = catalogs.map { catalog -> async { runCatching { fetchAll(catalog) } } }.map { it.await() }
        val successful = results.filter { it.isSuccess }
        val all = successful.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.key }
        if (all.isEmpty() && successful.isEmpty()) throw IOException("No se pudieron consultar los catálogos de PeLis")
        PelisCatalogSnapshot(
            newMovies = results[0].getOrDefault(emptyList()),
            newSeries = results[1].getOrDefault(emptyList()),
            addedMovies = results[2].getOrDefault(emptyList()),
            addedSeries = results[3].getOrDefault(emptyList()),
            available = all,
        )
    }

    /**
     * Recorre páginas Stremio usando skip. Si el addon no admite paginación y
     * devuelve siempre la misma página, se detiene al detectar que no hay IDs nuevos.
     */
    private suspend fun fetchAll(catalog: Catalog): List<CatalogItem> {
        val collected = linkedMapOf<String, CatalogItem>()
        var skip = 0
        var previousPageSignature: String? = null
        repeat(MAX_PAGES) {
            val rawPage = api.catalog(CONFIG_ID, catalog.type, catalog.id, skip).metas
            if (rawPage.isEmpty()) return collected.values.toList()
            // No cortar solo porque una página no aporte IDs nuevos: puede haber metadatos
            // que aún no podamos mapear a TMDB, o páginas parcialmente solapadas.
            val pageSignature = rawPage.joinToString("\u001f") { it.id }
            if (pageSignature == previousPageSignature) return collected.values.toList()
            previousPageSignature = pageSignature
            val page = rawPage.mapNotNull { meta ->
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
            page.forEach { collected.putIfAbsent(it.key, it) }
            skip += rawPage.size
        }
        return collected.values.toList()
    }

    private data class Catalog(val type: String, val id: String)
    private companion object {
        const val CONFIG_ID = "ORUxr79P0NDgzbIyp3pveJgC"
        const val MAX_PAGES = 50
    }
}
