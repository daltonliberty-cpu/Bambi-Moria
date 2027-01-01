package com.shieldstream.tv.home

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType

/**
 * Recomendador local de Inicio. Solo recibe metadatos ya cargados en D+;
 * no envía historial ni preferencias a ningún servicio externo.
 */
internal object ForYouRanker {
    fun recommend(
        history: List<CatalogItem>,
        candidates: List<CatalogItem>,
        excludedKeys: Set<String>,
        limit: Int = 15,
    ): List<CatalogItem> {
        if (history.isEmpty() || candidates.isEmpty() || limit <= 0) return emptyList()

        val genreWeights = mutableMapOf<String, Int>()
        history.flatMap { it.genres }
            .map(::normalizeGenre)
            .filter(String::isNotBlank)
            .forEach { genreWeights[it] = (genreWeights[it] ?: 0) + 1 }
        if (genreWeights.isEmpty()) return emptyList()

        return candidates.asSequence()
            .filter { it.posterUrl != null && it.key !in excludedKeys && it.genres.isNotEmpty() }
            .distinctBy { it.key }
            .map { item ->
                val score = item.genres.sumOf { genreWeights[normalizeGenre(it)] ?: 0 }
                item to score
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<CatalogItem, Int>> { it.second }
                    .thenByDescending { it.first.rating ?: 0f }
                    .thenBy { it.first.title.lowercase() },
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    /** Convierte las claves locales de progreso en claves de catálogo; null para formatos desconocidos. */
    fun catalogKeyFromProgressKey(key: String): String? = when {
        key.startsWith("movie:") -> key.removePrefix("movie:")
            .takeIf(String::isNotBlank)?.let { "${MediaType.MOVIE.name}_$it" }
        key.startsWith("tv:") -> key.removePrefix("tv:")
            .substringBefore(':')
            .takeIf(String::isNotBlank)?.let { "${MediaType.TV.name}_$it" }
        else -> null
    }

    private fun normalizeGenre(value: String): String =
        value.trim().lowercase().replace(Regex("\\s+"), " ")
}
