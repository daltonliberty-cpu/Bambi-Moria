package com.dalton.tv.acestream.study

import android.net.Uri
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Study implementation of the official Ace Stream Engine HTTP API.
 *
 * It talks only to a loopback engine endpoint. Starting the embedded engine service
 * is a separate lifecycle step and is intentionally not replaced with an external-app
 * intent. Paid-option errors are returned to the caller unchanged.
 */
class AceStreamEngineHttpApi(
    private val engineBaseUrl: HttpUrl = HttpUrl.Builder()
        .scheme("http")
        .host("127.0.0.1")
        .port(6878)
        .build(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(50, TimeUnit.SECONDS)
        .build(),
) {
    data class PlaybackSession(
        val playbackUrl: String,
        val commandUrl: String?,
        val eventUrl: String?,
        val statUrl: String?,
    )

    sealed interface StartResult {
        data class Started(val session: PlaybackSession) : StartResult
        data class Rejected(val reason: String) : StartResult
    }

    /**
     * Requests an HLS session from the local engine using the documented HTTP API.
     * Accepts acestream://<content-id> and acestream:?content_id=<content-id>.
     */
    fun startHls(contentUri: String): StartResult {
        val contentId = extractContentId(contentUri)
            ?: return StartResult.Rejected("El enlace Ace Stream no contiene un identificador válido.")

        val url = engineBaseUrl.newBuilder()
            .addPathSegments("ace/manifest.m3u8")
            .addQueryParameter("id", contentId)
            .addQueryParameter("format", "json")
            .addQueryParameter("use_api_events", "1")
            .addQueryParameter("use_stop_notifications", "1")
            .build()

        val request = Request.Builder().url(url).get().build()
        val response = client.newCall(request).execute()
        response.use {
            val body = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                return StartResult.Rejected("Ace Stream HTTP ${it.code}: ${body.take(300)}")
            }
            val json = runCatching { JSONObject(body) }.getOrElse {
                return StartResult.Rejected("Respuesta del motor no válida.")
            }
            val error = json.optString("error").takeIf { value -> value.isNotBlank() && value != "null" }
            val data = json.optJSONObject("response")
            if (error != null) return StartResult.Rejected(error)
            if (data == null) return StartResult.Rejected("El motor no devolvió una sesión de reproducción.")

            val playback = data.optString("playback_url").takeIf(String::isNotBlank)
                ?: return StartResult.Rejected("El motor no devolvió la dirección HLS.")
            if (!isLoopbackHttpUrl(playback)) {
                return StartResult.Rejected("El motor devolvió una dirección de reproducción no local; se ha bloqueado por seguridad.")
            }
            return StartResult.Started(
                PlaybackSession(
                    playbackUrl = playback,
                    commandUrl = data.optString("command_url").takeIf(String::isNotBlank),
                    eventUrl = data.optString("event_url").takeIf(String::isNotBlank),
                    statUrl = data.optString("stat_url").takeIf(String::isNotBlank),
                )
            )
        }
    }

    /** Stops only the session created by this client. */
    fun stop(session: PlaybackSession): Boolean {
        val command = session.commandUrl ?: return false
        val parsed = command.toHttpUrlOrNull() ?: return false
        if (!isLoopbackHost(parsed.host)) return false
        val url = parsed.newBuilder().addQueryParameter("method", "stop").build()
        val request = Request.Builder().url(url).get().build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                response.isSuccessful && response.body?.string()?.let { body ->
                    runCatching { JSONObject(body).optString("response") == "ok" }.getOrDefault(false)
                } == true
            }
        }.getOrDefault(false)
    }

    private fun extractContentId(value: String): String? {
        val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("acestream", ignoreCase = true)) return null
        val candidate = uri.getQueryParameter("content_id")
            ?: uri.getQueryParameter("id")
            ?: uri.host
            ?: uri.lastPathSegment
        return candidate?.takeIf { it.matches(Regex("(?i)[a-f0-9]{32,64}")) }
    }

    private fun isLoopbackHttpUrl(value: String): Boolean {
        val parsed = value.toHttpUrlOrNull() ?: return false
        return parsed.isHttp && isLoopbackHost(parsed.host)
    }

    private fun isLoopbackHost(host: String): Boolean =
        host == "127.0.0.1" || host == "localhost" || host == "::1"
}
