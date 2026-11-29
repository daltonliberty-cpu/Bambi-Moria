package com.shieldstream.tv.network.dto
import kotlinx.serialization.Serializable
@Serializable data class PelisCatalogResponse(val metas: List<PelisMetaDto> = emptyList())
@Serializable data class PelisMetaDto(
    val id: String = "", val type: String = "movie", val name: String = "",
    val poster: String? = null, val background: String? = null, val description: String? = null,
    val releaseInfo: String? = null, val imdbRating: String? = null, val genres: List<String> = emptyList(),
)

@Serializable data class PelisStreamsResponse(val streams: List<PelisStreamDto> = emptyList())
@Serializable data class PelisStreamDto(val name: String = "", val title: String? = null, val description: String? = null, val url: String? = null, val behaviorHints: PelisBehaviorHintsDto? = null)
@Serializable data class PelisBehaviorHintsDto(val filename: String? = null, val videoSize: Long? = null, val notWebReady: Boolean? = null)
