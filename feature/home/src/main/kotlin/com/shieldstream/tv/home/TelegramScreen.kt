package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.ui.component.PosterCard
import com.shieldstream.tv.ui.component.TvButton

@Composable
fun TelegramScreen(
    onItemClick: (CatalogItem) -> Unit,
    viewModel: TelegramViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 26.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("CATÁLOGO TELEGRAM", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text(
                if (state.total > 0) "   ·   ${state.total} vídeos" else "",
                color = Color.LightGray,
                fontSize = 16.sp,
            )
        }
        if (state.items.isEmpty() && state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        } else if (state.items.isEmpty() && state.error != null) {
            Column(
                Modifier.fillMaxSize().padding(48.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.error.orEmpty(), color = Color.White)
                Text("Si el dispositivo está pendiente, autorízalo en el panel D+ y pulsa Reintentar.", color = Color.LightGray)
                TvButton(text = "Reintentar", onClick = viewModel::retry)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(140.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                items(state.items, key = { it.id }) { item ->
                    PosterCard(item = item, onClick = { onItemClick(item) }, width = 140.dp)
                }
                if (state.items.size < state.total) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(top = 30.dp), contentAlignment = Alignment.Center) {
                            TvButton(
                                text = if (state.loading) "Cargando…" else "Cargar más",
                                onClick = viewModel::loadMore,
                                enabled = !state.loading,
                            )
                        }
                    }
                }
                if (state.error != null && state.items.isNotEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(top = 30.dp), contentAlignment = Alignment.Center) {
                            TvButton(text = "Reintentar", onClick = viewModel::retry)
                        }
                    }
                }
            }
        }
    }
}
