package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.TorBoxLinkResolver
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Integración TorBox: reutiliza la caché cuando existe y añade el magnet a la cuenta cuando no existe.
 * Espera a que termine la descarga antes de solicitar el enlace CDN oficial.
 */
@Singleton
class TorBoxLinkResolverImpl private constructor(
    private val apiKeyProvider: () -> String,
    private val client: OkHttpClient,
    private val baseUrl: String,
) : TorBoxLinkResolver {

    @Inject
    constructor(store: TokenStore, http: SubtitleHttp) : this(
        apiKeyProvider = {
            store.getSecret(TokenStore.keyNameFor(ApiService.TORBOX))
                ?.takeIf { it.isNotBlank() }
                ?: throw IOException("Configura la clave de TorBox en Ajustes")
        },
        client = http.client,
        baseUrl = "https://api.torbox.app/v1/api",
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
        val url = "$baseUrl/torrents/checkcached".toHttpUrl().newBuilder()
            .addQueryParameter("format", "object")
            .addQueryParameter("list_files", "false")
            .build()
        val body = JSONObject().put("hashes", JSONArray(hashes)).toString()
            .toRequestBody(JSON)
        val json = executeJson(Request.Builder().url(url).header("Authorization", "Bearer $key").post(body).build())
        val data = json.optJSONObject("data") ?: return@withContext emptySet()
        hashes.filterTo(LinkedHashSet()) { hash -> data.has(hash) && !data.isNull(hash) }
    }

    override suspend fun cachedHosterLinks(urls: List<String>): Set<String> = withContext(Dispatchers.IO) {
        val unique = urls.distinct().filter { it.startsWith("http://") || it.startsWith("https://") }
        if (unique.isEmpty()) return@withContext emptySet()
        val hashes = unique.associateWith(::md5)
        val query = "$baseUrl/webdl/checkcached?format=object&list_files=false".toHttpUrl()
        val body = JSONObject().put("hashes", JSONArray(hashes.values.distinct())).toString().toRequestBody(JSON)
        val response = executeJson(
            Request.Builder().url(query).header("Authorization", "Bearer ${apiKey()}")
                .post(body).build(),
        )
        val data = response.optJSONObject("data") ?: return@withContext emptySet()
        unique.filterTo(LinkedHashSet()) { url ->
            val hash = hashes[url] ?: return@filterTo false
            data.has(hash) && !data.isNull(hash)
        }
    }

    override suspend fun resolveHoster(url: String, source: StreamSource): String = withContext(Dispatchers.IO) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "Enlace hoster no válido" }
        val key = apiKey()
        val body = FormBody.Builder()
            .add("link", url)
            .add("add_only_if_cached", "true")
            .add("details", "true")
            .build()
        val create = executeJson(
            Request.Builder().url("$baseUrl/webdl/createwebdownload")
                .header("Authorization", "Bearer $key")
                .post(body).build(),
        )
        val data = create.optJSONObject("data")
            ?: throw IOException("TorBox no devolvió los datos del enlace hoster cacheado")
        val details = data.optJSONObject("details") ?: data
        val webId = details.optLong("id", data.optLong("web_id", -1L))
            .takeIf { it > 0L }
            ?: throw IOException("TorBox no devolvió el identificador WebDL")
        val files = details.optJSONArray("files")
            ?: throw IOException("TorBox no devolvió los archivos del hoster")
        val selected = chooseFile(files, source)
            ?: throw IOException("TorBox no encontró un vídeo cacheado en este hoster")
        val fileId = selected.optLong("id", -1L)
            .takeIf { it >= 0L }
            ?: throw IOException("TorBox no devolvió el identificador del archivo hoster")
        val requestUrl = "$baseUrl/webdl/requestdl".toHttpUrl().newBuilder()
            .addQueryParameter("token", key)
            .addQueryParameter("web_id", webId.toString())
            .addQueryParameter("file_id", fileId.toString())
            .addQueryParameter("redirect", "true")
            .addQueryParameter("append_name", "true")
            .build()
        client.newCall(Request.Builder().url(requestUrl).get().build()).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty()
                throw IOException(errorMessage(detail, "TorBox no pudo generar el enlace hoster (HTTP ${response.code})", response.code, response.header("Retry-After")))
            }
            if (response.request.url.host != requestUrl.host ||
                response.request.url.encodedPath != requestUrl.encodedPath
            ) return@withContext response.request.url.toString()
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            val value = json?.opt("data")
            val direct = when (value) {
                is String -> value
                is JSONObject -> value.optString("url").ifBlank { value.optString("download_url") }
                else -> ""
            }
            direct.takeIf { it.startsWith("http", true) }
                ?: throw IOException("TorBox no devolvió el enlace CDN del hoster")
        }
    }

    private fun md5(value: String): String = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    override suspend fun resolve(source: StreamSource): String = withContext(Dispatchers.IO) {
        val key = apiKey()
        val hash = source.infoHash.lowercase().takeIf { HASH.matches(it) }
            ?: throw IOException("La fuente no contiene un hash válido")
        val magnet = source.magnet.takeIf { it.startsWith("magnet:", true) }
            ?: "magnet:?xt=urn:btih:$hash"

        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("magnet", magnet)
            .addFormDataPart("add_only_if_cached", "false")
            .addFormDataPart("details", "true")
            .build()
        val create = executeJson(
            Request.Builder().url("$baseUrl/torrents/createtorrent")
                .header("Authorization", "Bearer $key")
                .post(body).build(),
        )
        val data = create.optJSONObject("data") ?: throw IOException("TorBox no devolvió los datos del torrent")
        val details = data.optJSONObject("details") ?: data
        val torrentId = details.optLong("id", data.optLong("torrent_id", -1L))
            .takeIf { it > 0L } ?: throw IOException("TorBox no devolvió el identificador del torrent")

        try {
            var completedFiles: JSONArray? = null
            for (attempt in 0 until 120) {
                val statusUrl = "$baseUrl/torrents/myitem".toHttpUrl().newBuilder()
                    .addQueryParameter("id", torrentId.toString())
                    .addQueryParameter("bypass_cache", "true")
                    .build()
                val status = executeJson(Request.Builder().url(statusUrl)
                    .header("Authorization", "Bearer $key").get().build())
                val item = status.optJSONObject("data") ?: throw IOException("TorBox no devolvió el estado del torrent")
                val state = item.optString("download_state").ifBlank { item.optString("status") }.lowercase()
                if (state in setOf("error", "dead", "failed", "stalled", "paused")) {
                    throw IOException("TorBox no pudo descargar el torrent: $state")
                }
                val files = item.optJSONArray("files")
                if (state in setOf("completed", "cached") && files != null && files.length() > 0) {
                    completedFiles = files
                    break
                }
                if (attempt < 119) kotlinx.coroutines.delay(5_000L)
            }
            val files = completedFiles?.takeIf { it.length() > 0 }
                ?: throw IOException("TorBox sigue descargando o no ha devuelto los archivos. Vuelve a intentarlo más tarde.")
            val selected = chooseFile(files, source)
                ?: throw IOException("TorBox no encontró un archivo de vídeo reproducible")
            val fileId = selected.optLong("id", -1L).takeIf { it >= 0L }
                ?: throw IOException("TorBox no devolvió el identificador del archivo")

            val requestUrl = "$baseUrl/torrents/requestdl".toHttpUrl().newBuilder()
                .addQueryParameter("token", key)
                .addQueryParameter("torrent_id", torrentId.toString())
                .addQueryParameter("file_id", fileId.toString())
                .addQueryParameter("redirect", "true")
                .addQueryParameter("append_name", "true")
                .build()
            client.newCall(Request.Builder().url(requestUrl).get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val detail = response.body?.string().orEmpty()
                    throw IOException(errorMessage(detail, "TorBox no pudo generar el enlace de reproducción (HTTP ${response.code})", response.code, response.header("Retry-After")))
                }
                val finalUrl = response.request.url.toString()
                if (response.request.url.host != "api.torbox.app") return@withContext finalUrl
                val raw = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                val dataValue = json?.opt("data")
                val direct = when (dataValue) {
                    is String -> dataValue
                    is JSONObject -> dataValue.optString("url").ifBlank { dataValue.optString("download_url") }
                    else -> ""
                }
                direct.takeIf { it.startsWith("http", true) }
                    ?: throw IOException("TorBox no devolvió el enlace CDN de reproducción")
            }
        } catch (error: Exception) {
            // Si falla la descarga, selección o generación del enlace, limpia solo el torrent creado aquí.
            runCatching { deleteTorrent(key, torrentId) }
            throw error
        }
    }

    private fun deleteTorrent(key: String, torrentId: Long) {
        val body = JSONObject().put("torrent_id", torrentId).put("operation", "delete")
            .toString().toRequestBody(JSON)
        val request = Request.Builder().url("$baseUrl/torrents/controltorrent")
            .header("Authorization", "Bearer $key")
            .post(body).build()
        executeJson(request)
    }

    private fun chooseFile(files: JSONArray, source: StreamSource): JSONObject? {
        fun isVideo(file: JSONObject): Boolean {
            val name = file.optString("name")
            val mime = file.optString("mimetype")
            return VIDEO_EXTENSIONS.any { name.endsWith(it, true) } || mime.startsWith("video/", true)
        }

        // Mantén las posiciones exactas del array API: mapNotNull desplazaría los índices
        // si la respuesta contiene una entrada nula o malformada.
        val candidates = (0 until files.length()).mapNotNull { files.optJSONObject(it) }.filter(::isVideo)
        if (candidates.isEmpty()) return null
        source.fileName?.let { wanted ->
            candidates.firstOrNull { it.optString("name").substringAfterLast('/').equals(wanted.substringAfterLast('/'), true) }
                ?.let { return it }
        }
        if (source.season != null && source.episode != null) {
            val s = source.season
            val e = source.episode
            val rx = Regex("(?i)s0*$s\\W?e0*$e(?!\\d)|(?<!\\d)$s[x.]0*$e(?!\\d)")
            candidates.firstOrNull { rx.containsMatchIn(it.optString("name")) }?.let { return it }
        }
        // Torrentio fileIdx is a zero-based position in the original torrent file list,
        // not TorBox's file id. Resolve against the unfiltered API array and then verify
        // that the selected entry is a video; never guess with id == index or index + 1.
        source.fileIdx?.let { index ->
            files.optJSONObject(index)?.takeIf(::isVideo)?.let { return it }
        }
        return candidates.maxByOrNull { it.optLong("size", 0L) }
    }

    private fun apiKey(): String = apiKeyProvider()

    private fun executeJson(request: Request): JSONObject =
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }
                .getOrElse { throw IOException("TorBox devolvió una respuesta no válida") }
            if (!response.isSuccessful || !json.optBoolean("success", false)) {
                throw IOException(errorMessage(raw, json.optString("detail").ifBlank { "TorBox respondió con error HTTP ${response.code}" }, response.code, response.header("Retry-After")))
            }
            json
        }

    private fun errorMessage(
        raw: String,
        fallback: String,
        httpCode: Int? = null,
        retryAfter: String? = null,
    ): String {
        if (httpCode == 429) {
            val wait = retryAfter?.takeIf { it.isNotBlank() }?.let { " Espera $it segundos antes de volver a intentarlo." }.orEmpty()
            return "TorBox ha alcanzado el límite de peticiones de la API.$wait"
        }
        return runCatching { JSONObject(raw).optString("detail").takeIf { it.isNotBlank() } }.getOrNull() ?: fallback
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val HASH = Regex("^[a-f0-9]{40}$")
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
    }
}
