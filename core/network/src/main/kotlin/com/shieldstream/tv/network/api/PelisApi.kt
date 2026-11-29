package com.shieldstream.tv.network.api
import com.shieldstream.tv.network.dto.PelisCatalogResponse
import com.shieldstream.tv.network.dto.PelisStreamsResponse
import retrofit2.http.GET
import retrofit2.http.Path
interface PelisApi {
    @GET("{configId}/catalog/{type}/{catalogId}.json")
    suspend fun catalog(@Path("configId") configId: String, @Path("type") type: String, @Path("catalogId") catalogId: String): PelisCatalogResponse

    @GET("{configId}/stream/{type}/{id}.json")
    suspend fun streams(
        @Path("configId") configId: String,
        @Path("type") type: String,
        @Path(value = "id", encoded = true) id: String,
    ): PelisStreamsResponse
}
