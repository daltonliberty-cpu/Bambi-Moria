package com.shieldstream.tv.network.dto
import kotlinx.serialization.Serializable
@Serializable data class PelisCatalogResponse(val metas: List<PelisMetaDto> = emptyList())
@Serializable data class PelisMetaDto(
    val id: String = "", val type: String = "movie", val name: String = "",
    val poster: String? = null, val background: String? = null, val description: String? = null,
    val releaseInfo: String? = null, val imdbRating: String? = null, val genres: List<String> = emptyList(),
)
