package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.WatchPlatformRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.WatchPlatform
import com.shieldstream.tv.model.WatchPlatformCatalog
import com.shieldstream.tv.ui.component.onBackKey
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface WatchPlatformUiState {
    data object Loading : WatchPlatformUiState
    data class Error(val message: String) : WatchPlatformUiState
    data class Content(val catalog: WatchPlatformCatalog) : WatchPlatformUiState
}

@Composable
fun WatchPlatformScreen(
    platform: WatchPlatform,
    filter: HomeFilter,
    onItemClick: (CatalogItem) -> Unit,
    onBack: () -> Unit,
    viewModel: WatchPlatformViewModel = hiltViewModel(key = "watch_platform_${platform.id}_${filter.name}"),
) {
    var inRows by rememberSaveable(platform.id, filter) { mutableStateOf(false) }
    LaunchedEffect(platform, filter) { viewModel.load(platform, filter) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Color.Black).onBackKey(enabled = true) {
        if (inRows && state is WatchPlatformUiState.Content && (state as WatchPlatformUiState.Content).catalog.featured.isNotEmpty()) inRows = false
        else onBack()
    }) {
        when (val current = state) {
            WatchPlatformUiState.Loading -> HomeSkeleton()
            is WatchPlatformUiState.Error -> HomeError(current.message, onRetry = { viewModel.load(platform, filter, force = true) })
            is WatchPlatformUiState.Content -> {
                val catalog = current.catalog
                if (inRows || catalog.featured.isEmpty()) {
                    if (catalog.rows.isEmpty()) {
                        HomeError("No hay títulos de ${platform.name} disponibles ahora mismo en España.", onRetry = { viewModel.load(platform, filter, force = true) })
                    } else {
                        RowsBrowser(
                            rows = catalog.rows,
                            onItemClick = onItemClick,
                            onRemoveContinue = {},
                            onExitTop = if (catalog.featured.isEmpty()) null else ({ inRows = false }),
                            onBack = { if (catalog.featured.isNotEmpty()) inRows = false else onBack() },
                            header = "${platform.name} · JustWatch",
                        )
                    }
                } else {
                    val heroRequester = remember(platform.id) { FocusRequester() }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(Color(0xFF111114))
                            .onBackKey(enabled = true) { onBack() },
                    ) {
                        Text(
                            text = platform.name,
                            color = Color.White,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth().padding(start = 36.dp, top = 16.dp, bottom = 12.dp),
                        )
                        Text(
                            text = "Disponibilidad en España: JustWatch · TMDB",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 36.dp, bottom = 8.dp),
                        )
                        FeaturedCarousel(
                            items = catalog.featured,
                            onOpen = onItemClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 28.dp, vertical = 4.dp)
                                .focusRequester(heroRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && catalog.rows.isNotEmpty()) {
                                        inRows = true
                                        true
                                    } else false
                                },
                        )
                        Text(
                            text = "▼  ${catalog.rows.firstOrNull()?.title.orEmpty()}",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 15.sp,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp),
                        )
                    }
                    LaunchedEffect(platform.id, catalog.featured) { runCatching { heroRequester.requestFocus() } }
                }
            }
        }
    }
}

@HiltViewModel
class WatchPlatformViewModel @Inject constructor(
    private val repository: WatchPlatformRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow<WatchPlatformUiState>(WatchPlatformUiState.Loading)
    val uiState: StateFlow<WatchPlatformUiState> = _uiState.asStateFlow()
    private var loadedKey: String? = null

    fun load(platform: WatchPlatform, filter: HomeFilter, force: Boolean = false) {
        val key = "${platform.id}_${filter.name}"
        if (!force && loadedKey == key && _uiState.value is WatchPlatformUiState.Content) return
        loadedKey = key
        viewModelScope.launch {
            _uiState.value = WatchPlatformUiState.Loading
            runCatching { repository.getPlatformCatalog(platform, filter) }
                .onSuccess { _uiState.value = WatchPlatformUiState.Content(it) }
                .onFailure { _uiState.value = WatchPlatformUiState.Error(it.message ?: "Error cargando ${platform.name}") }
        }
    }
}
