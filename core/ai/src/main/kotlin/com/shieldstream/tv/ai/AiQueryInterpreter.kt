package com.shieldstream.tv.ai

import java.text.Normalizer
import java.util.Locale

/**
 * Offline-first Spanish/English intent and filter extraction.
 *
 * This is a safe baseline, not a substitute for an LLM: ambiguous requests are
 * marked for remote interpretation and the original query is always preserved.
 */
class AiQueryInterpreter(
    private val locale: Locale = Locale("es", "ES"),
) {
    fun interpret(query: String): AiQueryInterpretation {
        val original = query.trim()
        val normalized = normalize(original)
        if (normalized.isBlank()) {
            return AiQueryInterpretation(
                originalQuery = original,
                searchText = "",
                intent = AiIntent.UNKNOWN,
                mediaType = AiMediaType.ANY,
                confidence = 1f,
            )
        }

        val mediaType = when {
            hasAny(normalized, "canal", "canales", "television", "tv", "directo", "directos", "iptv") -> AiMediaType.LIVE_TV
            hasAny(normalized, "serie", "series", "temporada", "episodio", "capitulo") -> AiMediaType.SERIES
            hasAny(normalized, "pelicula", "peliculas", "film", "films", "cine") -> AiMediaType.MOVIE
            else -> AiMediaType.ANY
        }

        val intent = when {
            hasAny(normalized, "continua viendo", "continuar viendo", "seguir viendo", "donde me quede", "retomar") -> AiIntent.CONTINUE_WATCHING
            hasAny(normalized, "recomiendame", "recomienda", "recomendar", "sugiere", "que puedo ver", "que veo", "algo parecido", "similar a") -> AiIntent.RECOMMEND
            hasAny(normalized, "ayuda", "no funciona", "error", "problema", "no reproduce") -> AiIntent.HELP
            original.isNotBlank() -> AiIntent.SEARCH
            else -> AiIntent.UNKNOWN
        }

        val genres = GENRES.filter { (aliases, _) -> aliases.any { hasPhrase(normalized, it) } }
            .map { it.second }
            .distinct()

        val language = when {
            hasAny(normalized, "castellano", "espanol", "español", "espanola", "espanolas", "espanoles", "doblada", "dobladas") -> "es"
            hasAny(normalized, "version original", "v.o.", "vo", "ingles", "english") -> "en"
            hasAny(normalized, "frances", "francés") -> "fr"
            else -> null
        }

        val years = YEAR_RANGE.find(normalized)?.destructured?.let { (start, end) ->
            start.toIntOrNull()?.let { a -> end.toIntOrNull()?.let { b -> minOf(a, b) to maxOf(a, b) } }
        } ?: YEAR_SINGLE.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { it to it }

        val maxRuntime = MAX_RUNTIME.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val resolution = when {
            hasAny(normalized, "4k", "uhd", "2160p") -> AiResolution.UHD_4K
            hasAny(normalized, "1080p", "full hd", "fullhd") -> AiResolution.FULL_HD
            hasAny(normalized, "720p", "hd") -> AiResolution.HD
            hasAny(normalized, "sd") -> AiResolution.SD
            else -> null
        }

        val hasStructuredConstraint = genres.isNotEmpty() || language != null ||
            years != null || maxRuntime != null || resolution != null
        val confidence = when {
            intent == AiIntent.UNKNOWN -> 0.2f
            hasStructuredConstraint || mediaType != AiMediaType.ANY -> 0.88f
            intent != AiIntent.SEARCH -> 0.75f
            else -> 0.55f
        }

        return AiQueryInterpretation(
            originalQuery = original,
            searchText = if (confidence < 0.7f) original else extractSearchText(original),
            intent = intent,
            mediaType = mediaType,
            constraints = AiQueryConstraints(
                genres = genres,
                language = language,
                yearFrom = years?.first,
                yearTo = years?.second,
                maxRuntimeMinutes = maxRuntime,
                resolution = resolution,
            ),
            confidence = confidence,
            requiresRemoteModel = confidence < 0.7f,
        )
    }


    private fun extractSearchText(original: String): String {
        val removable = buildSet {
            addAll(STOP_WORDS)
            addAll(MEDIA_WORDS)
            addAll(INTENT_WORDS)
            addAll(LANGUAGE_WORDS)
            addAll(GENRES.flatMap { it.first }.flatMap { normalize(it).split(" ") })
            addAll(listOf("sd", "hd", "full", "uhd", "4k", "2160p", "1080p", "720p", "min", "minutos"))
        }
        return Regex("[\\p{L}\\p{N}]+")
            .findAll(original)
            .map { it.value }
            .filter { token ->
                val normalizedToken = normalize(token)
                normalizedToken !in removable && normalizedToken.toIntOrNull() == null
            }
            .joinToString(" ")
    }

    private fun hasAny(text: String, vararg phrases: String): Boolean =
        phrases.any { hasPhrase(text, normalize(it)) }

    private fun hasPhrase(text: String, phrase: String): Boolean =
        phrase.isNotBlank() && (" $text ").contains(" $phrase ")

    private fun normalize(value: String): String {
        val lower = value.lowercase(locale)
        return Normalizer.normalize(lower, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
    }

    private companion object {
        val STOP_WORDS = setOf("de", "del", "la", "las", "el", "los", "en", "con", "por", "para", "a", "que", "una", "un", "quiero", "ver", "busca", "buscar", "pon", "ponme", "dame", "favor", "esta", "noche")
        val MEDIA_WORDS = setOf("pelicula", "peliculas", "serie", "series", "temporada", "episodio", "capitulo", "canal", "canales", "television", "tv", "directo", "directos", "iptv", "film", "films", "cine")
        val INTENT_WORDS = setOf("recomiendame", "recomienda", "recomendar", "sugiere", "sugerir", "parecido", "parecida", "parecidos", "parecidas", "similar", "similares", "continua", "viendo", "seguir", "retomar", "ayuda", "funciona", "error", "problema", "reproduce")
        val LANGUAGE_WORDS = setOf("castellano", "espanol", "espanola", "espanolas", "espanoles", "doblada", "dobladas", "ingles", "english", "frances", "version", "original", "vo")
        val GENRES = listOf(
            listOf("accion", "action") to "Acción",
            listOf("aventura", "adventure") to "Aventura",
            listOf("comedia", "humor", "comedy") to "Comedia",
            listOf("drama") to "Drama",
            listOf("terror", "horror", "miedo") to "Terror",
            listOf("suspense", "thriller") to "Suspense",
            listOf("ciencia ficcion", "ciencia-ficcion", "sci fi", "sci-fi") to "Ciencia ficción",
            listOf("romance", "romantica", "romantico") to "Romance",
            listOf("documental", "documentales") to "Documental",
            listOf("animacion", "anime", "animation") to "Animación",
        )
        val YEAR_RANGE = Regex("\\b(19\\d{2}|20\\d{2})\\s*(?:a|hasta|-)\\s*(19\\d{2}|20\\d{2})\\b")
        val YEAR_SINGLE = Regex("\\b(?:de\\s+)?(19\\d{2}|20\\d{2})\\b")
        val MAX_RUNTIME = Regex("(?:menos de|menos|maximo|max)\\s*(\\d{2,3})\\s*(?:min|minutos)?")
    }
}
