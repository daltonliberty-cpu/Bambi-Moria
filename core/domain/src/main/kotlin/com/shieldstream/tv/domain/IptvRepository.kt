package com.shieldstream.tv.domain

import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel

/** Acceso IPTV Xtream Codes y listas compartidas. Solo carga TV en directo; no modifica las fuentes de películas o series. */
interface IptvRepository {
    val isConfigured: Boolean
    val hasSecondaryPlaylist: Boolean
    suspend fun saveCredentials(server: String, username: String, password: String)
    suspend fun savePlaylistUrl(url: String)
    suspend fun clearCredentials()
    /** Lista M3U adicional, independiente de la cuenta o lista IPTV principal. */
    suspend fun saveSecondaryPlaylist(content: String)
    /** Enlace remoto de la lista secundaria, independiente de la lista principal. */
    suspend fun saveSecondaryPlaylistUrl(url: String)
    suspend fun refreshSecondaryPlaylist()
    suspend fun clearSecondaryPlaylist()
    suspend fun getSecondaryCategories(): List<IptvCategory>
    suspend fun getSecondaryChannels(): List<IptvChannel>
    suspend fun getLiveCategories(): List<IptvCategory>
    suspend fun getLiveChannels(): List<IptvChannel>
}
