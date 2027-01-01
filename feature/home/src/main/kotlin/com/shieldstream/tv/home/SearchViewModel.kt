package com.shieldstream.tv.home

import com.shieldstream.tv.model.tr
import com.shieldstream.tv.ai.AiQueryInterpreter
import com.shieldstream.tv.ai.AiQueryInterpretation
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SearchUiState {
    data object Loading : SearchUiState
    data class Suggestions(val items: List<CatalogItem>) : SearchUiState
    data class Results(val query: String, val items: List<CatalogItem>) : SearchUiState
    data class Empty(val query: String) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    /** Distribución del teclado en pantalla (se recuerda): QWERTY o alfabético. */
    val qwerty: StateFlow<Boolean> = settings.searchQwerty.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun toggleKeyboardLayout() {
        viewModelScope.launch { settings.setSearchQwerty(!qwerty.value) }
    }

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    // Offline-first interpretation: never blocks the existing catalogue search.
    private val aiQueryInterpreter = AiQueryInterpreter()
    private val _aiInterpretation = MutableStateFlow(aiQueryInterpreter.interpret(""))
    val aiInterpretation: StateFlow<AiQueryInterpretation> = _aiInterpretation.asStateFlow()

    private val _uiState = MutableStateFlow<SearchUiState>(SearchUiState.Loading)
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var suggestions: List<CatalogItem> = emptyList()
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            suggestions = runCatching { catalogRepository.trending() }.getOrDefault(emptyList())
            if (_query.value.isBlank()) _uiState.value = SearchUiState.Suggestions(suggestions)
        }
    }

    fun type(char: Char) = setQuery(_query.value + char)

    fun backspace() = setQuery(_query.value.dropLast(1))

    fun clear() = setQuery("")

    /** Texto completo (teclado del sistema / dictado por voz). */
    fun setQuery(value: String) {
        _query.value = value
        _aiInterpretation.value = aiQueryInterpreter.interpret(value)
        searchJob?.cancel()
        val q = value.trim()
        if (q.length < 2) {
            _uiState.value = SearchUiState.Suggestions(suggestions)
            return
        }
        // Debounce: no se lanza una búsqueda por cada tecla del teclado en pantalla.
        searchJob = viewModelScope.launch {
            delay(450)
            _uiState.value = SearchUiState.Loading
            try {
                val interpretation = _aiInterpretation.value
                val candidates = if (interpretation.searchText.length >= 2) {
                    catalogRepository.search(interpretation.searchText)
                } else {
                    catalogRepository.trending()
                }
                val items = candidates.filter { item ->
                    val typeMatches = when (interpretation.mediaType) {
                        com.shieldstream.tv.ai.AiMediaType.MOVIE -> item.type == com.shieldstream.tv.model.MediaType.MOVIE
                        com.shieldstream.tv.ai.AiMediaType.SERIES -> item.type == com.shieldstream.tv.model.MediaType.SERIES
                        else -> true
                    }
                    val yearMatches = item.year?.let { year ->
                        (interpretation.constraints.yearFrom == null || year >= interpretation.constraints.yearFrom) &&
                            (interpretation.constraints.yearTo == null || year <= interpretation.constraints.yearTo)
                    } ?: (interpretation.constraints.yearFrom == null && interpretation.constraints.yearTo == null)
                    val genreMatches = interpretation.constraints.genres.isEmpty() ||
                        interpretation.constraints.genres.any { requested ->
                            item.genres.any { actual -> actual.contains(requested, ignoreCase = true) }
                        }
                    typeMatches && yearMatches && genreMatches
                }
                // No publicar resultados si el usuario ya ha cambiado la consulta.
                if (_query.value.trim() == q) {
                    _uiState.value = if (items.isEmpty()) SearchUiState.Empty(q) else SearchUiState.Results(q, items)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // La cancelación es normal al escribir otra letra; nunca debe convertirse en un error visible.
                throw cancelled
            } catch (e: Exception) {
                if (_query.value.trim() == q) {
                    _uiState.value = SearchUiState.Error(e.message ?: tr("Error en la búsqueda", "Search error"))
                }
            }
        }
    }
}
