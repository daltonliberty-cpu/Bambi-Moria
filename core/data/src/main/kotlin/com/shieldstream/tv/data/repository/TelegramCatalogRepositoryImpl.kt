package com.shieldstream.tv.data.repository

import android.net.Uri
import com.shieldstream.tv.data.security.TelegramDeviceAuth
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.TelegramCatalogPage
import com.shieldstream.tv.domain.TelegramCatalogRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class TelegramCatalogRepositoryImpl @Inject constructor(
    private val deviceAuth: TelegramDeviceAuth,
    private val http: SubtitleHttp,
) : TelegramCatalogRepository {
    override suspend fun catalog(limit: Int, offset: Int, query: String?): TelegramCatalogPage = withContext(Dispatchers.IO) {
        val search = query?.trim()?.takeIf { it.isNotEmpty() }?.let { "&q=${Uri.encode(it)}" }.orEmpty()
        val root = requestJson("/catalog?limit=${limit.coerceIn(1, 200)}&offset=${offset.coerceAtLeast(0)}$search")
        val items = root["items"]?.jsonArray.orEmpty().mapNotNull { value ->
            val item = value.jsonObject
            val id = item["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val displayName = item["display_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val normalizedTitle = item["normalized_title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val season = item["season_number"]?.jsonPrimitive?.intOrNull
            val episode = item["episode_number"]?.jsonPrimitive?.intOrNull
            val baseTitle = normalizedTitle.ifBlank { displayName.ifBlank { "Vídeo $id" } }
            val title = if (season != null && episode != null) "$baseTitle · T$season:E$episode" else baseTitle
            val year = item["year"]?.jsonPrimitive?.intOrNull
            val sourceCount = item["source_count"]?.jsonPrimitive?.intOrNull ?: 0
            CatalogItem(
                id = "tg_$id",
                imdbId = null,
                type = MediaType.MOVIE,
                title = title,
                overview = if (sourceCount > 0) "$sourceCount enlaces disponibles en Telegram" else "",
                posterUrl = null,
                backdropUrl = null,
                year = year,
                rating = null,
            )
        }
        TelegramCatalogPage(
            items = items,
            total = root["total"]?.jsonPrimitive?.intOrNull ?: 0,
            offset = root["offset"]?.jsonPrimitive?.intOrNull ?: offset,
            limit = root["limit"]?.jsonPrimitive?.intOrNull ?: limit,
        )
    }

    override suspend fun resolvePlayback(itemId: String): String = withContext(Dispatchers.IO) {
        val id = itemId.removePrefix("tg_").toLongOrNull()
            ?: throw IllegalArgumentException("Identificador de Telegram no válido")
        val root = requestJson("/play/item/$id")
        root["playback_url"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: throw IOException("El servidor no devolvió un enlace de reproducción válido")
    }

    private suspend fun requestJson(path: String): kotlinx.serialization.json.JsonObject {
        val token = deviceAuth.credential()
        val request = Request.Builder()
            .url(BASE_URL + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .header("User-Agent", "Dplus-Android")
            .get()
            .build()
        http.client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = when (response.code) {
                    401 -> {
                        deviceAuth.resetAfterRevocation()
                        "El acceso de este dispositivo ha sido revocado. Pulsa Reintentar y autorízalo de nuevo en el panel D+."
                    }
                    403 -> "El dispositivo no tiene permiso para acceder al catálogo D+"
                    else -> "El servidor D+ Streaming respondió con HTTP ${response.code}"
                }
                throw IOException(message)
            }
            return Json.parseToJsonElement(body).jsonObject
        }
    }

    private companion object {
        const val BASE_URL = "https://daltontv.duckdns.org"
    }
}
