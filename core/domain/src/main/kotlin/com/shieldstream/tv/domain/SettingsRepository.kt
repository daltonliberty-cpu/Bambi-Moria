package com.shieldstream.tv.domain

import com.shieldstream.tv.model.AppLanguage
import kotlinx.coroutines.flow.Flow

/** Resolución preferida para ordenar fuentes. AUTO usa la capacidad detectada del display. */
enum class ResolutionPreference { AUTO, UHD_4K, FHD_1080, HD_720, SD }

/** Calidad solicitada por el usuario; AUTO se resuelve con las capacidades detectadas del display. */
fun ResolutionPreference.requestedQuality(): com.shieldstream.tv.model.Quality? = when (this) {
    ResolutionPreference.AUTO -> null
    ResolutionPreference.UHD_4K -> com.shieldstream.tv.model.Quality.UHD_2160
    ResolutionPreference.FHD_1080 -> com.shieldstream.tv.model.Quality.FHD_1080
    ResolutionPreference.HD_720 -> com.shieldstream.tv.model.Quality.HD_720
    ResolutionPreference.SD -> com.shieldstream.tv.model.Quality.SD
}

/** Nunca prioriza una calidad superior a la resolución máxima detectada del display. */
fun ResolutionPreference.effectiveQuality(maxDisplayQuality: com.shieldstream.tv.model.Quality): com.shieldstream.tv.model.Quality =
    requestedQuality()?.let { requested ->
        if (requested.rank > maxDisplayQuality.rank) maxDisplayQuality else requested
    } ?: maxDisplayQuality

/**
 * Persistencia segura de la configuración de la app (token RD, proveedor de catálogo).
 */
interface SettingsRepository {
    val resolutionPreference: Flow<ResolutionPreference>
    suspend fun setResolutionPreference(preference: ResolutionPreference)
    val token: Flow<String?>
    suspend fun setToken(token: String?)

    val catalogProvider: Flow<CatalogProvider>
    suspend fun setCatalogProvider(provider: CatalogProvider)

    /** Máximo buffer del reproductor en segundos (50..100). */
    val maxBufferSeconds: Flow<Int>
    suspend fun setMaxBufferSeconds(seconds: Int)

    /** ◀▶ en el reproductor: true = búsqueda con miniaturas; false = saltos directos de 10 s (como antes). */
    val seekThumbnails: Flow<Boolean>
    suspend fun setSeekThumbnails(enabled: Boolean)

    /** Idioma de la app. Es fijo mientras la app está abierta: tras [setLanguage] hay que reiniciarla. */
    val language: AppLanguage
    suspend fun setLanguage(language: AppLanguage)

    /** "Castellano primero": las fuentes con audio en español arriba. Por defecto, sí si la app está en español. */
    val spanishFirst: Flow<Boolean>
    suspend fun setSpanishFirst(enabled: Boolean)

    /** Panel de Fuentes: enseñar solo las que dicen traer audio en español (botón del propio panel). */
    val spanishOnlySources: Flow<Boolean>
    suspend fun setSpanishOnlySources(enabled: Boolean)

    /** Series: tarjeta "Siguiente episodio" en los créditos y paso automático al terminar (por defecto, sí). */
    val autoNextEpisode: Flow<Boolean>
    suspend fun setAutoNextEpisode(enabled: Boolean)

    /** Teclado de Buscar: true = QWERTY; false = alfabético (ABC…), el de siempre. */
    val searchQwerty: Flow<Boolean>
    suspend fun setSearchQwerty(enabled: Boolean)

    /** Botones de categoría del Inicio OCULTOS (por nombre de Category). Vacío = se ven todos. */
    val hiddenCategories: Flow<Set<String>>
    suspend fun setHiddenCategories(names: Set<String>)

    /** Plataformas de streaming ocultas en la botonera del Inicio (IDs de TMDB). */
    val hiddenWatchPlatforms: Flow<Set<Int>>
    suspend fun setHiddenWatchPlatforms(ids: Set<Int>)

    /** Buscadores de fuentes activados (por defecto, todos). */
    val sourceProviders: Flow<Set<SourceProvider>>
    suspend fun setSourceProviders(providers: Set<SourceProvider>)

    /** Servicio debrid en uso (Real-Debrid por defecto). */
    val debridService: Flow<DebridService>
    suspend fun setDebridService(service: DebridService)

    /** Mostrar la pestaña IPTV experimental (oculta por defecto). */
    val showIptv: Flow<Boolean>
    suspend fun setShowIptv(enabled: Boolean)
}
