package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.IptvEpisode
import com.shieldstream.tv.model.IptvSeason
import com.shieldstream.tv.model.IptvSeriesDetails
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parser tolerante de get_series_info.
 * Los paneles Xtream no devuelven todos la misma forma: se aceptan temporadas
 * como arrays, objetos indexados y episodios planos o anidados en wrappers.
 */
internal object XtreamSeriesParser {
    private val idKeys = listOf("id", "stream_id", "episode_id", "streamId", "episodeId")
    private val seasonKeys = listOf("season", "season_number", "seasonNumber", "season_num")
    private val episodeKeys = listOf("episode_num", "episode_number", "episode", "episodeNum", "number")

    fun parse(root: JsonElement): IptvSeriesDetails {
        fun obj(value: JsonElement?): Map<String, JsonElement>? =
            runCatching { value?.jsonObject }.getOrNull()

        fun array(value: JsonElement?): List<JsonElement>? =
            runCatching { value?.jsonArray?.toList() }.getOrNull()

        fun scalar(value: JsonElement?): String? =
            runCatching { value?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }

        fun firstScalar(item: Map<String, JsonElement>, keys: List<String>): String? =
            keys.firstNotNullOfOrNull { scalar(item[it]) }

        fun intValue(item: Map<String, JsonElement>, keys: List<String>): Int? =
            firstScalar(item, keys)?.toIntOrNull()

        var payload = obj(root)
            ?: return IptvSeriesDetails(emptyList())

        // Respuestas de algunos paneles: {data:{...}}, {result:{...}}, etc.
        repeat(5) {
            val nested = listOf("data", "result", "response", "info")
                .asSequence()
                .mapNotNull { key -> obj(payload[key]) }
                .firstOrNull { it.containsKey("episodes") || it.containsKey("data") || it.containsKey("result") }
                ?: return@repeat
            if (nested !== payload) payload = nested
        }

        val seasonNames = linkedMapOf<Int, String>()
        val seasonValues = array(payload["seasons"]) ?: obj(payload["seasons"])?.values?.toList().orEmpty()
        seasonValues.forEach { value ->
            val item = obj(value) ?: return@forEach
            val number = intValue(item, seasonKeys) ?: return@forEach
            seasonNames[number] = scalar(item["name"]) ?: scalar(item["title"]) ?: "Temporada $number"
        }

        val grouped = linkedMapOf<Int, MutableList<JsonElement>>()
        fun keySeason(key: String): Int? =
            key.toIntOrNull() ?: Regex("(?:season|temporada)[^0-9]*(\\d+)", RegexOption.IGNORE_CASE)
                .find(key)?.groupValues?.getOrNull(1)?.toIntOrNull()

        fun collect(node: JsonElement?, inheritedSeason: Int? = null, depth: Int = 0) {
            if (node == null || depth > 8) return
            val list = array(node)
            if (list != null) {
                list.forEach { collect(it, inheritedSeason, depth + 1) }
                return
            }
            val item = obj(node) ?: return
            val ownSeason = intValue(item, seasonKeys) ?: inheritedSeason
            if (idKeys.any { scalar(item[it]) != null }) {
                val season = ownSeason ?: 1
                grouped.getOrPut(season) { mutableListOf() }.add(node)
                return
            }

            // Contenedor de episodios de temporada.
            item["episodes"]?.let { episodes ->
                collect(episodes, ownSeason, depth + 1)
                return
            }

            // Wrappers habituales del proveedor.
            for (key in listOf("data", "result", "response", "items", "streams")) {
                item[key]?.let { nested -> collect(nested, ownSeason, depth + 1) }
            }

            // Objetos indexados por número de temporada o por ID de episodio.
            item.forEach { (key, value) ->
                if (key in setOf("seasons", "info", "metadata")) return@forEach
                collect(value, ownSeason ?: inheritedSeason ?: keySeason(key), depth + 1)
            }
        }

        collect(payload["episodes"])

        val seasons = grouped.mapNotNull { (seasonNumber, rawEpisodes) ->
            val episodes = rawEpisodes.mapIndexedNotNull { index, element ->
                val item = obj(element) ?: return@mapIndexedNotNull null
                val id = firstScalar(item, idKeys) ?: return@mapIndexedNotNull null
                val episodeNumber = intValue(item, episodeKeys) ?: (index + 1)
                val title = scalar(item["title"]) ?: scalar(item["name"])
                    ?: scalar(item["episode_name"]) ?: "Episodio $episodeNumber"
                val extension = (scalar(item["container_extension"]) ?: scalar(item["extension"]))
                    ?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp4"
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
