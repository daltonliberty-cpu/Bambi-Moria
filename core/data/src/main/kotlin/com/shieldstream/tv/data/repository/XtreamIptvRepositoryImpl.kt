package com.shieldstream.tv.data.repository

import android.net.Uri
import android.content.Context
import java.io.File

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.IptvRepository
import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.network.api.XtreamApi
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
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
import org.json.JSONObject

@Singleton
class XtreamIptvRepositoryImpl @Inject constructor(
    private val api: Lazy<XtreamApi>,
    private val secrets: TokenStore,
    @Named("iptvPrivate") private val playlistClient: OkHttpClient,
    @ApplicationContext private val context: Context,
) : IptvRepository {
    override val hasSecondaryPlaylist: Boolean
        get() = !secrets.getSecret(KEY_SECONDARY_PLAYLIST_URL).isNullOrBlank() || secondaryPlaylistFile().isFile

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

    override suspend fun saveSecondaryPlaylist(content: String) = withContext(Dispatchers.IO) {
        val safeLines = content.removePrefix("\uFEFF").lineSequence()
            // No se almacenan ni se aplican claves ClearKey incrustadas en la lista.
            .filterNot { it.trim().startsWith("#KODIPROP:inputstream.adaptive.license_key=", ignoreCase = true) }
            .toList()
        require(safeLines.any { it.trim().equals("#EXTM3U", ignoreCase = true) }) {
            "El archivo no contiene una lista M3U válida."
        }
        secondaryPlaylistFile().writeText(safeLines.joinToString("\n"))
        secrets.setSecret(KEY_SECONDARY_PLAYLIST_URL, null)
        secondaryPlaylistCache = null
    }

    override suspend fun saveSecondaryPlaylistUrl(url: String) = withContext(Dispatchers.IO) {
        val normalized = normalizePlaylistUrl(url)
        secrets.setSecret(KEY_SECONDARY_PLAYLIST_URL, normalized)
        secondaryPlaylistFile().delete()
        secondaryPlaylistCache = null
    }

    override suspend fun refreshSecondaryPlaylist() {
        secondaryPlaylistCache = null
    }

    override suspend fun clearSecondaryPlaylist() = withContext(Dispatchers.IO) {
        secondaryPlaylistFile().delete()
        secrets.setSecret(KEY_SECONDARY_PLAYLIST_URL, null)
        secondaryPlaylistCache = null
    }

    override suspend fun getSecondaryCategories(): List<IptvCategory> =
        getSecondaryChannels().mapNotNull { channel ->
            channel.categoryId?.let { IptvCategory(it, it) }
        }.distinctBy { it.id }

    override suspend fun getSecondaryChannels(): List<IptvChannel> = withContext(Dispatchers.IO) {
        secondaryPlaylistCache?.let { return@withContext it }
        val remoteUrl = secrets.getSecret(KEY_SECONDARY_PLAYLIST_URL)?.takeIf(String::isNotBlank)
        val parsed = if (remoteUrl != null) {
            val request = Request.Builder()
                .url(remoteUrl)
                .header("Accept", "application/x-mpegURL, audio/x-mpegurl, text/plain, */*")
                .build()
            playlistClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("No se pudo descargar Amigo Kikito (HTTP " + response.code + ").")
                parsePlaylist(response.body?.string().orEmpty(), response.request.url)
            }
        } else {
            val file = secondaryPlaylistFile()
            require(file.isFile) { "Todavía no has conectado la lista Amigo Kikito." }
            parsePlaylist(file.readText(), "https://localhost/".toHttpUrl())
        }
        val channels = expandNestedPlaylistLinks(parsed, mutableSetOf(), depth = 0)
        secondaryPlaylistCache = channels
        channels
    }

    private suspend fun expandNestedPlaylistLinks(
        entries: List<IptvChannel>,
        visited: MutableSet<String>,
        depth: Int,
    ): List<IptvChannel> {
        val result = mutableListOf<IptvChannel>()
        val nestedExtensions = setOf("m3u", "m3u8", "txt")
        for (entry in entries) {
            val url = entry.streamUrl.toHttpUrlOrNull()
            val extension = url?.encodedPath?.substringAfterLast('.', "")?.lowercase()
            if (extension == null || extension !in nestedExtensions) {
                result += entry
                continue
            }
            if (depth >= 2 || !visited.add(entry.streamUrl)) continue
            runCatching {
                val nested = withContext(Dispatchers.IO) {
                    val nestedUrl = normalizePlaylistUrl(entry.streamUrl)
                    val request = Request.Builder()
                        .url(nestedUrl)
                        .header("Accept", "application/x-mpegURL, audio/x-mpegurl, text/plain, */*")
                        .apply { entry.requestHeaders.forEach { (name, value) -> header(name, value) } }
                        .build()
                    playlistClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("HTTP " + response.code)
                        val body = response.body?.string().orEmpty()
                        val upper = body.uppercase()
                        if ("#EXT-X-TARGETDURATION" in upper || "#EXT-X-STREAM-INF" in upper || "#EXT-X-MEDIA:" in upper) {
                            error("El enlace es un manifiesto HLS de reproducción, no una lista de canales.")
                        }
                        if (!upper.contains("#EXTINF")) error("El enlace no contiene canales M3U anidados.")
                        parsePlaylist(body, response.request.url)
                    }
                }
                expandNestedPlaylistLinks(nested, visited, depth + 1)
            }.onSuccess { expanded ->
                result += expanded.map { channel ->
                    if (channel.categoryId.isNullOrBlank() || channel.categoryId == "Sin grupo") {
                        channel.copy(categoryId = entry.categoryId ?: entry.name)
                    } else channel
                }
            }
        }
        return result.distinctBy { it.id }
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
                val body = response.body?.string().orEmpty()
                parsePlaylist(body, response.request.url)
            }
        }
        playlistCache = PlaylistCache(url, System.currentTimeMillis(), channels)
        return channels
    }

    private fun parsePlaylist(text: String, baseUrl: HttpUrl): List<IptvChannel> {
        val lines = text.removePrefix("\uFEFF").lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        require(lines.any { it.equals("#EXTM3U", ignoreCase = true) } || lines.any { it.startsWith("#EXTINF", ignoreCase = true) }) {
            "El enlace no devolvió una lista IPTV M3U válida. Prueba con el enlace de descarga o compartido."
        }
        val channels = mutableListOf<IptvChannel>()
        var attributes: Map<String, String> = emptyMap()
        var pendingName: String? = null
        var generated = 0
        var requestHeaders = linkedMapOf<String, String>()
        var mimeType: String? = null
        for (line in lines) {
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val info = line.substringAfter(':', "")
                    attributes = ATTRIBUTE_REGEX.findAll(info).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    pendingName = extinfTitle(info).takeIf(String::isNotBlank)
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val option = line.substringAfter(':')
                    val key = option.substringBefore('=').trim().lowercase()
                    val value = option.substringAfter('=', "").trim()
                    when (key) {
                        "http-user-agent" -> if (value.isNotBlank()) requestHeaders["User-Agent"] = value
                        "http-referrer", "http-referer" -> if (value.isNotBlank()) requestHeaders["Referer"] = value
                        "http-origin" -> if (value.isNotBlank()) requestHeaders["Origin"] = value
                        "http-cookie" -> if (value.isNotBlank()) requestHeaders["Cookie"] = value
                        "http-header" -> {
                            val headerName = value.substringBefore('=', "").trim()
                            val headerValue = value.substringAfter('=', "").trim()
                            if (headerName.isNotBlank() && headerValue.isNotBlank() &&
                                headerName.lowercase() !in BLOCKED_HEADERS
                            ) requestHeaders[headerName] = headerValue
                        }
                    }
                }
                line.startsWith("#EXTHTTP:", ignoreCase = true) -> {
                    runCatching {
                        val json = JSONObject(line.substringAfter(':'))
                        json.keys().forEach { key ->
                            val value = json.optString(key).trim()
                            if (value.isNotBlank() && key.lowercase() !in BLOCKED_HEADERS) {
                                requestHeaders[key] = value
                            }
                        }
                    }
                }
                line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    val property = line.substringAfter(':')
                    val key = property.substringBefore('=').trim().lowercase()
                    val value = property.substringAfter('=', "").trim()
                    if (key.endsWith("manifest_type")) {
                        mimeType = when (value.lowercase()) {
                            "mpd" -> "application/dash+xml"
                            "hls", "m3u8" -> "application/x-mpegURL"
                            else -> mimeType
                        }
                    } else if (key.endsWith("stream_headers")) {
                        value.split('&').forEach { pair ->
                            val headerName = Uri.decode(pair.substringBefore('=').trim())
                            val headerValue = Uri.decode(pair.substringAfter('=', "").trim())
                            if (headerName.isNotBlank() && headerValue.isNotBlank() &&
                                headerName.lowercase() !in BLOCKED_HEADERS
                            ) requestHeaders[headerName] = headerValue
                        }
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    val stream = baseUrl.resolve(line)
                    if (stream == null || !(stream.isHttps || stream.scheme == "http")) {
                        attributes = emptyMap()
                        pendingName = null
                        requestHeaders = linkedMapOf()
                        mimeType = null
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
                        requestHeaders = requestHeaders.toMap(),
                        mimeType = mimeType ?: when (stream.encodedPath.substringAfterLast('.', "").lowercase()) {
                            "mpd" -> "application/dash+xml"
                            "m3u8" -> "application/x-mpegURL"
                            else -> null
                        },
                    )
                    attributes = emptyMap()
                    pendingName = null
                    requestHeaders = linkedMapOf()
                    mimeType = null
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

    private fun secondaryPlaylistFile() = File(context.filesDir, SECONDARY_PLAYLIST_FILE)

    @Volatile private var playlistCache: PlaylistCache? = null
    @Volatile private var secondaryPlaylistCache: List<IptvChannel>? = null

    private data class PlaylistCache(val url: String, val loadedAt: Long, val channels: List<IptvChannel>)

    private data class Credentials(val server: String, val apiUrl: String, val username: String, val password: String)

    private companion object {
        const val KEY_SERVER = "xtream_server"
        const val KEY_USERNAME = "xtream_username"
        const val KEY_PASSWORD = "xtream_password"
        const val KEY_PLAYLIST_URL = "iptv_playlist_url"
        const val KEY_SECONDARY_PLAYLIST_URL = "iptv_secondary_playlist_url"
        const val SECONDARY_PLAYLIST_FILE = "amigokikito.m3u"
        const val PLAYLIST_CACHE_MILLIS = 30_000L
        val ATTRIBUTE_REGEX = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")
        val BLOCKED_HEADERS = setOf("host", "content-length", "connection", "transfer-encoding")
    }
}
