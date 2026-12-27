package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.DebridLinkMagnetResolver
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Seedbox API de Debrid-Link: añade el torrent y espera a que sus archivos estén completos. */
@Singleton
class DebridLinkMagnetResolverImpl private constructor(
    private val apiKeyProvider: () -> String?,
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val pollDelayMs: Long,
    private val maxPolls: Int,
) : DebridLinkMagnetResolver {
    @Inject
    constructor(store: TokenStore, http: SubtitleHttp) : this(
        { store.getSecret(TokenStore.keyNameFor(ApiService.DEBRID_LINK)) },
        http.client, "https://debrid-link.com/api/v2", 5_000L, 120,
    )

    internal constructor(apiKey: String, client: OkHttpClient, baseUrl: String, pollDelayMs: Long, maxPolls: Int) :
        this({ apiKey }, client, baseUrl.trimEnd('/'), pollDelayMs, maxPolls)

    override suspend fun resolve(source: StreamSource): String = withContext(Dispatchers.IO) {
        val key = apiKeyProvider()?.takeIf(String::isNotBlank)
            ?: throw IOException("Configura la clave de Debrid-Link en Ajustes")
        val target = source.magnet.takeIf { it.startsWith("magnet:", true) }
            ?: source.debridLinkUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?: source.infoHash.takeIf { it.matches(Regex("(?i)^[a-f0-9]{40}$")) }?.let { "magnet:?xt=urn:btih:$it" }
            ?: throw IOException("La fuente no contiene un magnet o enlace válido")

        val added = post("/seedbox/add", key, mapOf("url" to target))
        val torrentId = added.optJSONObject("value")?.optString("id")?.takeIf(String::isNotBlank)
            ?: throw IOException(added.optString("error").ifBlank { "Debrid-Link no devolvió el identificador de la descarga" })

        try {
            repeat(maxPolls) { attempt ->
                if (attempt > 0) delay(pollDelayMs)
                val listing = get("/seedbox/list", key)
                val torrents = listing.optJSONArray("value") ?: throw IOException("Debrid-Link no devolvió la lista de descargas")
                val torrent = (0 until torrents.length()).mapNotNull(torrents::optJSONObject)
                    .firstOrNull { it.optString("id") == torrentId }
                    ?: throw IOException("Debrid-Link ya no muestra la descarga $torrentId")
                val status = torrent.optString("status").lowercase()
                if (status in setOf("error", "dead", "failed", "magnet_error")) {
                    throw IOException("Debrid-Link no pudo descargar el torrent: $status")
                }
                if (status == "complete" || torrent.optDouble("downloadPercent", 0.0) >= 100.0) {
                    val files = torrent.optJSONArray("files") ?: JSONArray()
                    val candidates = (0 until files.length()).mapNotNull { index ->
                        val file = files.optJSONObject(index) ?: return@mapNotNull null
                        val path = file.optString("path").ifBlank { file.optString("filename").ifBlank { file.optString("name") } }
                        val url = file.optString("downloadUrl").ifBlank { file.optString("download_url").ifBlank { file.optString("url") } }
                        if (url.startsWith("http", true)) DownloadFile(path, url, file.optLong("size", 0L), index) else null
                    }.filter { it.path.isBlank() || VIDEO_EXTENSIONS.any { ext -> it.path.endsWith(ext, true) } }
                    if (candidates.isEmpty()) throw IOException("Debrid-Link terminó la descarga pero no devolvió enlaces de vídeo")
                    return@withContext choose(candidates, source).url
                }
            }
            throw IOException("Debrid-Link sigue descargando. Se agotó el tiempo de espera; vuelve a intentarlo más tarde.")
        } catch (failure: Throwable) {
            // Limpia el torrent que esta resolución acaba de crear, solo cuando falla.
            runCatching { deleteTorrent(key, torrentId) }
            throw failure
        }
    }

    override suspend fun resolveHoster(url: String, source: StreamSource): String = withContext(Dispatchers.IO) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "Enlace hoster no válido" }
        val key = apiKeyProvider()?.takeIf(String::isNotBlank)
            ?: throw IOException("Configura la clave de Debrid-Link en Ajustes")
        val body = JSONObject().put("url", url).toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(baseUrl.trimEnd('/') + "/downloader/add")
            .header("Authorization", "Bearer " + key)
            .header("User-Agent", "D+ Android TV")
            .post(body).build()
        val response = execute(request)
        val value = response.opt("value")
        val files = when (value) {
            is JSONObject -> listOfNotNull(value.toDownloadFile(0))
            is JSONArray -> (0 until value.length()).mapNotNull { value.optJSONObject(it)?.toDownloadFile(it) }
            else -> emptyList()
        }.filter { it.url.startsWith("http", true) }
        if (files.isEmpty()) throw IOException("Debrid-Link no devolvió un enlace directo para el hoster")
        choose(files, source).url
    }

    private fun JSONObject.toDownloadFile(index: Int): DownloadFile? {
        val url = optString("downloadUrl").ifBlank { optString("url") }
        if (!url.startsWith("http", true)) return null
        val name = optString("name").ifBlank { optString("filename") }
        return DownloadFile(name, url, optLong("size", 0L), index)
    }

    private fun choose(files: List<DownloadFile>, source: StreamSource): DownloadFile {
        source.fileName?.let { wanted -> files.firstOrNull { it.path.substringAfterLast('/').equals(wanted.substringAfterLast('/'), true) }?.let { return it } }
        if (source.season != null && source.episode != null) {
            val rx = Regex("(?i)s0*" + source.season + "\\W?e0*" + source.episode + "(?!\\d)|(?<!\\d)" + source.season + "[x.]0*" + source.episode + "(?!\\d)")
            files.firstOrNull { rx.containsMatchIn(it.path) }?.let { return it }
        }
        source.fileIdx?.let { idx -> files.firstOrNull { it.index == idx }?.let { return it } }
        return files.maxByOrNull { it.size } ?: throw IOException("Debrid-Link no encontró un archivo reproducible")
    }

    private fun post(path: String, key: String, fields: Map<String, String>): JSONObject {
        val body = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        val request = Request.Builder().url(baseUrl.trimEnd('/') + path)
            .header("Authorization", "Bearer " + key).header("User-Agent", "D+ Android TV").post(body).build()
        return execute(request)
    }

    private fun deleteTorrent(key: String, torrentId: String) {
        val request = Request.Builder().url(baseUrl.trimEnd('/') + "/seedbox/$torrentId/remove")
            .header("Authorization", "Bearer " + key)
            .header("User-Agent", "D+ Android TV")
            .delete()
            .build()
        execute(request)
    }

    private fun get(path: String, key: String): JSONObject {
        val request = Request.Builder().url(baseUrl.trimEnd('/') + path)
            .header("Authorization", "Bearer " + key).header("User-Agent", "D+ Android TV").get().build()
        return execute(request)
    }

    private fun execute(request: Request): JSONObject = client.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrElse { throw IOException("Respuesta no válida de Debrid-Link") }
        if (!response.isSuccessful || !json.optBoolean("success", false)) {
            val code = json.optString("ERR")
                .ifBlank { json.optString("error_id") }
                .ifBlank { json.optString("errorId") }
                .ifBlank { json.optString("error") }
                .ifBlank { "HTTP ${response.code}" }
            throw IOException(debridLinkErrorMessage(code, json.optString("error")))
        }
        json
    }

    private fun debridLinkErrorMessage(code: String, detail: String): String {
        val normalized = code.trim().lowercase()
        return when {
            normalized.contains("flooddetected") ->
                "Debrid-Link ha limitado temporalmente las peticiones por exceso de solicitudes. No reintentes durante aproximadamente una hora."
            normalized in setOf("maxlink", "maxlinkhost", "maxdata", "maxdatahost", "maxattempts", "maxtransfer", "maxtorrent") ->
                "Debrid-Link ha alcanzado el límite de uso de tu cuenta para este tipo de descarga ($code)."
            normalized in setOf("badtoken", "badsign") ->
                "La clave API de Debrid-Link no es válida. Revísala en Ajustes."
            normalized in setOf("servernotallowed", "maintenancehost") ->
                "Debrid-Link no permite ahora mismo descargar desde ese servidor. Prueba otra fuente más tarde."
            normalized == "torrenttoobig" ->
                "Debrid-Link ha rechazado el torrent porque supera sus límites o contiene demasiados archivos."
            else -> detail.takeIf(String::isNotBlank) ?: "Debrid-Link respondió con error: $code"
        }
    }

    private data class DownloadFile(val path: String, val url: String, val size: Long, val index: Int)
    private companion object {
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
    }
}
