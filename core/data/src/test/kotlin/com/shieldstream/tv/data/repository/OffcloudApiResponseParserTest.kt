package com.shieldstream.tv.data.repository

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OffcloudApiResponseParserTest {

    @Test
    fun mapsCacheResultsInRequestOrder() {
        val hashes = listOf("a".repeat(40), "b".repeat(40), "c".repeat(40))
        val response = JSONArray()
            .put(JSONObject().put("cached", true))
            .put(JSONObject().put("cached", false))
            .put(JSONObject().put("cached", 1))

        assertEquals(setOf(hashes[0], hashes[2]), OffcloudApiResponseParser.cachedHashes(hashes, response))
    }

    @Test
    fun acceptsWrappedCacheResponseAndMatchesExplicitHash() {
        val requested = listOf("a".repeat(40), "b".repeat(40))
        val response = JSONObject().put(
            "data",
            JSONArray()
                .put(JSONObject().put("cached", true).put("hash", requested[1]))
                .put(JSONObject().put("cached", true).put("hash", requested[0])),
        )

        // Las respuestas con identificador explícito no deben asignarse a otro hash por posición.
        assertEquals(emptySet<String>(), OffcloudApiResponseParser.cachedHashes(requested, response))
    }

    @Test
    fun acceptsWrappedDirectDownloadFiles() {
        val files = JSONArray()
            .put(JSONObject().put("path", "Peliculas/Pelicula.mkv").put("url", "https://cdn.example/video"))
        val response = JSONObject().put("files", files)

        assertEquals(1, OffcloudApiResponseParser.responseArray(response).length())
        assertTrue(OffcloudApiResponseParser.responseArray(response).optJSONObject(0)!!.optString("url").startsWith("https://"))
    }

    @Test
    fun rejectsMalformedOrIncompleteCacheResponses() {
        val hashes = listOf("a".repeat(40), "b".repeat(40))
        assertTrue(OffcloudApiResponseParser.cachedHashes(hashes, JSONObject()).isEmpty())
        assertTrue(
            OffcloudApiResponseParser.cachedHashes(
                hashes,
                JSONArray().put(JSONObject().put("cached", true)),
            ).isEmpty(),
        )
    }
}
