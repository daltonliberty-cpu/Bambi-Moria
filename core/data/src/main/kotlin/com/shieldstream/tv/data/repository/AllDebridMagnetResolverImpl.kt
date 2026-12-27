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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Resuelve magnets usando la clave AllDebrid ya almacenada en TokenStore. */
@Singleton
class AllDebridMagnetResolverImpl private constructor(
    private val apiKeyProvider: () -> String?,
    private val client: OkHttpClient,
    private val linkResolver: AllDebridLinkResolver,
    private val baseUrl: String,
    private val pollDelayMs: Long,
) : AllDebridMagnetResolver {

    @Inject
    constructor(
        store: TokenStore,
        http: SubtitleHttp,
        linkResolver: AllDebridLinkResolver,
    ) : this(
        { store.getSecret(TokenStore.keyNameFor(ApiService.ALLDEBRID)) },
        http.client,
        linkResolver,
        "https://api.alldebrid.com",
        5_000L,
    )

    internal constructor(
        apiKeyProvider: () -> String?,
        client: OkHttpClient,
        linkResolver: AllDebridLinkResolver,
        baseUrl: String,
        pollDelayMs: Long,
        testMode: Boolean,
    ) : this(apiKeyProvider, client, linkResolver, baseUrl, pollDelayMs)

    override suspend fun resolve(source: StreamSource): String = withContext(Dispatchers.IO) {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Configura la clave de AllDebrid en Ajustes")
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
            // Igual que el resto de proveedores: permitir hasta 10 minutos para completar la descarga.
            repeat(120) {
                if (!ready) {
                    delay(pollDelayMs)
                    val status = post("/v4.1/magnet/status", key, listOf("id" to id.toString()))
                    val magnetStatus = status.optJSONObject("data")?.optJSONArray("magnets")?.optJSONObject(0)
                        ?: throw IOException("AllDebrid no devolvió el estado del torrent")
                    val code = magnetStatus.optInt("statusCode", -1)
                    if (code >= 5) throw IOException("AllDebrid no pudo preparar el torrent: ${magnetStatus.optString("status")}")
                    ready = code == 4
                }
            }
            if (!ready) throw IOException("AllDebrid sigue preparando el torrent. Se agotó el tiempo de espera; vuelve a intentarlo más tarde.")
            // Una vez listo, conservar el magnet aunque falle temporalmente el desbloqueo del enlace.
            keep = true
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
        // El enlace /play de PeLis debe desbloquearse con la clave AllDebrid personal
        // que D+ ya guarda en TokenStore, igual que los enlaces de Moria.
        linkResolver.resolve(url)
    }

    private fun choose(files: List<VideoFile>, source: StreamSource): VideoFile {
        source.fileName?.let { wanted -> files.firstOrNull { it.name.substringAfterLast('/').equals(wanted.substringAfterLast('/'), true) }?.let { return it } }
        if (source.season != null && source.episode != null) {
            val s = source.season
            val e = source.episode
            val rx = Regex("(?i)s0*$s\\W?e0*$e(?!\\d)|(?<!\\d)$s[x.]0*$e(?!\\d)")
            files.firstOrNull { rx.containsMatchIn(it.name) }?.let { return it }
        }
        source.fileIdx?.let { index ->
            files.firstOrNull { it.index == index }?.let { return it }
        }
        return files.maxByOrNull { it.size } ?: throw IOException("No hay archivos de vídeo")
    }

    private fun flatten(
        nodes: JSONArray,
        parent: String = "",
        nextIndex: IntArray = intArrayOf(0),
    ): List<VideoFile> {
        val result = mutableListOf<VideoFile>()
        for (i in 0 until nodes.length()) {
            val node = nodes.optJSONObject(i) ?: continue
            val name = node.optString("n")
            val path = listOf(parent, name).filter { it.isNotBlank() }.joinToString("/")
            val children = node.optJSONArray("e")
            if (children != null) result += flatten(children, path, nextIndex)
            else result += VideoFile(path, node.optLong("s"), node.optString("l"), nextIndex[0]++)
        }
        return result
    }

    private fun post(path: String, key: String, fields: List<Pair<String, String>>): JSONObject {
        val body = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        val request = Request.Builder().url("${baseUrl.trimEnd('/')}$path")
            .header("Authorization", "Bearer $key").header("User-Agent", "D+ Android TV").post(body).build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrElse { throw IOException("Respuesta no válida de AllDebrid") }
            if (!response.isSuccessful || json.optString("status") != "success") {
                val error = json.optJSONObject("error")
                throw IOException(error?.optString("message")?.takeIf { it.isNotBlank() } ?: error?.optString("code") ?: "Error de AllDebrid HTTP ${response.code}")
            }
            return json
        }
    }

    private data class VideoFile(val name: String, val size: Long, val url: String, val index: Int)
    private companion object {
        val VIDEO_EXTENSIONS = setOf(".mkv", ".mp4", ".avi", ".mov", ".m4v", ".wmv", ".ts", ".webm", ".mpg", ".mpeg")
    }
}