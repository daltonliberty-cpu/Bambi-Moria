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
            assertEquals("/api/cache/info", request.requestUrl?.encodedPath)
            assertEquals("POST", request.method)
            assertEquals("test-api-key", request.requestUrl?.queryParameter("key"))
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
            assertEquals("/api/cache/info", cacheRequest.requestUrl?.encodedPath)
            val downloadRequest = server.takeRequest()
            assertEquals("/api/cache/download", downloadRequest.requestUrl?.encodedPath)
            assertEquals("POST", downloadRequest.method)
            assertEquals("test-api-key", downloadRequest.requestUrl?.queryParameter("key"))
            assertEquals(
                "magnet:?xt=urn:btih:${HASH}",
                JSONObject(downloadRequest.body.readUtf8()).getString("url"),
            )
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun resolveQueuesCloudDownloadWhenMagnetIsNotCached() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(JSONArray().put(JSONObject().put("cached", false)).toString()))
            server.enqueue(MockResponse().setBody("""{"requestId":"cloud-17","status":"created"}"""))
            server.enqueue(MockResponse().setBody("""{"requestId":"cloud-17","status":"downloaded"}"""))
            server.enqueue(MockResponse().setBody(
                JSONArray().put(JSONObject().put("path", "Season 01/Episode 01.mkv")
                    .put("url", "https://cdn.example/episode.mkv").put("size", 2048)).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            assertEquals("https://cdn.example/episode.mkv", resolver.resolve(source()))

            assertEquals("/api/cache/info", server.takeRequest().requestUrl?.encodedPath)
            val create = server.takeRequest()
            assertEquals("/api/cloud", create.requestUrl?.encodedPath)
            assertEquals("POST", create.method)
            assertEquals("test-api-key", create.requestUrl?.queryParameter("key"))
            assertEquals("magnet:?xt=urn:btih:${HASH}", JSONObject(create.body.readUtf8()).getString("url"))
            val status = server.takeRequest()
            assertEquals("/api/cloud/status", status.requestUrl?.encodedPath)
            assertEquals("test-api-key", status.requestUrl?.queryParameter("key"))
            assertEquals("cloud-17", JSONObject(status.body.readUtf8()).getString("requestId"))
            val explore = server.takeRequest()
            assertEquals("/api/cloud/explore/cloud-17?format=detailed", explore.requestUrl?.encodedPath)
            assertEquals("test-api-key", explore.requestUrl?.queryParameter("key"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun resolveUsesCloudResponseUrlWhenSingleFileHasNothingToExplore() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(JSONArray().put(JSONObject().put("cached", false)).toString()))
            server.enqueue(MockResponse().setBody(
                """{"requestId":"cloud-single","status":"created","fileName":"Episode.mkv","url":"https://cdn.example/episode.mkv"}""",
            ))
            server.enqueue(MockResponse().setBody("""{"requestId":"cloud-single","status":"downloaded"}"""))
            server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
            server.start()
            val resolver = resolver(server)

            assertEquals("https://cdn.example/episode.mkv", resolver.resolve(source()))

            assertEquals("/api/cache/info", server.takeRequest().requestUrl?.encodedPath)
            val create = server.takeRequest()
            assertEquals("/api/cloud", create.requestUrl?.encodedPath)
            assertEquals("test-api-key", create.requestUrl?.queryParameter("key"))
            assertEquals("magnet:?xt=urn:btih:${HASH}", JSONObject(create.body.readUtf8()).getString("url"))
            val status = server.takeRequest()
            assertEquals("/api/cloud/status", status.requestUrl?.encodedPath)
            assertEquals("cloud-single", JSONObject(status.body.readUtf8()).getString("requestId"))
            val explore = server.takeRequest()
            assertEquals("/api/cloud/explore/cloud-single?format=detailed", explore.requestUrl?.encodedPath)
            assertEquals("test-api-key", explore.requestUrl?.queryParameter("key"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun resolveHosterQueuesDirectUrlInCloudAndReturnsItsDownloadLink() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"requestId":"hoster-21","status":"created","fileName":"Film.mkv"}"""))
            server.enqueue(MockResponse().setBody("""{"requestId":"hoster-21","status":"downloaded"}"""))
            server.enqueue(MockResponse().setBody(
                JSONArray().put(JSONObject().put("path", "Film.mkv")
                    .put("url", "https://cdn.example/film.mkv").put("size", 2048)).toString(),
            ))
            server.start()
            val resolver = resolver(server)

            assertEquals(
                "https://cdn.example/film.mkv",
                resolver.resolveHoster("https://hoster.example/file", source()),
            )

            val create = server.takeRequest()
            assertEquals("/api/cloud", create.requestUrl?.encodedPath)
            assertEquals("https://hoster.example/file", JSONObject(create.body.readUtf8()).getString("url"))
            assertEquals("/api/cloud/status", server.takeRequest().requestUrl?.encodedPath)
            assertEquals("/api/cloud/explore/hoster-21?format=detailed", server.takeRequest().requestUrl?.encodedPath)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun fileIdxSelectsOriginalExplorePositionWhenSeveralVideosExist() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"requestId":"cloud-multi","status":"created"}"""))
            server.enqueue(MockResponse().setBody("""{"requestId":"cloud-multi","status":"downloaded"}"""))
            server.enqueue(MockResponse().setBody(
                JSONArray()
                    .put(JSONObject().put("path", "readme.nfo").put("url", "https://cdn.example/readme"))
                    .put(JSONObject().put("path", "Season 01/Episode 01.mkv").put("url", "https://cdn.example/ep1").put("size", 1000))
                    .put(JSONObject().put("path", "Season 01/Episode 02.mkv").put("url", "https://cdn.example/ep2").put("size", 2000))
                    .toString(),
            ))
            server.start()

            assertEquals(
                "https://cdn.example/ep2",
                resolver(server).resolveHoster(
                    "https://hoster.example/file",
                    source().copy(fileIdx = 2, fileName = "missing.mkv"),
                ),
            )
            assertEquals("/api/cloud", server.takeRequest().requestUrl?.encodedPath)
            assertEquals("/api/cloud/status", server.takeRequest().requestUrl?.encodedPath)
            assertEquals("/api/cloud/explore/cloud-multi?format=detailed", server.takeRequest().requestUrl?.encodedPath)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun reportsOffcloudCloudAddonLimitWithoutPolling() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"not_available":"cloud"}"""))
            server.start()

            val error = runCatching {
                resolver(server).resolveHoster("https://hoster.example/file", source())
            }.exceptionOrNull()

            assertTrue(error?.message.orEmpty().contains("no tiene habilitada la descarga Cloud"))
            assertEquals("/api/cloud", server.takeRequest().requestUrl?.encodedPath)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun stopsPollingWhenOffcloudReportsDownloadError() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"requestId":"cloud-failed","status":"created"}"""))
            server.enqueue(MockResponse().setBody("""{"requestId":"cloud-failed","status":"error","error":"source unavailable"}"""))
            server.start()

            val error = runCatching {
                resolver(server).resolveHoster("https://hoster.example/file", source())
            }.exceptionOrNull()

            assertEquals("source unavailable", error?.message)
            assertEquals("/api/cloud", server.takeRequest().requestUrl?.encodedPath)
            assertEquals("/api/cloud/status", server.takeRequest().requestUrl?.encodedPath)
            assertEquals(2, server.requestCount)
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
