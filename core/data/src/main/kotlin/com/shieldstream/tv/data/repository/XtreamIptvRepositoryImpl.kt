package com.shieldstream.tv.data.repository

import android.net.Uri
import android.content.Context
import java.io.File

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.IptvRepository
import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvEpisode
import com.shieldstream.tv.model.IptvSeason
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.model.IptvPlaylistSource
import com.shieldstream.tv.network.api.XtreamApi
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Named
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

@Singleton
class XtreamIptvRepositoryImpl @Inject constructor(
    private val api: Lazy<XtreamApi>,
    private val secrets: TokenStore,
    @Named("iptvPrivate") private val playlistClient: OkHttpClient,
    @ApplicationContext private val context: Context,
) : IptvRepository {
    override val hasSecondaryPlaylist: Boolean
        get() = secondaryPlaylistFile().isFile

    override val isConfigured: Boolean
        get() = !secrets.getSecret(KEY_PLAYLIST_URL).isNullOrBlank() ||
            (!secrets.getSecret(KEY_SERVER).isNullOrBlank() &&
                !secrets.getSecret(KEY_USERNAME).isNullOrBlank() &&
                !secrets.getSecret(KEY_PASSWORD).isNullOrBlank()) ||
            getPlaylistSources().isNotEmpty()

    override suspend fun saveCredentials(server: String, username: String, password: String) {
        val normalized = normalizeServer(server)
        require(username.isNotBlank()) { "Escribe el usuario de Xtream Codes." }
        require(password.isNotBlank()) { "Escribe la contraseña de Xtream Codes." }
        secrets.setSecret(KEY_SERVER, normalized)
        secrets.setSecret(KEY_USERNAME, username.trim())
        secrets.setSecret(KEY_PASSWORD, password)
        playlistCache = null
    }

    override suspend fun savePlaylistUrl(url: String) {
        val normalized = normalizePlaylistUrl(url)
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

    override suspend fun addPlaylistSource(name: String, url: String) {
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "Escribe un nombre para la lista." }
        val normalized = normalizePlaylistUrl(url)
        val current = getPlaylistSources()
        require(current.none { it.url.equals(normalized, ignoreCase = true) }) {
            "Esa lista ya está añadida."
        }
        loadPlaylist(normalized)
        val next = current + IptvPlaylistSource(UUID.randomUUID().toString(), cleanName, normalized)
        val json = JSONArray()
        next.forEach { source ->
            json.put(JSONObject().put("id", source.id).put("name", source.name).put("url", source.url))
        }
        secrets.setSecret(KEY_EXTRA_PLAYLISTS, json.toString())
    }

    override suspend fun removePlaylistSource(id: String) {
        val next = getPlaylistSources().filterNot { it.id == id }
        val json = JSONArray()
        next.forEach { source ->
            json.put(JSONObject().put("id", source.id).put("name", source.name).put("url", source.url))
        }
        secrets.setSecret(KEY_EXTRA_PLAYLISTS, json.toString().takeIf { next.isNotEmpty() })
    }

    override fun getPlaylistSources(): List<IptvPlaylistSource> {
        // Solo se muestran listas añadidas por el usuario; no se incluye ninguna URL privada fija.
        val raw = secrets.getSecret(KEY_EXTRA_PLAYLISTS)
        val saved = if (raw.isNullOrBlank()) emptyList() else runCatching {
            val json = JSONArray(raw)
            (0 until json.length()).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val name = item.optString("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val url = item.optString("url").takeIf(String::isNotBlank) ?: return@mapNotNull null
                IptvPlaylistSource(id, name, url)
            }
        }.getOrDefault(emptyList())
        return saved.distinctBy { it.url.lowercase() }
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
        secondaryPlaylistCache = null
    }

    override suspend fun clearSecondaryPlaylist() = withContext(Dispatchers.IO) {
        secondaryPlaylistFile().delete()
        secondaryPlaylistCache = null
    }

    override suspend fun getSecondaryCategories(): List<IptvCategory> =
        getSecondaryChannels().mapNotNull { channel ->
            channel.categoryId?.let { IptvCategory(it, it) }
        }.distinctBy { it.id }

    override suspend fun getSecondaryChannels(): List<IptvChannel> = withContext(Dispatchers.IO) {
        secondaryPlaylistCache?.let { return@withContext it }
        val file = secondaryPlaylistFile()
        require(file.isFile) { "Todavía no has importado la lista Amigo Kikito." }
        val parsed = parsePlaylist(file.readText(), "https://localhost/".toHttpUrl())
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
                    val request = Request.Builder()
                        .url(entry.streamUrl)
                        .header("Accept", "application/x-mpegURL, audio/x-mpegurl, text/plain, */*")
                        .apply { entry.requestHeaders.forEach { (name, value) -> header(name, value) } }
                        .build()
                    playlistClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("HTTP " + response.code)
                        parsePlaylist(response.body?.string().orEmpty(), response.request.url)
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
        val categories = mutableListOf<IptvCategory>()
        val hasXtream = !secrets.getSecret(KEY_SERVER).isNullOrBlank() &&
            !secrets.getSecret(KEY_USERNAME).isNullOrBlank() &&
            !secrets.getSecret(KEY_PASSWORD).isNullOrBlank()
        if (hasXtream) {
            val credentials = credentials()
            api.get().liveCategories(credentials.apiUrl, credentials.username, credentials.password)
                .mapNotNull { dto ->
                    val id = dto.category_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val name = dto.category_name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                    IptvCategory("xtream:$id", name)
                }.let(categories::addAll)
        }
        val playlistChannels = mutableListOf<IptvChannel>()
        val primaryUrl = secrets.getSecret(KEY_PLAYLIST_URL)?.takeIf(String::isNotBlank)
        if (primaryUrl != null) {
            runCatching { loadPlaylist(primaryUrl) }.onSuccess { playlistChannels += it.map { channel ->
                channel.copy(categoryId = "Lista principal · " + (channel.categoryId ?: "Sin grupo"))
            } }
        }
        getPlaylistSources().forEach { source ->
            runCatching { loadPlaylist(source.url) }.onSuccess { playlistChannels += it.map { channel ->
                channel.copy(categoryId = source.name + " · " + (channel.categoryId ?: "Sin grupo"))
            } }
        }
        categories += playlistChannels.mapNotNull { channel ->
            channel.categoryId?.let { IptvCategory(it, it) }
        }
        categories.distinctBy { it.id }
    }

    private fun isAdultLabel(value: String): Boolean {
        val normalized = value.lowercase()
        return listOf("adult", "xxx", "porn", "erotic", "18+", "18 años", "solo adultos", "sex").any { it in normalized }
    }

    override suspend fun getVodCategories(): List<IptvCategory> = withContext(Dispatchers.IO) {
        val c = credentials()
        api.get().vodCategories(c.apiUrl, c.username, c.password).mapNotNull { dto ->
            val id = dto.category_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val name = dto.category_name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            if (isAdultLabel(name)) null else IptvCategory("xtream:$id", name)
        }
    }

    override suspend fun getVodItems(): List<com.shieldstream.tv.model.IptvVodItem> = withContext(Dispatchers.IO) {
        val c = credentials()
        val base = c.server.toHttpUrl()
        val safeCategories = getVodCategories().map { it.id.removePrefix("xtream:") }.toSet()
        api.get().vodStreams(c.apiUrl, c.username, c.password).mapNotNull { dto ->
            val id = dto.stream_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val name = dto.name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            val category = dto.category_id.asScalar()
            if (isAdultLabel(name) || (safeCategories.isNotEmpty() && category != null && category !in safeCategories)) return@mapNotNull null
            val ext = dto.container_extension?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp4"
            com.shieldstream.tv.model.IptvVodItem(id, name, category?.let { "xtream:$it" }, dto.stream_icon?.takeIf(String::isNotBlank), ext, dto.plot, dto.year, dto.rating)
        }
    }

    override suspend fun getSeriesCategories(): List<IptvCategory> = withContext(Dispatchers.IO) {
        val c = credentials()
        api.get().seriesCategories(c.apiUrl, c.username, c.password).mapNotNull { dto ->
            val id = dto.category_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val name = dto.category_name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            if (isAdultLabel(name)) null else IptvCategory("xtream:$id", name)
        }
    }

    override suspend fun getSeriesItems(): List<com.shieldstream.tv.model.IptvSeriesItem> = withContext(Dispatchers.IO) {
        val c = credentials()
        val safeCategories = getSeriesCategories().map { it.id.removePrefix("xtream:") }.toSet()
        api.get().series(c.apiUrl, c.username, c.password).mapNotNull { dto ->
            val id = dto.series_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val name = dto.name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            val category = dto.category_id.asScalar()
            if (isAdultLabel(name) || (safeCategories.isNotEmpty() && category != null && category !in safeCategories)) return@mapNotNull null
            com.shieldstream.tv.model.IptvSeriesItem(id, name, category?.let { "xtream:$it" }, dto.cover?.takeIf(String::isNotBlank), dto.plot, dto.year ?: dto.releaseDate, dto.rating)
        }
    }

    override suspend fun getSeriesDetails(seriesId: String): com.shieldstream.tv.model.IptvSeriesDetails = withContext(Dispatchers.IO) {
        require(seriesId.matches(Regex("[0-9]+"))) { "Identificador de serie no válido." }
        val c = credentials()
        val root = api.get().seriesInfo(c.apiUrl, c.username, c.password, seriesId = seriesId)
        val rootObject = runCatching { root.jsonObject }.getOrElse {
            error("Xtream devolvió una respuesta de serie con formato no válido.")
        }

        fun scalar(element: JsonElement?): String? =
            runCatching { element?.jsonPrimitive?.contentOrNull }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

        fun integer(element: JsonElement?): Int? = scalar(element)?.toIntOrNull()

        val seasonNames = rootObject["seasons"]
            ?.let { runCatching { it.jsonArray }.getOrNull() }
            ?.mapNotNull { season ->
                val obj = runCatching { season.jsonObject }.getOrNull() ?: return@mapNotNull null
                val number = integer(obj["season_number"] ?: obj["season"]) ?: return@mapNotNull null
                number to (scalar(obj["name"]) ?: "Temporada $number")
            }
            ?.toMap()
            .orEmpty()

        val episodesElement = rootObject["episodes"]
        val groupedEpisodes: List<Pair<Int, List<JsonElement>>> = when (episodesElement) {
            null -> emptyList()
            else -> {
                val objectValue = runCatching { episodesElement.jsonObject }.getOrNull()
                if (objectValue != null) {
                    objectValue.entries.mapNotNull { (seasonKey, values) ->
                        val seasonNumber = seasonKey.toIntOrNull() ?: return@mapNotNull null
                        val episodeArray = runCatching { values.jsonArray }.getOrNull() ?: return@mapNotNull null
                        seasonNumber to episodeArray.toList()
                    }
                } else {
                    val arrayValue = runCatching { episodesElement.jsonArray }.getOrNull().orEmpty()
                    arrayValue.mapNotNull { element ->
                        val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
                        val seasonNumber = integer(obj["season"] ?: obj["season_number"]) ?: return@mapNotNull null
                        seasonNumber to listOf(element)
                    }.groupBy({ it.first }, { it.second.single() }).map { (season, values) -> season to values }
                }
            }
        }

        val seasons = groupedEpisodes.mapNotNull { (seasonNumber, rawEpisodes) ->
            val episodes = rawEpisodes.mapIndexedNotNull { index, element ->
                val item = runCatching { element.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
                val id = scalar(item["id"] ?: item["stream_id"]) ?: return@mapIndexedNotNull null
                val episodeNumber = integer(item["episode_num"] ?: item["episode_number"] ?: item["episode"])
                    ?: (index + 1)
                val title = scalar(item["title"] ?: item["name"]) ?: "Episodio $episodeNumber"
                val extension = scalar(item["container_extension"] ?: item["extension"])
                    ?.lowercase()
                    ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
                    ?: "mp4"
                IptvEpisode(id, title, seasonNumber, episodeNumber, extension)
            }.distinctBy { it.id }.sortedBy { it.episode }

            if (episodes.isEmpty()) null else IptvSeason(
                seasonNumber,
                seasonNames[seasonNumber] ?: "Temporada $seasonNumber",
                episodes,
            )
        }.sortedBy { it.number }

        com.shieldstream.tv.model.IptvSeriesDetails(seasons)
    }

    override suspend fun getLiveChannels(): List<IptvChannel> = withContext(Dispatchers.IO) {
        val channels = mutableListOf<IptvChannel>()
        val primaryUrl = secrets.getSecret(KEY_PLAYLIST_URL)?.takeIf(String::isNotBlank)
        if (primaryUrl != null) {
            val loaded = loadPlaylist(primaryUrl)
            channels += loaded.map { channel ->
                channel.copy(id = channel.id, categoryId = "Lista principal · " + (channel.categoryId ?: "Sin grupo"))
            }
        }
        val hasXtream = !secrets.getSecret(KEY_SERVER).isNullOrBlank() &&
            !secrets.getSecret(KEY_USERNAME).isNullOrBlank() &&
            !secrets.getSecret(KEY_PASSWORD).isNullOrBlank()
        if (hasXtream) {
            val credentials = credentials()
            val base = credentials.server.toHttpUrl()
            val xtreamChannels = api.get().liveChannels(credentials.apiUrl, credentials.username, credentials.password)
                .mapNotNull { dto ->
                    val id = dto.stream_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val name = dto.name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val extension = dto.container_extension?.trim()?.lowercase()
                        ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "ts"
                    val url = base.newBuilder().addPathSegment("live")
                        .addPathSegment(credentials.username).addPathSegment(credentials.password)
                        .addPathSegment("$id.$extension").build().toString()
                    IptvChannel(
                        id = id, name = name, categoryId = dto.category_id.asScalar()?.let { "xtream:$it" },
                        iconUrl = dto.stream_icon?.trim()?.takeIf(String::isNotBlank),
                        streamUrl = url, epgId = dto.epg_channel_id?.trim()?.takeIf(String::isNotBlank),
                    )
                }
            channels += xtreamChannels
        }
        getPlaylistSources().forEach { source ->
            val loaded = runCatching { loadPlaylist(source.url) }.getOrElse { emptyList() }
            channels += loaded.map { channel ->
                channel.copy(
                    id = "list:${source.id}:${channel.id}",
                    categoryId = source.name + " · " + (channel.categoryId ?: "Sin grupo"),
                )
            }
        }
        require(channels.isNotEmpty()) {
            "No se pudieron cargar canales. Comprueba las credenciales Xtream y los enlaces de las listas."
        }
        channels.distinctBy { it.id }
    }

    override suspend fun getVodPlaybackChannel(item: com.shieldstream.tv.model.IptvVodItem): IptvChannel {
        val c = credentials()
        val url = c.server.toHttpUrl().newBuilder().addPathSegment("movie").addPathSegment(c.username)
            .addPathSegment(c.password).addPathSegment("${item.id}.${item.extension}").build().toString()
        return IptvChannel("vod:${item.id}", item.name, item.categoryId, item.posterUrl, url)
    }

    override suspend fun getEpisodePlaybackChannel(episode: com.shieldstream.tv.model.IptvEpisode): IptvChannel {
        val c = credentials()
        val url = c.server.toHttpUrl().newBuilder().addPathSegment("series").addPathSegment(c.username)
            .addPathSegment(c.password).addPathSegment("${episode.id}.${episode.extension}").build().toString()
        return IptvChannel("episode:${episode.id}", episode.name, null, null, url)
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
        return if (sharedDropbox) {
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
        const val KEY_EXTRA_PLAYLISTS = "iptv_extra_playlist_sources"
        const val SECONDARY_PLAYLIST_FILE = "amigokikito.m3u"
        const val PLAYLIST_CACHE_MILLIS = 30_000L
        val ATTRIBUTE_REGEX = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")
        val BLOCKED_HEADERS = setOf("host", "content-length", "connection", "transfer-encoding")
    }
}
