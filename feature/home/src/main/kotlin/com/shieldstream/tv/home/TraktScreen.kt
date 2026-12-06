package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface TraktUiState {
    data object Loading : TraktUiState
    data class Content(val rows: List<CatalogRow>, val connected: Boolean) : TraktUiState
    data class Error(val message: String) : TraktUiState
}

@HiltViewModel
class TraktViewModel @Inject constructor(
    private val repository: TraktRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<TraktUiState>(TraktUiState.Loading)
    val state: StateFlow<TraktUiState> = _state.asStateFlow()
    private var loaded = false

    fun load(force: Boolean = false) {
        if (loaded && !force && _state.value is TraktUiState.Content) return
        loaded = true
        viewModelScope.launch {
            _state.value = TraktUiState.Loading
            runCatching { repository.getTraktRows() }
                .onSuccess { _state.value = TraktUiState.Content(it, repository.isActiveProfileConnected) }
                .onFailure { _state.value = TraktUiState.Error(it.message ?: "No se pudo cargar Trakt") }
        }
    }
}

@Composable
fun TraktScreen(
    onItemClick: (CatalogItem) -> Unit,
    onBack: () -> Unit,
    viewModel: TraktViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { viewModel.load() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val current = state) {
        TraktUiState.Loading -> HomeSkeleton()
        is TraktUiState.Error -> HomeError(current.message, onRetry = { viewModel.load(force = true) })
        is TraktUiState.Content -> {
            if (current.rows.isEmpty()) {
                Box(Modifier.fillMaxSize().background(Color(0xFF08090D)), contentAlignment = Alignment.Center) {
                    Text(
                        if (current.connected) "Trakt no ha devuelto títulos ahora mismo." else "Conecta tu cuenta desde Perfil > Editar perfil > Trakt para ver tu seguimiento, listas e historial.",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 17.sp,
                    )
                }
            } else {
                RowsBrowser(
                    rows = current.rows,
                    onItemClick = onItemClick,
                    onRemoveContinue = {},
                    onExitTop = null,
                    onBack = onBack,
                    header = if (current.connected) "TRAKT" else "TRAKT · VINCULA TU CUENTA DESDE PERFIL",
                )
            }
        }
    }
}
