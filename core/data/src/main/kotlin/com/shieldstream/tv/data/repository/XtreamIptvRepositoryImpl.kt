package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.IptvRepository
import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.network.api.XtreamApi
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Named
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class XtreamIptvRepositoryImpl @Inject constructor(
    private val api: Lazy<XtreamApi>,
    private val secrets: TokenStore,
    @Named("iptvPrivate") private val playlistClient: OkHttpClient,
) : IptvRepository {
    override val isConfigured: Boolean
        get() = !secrets.getSecret(KEY_PLAYLIST_URL).isNullOrBlank() || (
            !secrets.getSecret(KEY_SERVER).isNullOrBlank() &&
                !secrets.getSecret(KEY_USERNAME).isNullOrBlank() &&
                !secrets.getSecret(KEY_PASSWORD).isNullOrBlank()
        )

    override suspend fun saveCredentials(server: String, username: String, password: String) {
        val normalized = normalizeServer(server)
        require(username.isNotBlank()) { "Escribe el usuario de Xtream Codes." }
        require(password.isNotBlank()) { "Escribe la contraseña de Xtream Codes." }
        secrets.setSecret(KEY_SERVER, normalized)
        secrets.setSecret(KEY_USERNAME, username.trim())
        secrets.setSecret(KEY_PASSWORD, password)
        secrets.setSecret(KEY_PLAYLIST_URL, null)
        playlistCache = null
    }

    override suspend fun savePlaylistUrl(url: String) {
        val normalized = normalizePlaylistUrl(url)
        secrets.setSecret(KEY_SERVER, null)
        secrets.setSecret(KEY_USERNAME, null)
        secrets.setSecret(KEY_PASSWORD, null)
        secrets.setSecret(KEY_PLAYLIST_URL, normalized)
        playlistCache = null
    }

    override suspend fun clearCredentials() {
        secrets.setSecret(KEY_SERVER, null)
        secrets.setSecret(KEY_USERNAME, null)
        secrets.setSecret(KEY_PASSWORD, null)
        secrets.setSecret(KEY_PLAYLIST_URL, null)
        playlistCache = null
    }

    override suspend fun getLiveCategories(): List<IptvCategory> = withContext(Dispatchers.IO) {
        val playlist = secrets.getSecret(KEY_PLAYLIST_URL)?.takeIf(String::isNotBlank)
        if (playlist != null) {
            return@withContext loadPlaylist(playlist).mapNotNull { channel ->
                channel.categoryId?.let { IptvCategory(it, it) }
            }.distinctBy { it.id }
        }
        val credentials = credentials()
        api.get().liveCategories(credentials.apiUrl, credentials.username, credentials.password)
            .mapNotNull { dto ->
                val id = dto.category_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val name = dto.category_name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                IptvCategory(id, name)
            }
            .distinctBy { it.id }
    }

    override suspend fun getLiveChannels(): List<IptvChannel> = withContext(Dispatchers.IO) {
        val playlist = secrets.getSecret(KEY_PLAYLIST_URL)?.takeIf(String::isNotBlank)
        if (playlist != null) return@withContext loadPlaylist(playlist)
        val credentials = credentials()
        val base = credentials.server.toHttpUrl()
        api.get().liveChannels(credentials.apiUrl, credentials.username, credentials.password)
            .mapNotNull { dto ->
                val id = dto.stream_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val name = dto.name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                val extension = dto.container_extension
                    ?.trim()
                    ?.lowercase()
                    ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
                    ?: "ts"
                val url = base.newBuilder()
                    .addPathSegment("live")
                    .addPathSegment(credentials.username)
                    .addPathSegment(credentials.password)
                    .addPathSegment("$id.$extension")
                    .build()
                    .toString()
                IptvChannel(
                    id = id,
                    name = name,
                    categoryId = dto.category_id.asScalar(),
                    iconUrl = dto.stream_icon?.trim()?.takeIf(String::isNotBlank),
                    streamUrl = url,
                    epgId = dto.epg_channel_id?.trim()?.takeIf(String::isNotBlank),
                )
            }
            .distinctBy { it.id }
    }

    private suspend fun loadPlaylist(url: String): List<IptvChannel> {
        val cached = playlistCache
        if (cached?.url == url && System.currentTimeMillis() - cached.loadedAt < PLAYLIST_CACHE_MILLIS) return cached.channels

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/x-mpegURL, audio/x-mpegurl, text/plain, */*")
            .build()
        val channels = withContext(Dispatchers.IO) {
            playlistClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("No se pudo descargar la lista IPTV (HTTP " + response.code + ").")
                val contentType = response.header("Content-Type").orEmpty()
                val body = response.body?.string().orEmpty()
                parsePlaylist(body, response.request.url, contentType)
            }
        }
        playlistCache = PlaylistCache(url, System.currentTimeMillis(), channels)
        return channels
    }

    private fun parsePlaylist(text: String, baseUrl: HttpUrl, contentType: String): List<IptvChannel> {
        val lines = text.removePrefix("\uFEFF")
            .lineSequence()
            .map { it.trim().removePrefix("\uFEFF") }
            .filter(String::isNotEmpty)
            .toList()

        // Algunos proveedores añaden una línea informativa antes de #EXTM3U o
        // entregan listas M3U sin cabecera. Aceptamos ambos formatos si hay EXTINF.
        val headerIndex = lines.indexOfFirst { it.equals("#EXTM3U", ignoreCase = true) }
        val hasEntries = lines.any { it.startsWith("#EXTINF", ignoreCase = true) }
        val hasHeaderNearStart = headerIndex in 0..20
        if (!hasHeaderNearStart && !hasEntries) {
            val first = lines.firstOrNull().orEmpty()
            val type = contentType.substringBefore(';').trim().lowercase()
            when {
                first.startsWith("<!doctype html", ignoreCase = true) ||
                    first.startsWith("<html", ignoreCase = true) ||
                    type.contains("text/html") ->
                    error("El servidor ha devuelto una página web en vez de una lista M3U. Comprueba que el enlace sea el de la lista IPTV, no el de una página de acceso.")
                first.startsWith("{") || type.contains("application/json") ->
                    error("El servidor ha devuelto una respuesta JSON, no una lista M3U. Puede que el proveedor requiera otro enlace de lista.")
                lines.isEmpty() ->
                    error("El servidor ha devuelto una lista vacía. Comprueba el enlace IPTV.")
                else ->
                    error("La respuesta del servidor no contiene una cabecera #EXTM3U ni entradas #EXTINF. Comprueba que el enlace sea una URL directa de lista M3U/M3U8.")
            }
        }
        val channels = mutableListOf<IptvChannel>()
        var attributes: Map<String, String> = emptyMap()
        var pendingName: String? = null
        var generated = 0
        for (line in lines.drop(if (hasHeaderNearStart) headerIndex + 1 else 0)) {
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val info = line.substringAfter(':', "")
                    attributes = ATTRIBUTE_REGEX.findAll(info).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    pendingName = extinfTitle(info).takeIf(String::isNotBlank)
                }
                line.startsWith("#") -> Unit
                else -> {
                    val stream = baseUrl.resolve(line)
                    if (stream == null || !(stream.isHttps || stream.scheme == "http")) {
                        attributes = emptyMap()
                        pendingName = null
                        continue
                    }
                    generated++
                    val group = attributes["group-title"]?.trim()?.takeIf(String::isNotBlank) ?: "Sin grupo"
                    val pathName = stream.encodedPathSegments.lastOrNull()?.substringBeforeLast('.')?.takeIf(String::isNotBlank)
                    channels += IptvChannel(
                        id = stream.toString(),
                        name = pendingName ?: attributes["tvg-name"]?.takeIf(String::isNotBlank) ?: pathName ?: "Canal " + generated,
                        categoryId = group,
                        iconUrl = attributes["tvg-logo"]?.let(baseUrl::resolve)?.toString(),
                        streamUrl = stream.toString(),
                        epgId = attributes["tvg-id"]?.takeIf(String::isNotBlank),
                    )
                    attributes = emptyMap()
                    pendingName = null
                }
            }
        }
        require(channels.isNotEmpty()) { "La lista se descargó, pero no contiene canales reproducibles." }
        return channels.distinctBy { it.id }
    }

    private fun extinfTitle(info: String): String {
        var quoted = false
        var separator = -1
        info.forEachIndexed { index, char ->
            if (char == '"') quoted = !quoted else if (char == ',' && !quoted) separator = index
        }
        return if (separator >= 0) info.substring(separator + 1).trim() else ""
    }

    private fun normalizePlaylistUrl(value: String): String {
        val input = value.trim()
        val parsed = input.toHttpUrlOrNull() ?: error("Escribe un enlace IPTV http:// o https:// válido.")
        require(parsed.isHttps || parsed.scheme == "http") { "El enlace IPTV debe usar http:// o https://." }
        val sharedDropbox = parsed.host.equals("www.dropbox.com", ignoreCase = true) ||
            parsed.host.equals("dropbox.com", ignoreCase = true)
        return if (sharedDropbox && parsed.encodedPath.contains("/scl/fi/")) {
            parsed.newBuilder().setQueryParameter("dl", "1").build().toString()
        } else parsed.toString()
    }

    private fun credentials(): Credentials {
        val server = secrets.getSecret(KEY_SERVER)?.takeIf(String::isNotBlank)
            ?: error("Configura tu servidor Xtream Codes.")
        return Credentials(
            server = server,
            apiUrl = server.toHttpUrl().newBuilder().addPathSegment("player_api.php").build().toString(),
            username = secrets.getSecret(KEY_USERNAME)?.takeIf(String::isNotBlank)
                ?: error("Configura tu usuario Xtream Codes."),
            password = secrets.getSecret(KEY_PASSWORD)?.takeIf(String::isNotBlank)
                ?: error("Configura tu contraseña Xtream Codes."),
        )
    }

    private fun normalizeServer(value: String): String {
        val input = value.trim().trimEnd('/')
        val parsed = input.toHttpUrlOrNull() ?: error("La dirección del servidor no es válida.")
        require(parsed.isHttps || parsed.scheme == "http") { "Usa una dirección http:// o https:// válida para Xtream Codes." }
        return parsed.toString().trimEnd('/')
    }

    private fun JsonElement?.asScalar(): String? = runCatching { this?.jsonPrimitive?.contentOrNull }.getOrNull()

    @Volatile private var playlistCache: PlaylistCache? = null

    private data class PlaylistCache(val url: String, val loadedAt: Long, val channels: List<IptvChannel>)

    private data class Credentials(val server: String, val apiUrl: String, val username: String, val password: String)

    private companion object {
        const val KEY_SERVER = "xtream_server"
        const val KEY_USERNAME = "xtream_username"
        const val KEY_PASSWORD = "xtream_password"
        const val KEY_PLAYLIST_URL = "iptv_playlist_url"
        const val PLAYLIST_CACHE_MILLIS = 30_000L
        val ATTRIBUTE_REGEX = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")
    }
}
