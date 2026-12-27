package com.shieldstream.tv.data.repository

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AllDebridLinkResolverImplTest {
    @Test
    fun unlocksHosterLinkWithBearerAuthentication() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"link":"https://cdn.example/video.mkv"}}"""))
            val resolver = AllDebridLinkResolverImpl(
                { "test-api-key" },
                OkHttpClient(),
                server.url("/").toString().removeSuffix("/"),
                0L,
                true,
            )

            assertEquals("https://cdn.example/video.mkv", resolver.resolve("https://hoster.example/file/123"))
            val request = server.takeRequest()
            assertEquals("/v4/link/unlock", request.path)
            assertEquals("Bearer test-api-key", request.getHeader("Authorization"))
            assertTrue(request.body.readUtf8().contains("link=https%3A%2F%2Fhoster.example%2Ffile%2F123"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pollsDelayedUnlockUntilAllDebridReturnsFinalLink() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"delayed":789}}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"status":2,"link":"https://cdn.example/delayed.mkv"}}"""))
            val resolver = AllDebridLinkResolverImpl(
                { "test-api-key" },
                OkHttpClient(),
                server.url("/").toString().removeSuffix("/"),
                0L,
                true,
            )

            assertEquals("https://cdn.example/delayed.mkv", resolver.resolve("https://hoster.example/file/456"))
            assertEquals("/v4/link/unlock", server.takeRequest().path)
            val poll = server.takeRequest()
            assertEquals("/v4/link/delayed", poll.path)
            assertEquals("id=789", poll.body.readUtf8())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun rejectsNonHttpHosterLinksBeforeCallingApi() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val resolver = AllDebridLinkResolverImpl(
                { "test-api-key" },
                OkHttpClient(),
                server.url("/").toString().removeSuffix("/"),
                0L,
                true,
            )

            val error = runCatching { resolver.resolve("file:///private/video.mkv") }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertEquals(0, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
