package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.OffcloudLinkResolver
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offcloud API actual (cache/info + cache/download).
 * Reutiliza caché si existe; si no, encola en /cloud, espera a que termine y obtiene los archivos.
 */
@Singleton
class OffcloudLinkResolverImpl private constructor(
    private val apiKeyProvider: () -> String,
    private val client: OkHttpClient,
    private val baseUrl: String,
) : OffcloudLinkResolver {

    @Inject
    constructor(store: TokenStore, http: SubtitleHttp) : this(
        apiKeyProvider = {
            store.getSecret(TokenStore.keyNameFor(ApiService.OFFCLOUD))
                ?.takeIf { it.isNotBlank() }
                ?: throw IOException("Configura la clave de Offcloud en Ajustes")
        },
        client = http.client,
        baseUrl = "https://offcloud.com/api",
    )

    internal constructor(apiKey: String, client: OkHttpClient, baseUrl: String) : this(
        apiKeyProvider = { apiKey },
        client = client,
        baseUrl = baseUrl.trimEnd('/'),
    )

    override suspend fun cachedHashes(infoHashes: List<String>): Set<String> = withContext(Dispatchers.IO) {
        val hashes = infoHashes.map { it.lowercase() }.filter { HASH.matches(it) }.distinct()
        if (hashes.isEmpty()) return@withContext emptySet()
        val key = apiKey()
        val urls = JSONArray().apply { hashes.forEach { put("magnet:?xt=urn:btih:$it") } }
        val response = post("/cache/info", key, JSONObject().put("urls", urls).put("includeFiles", false))
        OffcloudApiResponseParser.cachedHashes(hashes, response)
    }

    override suspend fun resolve(source: StreamSource): String = withContext(Dispatchers.IO) {
        val hash = source.infoHash.lowercase().takeIf { HASH.matches(it) }
            ?: throw IOException("La fuente no contiene un hash válido")
        val key = apiKey()
        val cached = cachedHashes(listOf(hash)).contains(hash)
        val magnet = source.magnet.takeIf { it.startsWith("magnet:", true) }
            ?: "magnet:?xt=urn:btih:$hash"
        val response = if (cached) {
            post("/cache/download", key, JSONObject().put("url", magnet))
        } else {
            cloudDownload(key, magnet)
        }
        chooseResponse(response, source)
    }

    override suspend fun resolveHoster(url: String, source: StreamSource): String = withContext(Dispatchers.IO) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "Enlace hoster no válido" }
        chooseResponse(cloudDownload(apiKey(), url), source)
    }

    private fun chooseResponse(response: Any, source: StreamSource): String {
        val files = OffcloudApiResponseParser.responseArray(response)
        val candidates = buildList {
            for (i in 0 until files.length()) {
                val file = files.optJSONObject(i) ?: continue
                val name = file.optString("filename").ifBlank {
                    file.optString("fileName").ifBlank {
                        file.optString("serverFileName").ifBlank { file.optString("name") }
                    }
                }
                val folder = file.opt("folder")
                val folderPath = when (folder) {
                    is JSONArray -> (0 until folder.length()).mapNotNull { folder.optString(it).takeIf(String::isNotBlank) }.joinToString("/")
                    is String -> folder
                    else -> ""
                }
                val path = file.optString("path").ifBlank {
                    listOf(folderPath, name).filter { it.isNotBlank() }.joinToString("/")
                }
                val url = file.optString("url").ifBlank {
                    file.optString("link").ifBlank {
                        file.optString("downloadUrl").ifBlank { file.optString("download_url") }
                    }
                }
                if (url.startsWith("http", true) &&
                    (VIDEO_EXTENSIONS.any { path.endsWith(it, true) } || path.isBlank())
                ) {
                    add(DirectFile(path, url, file.optLong("size", 0L), i))
                }
            }
        }
        if (candidates.isEmpty()) throw IOException("Offcloud no devolvió enlaces directos para la fuente")
        return choose(candidates, source).url
    }

    private suspend fun cloudDownload(key: String, magnetOrUrl: String): Any {
        val created = post("/cloud", key, JSONObject().put("url", magnetOrUrl)) as? JSONObject
            ?: throw IOException("Offcloud no devolvió la transferencia")
        val requestId = created.optString("requestId").takeIf { it.isNotBlank() }
            ?: throw IOException(offcloudErrorMessage(created, "Offcloud no devolvió el identificador de descarga"))

        repeat(120) { attempt ->
            if (attempt > 0) kotlinx.coroutines.delay(5_000L)
            val status = post("/cloud/status", key, JSONObject().put("requestId", requestId)) as? JSONObject
                ?: throw IOException("Offcloud no devolvió el estado de la descarga")
            when (status.optString("status").lowercase()) {
                "error", "failed" -> throw IOException(offcloudErrorMessage(status, "Offcloud no pudo descargar la fuente"))
                "downloaded", "finished", "complete" -> {
                    val explored = runCatching { getJson("/cloud/explore/$requestId?format=detailed", key) }.getOrNull()
                    if (explored != null && OffcloudApiResponseParser.responseArray(explored).length() > 0) {
                        return explored
                    }
                    val directUrl = created.optString("url").takeIf { it.startsWith("http", true) }
                        ?: throw IOException("Offcloud terminó la descarga pero no devolvió archivos ni enlace directo")
                    return JSONObject().put(
                        "files",
                        JSONArray().put(
                            JSONObject().put("filename", created.optString("fileName"))
                                .put("url", directUrl),
                        ),
                    )
                }
            }
            status.optString("error").takeIf { it.isNotBlank() }?.let { throw IOException(it) }
        }
        throw IOException("Offcloud sigue descargando. Se agotó el tiempo de espera; vuelve a intentarlo más tarde.")
    }

    private fun getJson(path: String, key: String): Any {
        val url = "$baseUrl$path".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "D+ Android TV").get().build()
        return executeAny(request)
    }

    private fun executeAny(request: Request): Any = client.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        val data = runCatching { JSONTokener(raw).nextValue() }
            .getOrElse { throw IOException("Offcloud devolvió una respuesta no válida") }
        val json = data as? JSONObject
        val error = json?.optString("error").orEmpty()
        if (!response.isSuccessful || error.isNotBlank() || json?.has("not_available") == true) {
            throw IOException(json?.let { offcloudErrorMessage(it, "Offcloud respondió con error HTTP ${response.code}") }
                ?: "Offcloud respondió con error HTTP ${response.code}")
        }
        data
    }

    private fun choose(files: List<DirectFile>, source: StreamSource): DirectFile {
        source.fileName?.let { wanted ->
            files.firstOrNull { it.path.substringAfterLast('/').equals(wanted.substringAfterLast('/'), true) }
                ?.let { return it }
        }
        if (source.season != null && source.episode != null) {
            val s = source.season
            val e = source.episode
            val rx = Regex("(?i)s0*$s\\W?e0*$e(?!\\d)|(?<!\\d)$s[x.]0*$e(?!\\d)")
            files.firstOrNull { rx.containsMatchIn(it.path) }?.let { return it }
        }
        source.fileIdx?.let { index -> files.firstOrNull { it.index == index }?.let { return it } }
        return files.maxByOrNull { it.size } ?: throw IOException("Offcloud no encontró un archivo reproducible")
    }

    private fun post(path: String, key: String, payload: JSONObject): Any {
        val body = payload.toString().toRequestBody(JSON)
        val url = "$baseUrl$path".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "D+ Android TV")
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val data = runCatching { JSONTokener(raw).nextValue() }
                .getOrElse { throw IOException("Offcloud devolvió una respuesta no válida") }
            val json = data as? JSONObject
            val error = json?.optString("error").orEmpty()
            if (!response.isSuccessful || error.isNotBlank() || json?.has("not_available") == true) {
                throw IOException(json?.let { offcloudErrorMessage(it, "Offcloud respondió con error HTTP ${response.code}") }
                    ?: "Offcloud respondió con error HTTP ${response.code}")
            }
            return data
        }
    }

    private fun offcloudErrorMessage(json: JSONObject, fallback: String): String {
        val unavailable = json.optString("not_available").lowercase()
        val message = when (unavailable) {
            "premium" -> "Offcloud requiere que tu cuenta tenga el complemento Premium para esta descarga."
            "links" -> "Offcloud ha alcanzado el límite de enlaces de tu cuenta."
            "proxy" -> "Offcloud requiere un complemento de proxy para esta descarga."
            "cloud" -> "Tu cuenta de Offcloud no tiene habilitada la descarga Cloud necesaria."
            "video" -> "Offcloud requiere un complemento de compatibilidad de vídeo para este enlace."
            else -> json.optString("error").takeIf { it.isNotBlank() } ?: fallback
        }
        return message
    }

    private fun apiKey(): String = apiKeyProvider()

    private data class DirectFile(val path: String, val url: String, val size: Long, val index: Int)

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val HASH = Regex("^[a-f0-9]{40}$")
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
    }
}
