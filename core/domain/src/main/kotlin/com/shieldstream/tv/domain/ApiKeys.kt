package com.shieldstream.tv.domain

import com.shieldstream.tv.model.tr
import kotlinx.coroutines.flow.StateFlow

/**
 * Servicios que necesitan clave propia. Las claves se guardan cifradas en el dispositivo y se cambian
 * desde Ajustes (ya no van escritas en el código).
 */
enum class ApiService(
    val title: String,
    val keyName: String,
    val whereToGet: String,
    /** Página donde se saca la clave (QR de la guía de configuración). */
    val url: String,
    val usedFor: String,
    val required: Boolean,
    /** Servicio Debrid; se consulta en paralelo cuando el buscador admite varias cuentas. */
    val isDebrid: Boolean = false,
) {
    REAL_DEBRID(
        title = "Real-Debrid",
        keyName = tr("Token de API", "API token"),
        whereToGet = "real-debrid.com/apitoken",
        url = "https://real-debrid.com/apitoken",
        usedFor = tr("Reproduce las fuentes a máxima velocidad", "Plays sources at full speed"),
        required = true,
        isDebrid = true,
    ),
    TMDB(
        title = "TMDB",
        keyName = tr("Clave de API (v3)", "API key (v3)"),
        whereToGet = "themoviedb.org/settings/api",
        url = "https://www.themoviedb.org/settings/api",
        usedFor = tr("Catálogo, portadas, sinopsis, temporadas y edades", "Catalog, artwork, synopses, seasons and age ratings"),
        required = true,
    ),
    SUBDL(
        title = "SubDL",
        keyName = tr("Clave de API", "API key"),
        whereToGet = "subdl.com/panel/api",
        url = "https://subdl.com/panel/api",
        usedFor = tr("Más subtítulos externos", "More external subtitles"),
        required = false,
    ),
    /**
     * Cualquier addon de Stremio (AIOStreams, Comet, MediaFusion…). La "clave" es la URL del manifiesto.
     * Antes se llamaba "AIOStreams" y en el foro se entendía que solo valía ese addon.
     */
    AIOSTREAMS(
        title = tr("Addon de Stremio", "Stremio addon"),
        keyName = tr("URL del manifiesto del addon", "Addon manifest URL"),
        whereToGet = "aiostreams.elfhosted.com/stremio/configure",
        url = "https://aiostreams.elfhosted.com/stremio/configure",
        usedFor = tr(
            "Más fuentes: AIOStreams o cualquier addon de Stremio (pega la URL de su manifiesto; varios, separados por espacios)",
            "More sources: AIOStreams or any Stremio addon (paste its manifest URL; several, separated by spaces)",
        ),
        required = false,
    ),
    /** Configuración individual de PeLis: URL completa del manifest de cada instalación. */
    PELIS(
        title = "PeLis",
        keyName = tr("URL del manifiesto de PeLis", "PeLis manifest URL"),
        whereToGet = "pelis-addon.com",
        url = "https://pelis-addon.com",
        usedFor = tr("Catálogos y enlaces PeLis propios de este usuario", "This user's own PeLis catalogs and streams"),
        required = false,
    ),
    // Proveedores Debrid: las búsquedas compatibles consultan sus cuentas en paralelo.
    TORBOX(
        title = "TorBox",
        keyName = tr("Clave de API", "API key"),
        whereToGet = "torbox.app/settings",
        url = "https://torbox.app/settings",
        usedFor = tr("Usa la caché y descarga torrents si no están disponibles", "Uses cache and downloads torrents when they are not already available"),
        required = false,
        isDebrid = true,
    ),
    PREMIUMIZE(
        title = "Premiumize",
        keyName = tr("Clave de API", "API key"),
        whereToGet = "premiumize.me/account",
        url = "https://www.premiumize.me/account",
        usedFor = tr("Usa la caché y descarga torrents si no están disponibles", "Uses cache and downloads torrents when they are not already available"),
        required = false,
        isDebrid = true,
    ),
    ALLDEBRID(
        title = "AllDebrid",
        keyName = tr("Clave de API", "API key"),
        whereToGet = "alldebrid.com/apikeys",
        url = "https://alldebrid.com/apikeys/",
        usedFor = tr("Desbloquea enlaces y descarga magnets si hace falta", "Unlocks links and downloads magnets when needed"),
        required = false,
        isDebrid = true,
    ),
    DEBRID_LINK(
        title = "Debrid-Link",
        keyName = tr("Clave de API", "API key"),
        whereToGet = "debrid-link.com/webapp/apikey",
        url = "https://debrid-link.com/webapp/apikey",
        usedFor = tr("Desbloquea enlaces hoster y descarga torrents en la seedbox", "Unlocks hoster links and downloads torrents to the seedbox"),
        required = false,
        isDebrid = true,
    ),
    TELEGRAM(
        title = "D+ Streaming",
        keyName = tr("Clave de acceso del servidor", "Server access key"),
        whereToGet = "Servidor D+ Streaming",
        url = "https://daltontv.duckdns.org",
        usedFor = tr("Fuente de películas y series almacenadas en Telegram", "Source for movies and series stored in Telegram"),
        required = false,
    ),
    OFFCLOUD(
        title = "Offcloud",
        keyName = tr("Clave de API", "API key"),
        whereToGet = tr("offcloud.com (Cuenta → API key)", "offcloud.com (Account → API key)"),
        url = "https://offcloud.com/#/account",
        usedFor = tr("Usa la caché y descarga torrents o enlaces hoster si hace falta", "Uses cache and downloads torrents or hoster links when needed"),
        required = false,
        isDebrid = true,
    ),
}

/** Resultado de probar una clave contra su servicio. */
sealed interface KeyCheck {
    /** [detail]: información extra para mostrar (p. ej. usuario y días de Premium en Real-Debrid). */
    data class Valid(val detail: String? = null) : KeyCheck
    data class Invalid(val message: String) : KeyCheck
}

interface ApiKeysRepository {
    /** Clave actual de cada servicio (null = sin configurar). */
    val keys: StateFlow<Map<ApiService, String?>>

    /** Guarda (o borra con null) la clave. No la comprueba: para eso está [check]. */
    suspend fun set(service: ApiService, value: String?)

    /** Prueba la clave contra el servicio, sin guardarla. */
    suspend fun check(service: ApiService, value: String): KeyCheck
}
