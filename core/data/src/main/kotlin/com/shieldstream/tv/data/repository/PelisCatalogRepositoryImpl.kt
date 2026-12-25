package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.PelisCatalogRepository
import com.shieldstream.tv.domain.PelisCatalogSnapshot
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.network.api.PelisApi
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.ApiService
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

@Singleton
class PelisCatalogRepositoryImpl @Inject constructor(
    private val api: PelisApi,
    private val tmdb: TmdbApi,
    private val store: TokenStore,
) : PelisCatalogRepository {
    private val imdbToTmdb = ConcurrentHashMap<String, Long>()
    override suspend fun loadCatalogs(): PelisCatalogSnapshot = coroutineScope {
        val configId = PelisConfig.configId(store.getSecret(TokenStore.keyNameFor(ApiService.PELIS)).orEmpty())
            ?: throw IOException("Configura tu URL personal de PeLis en Ajustes")
        val newMovies = Catalog("movie", "new-movies")
        val newSeries = Catalog("series", "new-series")
        val addedMovies = Catalog("movie", "added-movies")
        val addedSeries = Catalog("series", "added-series")
        val catalogs = listOf(newMovies, newSeries, addedMovies, addedSeries)
        val results = catalogs.map { catalog -> async { runCatching { fetchAll(configId, catalog) } } }.map { it.await() }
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
    private suspend fun fetchAll(configId: String, catalog: Catalog): List<CatalogItem> {
        val collected = linkedMapOf<String, CatalogItem>()
        var skip = 0
        var previousPageSignature: String? = null
        repeat(MAX_PAGES) {
            val rawPage = api.catalog(configId, catalog.type, catalog.id, skip).metas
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
                    ?: resolveTmdbId(meta.id.takeIf { it.startsWith("tt") } ?: posterQuery["imdb_id"])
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

    /**
     * PeLis mezcla IDs TMDB e IMDb. Los IMDb-only se convierten con TMDB /find
     * y se guardan en memoria para no repetir consultas durante la paginación.
     */
    private suspend fun resolveTmdbId(imdbId: String?): Long? {
        val id = imdbId?.takeIf { it.matches(Regex("tt\\d+")) } ?: return null
        imdbToTmdb[id]?.let { return it }
        val apiKey = store.tmdbKey?.takeIf { it.isNotBlank() } ?: return null
        val found = runCatching { tmdb.findByImdb(id, apiKey) }.getOrNull() ?: return null
        val matches = if (found.movie_results.isNotEmpty()) found.movie_results else found.tv_results
        val match = matches.firstOrNull { it.id > 0 }?.id?.toLong() ?: return null
        imdbToTmdb[id] = match
        return match
    }

    private data class Catalog(val type: String, val id: String)
    private companion object {
        const val MAX_PAGES = 50
    }
}
