package com.shieldstream.tv.network.api

import com.shieldstream.tv.network.dto.XtreamCategoryDto
import com.shieldstream.tv.network.dto.XtreamLiveChannelDto
import com.shieldstream.tv.network.dto.XtreamVodStreamDto
import com.shieldstream.tv.network.dto.XtreamSeriesDto
import kotlinx.serialization.json.JsonElement
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url

/** API de paneles compatibles con Xtream Codes. Las credenciales nunca se registran en el log HTTP. */
interface XtreamApi {
    @GET
    suspend fun liveCategories(
        @Url url: String,
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_live_categories",
    ): List<XtreamCategoryDto>

    @GET
    suspend fun liveChannels(
        @Url url: String,
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_live_streams",
    ): List<XtreamLiveChannelDto>

    @GET
    suspend fun vodCategories(@Url url: String, @Query("username") username: String, @Query("password") password: String, @Query("action") action: String = "get_vod_categories"): List<XtreamCategoryDto>

    @GET
    suspend fun vodStreams(@Url url: String, @Query("username") username: String, @Query("password") password: String, @Query("action") action: String = "get_vod_streams"): List<XtreamVodStreamDto>

    @GET
    suspend fun seriesCategories(@Url url: String, @Query("username") username: String, @Query("password") password: String, @Query("action") action: String = "get_series_categories"): List<XtreamCategoryDto>

    @GET
    suspend fun series(@Url url: String, @Query("username") username: String, @Query("password") password: String, @Query("action") action: String = "get_series"): List<XtreamSeriesDto>

    @GET
    suspend fun seriesInfo(@Url url: String, @Query("username") username: String, @Query("password") password: String, @Query("action") action: String = "get_series_info", @Query("series_id") seriesId: String): JsonElement
}
