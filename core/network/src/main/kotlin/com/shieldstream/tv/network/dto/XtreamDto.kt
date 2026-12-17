package com.shieldstream.tv.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class XtreamCategoryDto(
    val category_id: JsonElement? = null,
    val category_name: String = "",
)

@Serializable
data class XtreamVodStreamDto(
    val stream_id: JsonElement? = null,
    val name: String = "",
    val category_id: JsonElement? = null,
    val stream_icon: String? = null,
    val container_extension: String? = null,
    val plot: String? = null,
    val year: String? = null,
    val rating: String? = null,
)

@Serializable
data class XtreamSeriesDto(
    val series_id: JsonElement? = null,
    val name: String = "",
    val category_id: JsonElement? = null,
    val cover: String? = null,
    val plot: String? = null,
    val releaseDate: String? = null,
    val year: String? = null,
    val rating: String? = null,
)

@Serializable
data class XtreamLiveChannelDto(
    val stream_id: JsonElement? = null,
    val name: String = "",
    val category_id: JsonElement? = null,
    val stream_icon: String? = null,
    val epg_channel_id: String? = null,
    val container_extension: String? = null,
)
