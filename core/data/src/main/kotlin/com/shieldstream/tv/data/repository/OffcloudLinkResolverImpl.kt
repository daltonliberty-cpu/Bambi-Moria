package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.OffcloudLinkResolver
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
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
 * No usa /cloud, /instant ni endpoints que encolen transferencias: solo enlaces de elementos cacheados.
 */
@Singleton
class OffcloudLinkResolverImpl @Inject constructor(
    private val store: TokenStore,
    private val http: SubtitleHttp,
) : OffcloudLinkResolver {

    override suspend fun cachedHashes(infoHashes: List<String>): Set<String> = withContext(Dispatchers.IO) {
        val hashes = infoHashes.map { it.lowercase() }.filter { HASH.matches(it) }.distinct()
        if (hashes.isEmpty()) return@withContext emptySet()
        val key = apiKey()
        val urls = JSONArray().apply { hashes.forEach { put("magnet:?xt=urn:btih:$it") } }
        val response = post("/cache/info", key, JSONObject().put("urls", urls).put("includeFiles", false))
        val entries = responseArray(response)
        hashes.filterIndexedTo(LinkedHashSet()) { index, hash ->
            val entry = entries.optJSONObject(index) ?: return@filterIndexedTo false
            val cached = entry.opt("cached")
            when (cached) {
                is Boolean -> cached
                is Number -> cached.toInt() == 1
                is String -> cached.equals("true", true) || cached == "1" || cached.equals("yes", true)
                else -> false
            } && (
                entry.optString("url").contains(hash, true) ||
                    entry.optString("magnet").contains(hash, true) ||
                    entry.optString("infoHash").equals(hash, true) ||
                    entry.optString("hash").equals(hash, true) ||
                    entries.length() == hashes.size
                )
        }
    }

    override suspend fun resolve(source: StreamSource): String = withContext(Dispatchers.IO) {
        val hash = source.infoHash.lowercase().takeIf { HASH.matches(it) }
            ?: throw IOException("La fuente no contiene un hash válido")
        val key = apiKey()
        val cached = cachedHashes(listOf(hash)).contains(hash)
        if (!cached) throw IOException("Offcloud no confirma esta fuente en caché. No se ha iniciado ninguna descarga.")

        val magnet = source.magnet.takeIf { it.startsWith("magnet:", true) }
            ?: "magnet:?xt=urn:btih:$hash"
        val response = post("/cache/download", key, JSONObject().put("url", magnet))
        val files = responseArray(response)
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
                if (url.startsWith("http", true) && VIDEO_EXTENSIONS.any { path.endsWith(it, true) }) {
                    add(DirectFile(path, url, file.optLong("size", 0L), i))
                } else if (url.startsWith("http", true) && path.isBlank()) {
                    add(DirectFile(path, url, file.optLong("size", 0L), i))
                }
            }
        }
        if (candidates.isEmpty()) throw IOException("Offcloud no devolvió enlaces directos para los archivos cacheados")
        choose(candidates, source).url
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
        val request = Request.Builder()
            .url("$BASE$path")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "D+ Android TV")
            .post(body)
            .build()
        http.client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val data = runCatching { JSONTokener(raw).nextValue() }
                .getOrElse { throw IOException("Offcloud devolvió una respuesta no válida") }
            val error = (data as? JSONObject)?.optString("error").orEmpty()
            if (!response.isSuccessful || error.isNotBlank()) {
                throw IOException(error.takeIf { it.isNotBlank() }
                    ?: "Offcloud respondió con error HTTP ${response.code}")
            }
            return data
        }
    }

    private fun responseArray(value: Any): JSONArray {
        if (value is JSONArray) return value
        if (value is JSONObject) {
            value.optJSONArray("data")?.let { return it }
            value.optJSONArray("files")?.let { return it }
            value.optJSONArray("results")?.let { return it }
        }
        // La API actual devuelve arrays; se acepta también un objeto con una propiedad de datos
        // para mantener compatibilidad si el backend envuelve la respuesta.
        return JSONArray()
    }

    private fun apiKey(): String =
        store.getSecret(TokenStore.keyNameFor(ApiService.OFFCLOUD))
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("Configura la clave de Offcloud en Ajustes")

    private data class DirectFile(val path: String, val url: String, val size: Long, val index: Int)

    private companion object {
        const val BASE = "https://offcloud.com/api"
        val JSON = "application/json; charset=utf-8".toMediaType()
        val HASH = Regex("^[a-f0-9]{40}$")
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
    }
}
