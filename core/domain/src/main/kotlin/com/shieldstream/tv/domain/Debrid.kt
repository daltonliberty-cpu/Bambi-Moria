package com.shieldstream.tv.domain

import com.shieldstream.tv.model.tr

/**
 * Servicios Debrid que D+ puede utilizar. Las búsquedas de Torrentio y Comet consultan en paralelo
 * todas las cuentas que tengan clave guardada; los buscadores de magnets mantienen sus rutas nativas
 * cuando no ofrecen integración multi-cuenta. Los resolvers nativos cubren además TorBox, Premiumize, Offcloud y Debrid-Link.
 *
 * [torrentioKey] y [shortName] son los identificadores que usan Torrentio y Comet.
 */
enum class DebridService(
    val title: String,
    val torrentioKey: String,
    val shortName: String,
    val apiService: ApiService,
) {
    REAL_DEBRID("Real-Debrid", "realdebrid", "RD", ApiService.REAL_DEBRID),
    TORBOX("TorBox", "torbox", "TB", ApiService.TORBOX),
    PREMIUMIZE("Premiumize", "premiumize", "PM", ApiService.PREMIUMIZE),
    ALLDEBRID("AllDebrid", "alldebrid", "AD", ApiService.ALLDEBRID),
    DEBRID_LINK("Debrid-Link", "debridlink", "DL", ApiService.DEBRID_LINK),
    OFFCLOUD("Offcloud", "offcloud", "OC", ApiService.OFFCLOUD),
    ;

    /** true = admite búsquedas configuradas por servicio en Torrentio/Comet (todos menos Real-Debrid). */
    val viaTorrentio: Boolean get() = this != REAL_DEBRID

    companion object {
        fun of(service: ApiService): DebridService? = entries.firstOrNull { it.apiService == service }
    }
}

/**
 * Real-Debrid rechaza el torrent al añadirlo (451, error_code 35: bloqueado por derechos de autor). Es instantáneo
 * y no deja nada en la cuenta, así que el reproductor no lo cuenta como intento (ver PlayerViewModel).
 */
class TorrentBlockedException(message: String) : IllegalStateException(message)

/** Resultado de pedir a Torrentio el enlace directo de una fuente. */
sealed interface DebridLink {
    data class Ready(val url: String) : DebridLink

    /** [notCached] = el problema es de esta fuente (no estaba en caché, RAR…): conviene probar otra. */
    data class Problem(val message: String, val notCached: Boolean) : DebridLink
}

/** Convierte un enlace /resolve/ de Torrentio en el enlace directo del servicio debrid. */
interface TorrentioLinkResolver {
    suspend fun resolve(url: String, service: String): DebridLink
}

/**
 * Buscadores de fuentes (addons de Stremio). Se consultan a la vez los activados en Ajustes y en "Fuentes" sale
 * una sección por buscador. Los que devuelven magnets se contrastan con todas las cuentas Debrid configuradas:
 * Torrentio genera enlaces específicos por cuenta y los demás usan el resolver nativo del proveedor asignado.
 */
enum class SourceProvider(val title: String, val baseUrl: String?, val torrentioStyle: Boolean) {
    PEERFLIX("Peerflix", "https://addon.peerflix.mov", false),
    TORRENTIO("Torrentio", "https://torrentio.strem.fun", true),
    /**
     * Addon de Stremio en español: DonTorrent, MejorTorrent, Wolfmax4k… (castellano de verdad) y algo en inglés.
     * Los magnets se contrastan con todas las cuentas Debrid mediante Torrentio; si no hay coincidencia,
     * se asigna una cuenta configurada y se usa su resolver nativo para descargar si hace falta.
     */
    // KnightCrawler (ElfHosted) y ThePirateBay+ se probaron en la Shield (24-oct-2026) y no responden como addon
    // (HTML, dominio inexistente): fuera. Cualquier otro va por el addon propio.
    /** Buscadores propios: consultan la web y contrastan los hashes encontrados con todas las cuentas Debrid. */
    /** Metabuscador (1337x, TPB, Nyaa, TorrentGalaxy…): el equivalente a los scrapers de CocoScrapers en uno. */
    KNABEN("Knaben", "https://api.knaben.org", false),
    THEPIRATEBAY("The Pirate Bay", "https://apibay.org", false),
    // Mismas webs y búsquedas que CocoScrapers (Umbrella, Kodi) v1.0.32: los enlaces magnet de la página de resultados.
    // Bitsearch: el operador lo bloquea por DNS (127.0.0.1) y por la otra IP de Cloudflare da 403: fuera (25-oct-2026).
    // TorrentGalaxy (ya no pone magnets en la lista) y EZTV (403, Cloudflare) se quitaron el 25-oct-2026.
    /** Solo anime (con otros títulos mezclaba, p. ej., "Lupin III" en "Lupin"). */
    NYAA("Nyaa", "https://nyaa.si", false),
    /** Comet se consulta una vez por cada cuenta Debrid configurada. */
    COMET("Comet", "https://comet.elfhosted.com", false),
    /** Addon propio del usuario (AIOStreams, Comet, MediaFusion…): su URL en Ajustes → Otros servicios. */
    AIOSTREAMS(tr("Addon de Stremio", "Stremio addon"), null, false),
    ;

    /** Sección en Fuentes y en Ajustes: los buscadores propios van todos juntos bajo "The Pirate Bay". */
    val section: String get() = when (this) {
        TORRENTIO, PEERFLIX, AIOSTREAMS -> title
        else -> "The Pirate Bay"
    }
}

/** Desbloquea enlaces HTTP de alojamientos mediante la API oficial de AllDebrid. */
interface AllDebridLinkResolver {
    suspend fun resolve(url: String): String
}


/** Resuelve torrents de Peerflix y The Pirate Bay mediante la API propia de AllDebrid. */
interface AllDebridMagnetResolver {
    suspend fun resolve(source: com.shieldstream.tv.model.StreamSource): String
    suspend fun resolvePelis(url: String): String
}


/** Añade un magnet o enlace a la seedbox Debrid-Link y espera a que sus archivos estén listos. */
interface DebridLinkMagnetResolver {
    suspend fun resolve(source: com.shieldstream.tv.model.StreamSource): String
    suspend fun resolveHoster(url: String, source: com.shieldstream.tv.model.StreamSource): String
}
