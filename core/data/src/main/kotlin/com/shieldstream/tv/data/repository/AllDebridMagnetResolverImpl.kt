package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.AllDebridLinkResolver
import com.shieldstream.tv.domain.AllDebridMagnetResolver
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Resuelve magnets usando la clave AllDebrid ya almacenada en TokenStore. */
@Singleton
class AllDebridMagnetResolverImpl @Inject constructor(
    private val store: TokenStore,
    private val http: SubtitleHttp,
    private val linkResolver: AllDebridLinkResolver,
) : AllDebridMagnetResolver {
    override suspend fun resolve(source: StreamSource): String = withContext(Dispatchers.IO) {
        val key = store.getSecret(TokenStore.keyNameFor(ApiService.ALLDEBRID))
            ?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Configura la clave de AllDebrid en Ajustes")
        val magnet = source.magnet.takeIf { it.startsWith("magnet:", true) }
            ?: source.infoHash.takeIf { it.matches(Regex("(?i)^[a-f0-9]{40}$")) }
            ?: throw IOException("La fuente no contiene un magnet o hash válido")
        val uploaded = post("/v4/magnet/upload", key, listOf("magnets[]" to magnet))
            .optJSONObject("data")?.optJSONArray("magnets")?.optJSONObject(0)
            ?: throw IOException("AllDebrid no devolvió el magnet")
        uploaded.optJSONObject("error")?.let { throw IOException(it.optString("message", "AllDebrid rechazó el magnet")) }
        val id = uploaded.optLong("id", 0L)
        if (id <= 0L) throw IOException("AllDebrid no devolvió el identificador del torrent")
        var keep = false
        try {
            var ready = uploaded.optBoolean("ready", false)
            repeat(20) {
                if (!ready) {
                    delay(1_500)
                    val status = post("/v4.1/magnet/status", key, listOf("id" to id.toString()))
                    val magnetStatus = status.optJSONObject("data")?.optJSONArray("magnets")?.optJSONObject(0)
                        ?: throw IOException("AllDebrid no devolvió el estado del torrent")
                    val code = magnetStatus.optInt("statusCode", -1)
                    if (code >= 5) throw IOException("AllDebrid no pudo preparar el torrent: ${magnetStatus.optString("status")}")
                    ready = code == 4
                }
            }
            if (!ready) throw IOException("El torrent no está disponible en la caché de AllDebrid")
            val response = post("/v4/magnet/files", key, listOf("id[]" to id.toString()))
            val tree = response.optJSONObject("data")?.optJSONArray("magnets")?.optJSONObject(0)?.optJSONArray("files")
                ?: throw IOException("AllDebrid no devolvió los archivos del torrent")
            val videos = flatten(tree).filter { file -> file.url.isNotBlank() && VIDEO_EXTENSIONS.any { file.name.endsWith(it, true) } }
            if (videos.isEmpty()) throw IOException("El torrent no contiene archivos de vídeo compatibles")
            val selected = choose(videos, source)
            val finalUrl = linkResolver.resolve(selected.url)
            keep = true
            finalUrl
        } finally {
            // Conservar los magnets listos para reutilizar la caché; limpiar solo intentos fallidos/no disponibles.
            if (!keep) runCatching { post("/v4/magnet/delete", key, listOf("id" to id.toString())) }
        }
    }

    override suspend fun resolvePelis(url: String): String = withContext(Dispatchers.IO) {
        require(url.startsWith("https://pelis-addon.com/")) { "URL de PeLis no segura" }
        val request = Request.Builder().url(url).header("Range", "bytes=0-0").get().build()
        http.client.newCall(request).execute().use { response ->
            if (response.code != 200 && response.code != 206) throw IOException("PeLis no pudo preparar la reproducción (HTTP ${response.code})")
            val type = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            val playable = type.startsWith("video/") || type == "application/octet-stream" ||
                type == "application/x-matroska" || type == "application/vnd.apple.mpegurl" || type == "application/dash+xml"
            if (!playable) throw IOException("PeLis no devolvió un flujo de vídeo válido (Content-Type: ${type.ifBlank { "desconocido" }})")
            response.request.url.toString()
        }
    }

    private fun choose(files: List<VideoFile>, source: StreamSource): VideoFile {
        source.fileName?.let { wanted -> files.firstOrNull { it.name.substringAfterLast('/').equals(wanted.substringAfterLast('/'), true) }?.let { return it } }
        if (source.season != null && source.episode != null) {
            val s = source.season
            val e = source.episode
            val rx = Regex("(?i)s0*$s\\W?e0*$e(?!\\d)|(?<!\\d)$s[x.]0*$e(?!\\d)")
            files.firstOrNull { rx.containsMatchIn(it.name) }?.let { return it }
        }
        return files.maxByOrNull { it.size } ?: throw IOException("No hay archivos de vídeo")
    }

    private fun flatten(nodes: JSONArray, parent: String = ""): List<VideoFile> {
        val result = mutableListOf<VideoFile>()
        for (i in 0 until nodes.length()) {
            val node = nodes.optJSONObject(i) ?: continue
            val name = node.optString("n")
            val path = listOf(parent, name).filter { it.isNotBlank() }.joinToString("/")
            val children = node.optJSONArray("e")
            if (children != null) result += flatten(children, path)
            else result += VideoFile(path, node.optLong("s"), node.optString("l"))
        }
        return result
    }

    private fun post(path: String, key: String, fields: List<Pair<String, String>>): JSONObject {
        val body = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        val request = Request.Builder().url("https://api.alldebrid.com$path")
            .header("Authorization", "Bearer $key").header("User-Agent", "D+ Android TV").post(body).build()
        http.client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrElse { throw IOException("Respuesta no válida de AllDebrid") }
            if (!response.isSuccessful || json.optString("status") != "success") {
                val error = json.optJSONObject("error")
                throw IOException(error?.optString("message")?.takeIf { it.isNotBlank() } ?: error?.optString("code") ?: "Error de AllDebrid HTTP ${response.code}")
            }
            return json
        }
    }

    private data class VideoFile(val name: String, val size: Long, val url: String)
    private companion object {
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
    }
}