package com.shieldstream.tv.ai

enum class AiLocalAction { NONE, SEARCH, OPEN_IPTV, OPEN_SETTINGS, SWITCH_PROFILE, DEBRID_RD, DEBRID_TORBOX, DEBRID_PREMIUMIZE, DEBRID_ALLDEBRID, DEBRID_LINK, DEBRID_OFFCLOUD }

data class AiLocalReply(
    val message: String,
    val searchQuery: String? = null,
    val action: AiLocalAction = AiLocalAction.NONE,
)

/** Respuestas locales del asistente D+: intención conocida y acción segura, sin simular un LLM. */
class AiLocalResponder(private val interpreter: AiQueryInterpreter = AiQueryInterpreter()) {
    fun respond(query: String): AiLocalReply {
        val normalized = query.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (listOf("no reproduce", "no funciona", "no se reproduce", "no puedo reproducir", "error al reproducir", "problema de reproduccion").any { normalized.contains(it) }) {
            return AiLocalReply("Vamos a resolver el problema de reproducción. Comprueba tu conexión y que la fuente o proveedor esté activo en Ajustes. Si falla un vídeo, vuelve a su ficha y prueba otra fuente o enlace.")
        }
        when {
            listOf("abre iptv", "abrir iptv", "abre los canales", "ver canales", "television en directo").any { normalized.contains(it) } ->
                return AiLocalReply("Abro la sección IPTV para que puedas elegir un canal, VOD o serie.", action = AiLocalAction.OPEN_IPTV)
            listOf("abre ajustes", "abrir ajustes", "configuracion", "ajustes").any { normalized == it || normalized.startsWith("$it ") } ->
                return AiLocalReply("Abro los ajustes de D+.", action = AiLocalAction.OPEN_SETTINGS)
            listOf("cambiar perfil", "cambia de perfil", "otro perfil", "seleccionar perfil").any { normalized.contains(it) } ->
                return AiLocalReply("Abro la selección de perfiles.", action = AiLocalAction.SWITCH_PROFILE)
            normalized.contains("torbox") && listOf("usa", "usar", "cambia", "cambiar", "selecciona", "activa").any { normalized.contains(it) } ->
                return AiLocalReply("Cambio el servicio preferido a TorBox.", action = AiLocalAction.DEBRID_TORBOX)
            normalized.contains("real debrid") && listOf("usa", "usar", "cambia", "cambiar", "selecciona", "activa").any { normalized.contains(it) } ->
                return AiLocalReply("Cambio el servicio preferido a Real-Debrid.", action = AiLocalAction.DEBRID_RD)
            normalized.contains("premiumize") && listOf("usa", "usar", "cambia", "cambiar", "selecciona", "activa").any { normalized.contains(it) } ->
                return AiLocalReply("Cambio el servicio preferido a Premiumize.", action = AiLocalAction.DEBRID_PREMIUMIZE)
            normalized.contains("alldebrid") && listOf("usa", "usar", "cambia", "cambiar", "selecciona", "activa").any { normalized.contains(it) } ->
                return AiLocalReply("Cambio el servicio preferido a AllDebrid.", action = AiLocalAction.DEBRID_ALLDEBRID)
            normalized.contains("debrid link") && listOf("usa", "usar", "cambia", "cambiar", "selecciona", "activa").any { normalized.contains(it) } ->
                return AiLocalReply("Cambio el servicio preferido a Debrid-Link.", action = AiLocalAction.DEBRID_LINK)
            normalized.contains("offcloud") && listOf("usa", "usar", "cambia", "cambiar", "selecciona", "activa").any { normalized.contains(it) } ->
                return AiLocalReply("Cambio el servicio preferido a Offcloud.", action = AiLocalAction.DEBRID_OFFCLOUD)
        }
        val parsed = interpreter.interpret(query)
        val search = parsed.searchText.ifBlank { parsed.originalQuery }
        if (parsed.confidence < 0.7f && parsed.originalQuery.lowercase() in setOf("hola", "buenas", "hey", "que tal", "qué tal")) {
            return AiLocalReply("Soy el asistente de D+. Puedo ayudarte a buscar películas y series, descubrir contenido o resolver problemas de reproducción. ¿Qué necesitas?")
        }
        return when (parsed.intent) {
            AiIntent.SEARCH -> AiLocalReply(
                message = if (parsed.confidence >= 0.7f) "He entendido tu búsqueda. Voy a abrir los resultados con los filtros que he detectado."
                    else "Puedo buscarlo en el catálogo. Si el resultado no es exacto, indica el título o algún detalle más.",
                searchQuery = search.takeIf { it.isNotBlank() },
                action = AiLocalAction.SEARCH,
            )
            AiIntent.RECOMMEND -> AiLocalReply(
                message = if (parsed.constraints.genres.isNotEmpty()) "Busquemos títulos de " + parsed.constraints.genres.joinToString(", ") + ". Puedo aplicar esos criterios en la búsqueda."
                    else "Puedo ayudarte a descubrir algo nuevo. Indica un género, una serie o una película que te haya gustado.",
                searchQuery = search.takeIf { parsed.constraints.genres.isNotEmpty() && it.isNotBlank() },
                action = if (parsed.constraints.genres.isNotEmpty()) AiLocalAction.SEARCH else AiLocalAction.NONE,
            )
            AiIntent.CONTINUE_WATCHING -> AiLocalReply("Para retomar donde lo dejaste, abre «Seguir viendo» en Inicio. D+ conserva el progreso de reproducción de tu perfil.")
            AiIntent.HELP -> AiLocalReply("Vamos a resolverlo. Comprueba primero tu conexión y que la fuente o proveedor esté activo en Ajustes. Si falla un vídeo, vuelve a la ficha y prueba otra fuente o enlace.")
            AiIntent.UNKNOWN -> AiLocalReply("Soy el asistente de D+. Puedo ayudarte a buscar películas y series, descubrir contenido o resolver problemas de reproducción. ¿Qué necesitas?")
        }
    }
}