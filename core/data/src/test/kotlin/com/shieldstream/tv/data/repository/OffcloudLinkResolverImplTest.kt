package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.junit.Assert.assertThrows

@RunWith(JUnit4::class)
class OffcloudLinkResolverImplTest {

    @Test
    fun cachedHashesUsesCurrentOffcloudCacheInfoEndpointAndBearerAuth() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                JSONArray()
                    .put(JSONObject().put("cached", true))
                    .put(JSONObject().put("cached", false))
                    .toString(),
            ))
            server.start()
            val resolver = resolver(server)
            val hashes = listOf("a".repeat(40), "b".repeat(40))

            assertEquals(setOf(hashes[0]), resolver.cachedHashes(hashes))

            val request = server.takeRequest()
            assertEquals("/api/cache/info", request.path)
            assertEquals("POST", request.method)
            assertEquals("Bearer test-api-key", request.getHeader("Authorization"))
            val body = JSONObject(request.body.readUtf8())
            assertEquals(false, body.getBoolean("includeFiles"))
            assertEquals("magnet:?xt=urn:btih:${hashes[0]}", body.getJSONArray("urls").getString(0))
            assertEquals(2, body.getJSONArray("urls").length())
        }
    }

    @Test
    fun resolveChecksCacheThenUsesCacheDownloadWithoutCloudQueue() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(JSONArray().put(JSONObject().put("cached", true)).toString()))
            server.enqueue(MockResponse().setBody(
                JSONObject().put(
                    "files",
                    JSONArray().put(
                        JSONObject()
                            .put("path", "Season 01/Episode 01.mkv")
                            .put("size", 2048)
                            .put("url", "https://cdn.example/episode.mkv"),
                    ),
                ).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            assertEquals("https://cdn.example/episode.mkv", resolver.resolve(source()))

            val cacheRequest = server.takeRequest()
            assertEquals("/api/cache/info", cacheRequest.path)
            val downloadRequest = server.takeRequest()
            assertEquals("/api/cache/download", downloadRequest.path)
            assertEquals("POST", downloadRequest.method)
            assertEquals("Bearer test-api-key", downloadRequest.getHeader("Authorization"))
            assertEquals(
                "magnet:?xt=urn:btih:${HASH}",
                JSONObject(downloadRequest.body.readUtf8()).getString("url"),
            )
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun resolveStopsBeforeDownloadWhenOffcloudDoesNotConfirmCache() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(JSONArray().put(JSONObject().put("cached", false)).toString()))
            server.start()
            val resolver = resolver(server)

            val error = assertThrows(java.io.IOException::class.java) {
                runBlocking { resolver.resolve(source()) }
            }
            assertTrue(error.message.orEmpty().contains("no se ha iniciado ninguna descarga", ignoreCase = true))
            assertEquals(1, server.requestCount)
            assertEquals("/api/cache/info", server.takeRequest().path)
        }
    }

    private fun resolver(server: MockWebServer) = OffcloudLinkResolverImpl(
        apiKey = "test-api-key",
        client = OkHttpClient(),
        baseUrl = server.url("/api").toString().trimEnd('/'),
    )

    private fun source() = StreamSource(
        id = "test",
        title = "Episode 01 1080p",
        infoHash = HASH,
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:$HASH",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 2048L,
        seeders = 10,
        isCached = true,
        fileName = "Episode 01.mkv",
    )

    private companion object {
        const val HASH = "0123456789012345678901234567890123456789"
    }
}
