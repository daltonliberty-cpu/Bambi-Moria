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
        fun objectOrNull(value: JsonElement?): Map<String, JsonElement>? =
            runCatching { value?.jsonObject }.getOrNull()

        fun arrayOrNull(value: JsonElement?): List<JsonElement>? =
            runCatching { value?.jsonArray?.toList() }.getOrNull()

        fun scalar(element: JsonElement?): String? =
            runCatching { element?.jsonPrimitive?.contentOrNull }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

        fun integer(element: JsonElement?): Int? = scalar(element)?.toIntOrNull()

        // Conserva primero, sin reinterpretaciones, el formato Xtream estándar
        // que utilizaba la APK 286 y que ya estaba probado en el dispositivo.
        val legacyStandardResult = runCatching {
            val rootObject = root.jsonObject
            val legacySeasonNames = rootObject["seasons"]?.jsonArray?.mapNotNull { season ->
                val item = season.jsonObject
                val number = integer(item["season_number"]) ?: return@mapNotNull null
                number to (scalar(item["name"]) ?: "Temporada $number")
            }?.toMap().orEmpty()
            val legacyEpisodes = rootObject["episodes"]?.jsonObject.orEmpty()
            val legacySeasons = legacyEpisodes.entries.mapNotNull { (key, values) ->
                val number = key.toIntOrNull() ?: return@mapNotNull null
                val episodes = values.jsonArray.mapNotNull { element ->
                    val item = element.jsonObject
                    val id = listOf("id", "stream_id", "episode_id")
                        .firstNotNullOfOrNull { key -> scalar(item[key]) }
                        ?: return@mapNotNull null
                    val title = scalar(item["title"] ?: item["name"]) ?: "Episodio"
                    val episodeNumber = integer(item["episode_num"]) ?: 0
                    val extension = scalar(item["container_extension"])
                        ?.lowercase()
                        ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
                        ?: "mp4"
                    IptvEpisode(id, title, number, episodeNumber, extension)
                }.sortedBy { it.episode }
                if (episodes.isEmpty()) null else IptvSeason(
                    number,
                    legacySeasonNames[number] ?: "Temporada $number",
                    episodes,
                )
            }.sortedBy { it.number }
            IptvSeriesDetails(legacySeasons)
        }.getOrNull()?.takeIf { it.seasons.isNotEmpty() }
        if (legacyStandardResult != null) return legacyStandardResult

        // Algunos paneles envuelven el resultado en data/result/response.
        var payload = objectOrNull(root)
            ?: error("Xtream devolvió una respuesta de serie con formato no válido.")
        repeat(3) {
            val nested = listOf("data", "result", "response")
                .asSequence()
                .mapNotNull { key -> objectOrNull(payload[key]) }
                .firstOrNull { it.containsKey("episodes") || it.containsKey("data") || it.containsKey("result") }
                ?: return@repeat
            if (nested.containsKey("episodes")) payload = nested
            else if (nested !== payload) payload = nested
        }

        val seasonNames = buildMap<Int, String> {
            val seasons = payload["seasons"]
            val seasonEntries = arrayOrNull(seasons)
                ?: objectOrNull(seasons)?.values?.toList()
                ?: emptyList()
            seasonEntries.forEach { season ->
                val obj = objectOrNull(season) ?: return@forEach
                val number = integer(obj["season_number"] ?: obj["season"]) ?: return@forEach
                put(number, scalar(obj["name"]) ?: "Temporada $number")
            }
        }

        fun episodeElements(value: JsonElement?, depth: Int = 0): List<JsonElement> {
            if (value == null || depth > 3) return emptyList()
            arrayOrNull(value)?.let { return it }
            val obj = objectOrNull(value) ?: return emptyList()

            // Variantes: {"episodes":[...]}, {"episodes":{"id":{...}}},
            // o el formato Xtream estándar donde cada temporada es una lista.
            obj["episodes"]?.let { return episodeElements(it, depth + 1) }
            obj["data"]?.let { nested ->
                val nestedEpisodes = objectOrNull(nested)?.get("episodes") ?: nested
                return episodeElements(nestedEpisodes, depth + 1)
            }

            val looksLikeEpisode = listOf("id", "stream_id", "episode_id").any(obj::containsKey)
            if (looksLikeEpisode) return listOf(value)
            return obj.values.flatMap { child ->
                val childObject = objectOrNull(child)
                if (childObject != null && listOf("id", "stream_id", "episode_id").any(childObject::containsKey)) {
                    listOf(child)
                } else {
                    episodeElements(child, depth + 1)
                }
            }
        }

        val grouped = linkedMapOf<Int, MutableList<JsonElement>>()
        fun addFlatEpisode(element: JsonElement) {
            val item = objectOrNull(element) ?: return
            val season = integer(item["season"] ?: item["season_number"]) ?: 1
            grouped.getOrPut(season) { mutableListOf() }.add(element)
        }

        when (val episodes = payload["episodes"]) {
            null -> Unit
            else -> {
                val objectValue = objectOrNull(episodes)
                if (objectValue != null) {
                    objectValue.forEach { (key, value) ->
                        val seasonNumber = key.toIntOrNull()
                        val valueObject = objectOrNull(value)
                        val isEpisodeObject = valueObject != null &&
                            listOf("id", "stream_id", "episode_id").any(valueObject::containsKey)
                        val values = episodeElements(value)
                        if (seasonNumber != null && !isEpisodeObject) {
                            grouped.getOrPut(seasonNumber) { mutableListOf() }.addAll(values)
                        } else {
                            values.forEach(::addFlatEpisode)
                        }
                    }
                } else {
                    episodeElements(episodes).forEach { element ->
                        val item = objectOrNull(element) ?: return@forEach
                        val nested = item["episodes"]
                        if (nested != null) {
                            val season = integer(item["season_number"] ?: item["season"]) ?: 1
                            grouped.getOrPut(season) { mutableListOf() }.addAll(episodeElements(nested))
                        } else {
                            addFlatEpisode(element)
                        }
                    }
                }
            }
        }

        val seasons = grouped.mapNotNull { (seasonNumber, rawEpisodes) ->
            val episodesForSeason = rawEpisodes.mapIndexedNotNull { index, element ->
                val item = objectOrNull(element) ?: return@mapIndexedNotNull null
                val id = listOf("id", "stream_id", "episode_id")
                    .firstNotNullOfOrNull { key -> scalar(item[key]) }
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

            if (episodesForSeason.isEmpty()) null else IptvSeason(
                seasonNumber,
                seasonNames[seasonNumber] ?: "Temporada $seasonNumber",
                episodesForSeason,
            )
        }.sortedBy { it.number }

        return IptvSeriesDetails(seasons)
    }
}
