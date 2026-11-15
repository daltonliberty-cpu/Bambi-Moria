package com.shieldstream.tv.domain

import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel

/** Acceso IPTV Xtream Codes y listas compartidas. Solo carga TV en directo; no modifica las fuentes de películas o series. */
interface IptvRepository {
    val isConfigured: Boolean
    suspend fun saveCredentials(server: String, username: String, password: String)
    suspend fun savePlaylistUrl(url: String)
    suspend fun clearCredentials()
    suspend fun getLiveCategories(): List<IptvCategory>
    suspend fun getLiveChannels(): List<IptvChannel>
}
