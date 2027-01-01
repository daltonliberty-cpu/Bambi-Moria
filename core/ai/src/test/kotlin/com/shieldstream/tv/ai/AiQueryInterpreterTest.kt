package com.shieldstream.tv.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiQueryInterpreterTest {
    private val interpreter = AiQueryInterpreter()

    @Test
    fun extractsSpanishMovieFilters() {
        val result = interpreter.interpret("Películas españolas de suspense de 2020 en 4K")

        assertEquals(AiIntent.SEARCH, result.intent)
        assertEquals(AiMediaType.MOVIE, result.mediaType)
        assertEquals(listOf("Suspense"), result.constraints.genres)
        assertEquals(2020, result.constraints.yearFrom)
        assertEquals(2020, result.constraints.yearTo)
        assertEquals(AiResolution.UHD_4K, result.constraints.resolution)
        assertEquals("es", result.constraints.language)
        assertFalse(result.requiresRemoteModel)
    }

    @Test
    fun recognizesLiveTelevision() {
        val result = interpreter.interpret("Busca canales de documentales en directo")

        assertEquals(AiMediaType.LIVE_TV, result.mediaType)
        assertEquals(listOf("Documental"), result.constraints.genres)
    }

    @Test
    fun recognizesRecommendationIntent() {
        val result = interpreter.interpret("Recomiéndame series parecidas a Dark")

        assertEquals(AiIntent.RECOMMEND, result.intent)
        assertEquals(AiMediaType.SERIES, result.mediaType)
        assertTrue(result.searchText.contains("Dark"))
    }

    @Test
    fun preservesOriginalTextForAmbiguousQueries() {
        val query = "Algo que me sorprenda esta noche"
        val result = interpreter.interpret(query)

        assertEquals(query, result.searchText)
        assertTrue(result.requiresRemoteModel)
    }

    @Test
    fun blankQueryIsSafe() {
        val result = interpreter.interpret("   ")
        assertEquals(AiIntent.UNKNOWN, result.intent)
        assertEquals("", result.searchText)
    }
}
