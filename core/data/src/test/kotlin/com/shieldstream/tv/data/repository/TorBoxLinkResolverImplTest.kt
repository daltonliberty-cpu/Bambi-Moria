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
    fun resolveAddsTorrentAndFollowsOfficialCdnRedirect() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse().setBody(
                    JSONObject().put("success", true).put(
                        "data", JSONObject().put("details", JSONObject().put("id", 42)),
                    ).toString(),
                ),
            )
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("id", 42).put("download_state", "downloading"),
                ).toString(),
            ))
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("id", 42).put("download_state", "completed").put(
                        "files", JSONArray().put(
                            JSONObject().put("id", 0).put("name", "video.mkv")
                                .put("mimetype", "video/x-matroska").put("size", 1024),
                        ),
                    ),
                ).toString(),
            ))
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
            assertTrue(multipart.contains("false"))
            assertTrue(multipart.contains("magnet:?xt=urn:btih:$HASH"))

            val firstStatus = server.takeRequest()
            assertTrue(firstStatus.path.orEmpty().startsWith("/v1/api/torrents/myitem?"))
            assertTrue(firstStatus.path.orEmpty().contains("bypass_cache=true"))
            val secondStatus = server.takeRequest()
            assertTrue(secondStatus.path.orEmpty().startsWith("/v1/api/torrents/myitem?"))
            val requestDl = server.takeRequest()
            assertTrue(requestDl.path.orEmpty().startsWith("/v1/api/torrents/requestdl?"))
            assertTrue(requestDl.path.orEmpty().contains("torrent_id=42"))
            assertTrue(requestDl.path.orEmpty().contains("file_id=0"))
            assertTrue(requestDl.path.orEmpty().contains("redirect=true"))
            assertEquals("/cdn/video.mkv", server.takeRequest().path)
            assertEquals(5, server.requestCount)
        }
    }

    @Test
    fun deletesNewTorrentWhenTorBoxReportsStalledDownload() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("details", JSONObject().put("id", 42)),
                ).toString(),
            ))
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("id", 42).put("download_state", "stalled"),
                ).toString(),
            ))
            server.enqueue(MockResponse().setBody("""{"success":true,"data":true}"""))

            val resolver = resolver(server)
            val error = runCatching { resolver.resolve(source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("stalled"))

            server.takeRequest()
            server.takeRequest()
            val cleanup = server.takeRequest()
            assertEquals("/v1/api/torrents/controltorrent", cleanup.path)
            assertEquals("Bearer test-api-key", cleanup.getHeader("Authorization"))
            val body = JSONObject(cleanup.body.readUtf8())
            assertEquals(42, body.getInt("torrent_id"))
            assertEquals("delete", body.getString("operation"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun reportsTorBoxRateLimitAndRetryAfterWithoutStartingPolling() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse().setResponseCode(429)
                    .addHeader("Retry-After", "37")
                    .setBody("""{"success":false,"error":"RATE_LIMIT_EXCEEDED","detail":"Rate limit reached"}"""),
            )

            val error = runCatching { resolver(server).resolve(source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("límite de peticiones"))
            assertTrue(error?.message.orEmpty().contains("37 segundos"))
            assertEquals("/v1/api/torrents/createtorrent", server.takeRequest().path)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun deletesNewTorrentWhenPlaybackLinkGenerationFails() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("details", JSONObject().put("id", 44)),
                ).toString(),
            ))
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("id", 44).put("download_state", "completed").put(
                        "files", JSONArray().put(
                            JSONObject().put("id", 5).put("name", "video.mkv")
                                .put("mimetype", "video/x-matroska").put("size", 1024),
                        ),
                    ),
                ).toString(),
            ))
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"detail":"temporarily unavailable"}"""))
            server.enqueue(MockResponse().setBody("""{"success":true,"data":true}"""))

            val error = runCatching { resolver(server).resolve(source()) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("temporarily unavailable"))
            server.takeRequest()
            server.takeRequest()
            server.takeRequest()
            val cleanup = server.takeRequest()
            assertEquals("/v1/api/torrents/controltorrent", cleanup.path)
            val body = JSONObject(cleanup.body.readUtf8())
            assertEquals(44, body.getInt("torrent_id"))
            assertEquals("delete", body.getString("operation"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun fileIdxUsesOriginalTorrentFileOrderNotTorBoxFileIdsOrFilteredVideoOrder() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("details", JSONObject().put("id", 43)),
                ).toString(),
            ))
            server.enqueue(MockResponse().setBody(
                JSONObject().put("success", true).put(
                    "data", JSONObject().put("id", 43).put("download_state", "completed").put(
                        "files", JSONArray()
                            .put(JSONObject().put("id", 91).put("name", "sample.nfo")
                                .put("mimetype", "text/plain").put("size", 10))
                            .put(JSONObject.NULL)
                            .put(JSONObject().put("id", 42).put("name", "Episode 02.mkv")
                                .put("mimetype", "video/x-matroska").put("size", 2048))
                            .put(JSONObject().put("id", 7).put("name", "Episode 03.mkv")
                                .put("mimetype", "video/x-matroska").put("size", 4096)),
                    ),
                ).toString(),
            ))
            server.enqueue(MockResponse().setResponseCode(302)
                .addHeader("Location", server.url("/cdn/episode-02.mkv").toString()))
            server.enqueue(MockResponse().setBody("video"))

            val resolver = resolver(server)
            val requested = source().copy(fileIdx = 2, fileName = null)
            assertEquals(server.url("/cdn/episode-02.mkv").toString(), resolver.resolve(requested))

            server.takeRequest()
            server.takeRequest()
            val requestDl = server.takeRequest()
            assertTrue(requestDl.path.orEmpty().contains("file_id=42"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun hosterCacheLookupUsesMd5WebDownloadHashesAndBearerToken() = runBlocking {
        MockWebServer().use { server ->
            val url = "https://hoster.example/video.mkv"
            val other = "https://hoster.example/other.mkv"
            val hash = md5(url)
            server.enqueue(
                MockResponse().setBody(
                    JSONObject().put("success", true)
                        .put("data", JSONObject().put(hash, JSONObject().put("cached", true))
                            .put(md5(other), JSONObject.NULL))
                        .toString(),
                ),
            )
            server.start()
            val resolver = resolver(server)

            assertEquals(setOf(url), resolver.cachedHosterLinks(listOf(url, other)))

            val request = server.takeRequest()
            assertEquals("/v1/api/webdl/checkcached?format=object&list_files=false", request.path)
            assertEquals("Bearer test-api-key", request.getHeader("Authorization"))
            val hashes = JSONObject(request.body.readUtf8()).getJSONArray("hashes")
            assertEquals(setOf(hash, md5(other)), (0 until hashes.length()).map(hashes::getString).toSet())
        }
    }

    @Test
    fun resolveHosterUsesAddOnlyIfCachedAndFollowsWebDlCdnRedirect() = runBlocking {
        MockWebServer().use { server ->
            val url = "https://hoster.example/video.mkv"
            server.start()
            server.enqueue(
                MockResponse().setBody(
                    JSONObject().put("success", true).put(
                        "data",
                        JSONObject().put("details", JSONObject()
                            .put("id", 77)
                            .put("files", JSONArray().put(
                                JSONObject().put("id", 2).put("name", "video.mkv")
                                    .put("mimetype", "video/x-matroska").put("size", 2048),
                            ))),
                    ).toString(),
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .addHeader("Location", server.url("/cdn/hoster-video.mkv").toString()),
            )
            server.enqueue(MockResponse().setBody("video"))

            val resolver = resolver(server)
            assertEquals(
                server.url("/cdn/hoster-video.mkv").toString(),
                resolver.resolveHoster(url, source().copy(debridLinkUrl = url, debrid = "TorBox")),
            )

            val create = server.takeRequest()
            assertEquals("/v1/api/webdl/createwebdownload", create.path)
            assertEquals("Bearer test-api-key", create.getHeader("Authorization"))
            val form = create.body.readUtf8()
            assertTrue(form.contains("name=\"link\"") || form.contains("link=https%3A%2F%2Fhoster.example%2Fvideo.mkv"))
            assertTrue(form.contains("add_only_if_cached"))
            assertTrue(form.contains("true"))
            val requestDl = server.takeRequest()
            assertTrue(requestDl.path.orEmpty().startsWith("/v1/api/webdl/requestdl?"))
            assertTrue(requestDl.path.orEmpty().contains("web_id=77"))
            assertTrue(requestDl.path.orEmpty().contains("file_id=2"))
            assertTrue(requestDl.path.orEmpty().contains("redirect=true"))
            assertEquals("/cdn/hoster-video.mkv", server.takeRequest().path)
            assertEquals(3, server.requestCount)
        }
    }

    private fun md5(value: String): String = java.security.MessageDigest.getInstance("MD5")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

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
