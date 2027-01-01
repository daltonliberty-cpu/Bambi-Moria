package com.shieldstream.tv.home

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForYouRankerTest {
    private fun item(id: String, genre: String, rating: Float = 7f) = CatalogItem(
        id = id, imdbId = null, type = MediaType.MOVIE, title = "Title $id",
        overview = "", posterUrl = "poster", backdropUrl = null, year = 2024,
        rating = rating, genres = listOf(genre),
    )

    @Test fun recommendsByWatchedGenresAndOrdersByAffinity() {
        val history = listOf(item("1", "Ciencia ficción"), item("2", "Ciencia ficción"), item("3", "Drama"))
        val result = ForYouRanker.recommend(
            history, listOf(item("10", "Drama"), item("11", "Ciencia ficción"), item("12", "Ciencia ficción")),
            emptySet(),
        )
        assertEquals(listOf("11", "12", "10"), result.map { it.id })
    }

    @Test fun excludesWatchedAndMyListAndDeduplicates() {
        val candidate = item("10", "Drama")
        val result = ForYouRanker.recommend(
            listOf(item("1", "Drama")),
            listOf(candidate, candidate, item("11", "Drama")),
            setOf(candidate.key, item("11", "Drama").key),
        )
        assertTrue(result.isEmpty())
    }

    @Test fun ignoresUnknownProgressKeys() {
        assertEquals(null, ForYouRanker.catalogKeyFromProgressKey("other:123"))
        assertEquals("MOVIE_123", ForYouRanker.catalogKeyFromProgressKey("movie:123"))
        assertEquals("TV_456", ForYouRanker.catalogKeyFromProgressKey("tv:456:2:4"))
    }

    @Test fun returnsNothingWithoutGenreHistory() {
        val noGenres = item("1", "Drama").copy(genres = emptyList())
        assertTrue(ForYouRanker.recommend(listOf(noGenres), listOf(item("2", "Drama")), emptySet()).isEmpty())
    }
}
