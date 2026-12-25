package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.IptvEpisode
import com.shieldstream.tv.model.IptvSeason
import com.shieldstream.tv.model.IptvSeriesDetails
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Parser tolerante de get_series_info: los capítulos reproducibles siempre proceden de Xtream. */
internal object XtreamSeriesParser {
    fun parse(root: JsonElement): IptvSeriesDetails {
        val rootObject = runCatching { root.jsonObject }.getOrElse {
            error("Xtream devolvió una respuesta de serie con formato no válido.")
        }
        // Algunos paneles envuelven la respuesta real dentro de "data".
        val payload = rootObject["data"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: rootObject

        fun scalar(element: JsonElement?): String? =
            runCatching { element?.jsonPrimitive?.contentOrNull }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

        fun integer(element: JsonElement?): Int? = scalar(element)?.toIntOrNull()

        val seasonNames = payload["seasons"]
            ?.let { runCatching { it.jsonArray }.getOrNull() }
            ?.mapNotNull { season ->
                val obj = runCatching { season.jsonObject }.getOrNull() ?: return@mapNotNull null
                val number = integer(obj["season_number"] ?: obj["season"]) ?: return@mapNotNull null
                number to (scalar(obj["name"]) ?: "Temporada $number")
            }
            ?.toMap()
            .orEmpty()

        // Xtream estándar usa { "1": [episodios] }. Algunos paneles devuelven
        // { "1": { "id episodio": {...} } }; admitimos ambos formatos.
        val groupedEpisodes: List<Pair<Int, List<JsonElement>>> = when (val episodes = payload["episodes"]) {
            null -> emptyList()
            else -> {
                val objectValue = runCatching { episodes.jsonObject }.getOrNull()
                if (objectValue != null) {
                    objectValue.entries.mapNotNull { (seasonKey, values) ->
                        val seasonNumber = seasonKey.toIntOrNull() ?: return@mapNotNull null
                        val episodeArray = runCatching { values.jsonArray.toList() }.getOrNull()
                        val episodeObjects = episodeArray ?: runCatching {
                            values.jsonObject.values.toList()
                        }.getOrNull().orEmpty()
                        seasonNumber to episodeObjects
                    }
                } else {
                    val arrayValue = runCatching { episodes.jsonArray }.getOrNull().orEmpty()
                    arrayValue.mapNotNull { element ->
                        val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
                        val seasonNumber = integer(obj["season"] ?: obj["season_number"]) ?: return@mapNotNull null
                        seasonNumber to listOf(element)
                    }.groupBy({ it.first }, { it.second.single() }).map { (season, values) -> season to values }
                }
            }
        }

        val seasons = groupedEpisodes.mapNotNull { (seasonNumber, rawEpisodes) ->
            val episodes = rawEpisodes.mapIndexedNotNull { index, element ->
                val item = runCatching { element.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
                val id = scalar(item["id"] ?: item["stream_id"] ?: item["episode_id"])
                    ?: return@mapIndexedNotNull null
                val episodeNumber = integer(item["episode_num"] ?: item["episode_number"] ?: item["episode"])
                    ?: (index + 1)
                val title = scalar(item["title"] ?: item["name"]) ?: "Episodio $episodeNumber"
                val extension = scalar(item["container_extension"] ?: item["extension"])
                    ?.lowercase()
                    ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
                    ?: "mp4"
                IptvEpisode(id, title, seasonNumber, episodeNumber, extension)
            }.distinctBy { it.id }.sortedBy { it.episode }

            if (episodes.isEmpty()) null else IptvSeason(
                seasonNumber,
                seasonNames[seasonNumber] ?: "Temporada $seasonNumber",
                episodes,
            )
        }.sortedBy { it.number }

        return IptvSeriesDetails(seasons)
    }
}
