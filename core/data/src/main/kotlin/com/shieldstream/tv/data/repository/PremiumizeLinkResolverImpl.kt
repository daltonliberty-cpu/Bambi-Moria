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
 * Resolución nativa Premiumize en modo estrictamente cache-only:
 * 1) /api/cache/check confirma que el magnet ya está disponible.
 * 2) /api/transfer/directdl genera enlaces directos sin guardar una transferencia en la nube.
 *
 * Nunca llama a /api/transfer/create, por lo que no inicia descargas ni ocupa la cola del usuario.
 */
@Singleton
class PremiumizeLinkResolverImpl private constructor(
    private val apiKeyProvider: () -> String,
    private val client: OkHttpClient,
    private val baseUrl: String,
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
    )

    internal constructor(apiKey: String, client: OkHttpClient, baseUrl: String) : this(
        apiKeyProvider = { apiKey },
        client = client,
        baseUrl = baseUrl.trimEnd('/'),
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
        val key = apiKey()
        val magnet = source.magnet.takeIf { it.startsWith("magnet:", true) }
            ?: throw IOException("La fuente no contiene un magnet válido")

        // Primero intenta obtener el enlace de caché sin crear una transferencia.
        runCatching { directDownload(key, magnet, source) }.getOrNull()?.let { return@withContext it }

        // No estaba cacheado: Premiumize acepta crear una transferencia en su nube.
        val created = post("/api/transfer/create", key, listOf("src" to magnet))
        val transferId = created.optString("id").takeIf { it.isNotBlank() }
            ?: throw IOException("Premiumize no devolvió el identificador de la transferencia")

        repeat(60) { attempt ->
            if (attempt > 0) kotlinx.coroutines.delay(3_000L)
            val listing = get("/api/transfer/list", key)
            val transfers = listing.optJSONArray("transfers")
                ?: throw IOException("Premiumize no devolvió el estado de las transferencias")
            val transfer = (0 until transfers.length()).mapNotNull { transfers.optJSONObject(it) }
                .firstOrNull { it.optString("id") == transferId }
                ?: throw IOException("Premiumize ya no muestra la transferencia")
            when (transfer.optString("status").lowercase()) {
                "error" -> throw IOException(transfer.optString("message").ifBlank { "Premiumize no pudo descargar el torrent" })
                "finished", "seeding" -> return@repeat
            }
            if (transfer.optString("status").lowercase() in setOf("finished", "seeding")) {
                return@withContext directDownload(key, magnet, source)
            }
        }
        throw IOException("Premiumize sigue descargando. Se agotó el tiempo de espera; vuelve a intentarlo más tarde.")
    }

    private fun directDownload(key: String, magnet: String, source: StreamSource): String {
        val direct = post("/api/transfer/directdl", key, listOf("src" to magnet))
        val files = direct.optJSONArray("content") ?: throw IOException("Premiumize no devolvió archivos")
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
        if (candidates.isEmpty()) throw IOException("Premiumize no encontró archivos de vídeo en el torrent")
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
                throw IOException(json.optString("message").takeIf { it.isNotBlank() }
                    ?: "Premiumize respondió con error HTTP ${response.code}")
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
                throw IOException(
                    json.optString("message").takeIf { it.isNotBlank() }
                        ?: "Premiumize respondió con error HTTP ${response.code}",
                )
            }
            return json
        }
    }

    private data class DirectFile(val path: String, val url: String, val size: Long, val index: Int)

    private companion object {
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
    }
}
