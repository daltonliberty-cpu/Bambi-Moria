package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.tr
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiKeysRepository
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.KeyCheck
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.network.api.RealDebridApi
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.api.TorrentioApi
import com.shieldstream.tv.network.api.PelisApi
import com.shieldstream.tv.domain.DebridService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApiKeysRepositoryImpl @Inject constructor(
    private val store: TokenStore,
    private val settings: SettingsRepository,
    private val tmdb: TmdbApi,
    private val realDebrid: RealDebridApi,
    private val http: SubtitleHttp,
    private val torrentioApi: TorrentioApi,
    private val pelisApi: PelisApi,
    private val debridKeyValidator: DebridAccountKeyValidator,
) : ApiKeysRepository {

    private val _keys = MutableStateFlow(read())
    override val keys: StateFlow<Map<ApiService, String?>> = _keys.asStateFlow()

    private fun read(): Map<ApiService, String?> = ApiService.entries.associateWith { store.getSecret(it.storeKey) }

    override suspend fun set(service: ApiService, value: String?) {
        val clean = value?.trim()?.takeIf { it.isNotEmpty() }
        // El token de RD pasa por SettingsRepository para que su Flow (lo usa RealDebridRepository) se entere.
        if (service == ApiService.REAL_DEBRID) settings.setToken(clean) else store.setSecret(service.storeKey, clean)
        _keys.value = read()
    }

    override suspend fun check(service: ApiService, value: String): KeyCheck = withContext(Dispatchers.IO) {
        val key = value.trim()
        runCatching {
            when (service) {
                ApiService.REAL_DEBRID -> checkRealDebrid(key)
                ApiService.TMDB -> {
                    // Error habitual: pegar el "token de lectura de la API" (v4, un JWT larguísimo que empieza por
                    // eyJ) en vez de la "clave de la API" (v3, 32 caracteres). Se explica en vez de "clave no válida".
                    if (key.startsWith("eyJ") && key.length > 60) {
                        KeyCheck.Invalid(
                            tr(
                                "Eso es el «token de lectura» (v4). Bambi usa la «Clave de la API» (v3): 32 letras y números, en la misma página de TMDB (Ajustes → API).",
                                "That's the \"read access token\" (v4). Bambi uses the \"API Key\" (v3): 32 letters and numbers, on the same TMDB page (Settings → API).",
                            ),
                        )
                    } else {
                        tmdb.trendingAll(key)
                        KeyCheck.Valid()
                    }
                }
                ApiService.SUBDL -> checkSubDl(key)
                ApiService.TELEGRAM -> checkTelegram(key)
                ApiService.AIOSTREAMS -> checkAioStreams(key)
                ApiService.PELIS -> checkPelis(key)
                ApiService.TORBOX -> debridKeyValidator.check(service, key)
                ApiService.PREMIUMIZE -> debridKeyValidator.check(service, key)
                ApiService.ALLDEBRID -> debridKeyValidator.check(service, key)
                ApiService.DEBRID_LINK -> KeyCheck.Invalid(
                    tr("Debrid-Link no está habilitado como proveedor en D+.", "Debrid-Link is not enabled as a provider in D+"),
                )
                ApiService.OFFCLOUD -> debridKeyValidator.check(service, key)
            }
        }.getOrElse { describe(it) }
    }

    private suspend fun checkRealDebrid(token: String): KeyCheck {
        val user = realDebrid.user("Bearer $token")
        val days = user.premium / 86_400
        val detail = if (user.type == "premium" && user.premium > 0) {
            tr("${user.username} · Premium: quedan $days días", "${user.username} · Premium: $days days left")
        } else {
            tr("${user.username} · sin Premium", "${user.username} · no Premium")
        }
        return KeyCheck.Valid(detail)
    }

    /**
     * Debrids vía Torrentio: se piden las fuentes de una película muy conocida (El club de la lucha) con la clave.
     * Clave mala o cuenta caducada → Torrentio devuelve su fuente de error ("Invalid … ApiKey/Token!").
     */
    /** Comprueba TorBox directamente con su endpoint oficial de datos de usuario. */
    private suspend fun checkTorBox(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://api.torbox.app/v1/api/user/me")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "D+ Android TV")
            .get()
            .build()
        http.client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return KeyCheck.Invalid(
                    tr("TorBox rechazó la clave (HTTP ${response.code})", "TorBox rejected the key (HTTP ${response.code})"),
                )
            }
            val json = runCatching { org.json.JSONObject(raw) }.getOrNull()
                ?: return KeyCheck.Invalid(tr("TorBox devolvió una respuesta no válida", "TorBox returned an invalid response"))
            if (!json.optBoolean("success", false)) {
                return KeyCheck.Invalid(
                    json.optString("detail").takeIf { it.isNotBlank() }
                        ?: json.optString("error").takeIf { it.isNotBlank() }
                        ?: tr("TorBox no ha validado la clave", "TorBox did not validate the key"),
                )
            }
            return KeyCheck.Valid(tr("Conectado a TorBox", "Connected to TorBox"))
        }
    }

    /** Comprueba Premiumize directamente; no depende de que Torrentio devuelva una fuente de prueba cacheada. */
    private suspend fun checkPremiumize(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://www.premiumize.me/api/account/info")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "D+ Android TV")
            .get()
            .build()
        http.client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return KeyCheck.Invalid(
                    tr("Premiumize rechazó la clave (HTTP ${response.code})", "Premiumize rejected the key (HTTP ${response.code})"),
                )
            }
            val json = runCatching { org.json.JSONObject(raw) }.getOrNull()
                ?: return KeyCheck.Invalid(tr("Premiumize devolvió una respuesta no válida", "Premiumize returned an invalid response"))
            if (json.optString("status") != "success") {
                return KeyCheck.Invalid(
                    json.optString("message").takeIf { it.isNotBlank() }
                        ?: tr("Premiumize no ha validado la clave", "Premiumize did not validate the key"),
                )
            }
            return KeyCheck.Valid(
                json.optString("customer_id").takeIf { it.isNotBlank() }
                    ?.let { tr("Conectado · cuenta $it", "Connected · account $it") }
                    ?: tr("Conectado a Premiumize", "Connected to Premiumize"),
            )
        }
    }

    /** Comprueba AllDebrid mediante su endpoint oficial de usuario v4. */
    private suspend fun checkAllDebrid(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://api.alldebrid.com/v4/user")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "D+ Android TV")
            .get()
            .build()
        http.client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return KeyCheck.Invalid(
                    tr("AllDebrid rechazó la clave (HTTP ${response.code})", "AllDebrid rejected the key (HTTP ${response.code})"),
                )
            }
            val json = runCatching { org.json.JSONObject(raw) }.getOrNull()
                ?: return KeyCheck.Invalid(tr("AllDebrid devolvió una respuesta no válida", "AllDebrid returned an invalid response"))
            if (json.optString("status") != "success" || json.optJSONObject("data")?.optJSONObject("user") == null) {
                val error = json.optJSONObject("error")?.optString("message").orEmpty()
                return KeyCheck.Invalid(
                    error.takeIf { it.isNotBlank() }
                        ?: tr("AllDebrid no ha validado la clave", "AllDebrid did not validate the key"),
                )
            }
            val user = json.getJSONObject("data").getJSONObject("user")
            val username = user.optString("username")
            return KeyCheck.Valid(
                username.takeIf { it.isNotBlank() }?.let { tr("Conectado · $it", "Connected · $it") }
                    ?: tr("Conectado a AllDebrid", "Connected to AllDebrid"),
            )
        }
    }

    /** Comprueba Offcloud con su endpoint propio de cuenta (API actual, Bearer token). */
    private suspend fun checkOffcloud(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://offcloud.com/api/account/info")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "D+ Android TV")
            .get()
            .build()
        http.client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return KeyCheck.Invalid(
                    tr("Offcloud rechazó la clave (HTTP ${response.code})", "Offcloud rejected the key (HTTP ${response.code})"),
                )
            }
            val json = runCatching { org.json.JSONObject(raw) }.getOrNull()
                ?: return KeyCheck.Invalid(tr("Offcloud devolvió una respuesta no válida", "Offcloud returned an invalid response"))
            val error = json.optString("error")
            if (error.isNotBlank()) return KeyCheck.Invalid(error)
            return KeyCheck.Valid(
                json.optString("email").takeIf { it.isNotBlank() }?.let { tr("Conectado · $it", "Connected · $it") }
                    ?: tr("Conectado", "Connected"),
            )
        }
    }

    private suspend fun checkViaTorrentio(service: ApiService, key: String): KeyCheck {
        val debrid = DebridService.of(service) ?: return KeyCheck.Invalid(tr("Servicio desconocido", "Unknown service"))
        val streams = torrentioApi.streamsWithConfig(torrentioConfig(debrid, key), "movie", "tt0137523").streams
        streams.firstOrNull { it.isDebridError() }?.let { return KeyCheck.Invalid(debridErrorMessage(it.title, debrid.title)) }
        if (streams.none { it.url?.contains("/resolve/") == true }) {
            return KeyCheck.Invalid(tr("Torrentio no devolvió enlaces de ${debrid.title}. Prueba más tarde.", "Torrentio returned no ${debrid.title} links. Try again later."))
        }
        return KeyCheck.Valid(tr("Conectado (vía Torrentio)", "Connected (via Torrentio)"))
    }

    /** Búsqueda mínima (El club de la lucha): con clave mala SubDL responde 401/403 o status=false. */
    /** Se piden las fuentes de una película conocida: si responde con JSON válido, la URL vale. */
    /** Uno o varios addons (URLs separadas por espacios): se prueba cada uno con Cadena perpetua. */
    private suspend fun checkAioStreams(url: String): KeyCheck {
        val bases = aioStreamBases(url)
        if (bases.isEmpty()) {
            return KeyCheck.Invalid(tr("Pega la URL del manifiesto (termina en /manifest.json). Varios: separados por espacios.", "Paste the manifest URL (ends in /manifest.json). Several: separated by spaces."))
        }
        val counts = bases.map { base -> runCatching { torrentioApi.streamsAt("$base/stream/movie/tt0111161.json").streams.size }.getOrNull() }
        val failed = counts.count { it == null }
        if (failed == bases.size) return KeyCheck.Invalid(tr("Ningún addon responde", "No addon is responding"))
        val total = counts.filterNotNull().sum()
        return KeyCheck.Valid(
            if (bases.size == 1) tr("Conectado · $total fuentes de prueba", "Connected · $total test sources")
            else tr("${bases.size - failed} de ${bases.size} addons · $total fuentes de prueba", "${bases.size - failed} of ${bases.size} addons · $total test sources"),
        )
    }

    private suspend fun checkPelis(manifestUrl: String): KeyCheck {
        val configId = PelisConfig.configId(manifestUrl)
            ?: return KeyCheck.Invalid(tr("Pega la URL personal de PeLis que termina en /manifest.json", "Paste your personal PeLis URL ending in /manifest.json"))
        val count = pelisApi.catalog(configId, "movie", "new-movies", 0).metas.size
        return KeyCheck.Valid(tr("PeLis conectado · $count títulos de prueba", "PeLis connected · $count test titles"))
    }

    private fun checkTelegram(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://daltontv.duckdns.org/catalog?limit=1&offset=0")
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .header("User-Agent", "Dplus-Android")
            .build()
        http.client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) return KeyCheck.Invalid(tr("Token no válido", "Invalid token"))
            if (!response.isSuccessful) return KeyCheck.Invalid(tr("El servidor respondió con error ${response.code}", "Server returned error ${response.code}"))
            val body = response.body?.string().orEmpty()
            val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return KeyCheck.Invalid(tr("Respuesta del catálogo no válida", "Invalid catalogue response"))
            val total = json["total"]?.jsonPrimitive?.contentOrNull ?: "?"
            return KeyCheck.Valid(tr("Conectado · $total elementos", "Connected · $total items"))
        }
    }

    private fun checkSubDl(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://api.subdl.com/api/v2/subtitles/search?imdb_id=tt0137523&type=movie&languages=ES")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "Bambi")
            .build()
        http.client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) return KeyCheck.Invalid(tr("Clave no válida", "Invalid key"))
            if (!response.isSuccessful) return KeyCheck.Invalid(tr("SubDL respondió con error ${response.code}", "SubDL responded with error ${response.code}"))
            val body = response.body?.string().orEmpty()
            val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            val status = json?.get("status")?.jsonPrimitive?.booleanOrNull
            if (status == false) {
                val message = json["error"]?.jsonPrimitive?.contentOrNull ?: json["message"]?.jsonPrimitive?.contentOrNull
                return KeyCheck.Invalid(message ?: tr("Clave no válida", "Invalid key"))
            }
            return KeyCheck.Valid()
        }
    }

    private fun describe(e: Throwable): KeyCheck.Invalid {
        // Retrofit no es dependencia directa de este módulo: el código HTTP se lee del mensaje ("HTTP 401 …").
        val code = Regex("""HTTP (\d{3})""").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        return KeyCheck.Invalid(
            when {
                code == 401 || code == 403 -> tr("Clave no válida", "Invalid key")
                code != null -> tr("El servicio respondió con error $code", "The service responded with error $code")
                e is IOException -> tr("No se pudo conectar. Revisa la conexión.", "Couldn't connect. Check your connection.")
                else -> e.message ?: tr("No se pudo comprobar", "Couldn't verify")
            },
        )
    }

    private val ApiService.storeKey: String get() = TokenStore.keyNameFor(this)
}
