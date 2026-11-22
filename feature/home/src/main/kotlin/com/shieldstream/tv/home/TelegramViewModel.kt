package com.shieldstream.tv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.TelegramCatalogRepository
import com.shieldstream.tv.model.CatalogItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TelegramUiState(
    val items: List<CatalogItem> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class TelegramViewModel @Inject constructor(
    private val repository: TelegramCatalogRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(TelegramUiState(loading = true))
    val state: StateFlow<TelegramUiState> = _state.asStateFlow()
    private var offset = 0
    private var loading = false
    private val pageSize = 48

    init { loadMore() }

    fun loadMore() {
        if (loading || (_state.value.items.isNotEmpty() && offset >= _state.value.total)) return
        loading = true
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repository.catalog(pageSize, offset) }
                .onSuccess { page ->
                    offset = page.offset + page.items.size
                    _state.value = TelegramUiState(
                        items = (_state.value.items + page.items).distinctBy { it.id },
                        total = page.total,
                        loading = false,
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(loading = false, error = error.message ?: "No se pudo cargar Telegram")
                }
            loading = false
        }
    }

    fun retry() {
        if (_state.value.items.isEmpty()) {
            offset = 0
            loadMore()
        } else {
            loadMore()
        }
    }
}
