package com.shieldstream.tv.data.repository

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamSeriesParserTest {
    @Test
    fun parsesXtreamObjectEpisodesWithNumericAndStringFields() {
        val json = Json.parseToJsonElement(
            """
            {
              "seasons":[{"season_number":"1","name":"Primera temporada"}],
              "episodes":{
                "1":[
                  {"id":12345,"episode_num":"1","title":"Capítulo uno","container_extension":"mkv"},
                  {"stream_id":"12346","episode_num":2,"name":"Capítulo dos","container_extension":"mp4"}
                ]
              }
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals(1, result.seasons.size)
        assertEquals("Primera temporada", result.seasons.single().name)
        assertEquals(listOf("12345", "12346"), result.seasons.single().episodes.map { it.id })
        assertEquals(listOf(1, 2), result.seasons.single().episodes.map { it.episode })
        assertEquals("Capítulo dos", result.seasons.single().episodes.last().name)
    }

    @Test
    fun parsesFlatEpisodeArrayAndKeepsProviderEpisodes() {
        val json = Json.parseToJsonElement(
            """
            {
              "episodes":[
                {"id":"9001","season":"2","episode_num":"3","title":"T2 E3"},
                {"id":"9002","season":2,"episode_num":4,"title":"T2 E4"}
              ]
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals(1, result.seasons.size)
        assertEquals(2, result.seasons.single().number)
        assertEquals(2, result.seasons.single().episodes.size)
        assertTrue(result.seasons.single().episodes.all { it.available })
    }

    @Test
    fun ignoresMalformedEpisodeEntriesWithoutDiscardingValidOnes() {
        val json = Json.parseToJsonElement(
            """
            {
              "episodes":{
                "1":[
                  {"title":"Sin id"},
                  {"id":"100","episode_num":"1","title":"Válido"}
                ]
              }
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals(listOf("100"), result.seasons.single().episodes.map { it.id })
    }
}
