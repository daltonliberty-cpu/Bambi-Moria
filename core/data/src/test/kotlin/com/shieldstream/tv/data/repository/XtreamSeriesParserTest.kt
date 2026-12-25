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
    fun parsesEpisodesNestedAsObjectsAndWrappedInData() {
        val json = Json.parseToJsonElement(
            """
            {
              "data": {
                "seasons":[{"season_number":3,"name":"Tercera"}],
                "episodes":{
                  "3":{
                    "9003":{"episode_id":"9003","episode_number":1,"name":"Inicio","extension":"mkv"},
                    "9004":{"id":"9004","episode_number":2,"title":"Continuación","extension":"mp4"}
                  }
                }
              }
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals("Tercera", result.seasons.single().name)
        assertEquals(listOf("9003", "9004"), result.seasons.single().episodes.map { it.id })
        assertEquals(listOf(1, 2), result.seasons.single().episodes.map { it.episode })
    }


    @Test
    fun parsesSeasonObjectContainingEpisodesArrayInsideResultWrapper() {
        val json = Json.parseToJsonElement(
            """
            {
              "result": {
                "seasons": {"1":{"season_number":1,"name":"Primera"}},
                "episodes": {
                  "1": {
                    "episodes": [
                      {"id":"7101","episode_num":1,"title":"Capítulo 1","container_extension":"mkv"},
                      {"id":"7102","episode_num":2,"title":"Capítulo 2","container_extension":"mp4"}
                    ]
                  }
                }
              }
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals("Primera", result.seasons.single().name)
        assertEquals(listOf("7101", "7102"), result.seasons.single().episodes.map { it.id })
    }

    @Test
    fun parsesFlatEpisodeObjectIndexedByEpisodeId() {
        val json = Json.parseToJsonElement(
            """
            {
              "episodes": {
                "8201": {"id":"8201","season_number":2,"episode_num":1,"title":"T2 E1"},
                "8202": {"id":"8202","season_number":2,"episode_num":2,"title":"T2 E2"}
              }
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals(2, result.seasons.single().number)
        assertEquals(listOf("8201", "8202"), result.seasons.single().episodes.map { it.id })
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
    @Test
    fun fallsBackToAlternateEpisodeIdWhenPrimaryIdIsNull() {
        val json = Json.parseToJsonElement(
            """
            {
              "seasons":[{"season_number":1,"name":"Temporada uno"}],
              "episodes":{
                "1":[
                  {"id":null,"stream_id":"episode-A","episode_num":1,"title":"Primer episodio","container_extension":"mkv"}
                ]
              }
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals(listOf("episode-A"), result.seasons.single().episodes.map { it.id })
    }

}


    @Test
    fun parsesEpisodesNestedInInfoAndSeasonNamedKeys() {
        val json = Json.parseToJsonElement(
            """
            {
              "result": {
                "info": {"name":"Serie"},
                "episodes": {
                  "season_2": {
                    "episodes": [
                      {"episode_id":"9201","episode_number":"1","episode_name":"Inicio","extension":"mkv"},
                      {"streamId":"9202","episodeNum":2,"title":"Continuación","container_extension":"mp4"}
                    ]
                  }
                }
              }
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals(1, result.seasons.size)
        assertEquals(2, result.seasons.single().number)
        assertEquals(listOf("9201", "9202"), result.seasons.single().episodes.map { it.id })
        assertEquals(listOf(1, 2), result.seasons.single().episodes.map { it.episode })
    }

    @Test
    fun parsesSeasonObjectsWithNestedEpisodeArrays() {
        val json = Json.parseToJsonElement(
            """
            {
              "episodes": [
                {
                  "season_number": 4,
                  "name": "Cuarta temporada",
                  "episodes": [
                    {"id":"9401","episode_num":1,"title":"Uno"},
                    {"id":"9402","episode_num":2,"title":"Dos"}
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        val result = XtreamSeriesParser.parse(json)

        assertEquals(4, result.seasons.single().number)
        assertEquals(listOf("9401", "9402"), result.seasons.single().episodes.map { it.id })
    }
