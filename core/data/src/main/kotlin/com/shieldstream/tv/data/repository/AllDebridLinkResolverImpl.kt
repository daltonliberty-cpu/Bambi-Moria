package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.AllDebridLinkResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Cliente mínimo de la API oficial: nunca registra ni expone la clave. */
@Singleton
class AllDebridLinkResolverImpl private constructor(
    private val apiKeyProvider: () -> String?,
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val pollDelayMs: Long,
) : AllDebridLinkResolver {

    @Inject
    constructor(store: TokenStore, http: SubtitleHttp) : this(
        { store.getSecret(TokenStore.keyNameFor(com.shieldstream.tv.domain.ApiService.ALLDEBRID)) },
        http.client,
        "https://api.alldebrid.com",
        5_000L,
    )

    internal constructor(
        apiKeyProvider: () -> String?,
        client: OkHttpClient,
        baseUrl: String,
        pollDelayMs: Long,
        testMode: Boolean,
    ) : this(apiKeyProvider, client, baseUrl, pollDelayMs)

    override suspend fun resolve(url: String): String = withContext(Dispatchers.IO) {
        require(url.startsWith("https://") || url.startsWith("http://")) { "Enlace de alojamiento no válido" }
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Configura la clave de AllDebrid en Ajustes")
        val unlocked = post("/v4/link/unlock", key, mapOf("link" to url))
        unlocked.optJSONObject("data")?.optString("link")?.takeIf { it.startsWith("http") }?.let { return@withContext it }
        val delayedId = unlocked.optJSONObject("data")?.optLong("delayed", 0L) ?: 0L
        if (delayedId <= 0L) throw apiError(unlocked)

        // Algunos alojamientos generan el enlace de forma asíncrona. Consultar cada 5 s, máximo 90 s.
        repeat(18) {
            delay(pollDelayMs)
            val status = post("/v4/link/delayed", key, mapOf("id" to delayedId.toString()))
            val data = status.optJSONObject("data") ?: throw apiError(status)
            when (data.optInt("status", 0)) {
                2 -> data.optString("link").takeIf { it.startsWith("http") }?.let { return@withContext it }
                    ?: throw IOException("AllDebrid no devolvió el enlace final")
                3 -> throw IOException("AllDebrid no pudo generar el enlace de descarga")
            }
        }
        throw IOException("AllDebrid tardó demasiado en preparar el enlace")
    }

    private fun post(path: String, key: String, fields: Map<String, String>): JSONObject {
        val body = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}$path")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "Bambi Android TV")
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { throw IOException("Respuesta no válida de AllDebrid") }
            if (!response.isSuccessful || json.optString("status") != "success") throw apiError(json, response.code)
            return json
        }
    }

    private fun apiError(json: JSONObject, httpCode: Int? = null): IOException {
        val error = json.optJSONObject("error")
        val code = error?.optString("code").orEmpty()
        val message = error?.optString("message")?.takeIf { it.isNotBlank() }
        return IOException(message ?: code.takeIf { it.isNotBlank() } ?: "AllDebrid respondió con error${httpCode?.let { " HTTP $it" }.orEmpty()}")
    }
}
