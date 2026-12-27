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

class TorBoxLinkResolverImplTest {

    @Test
    fun cacheLookupUsesObjectFormatAndBearerToken() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    JSONObject().put(
                        "success", true,
                    ).put(
                        "data",
                        JSONObject().put(HASH, JSONObject().put("cached", true))
                            .put(OTHER_HASH, JSONObject.NULL),
                    ).toString(),
                ),
            )
            server.start()
            val resolver = resolver(server)

            assertEquals(setOf(HASH), resolver.cachedHashes(listOf(HASH, OTHER_HASH)))

            val request = server.takeRequest()
            assertEquals("/v1/api/torrents/checkcached?format=object&list_files=false", request.path)
            assertEquals("Bearer test-api-key", request.getHeader("Authorization"))
            assertEquals(listOf(HASH, OTHER_HASH), JSONObject(request.body.readUtf8()).getJSONArray("hashes").let { a ->
                (0 until a.length()).map(a::getString)
            })
        }
    }

    @Test
    fun resolveCreatesOnlyCachedTorrentAndFollowsOfficialCdnRedirect() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse().setBody(
                    JSONObject().put("success", true).put(
                        "data",
                        JSONObject().put("details", JSONObject()
                            .put("id", 42)
                            .put("files", JSONArray().put(
                                JSONObject().put("id", 0).put("name", "video.mkv")
                                    .put("mimetype", "video/x-matroska").put("size", 1024),
                            ))),
                    ).toString(),
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .addHeader("Location", server.url("/cdn/video.mkv").toString()),
            )
            server.enqueue(MockResponse().setBody("video"))

            val resolver = resolver(server)
            assertEquals(server.url("/cdn/video.mkv").toString(), resolver.resolve(source()))

            val create = server.takeRequest()
            assertEquals("/v1/api/torrents/createtorrent", create.path)
            assertEquals("Bearer test-api-key", create.getHeader("Authorization"))
            val multipart = create.body.readUtf8()
            assertTrue(multipart.contains("add_only_if_cached"))
            assertTrue(multipart.contains("true"))
            assertTrue(multipart.contains("magnet:?xt=urn:btih:$HASH"))

            val requestDl = server.takeRequest()
            assertTrue(requestDl.path.orEmpty().startsWith("/v1/api/torrents/requestdl?"))
            assertTrue(requestDl.path.orEmpty().contains("torrent_id=42"))
            assertTrue(requestDl.path.orEmpty().contains("file_id=0"))
            assertTrue(requestDl.path.orEmpty().contains("redirect=true"))
            assertEquals("/cdn/video.mkv", server.takeRequest().path)
            assertEquals(3, server.requestCount)
        }
    }

    private fun resolver(server: MockWebServer) = TorBoxLinkResolverImpl(
        apiKey = "test-api-key",
        client = OkHttpClient(),
        baseUrl = server.url("/v1/api").toString().trimEnd('/'),
    )

    private fun source() = StreamSource(
        id = "test",
        title = "Video 1080p",
        infoHash = HASH,
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:$HASH",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 1024L,
        seeders = 10,
        isCached = true,
        fileName = "video.mkv",
    )

    private companion object {
        const val HASH = "0123456789012345678901234567890123456789"
        const val OTHER_HASH = "abcdefabcdefabcdefabcdefabcdefabcdefabcd"
    }
}
