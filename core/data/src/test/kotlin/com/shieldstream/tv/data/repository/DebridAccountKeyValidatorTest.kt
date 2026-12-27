package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.KeyCheck
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridAccountKeyValidatorTest {
    @Test
    fun validatesEveryNativeAccountEndpointWithBearerAndReadOnlyGet() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":true,"data":{}}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","customer_id":"pm-123"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"success","data":{"user":{"username":"alice"}}}"""))
            server.enqueue(MockResponse().setBody("""{"email":"alice@example.test"}"""))
            server.enqueue(MockResponse().setBody("""{"success":true,"value":{"id":"user-1"}}"""))
            server.start()
            val validator = DebridAccountKeyValidator(OkHttpClient(), server.url("/").toString().trimEnd('/'))

            listOf(
                ApiService.TORBOX,
                ApiService.PREMIUMIZE,
                ApiService.ALLDEBRID,
                ApiService.OFFCLOUD,
                ApiService.DEBRID_LINK,
            ).forEach { service ->
                assertTrue("$service should validate", validator.check(service, "secret-key") is KeyCheck.Valid)
            }

            val expectedPaths = listOf(
                "/v1/api/user/me",
                "/api/account/info",
                "/v4/user",
                "/api/account/info",
                "/api/v2/account/infos",
            )
            expectedPaths.forEach { path ->
                val request = server.takeRequest()
                assertEquals(path, request.path)
                assertEquals("GET", request.method)
                assertEquals("Bearer secret-key", request.getHeader("Authorization"))
            }
            assertEquals(5, server.requestCount)
        }
    }

    @Test
    fun rejectsInvalidAccountResponsesForAllProviders() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":false,"detail":"invalid token"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"error","message":"invalid token"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"error","error":{"message":"invalid token"}}"""))
            server.enqueue(MockResponse().setBody("""{"error":"invalid token"}"""))
            server.enqueue(MockResponse().setBody("""{"success":false,"error":"invalid token"}"""))
            server.start()
            val validator = DebridAccountKeyValidator(OkHttpClient(), server.url("/").toString().trimEnd('/'))

            listOf(
                ApiService.TORBOX,
                ApiService.PREMIUMIZE,
                ApiService.ALLDEBRID,
                ApiService.OFFCLOUD,
                ApiService.DEBRID_LINK,
            ).forEach { service ->
                assertTrue("$service must reject invalid credentials", validator.check(service, "bad-key") is KeyCheck.Invalid)
            }
        }
    }
}
