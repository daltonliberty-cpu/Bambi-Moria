package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.AllDebridLinkResolver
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
import java.io.IOException

class AllDebridMagnetResolverImplTest {
    private fun source() = StreamSource(
        id = "source",
        title = "Movie",
        infoHash = "0123456789012345678901234567890123456789",
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 1_000L,
        seeders = 10,
        isCached = false,
    )

    @Test
    fun uploadsMagnetSelectsVideoAndUnlocksItWithAllDebrid() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"id":123,"ready":true}]}}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"files":[{"n":"Movie.mkv","s":1000,"l":"https://download.example/movie"}]}]}}"""))
            var unlocked = ""
            val linkResolver = object : AllDebridLinkResolver {
                override suspend fun resolve(url: String): String {
                    unlocked = url
                    return "https://cdn.example/movie"
                }
            }
            val resolver = AllDebridMagnetResolverImpl(
                { "test-api-key" },
                OkHttpClient(),
                linkResolver,
                server.url("/").toString().removeSuffix("/"),
                0L,
                true,
            )

            assertEquals("https://cdn.example/movie", resolver.resolve(source()))
            assertEquals("https://download.example/movie", unlocked)
            val upload = server.takeRequest()
            assertEquals("/v4/magnet/upload", upload.path)
            assertEquals("Bearer test-api-key", upload.getHeader("Authorization"))
            assertTrue(upload.body.readUtf8().contains("magnets%5B%5D="))
            assertEquals("/v4/magnet/files", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun waitsBeyondPreviousNinetySecondWindowForUncachedDownload() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"id":789,"ready":false}]}}"""))
            repeat(61) {
                server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"statusCode":1,"status":"Downloading"}]}}"""))
            }
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"statusCode":4,"status":"Ready"}]}}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"files":[{"n":"Movie.mkv","s":1000,"l":"https://download.example/movie"}]}]}}"""))
            val resolver = AllDebridMagnetResolverImpl(
                { "test-api-key" },
                OkHttpClient(),
                object : AllDebridLinkResolver {
                    override suspend fun resolve(url: String): String = "https://cdn.example/movie"
                },
                server.url("/").toString().removeSuffix("/"),
                0L,
                true,
            )

            assertEquals("https://cdn.example/movie", resolver.resolve(source()))
            assertEquals("/v4/magnet/upload", server.takeRequest().path)
            repeat(62) { assertEquals("/v4.1/magnet/status", server.takeRequest().path) }
            assertEquals("/v4/magnet/files", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun rejectsUnavailableMagnetAndDeletesFailedAttempt() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"id":456,"ready":false}]}}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"statusCode":5,"status":"Magnet not found"}]}}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{}}"""))
            val resolver = AllDebridMagnetResolverImpl(
                { "test-api-key" },
                OkHttpClient(),
                object : AllDebridLinkResolver {
                    override suspend fun resolve(url: String): String = error("No debe desbloquear enlaces")
                },
                server.url("/").toString().removeSuffix("/"),
                0L,
                true,
            )

            val error = runCatching { resolver.resolve(source()) }.exceptionOrNull()
            assertTrue(error is IOException)
            assertTrue(error?.message.orEmpty().contains("no pudo preparar"))
            assertEquals("/v4/magnet/upload", server.takeRequest().path)
            assertEquals("/v4.1/magnet/status", server.takeRequest().path)
            assertEquals("/v4/magnet/delete", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun selectsTorrentioFileIndexWhenAllDebridReturnsMultipleVideos() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"id":321,"ready":true}]}}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"magnets":[{"files":[{"n":"Extras.mkv","s":100,"l":"https://download.example/extras"},{"n":"Episode.mkv","s":500,"l":"https://download.example/episode"}]}]}}"""))
            var unlocked = ""
            val resolver = AllDebridMagnetResolverImpl(
                { "test-api-key" },
                OkHttpClient(),
                object : AllDebridLinkResolver {
                    override suspend fun resolve(url: String): String {
                        unlocked = url
                        return "https://cdn.example/episode"
                    }
                },
                server.url("/").toString().removeSuffix("/"),
                0L,
                true,
            )

            assertEquals("https://cdn.example/episode", resolver.resolve(source().copy(fileIdx = 1)))
            assertEquals("https://download.example/episode", unlocked)
            assertEquals("/v4/magnet/upload", server.takeRequest().path)
            assertEquals("/v4/magnet/files", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

}
