package com.shieldstream.tv.domain

import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.model.IptvPlaylistSource

/** Acceso IPTV Xtream Codes y listas compartidas. Solo carga TV en directo; no modifica las fuentes de películas o series. */
interface IptvRepository {
    val isConfigured: Boolean
    val hasSecondaryPlaylist: Boolean
    suspend fun saveCredentials(server: String, username: String, password: String)
    suspend fun savePlaylistUrl(url: String)
    /** Gestiona listas M3U remotas adicionales sin sustituir Xtream Codes ni otras listas. */
    suspend fun addPlaylistSource(name: String, url: String)
    suspend fun removePlaylistSource(id: String)
    suspend fun getPlaylistSources(): List<IptvPlaylistSource>
    suspend fun clearCredentials()
    /** Lista M3U adicional, independiente de la cuenta o lista IPTV principal. */
    suspend fun saveSecondaryPlaylist(content: String)
    suspend fun clearSecondaryPlaylist()
    suspend fun getSecondaryCategories(): List<IptvCategory>
    suspend fun getSecondaryChannels(): List<IptvChannel>
    suspend fun getLiveCategories(): List<IptvCategory>
    suspend fun getLiveChannels(): List<IptvChannel>
}
