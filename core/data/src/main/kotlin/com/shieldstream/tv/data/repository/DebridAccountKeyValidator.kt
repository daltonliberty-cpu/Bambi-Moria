package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.KeyCheck
import com.shieldstream.tv.model.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Valida las cuentas Debrid contra sus endpoints de usuario, sin iniciar tareas ni transferencias. */
@Singleton
class DebridAccountKeyValidator private constructor(
    private val client: OkHttpClient,
    private val endpoints: Map<ApiService, String>,
) {
    @Inject
    constructor(http: SubtitleHttp) : this(
        http.client,
        mapOf(
            ApiService.TORBOX to "https://api.torbox.app/v1/api/user/me",
            ApiService.PREMIUMIZE to "https://www.premiumize.me/api/account/info",
            ApiService.ALLDEBRID to "https://api.alldebrid.com/v4/user",
            ApiService.OFFCLOUD to "https://offcloud.com/api/account/info",
            ApiService.DEBRID_LINK to "https://debrid-link.com/api/v2/account/infos",
        ),
    )

    internal constructor(client: OkHttpClient, baseUrl: String) : this(
        client,
        mapOf(
            ApiService.TORBOX to "$baseUrl/v1/api/user/me",
            ApiService.PREMIUMIZE to "$baseUrl/api/account/info",
            ApiService.ALLDEBRID to "$baseUrl/v4/user",
            ApiService.OFFCLOUD to "$baseUrl/api/account/info",
            ApiService.DEBRID_LINK to "$baseUrl/api/v2/account/infos",
        ),
    )

    suspend fun check(service: ApiService, key: String): KeyCheck = withContext(Dispatchers.IO) {
        val url = endpoints[service]
            ?: return@withContext KeyCheck.Invalid(tr("Servicio no compatible", "Unsupported service"))
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $key")
                .header("User-Agent", "D+ Android TV")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use KeyCheck.Invalid(
                        tr("${service.title} rechazó la clave (HTTP ${response.code})", "${service.title} rejected the key (HTTP ${response.code})"),
                    )
                }
                val json = runCatching { JSONObject(raw) }.getOrNull()
                    ?: return@use KeyCheck.Invalid(tr("${service.title} devolvió una respuesta no válida", "${service.title} returned an invalid response"))
                when (service) {
                    ApiService.TORBOX -> {
                        if (!json.optBoolean("success", false)) {
                            KeyCheck.Invalid(json.optString("detail").ifBlank { json.optString("error") }
                                .ifBlank { tr("TorBox no ha validado la clave", "TorBox did not validate the key") })
                        } else KeyCheck.Valid(tr("Conectado a TorBox", "Connected to TorBox"))
                    }
                    ApiService.PREMIUMIZE -> {
                        if (json.optString("status") != "success") {
                            KeyCheck.Invalid(json.optString("message").ifBlank { tr("Premiumize no ha validado la clave", "Premiumize did not validate the key") })
                        } else {
                            val id = json.optString("customer_id")
                            KeyCheck.Valid(id.takeIf { it.isNotBlank() }
                                ?.let { tr("Conectado · cuenta $it", "Connected · account $it") }
                                ?: tr("Conectado a Premiumize", "Connected to Premiumize"))
                        }
                    }
                    ApiService.ALLDEBRID -> {
                        val user = json.optJSONObject("data")?.optJSONObject("user")
                        if (json.optString("status") != "success" || user == null) {
                            KeyCheck.Invalid(json.optJSONObject("error")?.optString("message").orEmpty()
                                .ifBlank { tr("AllDebrid no ha validado la clave", "AllDebrid did not validate the key") })
                        } else {
                            val username = user.optString("username")
                            KeyCheck.Valid(username.takeIf { it.isNotBlank() }
                                ?.let { tr("Conectado · $it", "Connected · $it") }
                                ?: tr("Conectado a AllDebrid", "Connected to AllDebrid"))
                        }
                    }
                    ApiService.DEBRID_LINK -> {
                        if (!json.optBoolean("success", false) || json.optJSONObject("value") == null) {
                            KeyCheck.Invalid(json.optString("error").ifBlank { tr("Debrid-Link no ha validado la clave", "Debrid-Link did not validate the key") })
                        } else KeyCheck.Valid(tr("Conectado a Debrid-Link", "Connected to Debrid-Link"))
                    }
                    ApiService.OFFCLOUD -> {
                        val error = json.optString("error")
                        if (error.isNotBlank()) KeyCheck.Invalid(error)
                        else KeyCheck.Valid(json.optString("email").takeIf { it.isNotBlank() }
                            ?.let { tr("Conectado · $it", "Connected · $it") }
                            ?: tr("Conectado", "Connected"))
                    }
                    else -> KeyCheck.Invalid(tr("Servicio no compatible", "Unsupported service"))
                }
            }
        }.getOrElse { error ->
            KeyCheck.Invalid(
                when (error) {
                    is IOException -> tr("No se pudo conectar. Revisa la conexión.", "Couldn't connect. Check the connection.")
                    else -> error.message ?: tr("No se pudo comprobar", "Couldn't verify")
                },
            )
        }
    }
}
