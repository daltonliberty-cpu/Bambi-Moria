package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.PremiumizeLinkResolver
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolución nativa Premiumize: usa directdl si el magnet está disponible; si no,
 * crea una transferencia en la nube y espera a que termine antes de obtener el enlace.
 */
@Singleton
class PremiumizeLinkResolverImpl private constructor(
    private val apiKeyProvider: () -> String,
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val pollDelayMs: Long,
    private val maxPolls: Int,
) : PremiumizeLinkResolver {

    @Inject
    constructor(store: TokenStore, http: SubtitleHttp) : this(
        apiKeyProvider = {
            store.getSecret(TokenStore.keyNameFor(ApiService.PREMIUMIZE))
                ?.takeIf { it.isNotBlank() }
                ?: throw IOException("Configura la clave de Premiumize en Ajustes")
        },
        client = http.client,
        baseUrl = "https://www.premiumize.me",
        pollDelayMs = 5_000L,
        maxPolls = 120,
    )

    internal constructor(apiKey: String, client: OkHttpClient, baseUrl: String) : this(
        apiKeyProvider = { apiKey },
        client = client,
        baseUrl = baseUrl.trimEnd('/'),
        pollDelayMs = 5_000L,
        maxPolls = 120,
    )

    internal constructor(apiKey: String, client: OkHttpClient, baseUrl: String, pollDelayMs: Long, maxPolls: Int) : this(
        apiKeyProvider = { apiKey },
        client = client,
        baseUrl = baseUrl.trimEnd('/'),
        pollDelayMs = pollDelayMs,
        maxPolls = maxPolls,
    )

    override suspend fun cachedHashes(infoHashes: List<String>): Set<String> = withContext(Dispatchers.IO) {
        val hashes = infoHashes.map { it.lowercase() }.filter { it.matches(Regex("^[a-f0-9]{40}$")) }.distinct()
        if (hashes.isEmpty()) return@withContext emptySet()
        val key = runCatching { apiKey() }.getOrNull() ?: return@withContext emptySet()
        val magnets = hashes.map { "magnet:?xt=urn:btih:$it" }
        val cache = post("/api/cache/check", key, magnets.map { "items[]" to it })
        val response = cache.optJSONArray("response") ?: return@withContext emptySet()
        hashes.filterIndexedTo(LinkedHashSet()) { index, _ -> response.optBoolean(index, false) }
    }

    override suspend fun resolve(source: StreamSource): String = withContext(Dispatchers.IO) {
        val magnet = source.magnet.takeIf { it.startsWith("magnet:", true) }
            ?: throw IOException("La fuente no contiene un magnet válido")
        resolveTransfer(apiKey(), magnet, source)
    }

    override suspend fun resolveHoster(url: String, source: StreamSource): String = withContext(Dispatchers.IO) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "Enlace hoster no válido" }
        resolveTransfer(apiKey(), url, source)
    }

    private suspend fun resolveTransfer(key: String, sourceUrl: String, source: StreamSource): String {
        // directdl sirve tanto para magnets cacheados como para enlaces hoster compatibles.
        try {
            return directDownload(key, sourceUrl, source)
        } catch (_: NoDirectDownloadException) {
            // Un resultado vacío de directdl puede pasar a la cola de transferencias.
        } catch (failure: PremiumizeApiException) {
            // No crear una segunda tarea ante credenciales, cuotas o límites de API.
            if (failure.code !in DIRECTDL_QUEUE_FALLBACK_CODES) throw failure
        }

        // Si directdl no puede generar el enlace, Premiumize puede descargar la URL en su nube.
        val created = post("/api/transfer/create", key, listOf("src" to sourceUrl))
        val transferId = created.optString("id").takeIf { it.isNotBlank() }
            ?: throw IOException("Premiumize no devolvió el identificador de la transferencia")

        try {
            repeat(maxPolls) { attempt ->
                if (attempt > 0) kotlinx.coroutines.delay(pollDelayMs)
                val listing = get("/api/transfer/list", key)
                val transfers = listing.optJSONArray("transfers")
                    ?: throw IOException("Premiumize no devolvió el estado de las transferencias")
                val transfer = (0 until transfers.length()).mapNotNull { transfers.optJSONObject(it) }
                    .firstOrNull { it.optString("id") == transferId }
                    ?: throw IOException("Premiumize ya no muestra la transferencia")
                when (transfer.optString("status").lowercase()) {
                    "error" -> throw IOException(transfer.optString("message").ifBlank { "Premiumize no pudo descargar la fuente" })
                    "finished", "seeding" -> return directDownload(key, sourceUrl, source)
                }
            }
            throw IOException("Premiumize sigue descargando. Se agotó el tiempo de espera; vuelve a intentarlo más tarde.")
        } catch (failure: Throwable) {
            // Solo elimina el registro de la transferencia creada por esta resolución.
            // La API oficial documenta POST /api/transfer/delete con su ID.
            runCatching { deleteTransfer(key, transferId) }
            throw failure
        }
    }

    private fun directDownload(key: String, magnet: String, source: StreamSource): String {
        val direct = post("/api/transfer/directdl", key, listOf("src" to magnet))
        val files = direct.optJSONArray("content") ?: throw NoDirectDownloadException("Premiumize no devolvió archivos")
        val candidates = buildList {
            for (i in 0 until files.length()) {
                val file = files.optJSONObject(i) ?: continue
                val path = file.optString("path")
                val url = file.optString("link")
                if (url.isNotBlank() && VIDEO_EXTENSIONS.any { path.endsWith(it, true) }) {
                    add(DirectFile(path, url, file.optLong("size"), i))
                }
            }
        }
        if (candidates.isEmpty()) throw NoDirectDownloadException("Premiumize no encontró archivos de vídeo en la fuente")
        return choose(candidates, source).url
    }

    private fun get(path: String, key: String): JSONObject {
        val request = Request.Builder()
            .url("$baseUrl$path")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "D+ Android TV")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }
                .getOrElse { throw IOException("Premiumize devolvió una respuesta no válida") }
            if (!response.isSuccessful || json.optString("status") != "success") {
                throw premiumizeApiException(json, response.code)
            }
            return json
        }
    }

    private fun choose(files: List<DirectFile>, source: StreamSource): DirectFile {
        source.fileName?.let { wanted ->
            files.firstOrNull { it.path.substringAfterLast('/').equals(wanted.substringAfterLast('/'), true) }
                ?.let { return it }
        }
        if (source.season != null && source.episode != null) {
            val s = source.season
            val e = source.episode
            val exact = Regex("(?i)s0*$s\\W?e0*$e(?!\\d)|(?<!\\d)$s[x.]0*$e(?!\\d)")
            files.firstOrNull { exact.containsMatchIn(it.path) }?.let { return it }
        }
        source.fileIdx?.let { index ->
            files.firstOrNull { it.index == index }?.let { return it }
        }
        return files.maxByOrNull { it.size } ?: throw IOException("No hay archivos reproducibles")
    }

    private fun deleteTransfer(key: String, transferId: String) {
        post("/api/transfer/delete", key, listOf("id" to transferId))
    }

    private fun apiKey(): String = apiKeyProvider()

    private fun post(path: String, key: String, fields: List<Pair<String, String>>): JSONObject {
        val body = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        val request = Request.Builder()
            .url("$baseUrl$path")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "D+ Android TV")
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }
                .getOrElse { throw IOException("Premiumize devolvió una respuesta no válida") }
            if (!response.isSuccessful || json.optString("status") != "success") {
                throw premiumizeApiException(json, response.code)
            }
            return json
        }
    }

    private fun premiumizeApiException(json: JSONObject, httpCode: Int): PremiumizeApiException {
        val code = json.optString("code").ifBlank { "unknown_error" }
        val message = json.optString("message").ifBlank { "Premiumize respondió con error HTTP $httpCode" }
        val userMessage = when (code) {
            "authentication_failed" -> "La clave API de Premiumize no es válida o ha caducado."
            "permission_denied" -> "Premiumize ha denegado el acceso a esta operación."
            "rate_limit_reached" -> "Premiumize ha limitado temporalmente las peticiones. Espera un poco antes de volver a intentarlo."
            "account_limit_reached" -> "Premiumize ha alcanzado el límite de uso o de tareas activas de tu cuenta."
            "service_limit_reached" -> "Has alcanzado el límite de uso de este servicio en Premiumize."
            "service_down" -> "El servicio de origen no está disponible ahora mismo en Premiumize."
            else -> message
        }
        return PremiumizeApiException(code, "$userMessage ($code)")
    }

    private data class DirectFile(val path: String, val url: String, val size: Long, val index: Int)

    private companion object {
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
        val DIRECTDL_QUEUE_FALLBACK_CODES = setOf("not_found", "link_generation_failed", "transient_error")
    }
}

private class NoDirectDownloadException(message: String) : IOException(message)
private class PremiumizeApiException(val code: String, message: String) : IOException(message)
