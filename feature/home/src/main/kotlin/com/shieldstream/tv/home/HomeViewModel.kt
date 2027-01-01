package com.shieldstream.tv.home

import com.shieldstream.tv.model.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.PelisCatalogRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.ContinueEntry
import com.shieldstream.tv.domain.ContinueWatching
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.domain.WatchPlatformRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.domain.IptvRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.ContinueInfo
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.model.WatchPlatform
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

sealed interface HomeUiState {
    data object Loading : HomeUiState
    data class Error(val message: String) : HomeUiState
    data class Content(val rows: List<CatalogRow>, val featured: List<FeaturedItem> = emptyList()) : HomeUiState
}

private data class ForYouInput(
    val filter: HomeFilter,
    val progress: Map<String, com.shieldstream.tv.model.WatchProgress>,
    val saved: List<com.shieldstream.tv.domain.MyListEntry>,
    val catalog: HomeUiState,
)

/** Una instancia por pestaña (Inicio / Series / Películas): ver `hiltViewModel(key = …)` en HomeScreen. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val pelisCatalogRepository: PelisCatalogRepository,
    private val watchProgress: WatchProgressRepository,
    settings: SettingsRepository,
    private val watchPlatformRepository: WatchPlatformRepository,
    private val traktRepository: TraktRepository,
    private val iptvRepository: IptvRepository,
    myList: MyListRepository,
    profiles: com.shieldstream.tv.domain.ProfileRepository,
) : ViewModel() {

    /** Perfil infantil: la portada solo enseña las categorías para niños (las filas ya vienen filtradas). */
    val kidsProfile: Boolean = profiles.active.value.kids

    /** Categorías ocultas en Ajustes (nombres). Aparte del UiState: cambiarlas no recarga las filas. */
    val hiddenCategories: StateFlow<Set<String>> = settings.hiddenCategories
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val hiddenWatchPlatforms: StateFlow<Set<Int>> = settings.hiddenWatchPlatforms
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    private val _watchPlatforms = MutableStateFlow<List<WatchPlatform>>(emptyList())
    val watchPlatforms: StateFlow<List<WatchPlatform>> = _watchPlatforms

    /** Filas del catálogo (TMDB): se cargan una vez por pestaña. */
    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)

    /** Fila "Seguir viendo" (0 o 1 filas). null = aún calculándose: la Home espera para no mover las filas. */
    private val continueRows = MutableStateFlow<List<CatalogRow>?>(null)
    private val filterFlow = MutableStateFlow<HomeFilter?>(null)

    /** Fila "Mi lista" (0 o 1). null = aún calculándose (como "Seguir viendo", para no mover las filas). */
    private val myListRows = MutableStateFlow<List<CatalogRow>?>(null)

    /** Recomendaciones calculadas localmente; no bloquean la carga del resto de Inicio. */
    private val forYouRows = MutableStateFlow<List<CatalogRow>>(emptyList())

    val uiState: StateFlow<HomeUiState> = combine(_uiState, continueRows, myListRows, forYouRows) { catalog, continueRow, listRow, forYouRow ->
        when {
            catalog !is HomeUiState.Content -> catalog
            continueRow == null || listRow == null -> HomeUiState.Loading
            filterFlow.value == HomeFilter.ALL -> catalog.copy(rows = catalog.rows.take(2) + continueRow + listRow + forYouRow + catalog.rows.drop(2))
            else -> catalog.copy(rows = continueRow + listRow + catalog.rows)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState.Loading)

    private var loadedFilter: HomeFilter? = null

    init {
        viewModelScope.launch {
            _watchPlatforms.value = runCatching { watchPlatformRepository.getPlatforms("ES") }.getOrDefault(emptyList())
        }
        // Se recalcula cada vez que cambia el progreso (p. ej. al volver del reproductor).
        viewModelScope.launch {
            combine(filterFlow.filterNotNull(), watchProgress.progress) { filter, all ->
                ContinueWatching.entries(all, filter)
            }
                .distinctUntilChanged()
                .mapLatest { entries -> listOfNotNull(buildContinueRow(entries)) }
                .collect { continueRows.value = it }
        }
        // "Para ti": afinidad de géneros calculada en el dispositivo a partir del historial del perfil.
        // En perfiles infantiles no se muestra: el catálogo combinado incluye fuentes externas sin
        // clasificación infantil verificable, así que es más seguro no recomendar que arriesgarse.
        viewModelScope.launch {
            combine(filterFlow.filterNotNull(), watchProgress.progress, myList.entries, _uiState) { filter, progress, saved, catalog ->
                ForYouInput(filter, progress, saved, catalog)
            }
                .mapLatest { input ->
                    if (input.filter != HomeFilter.ALL || kidsProfile || input.catalog !is HomeUiState.Content) emptyList()
                    else buildForYouRow(input.catalog.rows, input.progress, input.saved)
                }
                .collect { forYouRows.value = it }
        }
        // "Mi lista": en su pestaña (películas o series); se rehace al añadir o quitar desde la ficha.
        viewModelScope.launch {
            combine(filterFlow.filterNotNull(), myList.entries) { filter, entries ->
                entries.filter {
                    when (filter) {
                        HomeFilter.ALL -> true
                        HomeFilter.MOVIES -> it.type == MediaType.MOVIE
                        HomeFilter.TV -> it.type == MediaType.TV
                    }
                }.take(MY_LIST_MAX)
            }
                .distinctUntilChanged()
                .mapLatest { entries -> listOfNotNull(buildMyListRow(entries)) }
                .collect { myListRows.value = it }
        }
    }

    /** Mantener OK sobre una tarjeta de "Seguir viendo". */
    fun removeFromContinue(item: CatalogItem) {
        ContinueWatching.keysToRemove(watchProgress.progress.value, item.type, item.id)
            .forEach(watchProgress::clear)
    }

    private suspend fun buildForYouRow(
        rows: List<CatalogRow>,
        progress: Map<String, com.shieldstream.tv.model.WatchProgress>,
        saved: List<com.shieldstream.tv.domain.MyListEntry>,
    ): List<CatalogRow> {
        val historyIds = progress.entries
            .sortedByDescending { it.value.updatedAt }
            .mapNotNull { (key, _) ->
                when {
                    key.startsWith("movie:") -> MediaType.MOVIE to key.removePrefix("movie:")
                    key.startsWith("tv:") -> MediaType.TV to key.removePrefix("tv:").substringBefore(':')
                    else -> null
                }
            }
            .distinctBy { "${it.first.name}_${it.second}" }
            .take(FOR_YOU_HISTORY_MAX)

        if (historyIds.isEmpty()) return emptyList()

        val history = coroutineScope {
            historyIds.map { (type, id) ->
                async {
                    withTimeoutOrNull(4_000) {
                        runCatching { catalogRepository.getItem(type, id) }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (history.none { it.genres.isNotEmpty() }) return emptyList()

        val excluded = progress.keys.mapNotNull(ForYouRanker::catalogKeyFromProgressKey).toMutableSet()
        saved.forEach { excluded += it.key }
        val candidates = rows.asSequence()
            .flatMap { it.items.asSequence() }
            .filter { it.type == MediaType.MOVIE || it.type == MediaType.TV }
            .toList()
        val recommendations = ForYouRanker.recommend(history, candidates, excluded, FOR_YOU_MAX)
        if (recommendations.isEmpty()) return emptyList()

        return listOf(
            CatalogRow(
                id = FOR_YOU_ROW_ID,
                title = tr("Para ti · IA", "For you · AI"),
                items = recommendations,
            ),
        )
    }

    private suspend fun buildContinueRow(entries: List<ContinueEntry>): CatalogRow? {
        if (entries.isEmpty()) return null
        val loaded = coroutineScope {
            entries.map { entry ->
                async {
                    // Sin red o TMDB lento: ese título no sale, pero la Home no se queda esperando.
                    val item = withTimeoutOrNull(5_000) {
                        runCatching { catalogRepository.getItem(entry.type, entry.id) }.getOrNull()
                    }
                    item?.let { entry to it }
                }
            }.awaitAll().filterNotNull()
        }
        if (loaded.isEmpty()) return null
        return CatalogRow(
            id = CONTINUE_ROW_ID,
            title = tr("Seguir viendo", "Continue watching"),
            items = loaded.map { it.second },
            style = RowStyle.CONTINUE,
            progress = loaded.associate { (entry, item) ->
                item.key to ContinueInfo(entry.progress.fraction, labelFor(entry))
            },
        )
    }

    private suspend fun buildMyListRow(entries: List<com.shieldstream.tv.domain.MyListEntry>): CatalogRow? {
        if (entries.isEmpty()) return null
        val items = coroutineScope {
            entries.map { e ->
                async { withTimeoutOrNull(5_000) { runCatching { catalogRepository.getItem(e.type, e.id) }.getOrNull() } }
            }.awaitAll().filterNotNull()
        }
        if (items.isEmpty()) return null
        return CatalogRow(id = MY_LIST_ROW_ID, title = tr("Mi lista", "My list"), items = items)
    }

    private fun labelFor(entry: ContinueEntry): String {
        val remaining = formatRemaining(entry.progress.remainingMs)
        return if (entry.type == MediaType.TV) tr("T${entry.season}:E${entry.episode} · $remaining", "S${entry.season}:E${entry.episode} · $remaining") else tr("Quedan $remaining", "$remaining left")
    }

    private fun formatRemaining(ms: Long): String {
        val totalMin = ((ms + 59_999) / 60_000).toInt()
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }

    private companion object {
        const val CONTINUE_ROW_ID = "continue_watching"
        const val MY_LIST_ROW_ID = "my_list"
        const val MY_LIST_MAX = 40
        const val FOR_YOU_HISTORY_MAX = 25
        const val FOR_YOU_MAX = 15
        const val FOR_YOU_ROW_ID = "for_you_ai"
    }

    /**
     * Con el Inicio ya en pantalla, carga en segundo plano Series y Películas (quedan en la caché del
     * repositorio): al cambiar de pestaña aparecen al instante en vez de mostrar la pantalla de carga.
     */
    private fun prefetchOtherTabs() {
        viewModelScope.launch {
            delay(1_500) // primero que el Inicio termine de descargar sus imágenes
            for (other in listOf(HomeFilter.TV, HomeFilter.MOVIES)) {
                coroutineScope {
                    launch { runCatching { catalogRepository.getFeatured(other) } }
                    runCatching { catalogRepository.getHome(other) }
                }
            }
        }
    }

    /** Idempotente: al volver del detalle no se recarga el catálogo. */
    fun load(filter: HomeFilter, force: Boolean = false) {
        filterFlow.value = filter
        if (!force && loadedFilter == filter && _uiState.value is HomeUiState.Content) return
        loadedFilter = filter
        viewModelScope.launch {
            _uiState.value = HomeUiState.Loading
            // Portada semanal en paralelo; si falla, el Inicio sale igual (sin portada).
            val featured = async { runCatching { catalogRepository.getFeatured(filter) }.getOrDefault(emptyList()) }
            if (filter == HomeFilter.ALL) {
                // Orden de Inicio: Top 10, novedades generales de streaming en España y, al final,
                // únicamente los dos carruseles de añadidos de PeLis.
                val (traktTopRows, platformNewRows, pelisAddedRows, iptvRows) = coroutineScope {
                    val trakt = async {
                        withTimeoutOrNull(25_000) {
                            runCatching { traktRepository.getTraktRows().filter { it.style == RowStyle.TOP10 }.take(2) }
                                .getOrDefault(emptyList())
                        }.orEmpty()
                    }
                    val platforms = async {
                        withTimeoutOrNull(35_000) {
                            runCatching {
                                catalogRepository.getHome(HomeFilter.ALL).filter {
                                    it.id == "es_new_movies" || it.id == "es_new_tv"
                                }
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                    }
                    val pelis = async {
                        withTimeoutOrNull(20_000) {
                            runCatching { pelisCatalogRepository.loadCatalogs() }.getOrNull()?.let { catalogs ->
                                listOf(
                                    CatalogRow("pelis_added_movies", "Películas añadidas · PeLis", catalogs.addedMovies),
                                    CatalogRow("pelis_added_series", "Series añadidas · PeLis", catalogs.addedSeries),
                                ).filter { it.items.isNotEmpty() }
                            }
                        }.orEmpty()
                    }
                    val iptv = async {
                        withTimeoutOrNull(35_000) {
                            coroutineScope {
                                val vod = async { runCatching { iptvRepository.getVodItems() }.getOrDefault(emptyList()) }
                                val series = async { runCatching { iptvRepository.getSeriesItems() }.getOrDefault(emptyList()) }
                                buildList {
                                    val vodItems = vod.await().take(40).map { item ->
                                        CatalogItem(
                                            id = "iptv_vod_${item.id}", imdbId = null, type = MediaType.MOVIE,
                                            title = item.name, overview = item.plot.orEmpty(), posterUrl = item.posterUrl,
                                            backdropUrl = null, year = item.year?.take(4)?.toIntOrNull(),
                                            rating = item.rating?.toFloatOrNull(),
                                        )
                                    }
                                    val seriesItems = series.await().take(40).map { item ->
                                        CatalogItem(
                                            id = "iptv_series_${item.id}", imdbId = null, type = MediaType.TV,
                                            title = item.name, overview = item.plot.orEmpty(), posterUrl = item.posterUrl,
                                            backdropUrl = null, year = item.year?.take(4)?.toIntOrNull(),
                                            rating = item.rating?.toFloatOrNull(),
                                        )
                                    }
                                    if (vodItems.isNotEmpty()) add(CatalogRow("iptv_new_movies", "Novedades IPTV · Películas", vodItems))
                                    if (seriesItems.isNotEmpty()) add(CatalogRow("iptv_new_series", "Novedades IPTV · Series", seriesItems))
                                }
                            }
                        }.orEmpty()
                    }
                    listOf(trakt.await(), platforms.await(), pelis.await(), iptv.await())
                }
                val homeRows = traktTopRows + platformNewRows + iptvRows + pelisAddedRows
                _uiState.value = if (homeRows.isEmpty()) {
                    HomeUiState.Error(tr("No se pudieron cargar los apartados de Inicio.", "Couldn't load the Home sections."))
                } else {
                    HomeUiState.Content(homeRows, featured.await())
                }
                prefetchOtherTabs()
            } else {
                runCatching { catalogRepository.getHome(filter) }
                    .onSuccess { rows ->
                        _uiState.value = if (rows.isEmpty()) {
                            HomeUiState.Error(tr("No se pudo cargar el catálogo. Revisa la conexión.", "Couldn't load the catalog. Check your connection."))
                        } else {
                            HomeUiState.Content(rows, featured.await())
                        }
                    }
                    .onFailure { e ->
                        _uiState.value = HomeUiState.Error(e.message ?: tr("Error cargando el catálogo", "Error loading the catalog"))
                    }
            }
        }
    }
}
