package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.PelisCatalogRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.ui.component.CatalogCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PelisUiState(
    val addedMovies: List<CatalogItem> = emptyList(),
    val addedSeries: List<CatalogItem> = emptyList(),
    val newMovies: List<CatalogItem> = emptyList(),
    val newSeries: List<CatalogItem> = emptyList(),
    val discovery: List<CatalogItem> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

@HiltViewModel
class PelisViewModel @Inject constructor(private val repository: PelisCatalogRepository) : ViewModel() {
    private val _state = MutableStateFlow(PelisUiState())
    val state: StateFlow<PelisUiState> = _state.asStateFlow()
    private var originalDiscovery: List<CatalogItem> = emptyList()

    init { load() }

    fun load() {
        if (_state.value.loading && (_state.value.addedMovies.isNotEmpty() || _state.value.discovery.isNotEmpty())) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repository.loadCatalogs() }
                .onSuccess { catalogs ->
                    originalDiscovery = catalogs.available
                    _state.value = PelisUiState(
                        addedMovies = catalogs.addedMovies,
                        addedSeries = catalogs.addedSeries,
                        newMovies = catalogs.newMovies,
                        newSeries = catalogs.newSeries,
                        discovery = catalogs.available.shuffled(),
                        loading = false,
                    )
                }.onFailure { error ->
                    _state.value = _state.value.copy(loading = false, error = error.message ?: "No se pudo cargar PeLis")
                }
        }
    }

    fun shuffle() {
        if (originalDiscovery.isNotEmpty()) _state.value = _state.value.copy(discovery = originalDiscovery.shuffled())
    }
}

@Composable
fun PelisScreen(onItemClick: (CatalogItem) -> Unit, viewModel: PelisViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 26.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("PeLis", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("   ·   ${state.discovery.size} títulos recibidos", color = Color.LightGray, fontSize = 14.sp)
        }
        if (state.loading && state.discovery.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
        } else if (state.error != null && state.discovery.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.error.orEmpty(), color = Color.White)
                Button(onClick = viewModel::load) { Text("Reintentar") }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                item { CatalogSection("Películas añadidas", state.addedMovies, onItemClick) }
                item { CatalogSection("Series añadidas", state.addedSeries, onItemClick) }
                item { CatalogSection("Películas nuevas", state.newMovies, onItemClick) }
                item { CatalogSection("Series nuevas", state.newSeries, onItemClick) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Todo el contenido de PeLis", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text("Los cuatro catálogos juntos: películas y series", color = Color.LightGray, fontSize = 13.sp)
                            }
                            Button(onClick = viewModel::shuffle, enabled = state.discovery.isNotEmpty()) { Text("Mezclar") }
                        }
                        CatalogRow(state.discovery, onItemClick)
                    }
                }
                if (state.error != null) item { Text(state.error.orEmpty(), color = Color.LightGray, modifier = Modifier.padding(horizontal = 48.dp)) }
            }
        }
    }
}

@Composable
private fun CatalogSection(title: String, items: List<CatalogItem>, onItemClick: (CatalogItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 48.dp))
        CatalogRow(items, onItemClick)
    }
}

@Composable
private fun CatalogRow(items: List<CatalogItem>, onItemClick: (CatalogItem) -> Unit) {
    if (items.isEmpty()) {
        Text("PeLis no ha devuelto títulos en este catálogo.", color = Color.LightGray, modifier = Modifier.padding(horizontal = 48.dp))
    } else {
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(items, key = { it.key }) { item ->
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    CatalogCard(item = item, onClick = { onItemClick(item) })
                    Text(item.title, color = Color.White, fontSize = 12.sp, maxLines = 1)
                    Text("${if (item.type.name == "TV") "Serie" else "Película"}${item.year?.let { " · $it" }.orEmpty()}", color = Color.LightGray, fontSize = 11.sp)
                }
            }
        }
    }
}
