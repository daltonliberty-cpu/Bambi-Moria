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
 * Connects only to the loopback engine; it never starts the external Ace Stream app.
 */
class AceStreamEngineHttpApi(
    private val engineBaseUrl: HttpUrl = localEngineUrl(6878),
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
        data class PremiumRequired(val option: String, val message: String) : StartResult
    }

    sealed interface SessionEvent {
        data object Running : SessionEvent
        data class PremiumRequired(val option: String, val message: String) : SessionEvent
        data class Stopped(val reason: String) : SessionEvent
        data class Failed(val reason: String) : SessionEvent
    }

    fun startHls(contentUri: String): StartResult {
        val contentId = extractContentId(contentUri)
            ?: return StartResult.Rejected("El enlace Ace Stream no contiene un identificador válido.")
        val url = engineBaseUrl.newBuilder()
            .addPathSegments("ace/manifest.m3u8")
            .addQueryParameter("content_id", contentId)
            .addQueryParameter("format", "json")
            .addQueryParameter("use_api_events", "1")
            .addQueryParameter("use_stop_notifications", "1")
            .build()

        val response = client.newCall(Request.Builder().url(url).get().build()).execute()
        response.use {
            val body = it.body?.string().orEmpty()
            if (!it.isSuccessful) return StartResult.Rejected("Ace Stream HTTP ${it.code}: ${body.take(300)}")
            val json = runCatching { JSONObject(body) }.getOrElse {
                return StartResult.Rejected("Respuesta del motor no válida.")
            }
            val error = json.optString("error").takeIf { value -> value.isNotBlank() && value != "null" }
            val data = json.optJSONObject("response")
            if (error != null) {
                val extra = json.optJSONObject("extra_data")
                val option = extra?.optString("option").orEmpty()
                if (extra?.optString("reason") == "missing_option" || option.isNotBlank() || isPaidOptionError(error)) {
                    return StartResult.PremiumRequired(option.ifBlank { "unknown" }, error)
                }
                return StartResult.Rejected(error)
            }
            if (data == null) return StartResult.Rejected("El motor no devolvió una sesión de reproducción.")
            val playback = data.optString("playback_url").takeIf(String::isNotBlank)
                ?: return StartResult.Rejected("El motor no devolvió la dirección HLS.")
            if (!isEngineHttpUrl(playback)) {
                return StartResult.Rejected("El motor devolvió una dirección de reproducción no local; bloqueada por seguridad.")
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

    /** Reads one engine event and reports a paid-option requirement explicitly. */
    fun readSessionEvent(session: PlaybackSession): SessionEvent {
        val event = session.eventUrl?.toHttpUrlOrNull()
            ?: return SessionEvent.Failed("La sesión no ofrece una dirección de eventos válida.")
        if (!isEngineUrl(event)) return SessionEvent.Failed("La dirección de eventos no pertenece al motor local iniciado por D+.")
        return runCatching {
            client.newCall(Request.Builder().url(event).get().build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) return SessionEvent.Failed("Ace Stream HTTP ${response.code}")
                val json = JSONObject(body)
                val apiError = json.optString("error").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                val rawData = json.opt("response")
                if (rawData == null || rawData == JSONObject.NULL) {
                    return if (apiError.contains("download stopped", ignoreCase = true)) {
                        SessionEvent.Stopped("Ace Stream ha detenido la emisión.")
                    } else if (apiError.isNotBlank()) {
                        SessionEvent.Failed(apiError)
                    } else {
                        SessionEvent.Running
                    }
                }
                val data = when (rawData) {
                    is JSONObject -> rawData
                    is String -> runCatching { JSONObject(rawData) }.getOrNull()
                    else -> null
                } ?: return SessionEvent.Running
                val name = data.optString("name")
                val params = data.optJSONObject("params")
                val reason = params?.optString("reason").orEmpty()
                val option = params?.optString("option").orEmpty()
                if (reason == "missing_option" || option.isNotBlank()) {
                    stop(session)
                    SessionEvent.PremiumRequired(option.ifBlank { "unknown" },
                        "Ace Stream requiere una opción de pago (${option.ifBlank { "sin especificar" }}). La reproducción se ha detenido.")
                } else if (name == "download_stopped") {
                    SessionEvent.Stopped(reason.ifBlank { "La emisión se ha detenido." })
                } else if (name == "segmenter_failed") {
                    SessionEvent.Failed("Ace Stream no ha podido preparar la emisión HLS.")
                } else {
                    SessionEvent.Running
                }
            }
        }.getOrElse { SessionEvent.Failed(it.message ?: "No se pudo consultar el evento del motor.") }
    }

    fun stop(session: PlaybackSession): Boolean {
        val command = session.commandUrl?.toHttpUrlOrNull() ?: return false
        if (!isEngineUrl(command)) return false
        val url = command.newBuilder().addQueryParameter("method", "stop").build()
        return runCatching {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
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

    private fun isPaidOptionError(message: String): Boolean {
        val normalized = message.lowercase()
        return normalized.contains("premium") ||
            normalized.contains("standard plan") ||
            normalized.contains("proxy server") ||
            normalized.contains("paid option") ||
            normalized.contains("activate standard")
    }

    private fun isEngineHttpUrl(value: String): Boolean {
        val parsed = value.toHttpUrlOrNull() ?: return false
        return isEngineUrl(parsed)
    }

    private fun isEngineUrl(url: HttpUrl): Boolean =
        url.scheme == "http" &&
            isLoopbackHost(url.host) &&
            url.host == engineBaseUrl.host &&
            url.port == engineBaseUrl.port

    private fun isLoopbackHost(host: String): Boolean =
        host == "127.0.0.1" || host == "localhost" || host == "::1"

    companion object {
        /**
         * Creates an API client for the HTTP port reported by the embedded Ace Stream service.
         * The official Android service can expose a runtime-selected port; callers must not
         * assume that the default 6878 port is always the active engine.
         */
        fun forPort(httpApiPort: Int, client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(50, TimeUnit.SECONDS)
            .build()): AceStreamEngineHttpApi {
            require(httpApiPort in 1..65535) { "Puerto HTTP de Ace Stream no válido." }
            return AceStreamEngineHttpApi(localEngineUrl(httpApiPort), client)
        }

        private fun localEngineUrl(port: Int): HttpUrl =
            HttpUrl.Builder().scheme("http").host("127.0.0.1").port(port).build()
    }
}
