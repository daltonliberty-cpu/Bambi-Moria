package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridLinkMagnetResolverImplTest {
    private fun source() = StreamSource(
        id = "test",
        title = "Test 1080p",
        infoHash = "0123456789012345678901234567890123456789",
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 1L,
        seeders = 1,
        isCached = false,
    )

    @Test
    fun addsMagnetPollsSeedboxAndReturnsCompletedVideoDownloadUrl() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":true,"value":{"id":"torrent-7"}}"""))
            server.enqueue(MockResponse().setBody("""{"success":true,"value":[{"id":"torrent-7","status":"complete","downloadPercent":100,"files":[{"path":"Film.mkv","downloadUrl":"https://cdn.example/film.mkv","size":1000}]}]}"""))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl("secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 1L, 2)

            assertEquals("https://cdn.example/film.mkv", resolver.resolve(source()))

            val add = server.takeRequest()
            assertEquals("/api/v2/seedbox/add", add.path)
            assertEquals("POST", add.method)
            assertEquals("Bearer secret", add.getHeader("Authorization"))
            assertTrue(add.body.readUtf8().contains("magnet%3A"))
            val poll = server.takeRequest()
            assertEquals("/api/v2/seedbox/list", poll.path)
            assertEquals("GET", poll.method)
            assertEquals("Bearer secret", poll.getHeader("Authorization"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun fileIdxSelectsOriginalSeedboxFilePositionWhenSeveralVideosExist() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":true,"value":{"id":"torrent-multi"}}"""))
            server.enqueue(MockResponse().setBody(
                """{"success":true,"value":[{"id":"torrent-multi","status":"complete","downloadPercent":100,"files":[{"path":"readme.nfo","downloadUrl":"https://cdn.example/readme","size":10},{"path":"Season 01/Episode 01.mkv","downloadUrl":"https://cdn.example/ep1","size":1000},{"path":"Season 01/Episode 02.mkv","downloadUrl":"https://cdn.example/ep2","size":2000}]}]}""",
            ))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl(
                "secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 0L, 2,
            )

            assertEquals(
                "https://cdn.example/ep2",
                resolver.resolve(source().copy(fileIdx = 2).copy()),
            )
            assertEquals("/api/v2/seedbox/add", server.takeRequest().path)
            assertEquals("/api/v2/seedbox/list", server.takeRequest().path)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun removesSeedboxTorrentWhenProviderReportsFailure() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":true,"value":{"id":"torrent-failed"}}"""))
            server.enqueue(MockResponse().setBody("""{"success":true,"value":[{"id":"torrent-failed","status":"error","downloadPercent":12}]}"""))
            server.enqueue(MockResponse().setBody("""{"success":true}"""))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl(
                "secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 0L, 2,
            )

            val error = runCatching { resolver.resolve(source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("no pudo descargar"))
            assertEquals("/api/v2/seedbox/add", server.takeRequest().path)
            assertEquals("/api/v2/seedbox/list", server.takeRequest().path)
            val delete = server.takeRequest()
            assertEquals("DELETE", delete.method)
            assertEquals("/api/v2/seedbox/torrent-failed/remove", delete.path)
            assertEquals("Bearer secret", delete.getHeader("Authorization"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun removesSeedboxTorrentWhenPollingTimesOut() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":true,"value":{"id":"torrent-timeout"}}"""))
            server.enqueue(MockResponse().setBody("""{"success":true,"value":[{"id":"torrent-timeout","status":"downloading","downloadPercent":10}]}"""))
            server.enqueue(MockResponse().setBody("""{"success":true}"""))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl(
                "secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 0L, 1,
            )

            val error = runCatching { resolver.resolve(source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("Se agotó el tiempo"))
            assertEquals("/api/v2/seedbox/add", server.takeRequest().path)
            assertEquals("/api/v2/seedbox/list", server.takeRequest().path)
            val delete = server.takeRequest()
            assertEquals("DELETE", delete.method)
            assertEquals("/api/v2/seedbox/torrent-timeout/remove", delete.path)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun unlocksMoriaHosterWithDownloaderAddInsteadOfSeedbox() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                """{"success":true,"value":{"name":"Film.mkv","downloadUrl":"https://cdn.example/film.mkv","size":1000}}""",
            ))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl("secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 1L, 2)

            assertEquals(
                "https://cdn.example/film.mkv",
                resolver.resolveHoster("https://hoster.example/file", source()),
            )

            val unlock = server.takeRequest()
            assertEquals("/api/v2/downloader/add", unlock.path)
            assertEquals("POST", unlock.method)
            assertEquals("Bearer secret", unlock.getHeader("Authorization"))
            val body = org.json.JSONObject(unlock.body.readUtf8())
            assertEquals("https://hoster.example/file", body.getString("url"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun explainsFloodDetectedWithoutSuggestingImmediateRetry() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setBody(
                """{"success":false,"error":"Too many requests","ERR":"floodDetected"}""",
            ))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl("secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 1L, 2)

            val error = runCatching { resolver.resolveHoster("https://hoster.example/file", source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("aproximadamente una hora"))
        }
    }

    @Test
    fun explainsDailyLinkQuotaError() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(400).setBody(
                """{"success":false,"error":"Daily link limit reached","ERR":"maxLink"}""",
            ))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl("secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 1L, 2)

            val error = runCatching { resolver.resolveHoster("https://hoster.example/file", source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("límite de uso"))
            assertTrue(error?.message.orEmpty().contains("maxLink"))
        }
    }

    @Test
    fun reportsFailureWhenSeedboxCannotCompleteTorrent() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":true,"value":{"id":"torrent-8"}}"""))
            server.enqueue(MockResponse().setBody("""{"success":true,"value":[{"id":"torrent-8","status":"error","downloadPercent":12}]}"""))
            server.start()
            val resolver = DebridLinkMagnetResolverImpl("secret", OkHttpClient(), server.url("/api/v2").toString().trimEnd('/'), 1L, 2)

            val error = runCatching { resolver.resolve(source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("no pudo descargar"))
        }
    }
}
