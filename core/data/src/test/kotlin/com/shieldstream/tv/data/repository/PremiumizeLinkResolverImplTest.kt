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
    fun resolveUsesDirectDownloadForCachedMagnetWithoutCreatingTransfer() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                JSONObject().put("status", "success").put(
                    "content", JSONArray().put(JSONObject().put("path", "Season 01/Episode 01.mkv")
                        .put("link", "https://cdn.example/episode.mkv").put("size", 2048)),
                ).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            assertEquals("https://cdn.example/episode.mkv", resolver.resolve(source()))

            val direct = server.takeRequest()
            assertEquals("/api/transfer/directdl", direct.path)
            assertEquals("Bearer test-api-key", direct.getHeader("Authorization"))
            assertTrue(direct.body.readUtf8().contains("src=magnet%3A"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun resolveCreatesTransferAndWaitsWhenMagnetIsNotCached() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"status":"error","message":"not cached","code":"not_found"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","id":"transfer-9"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","transfers":[{"id":"transfer-9","status":"running","progress":0.4}]}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","transfers":[{"id":"transfer-9","status":"finished","progress":1.0}]}"""))
            server.enqueue(MockResponse().setBody(
                JSONObject().put("status", "success").put(
                    "content", JSONArray().put(JSONObject().put("path", "Season 01/Episode 01.mkv")
                        .put("link", "https://cdn.example/episode.mkv").put("size", 2048)),
                ).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            assertEquals("https://cdn.example/episode.mkv", resolver.resolve(source()))

            assertEquals("/api/transfer/directdl", server.takeRequest().path)
            val create = server.takeRequest()
            assertEquals("/api/transfer/create", create.path)
            assertTrue(create.body.readUtf8().contains("src=magnet%3A"))
            assertEquals("/api/transfer/list", server.takeRequest().path)
            assertEquals("/api/transfer/list", server.takeRequest().path)
            assertEquals("/api/transfer/directdl", server.takeRequest().path)
            assertEquals(5, server.requestCount)
        }
    }

    @Test
    fun doesNotCreateCloudTransferWhenDirectDownloadIsRateLimited() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                """{"status":"error","message":"Too many requests","code":"rate_limit_reached"}""",
            ))
            server.start()

            val error = runCatching { resolver(server).resolve(source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("limitado temporalmente"))
            assertTrue(error?.message.orEmpty().contains("rate_limit_reached"))
            assertEquals("/api/transfer/directdl", server.takeRequest().path)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun resolveHosterUsesDirectdlThenQueuesTransferWhenNotAvailable() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"status":"error","message":"not cached","code":"not_found"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","id":"hoster-transfer"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","transfers":[{"id":"hoster-transfer","status":"finished","progress":1.0}]}"""))
            server.enqueue(MockResponse().setBody(
                JSONObject().put("status", "success").put(
                    "content", JSONArray().put(JSONObject().put("path", "Film.mkv")
                        .put("link", "https://cdn.example/film.mkv").put("size", 2048)),
                ).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            assertEquals(
                "https://cdn.example/film.mkv",
                resolver.resolveHoster("https://hoster.example/film", source()),
            )

            val direct = server.takeRequest()
            assertEquals("/api/transfer/directdl", direct.path)
            assertTrue(direct.body.readUtf8().contains("src=https%3A%2F%2Fhoster.example%2Ffilm"))
            val create = server.takeRequest()
            assertEquals("/api/transfer/create", create.path)
            assertTrue(create.body.readUtf8().contains("src=https%3A%2F%2Fhoster.example%2Ffilm"))
            assertEquals("/api/transfer/list", server.takeRequest().path)
            assertEquals("/api/transfer/directdl", server.takeRequest().path)
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun fileIdxSelectsOriginalContentPositionWhenSeveralVideosExist() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                JSONObject().put("status", "success").put(
                    "content", JSONArray()
                        .put(JSONObject().put("path", "readme.nfo").put("link", "https://cdn.example/readme"))
                        .put(JSONObject().put("path", "Season 01/Episode 01.mkv").put("link", "https://cdn.example/ep1").put("size", 1000))
                        .put(JSONObject().put("path", "Season 01/Episode 02.mkv").put("link", "https://cdn.example/ep2").put("size", 2000)),
                ).toString(),
            ))
            server.start()

            assertEquals(
                "https://cdn.example/ep2",
                resolver(server).resolve(source().copy(fileIdx = 2, fileName = "missing.mkv")),
            )
            assertEquals("/api/transfer/directdl", server.takeRequest().path)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun deletesTransferWhenPremiumizeReportsDownloadError() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"status":"error","message":"not cached","code":"not_found"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","id":"transfer-failed"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","transfers":[{"id":"transfer-failed","status":"error","message":"source unavailable"}]}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success"}"""))
            server.start()

            val error = runCatching {
                PremiumizeLinkResolverImpl("test-api-key", OkHttpClient(), server.url("/").toString().trimEnd('/'), 0L, 2)
                    .resolve(source())
            }.exceptionOrNull()

            assertTrue(error?.message.orEmpty().contains("source unavailable"))
            assertEquals("/api/transfer/directdl", server.takeRequest().path)
            assertEquals("/api/transfer/create", server.takeRequest().path)
            assertEquals("/api/transfer/list", server.takeRequest().path)
            val delete = server.takeRequest()
            assertEquals("/api/transfer/delete", delete.path)
            assertTrue(delete.body.readUtf8().contains("id=transfer-failed"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun deletesTransferWhenPollingTimesOut() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"status":"error","message":"not cached","code":"not_found"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","id":"transfer-timeout"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","transfers":[{"id":"transfer-timeout","status":"running","progress":0.2}]}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success"}"""))
            server.start()

            val error = runCatching {
                PremiumizeLinkResolverImpl("test-api-key", OkHttpClient(), server.url("/").toString().trimEnd('/'), 0L, 1)
                    .resolve(source())
            }.exceptionOrNull()

            assertTrue(error?.message.orEmpty().contains("Se agotó el tiempo"))
            assertEquals("/api/transfer/directdl", server.takeRequest().path)
            assertEquals("/api/transfer/create", server.takeRequest().path)
            assertEquals("/api/transfer/list", server.takeRequest().path)
            assertEquals("/api/transfer/delete", server.takeRequest().path)
            assertEquals(4, server.requestCount)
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
