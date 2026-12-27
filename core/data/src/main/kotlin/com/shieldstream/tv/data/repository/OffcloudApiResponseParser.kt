package com.shieldstream.tv.data.repository

import org.json.JSONArray
import org.json.JSONObject

/**
 * Normaliza las respuestas de la API actual de Offcloud.
 *
 * cache/info devuelve una lista en el mismo orden que las URLs solicitadas, con "cached".
 * cache/download devuelve los enlaces directos de los archivos. Algunos despliegues envuelven
 * esas listas dentro de "data", "files" o "results".
 */
internal object OffcloudApiResponseParser {

    fun responseArray(value: Any): JSONArray {
        if (value is JSONArray) return value
        if (value is JSONObject) {
            value.optJSONArray("data")?.let { return it }
            value.optJSONArray("files")?.let { return it }
            value.optJSONArray("results")?.let { return it }
        }
        return JSONArray()
    }

    fun cachedHashes(hashes: List<String>, response: Any): Set<String> {
        val entries = responseArray(response)
        val result = LinkedHashSet<String>()
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: continue
            val cached = when (val value = entry.opt("cached")) {
                is Boolean -> value
                is Number -> value.toInt() == 1
                is String -> value.equals("true", true) || value == "1" || value.equals("yes", true)
                else -> false
            }
            if (!cached) continue

            val identities = listOf(
                entry.optString("url"),
                entry.optString("magnet"),
                entry.optString("infoHash"),
                entry.optString("hash"),
            ).filter { it.isNotBlank() }

            if (identities.isNotEmpty()) {
                hashes.firstOrNull { hash -> identities.any { it.contains(hash, ignoreCase = true) } }
                    ?.let(result::add)
            } else if (entries.length() == hashes.size) {
                // cache/info devuelve una entrada por URL, en el mismo orden de la petición.
                result.add(hashes[index])
            }
        }
        return result
    }
}
