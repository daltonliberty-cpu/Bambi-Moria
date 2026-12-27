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

class PremiumizeLinkResolverImplTest {

    @Test
    fun resolveChecksCacheBeforeRequestingDirectDownload() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                JSONObject().put("status", "success").put("response", JSONArray().put(true)).toString(),
            ))
            server.enqueue(MockResponse().setBody(
                JSONObject().put("status", "success").put(
                    "content",
                    JSONArray().put(
                        JSONObject().put("path", "Season 01/Episode 01.mkv")
                            .put("link", "https://cdn.example/episode.mkv").put("size", 2048),
                    ),
                ).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            assertEquals("https://cdn.example/episode.mkv", resolver.resolve(source()))

            val cache = server.takeRequest()
            assertEquals("/api/cache/check", cache.path)
            assertEquals("Bearer test-api-key", cache.getHeader("Authorization"))
            assertTrue(cache.body.readUtf8().contains("items%5B%5D=magnet%3A"))
            val direct = server.takeRequest()
            assertEquals("/api/transfer/directdl", direct.path)
            assertEquals("Bearer test-api-key", direct.getHeader("Authorization"))
            assertTrue(direct.body.readUtf8().contains("src=magnet%3A"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun resolveNeverCallsDirectDownloadForUncachedMagnet() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                JSONObject().put("status", "success").put("response", JSONArray().put(false)).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            val error = org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                runBlocking { resolver.resolve(source()) }
            }
            assertTrue(error.message.orEmpty().contains("no se ha iniciado ninguna descarga", ignoreCase = true))
            assertEquals(1, server.requestCount)
            assertEquals("/api/cache/check", server.takeRequest().path)
        }
    }

    private fun resolver(server: MockWebServer) = PremiumizeLinkResolverImpl(
        apiKey = "test-api-key",
        client = OkHttpClient(),
        baseUrl = server.url("/").toString().trimEnd('/'),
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
