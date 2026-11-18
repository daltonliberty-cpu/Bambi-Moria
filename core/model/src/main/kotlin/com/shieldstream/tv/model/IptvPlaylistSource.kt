package com.shieldstream.tv.model

/** Lista M3U remota añadida por el usuario (por ejemplo, un enlace de descarga de Dropbox). */
data class IptvPlaylistSource(
    val id: String,
    val name: String,
    val url: String,
)
