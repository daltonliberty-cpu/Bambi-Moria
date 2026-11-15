package com.shieldstream.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.WatchPlatform
import com.shieldstream.tv.model.tr
import com.shieldstream.tv.ui.component.tvClickable
import kotlinx.coroutines.delay

private val PlatformsPanel = Color(0xFF1A1C27)
private val PlatformsFocused = Color(0xFF2A2D3D)
private val PlatformsDim = Color.White.copy(alpha = 0.6f)
private val PlatformsRed = Color(0xFFE50914)

@Composable
internal fun HomePlatformsCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val platforms by viewModel.watchPlatforms.collectAsStateWithLifecycle()
    val hidden by viewModel.hiddenWatchPlatforms.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val visible = platforms.count { it.id !in hidden }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (focused) PlatformsFocused else PlatformsPanel, RoundedCornerShape(14.dp))
            .border(1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable { open = true }
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr("Plataformas del Inicio", "Home platforms"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                if (platforms.isEmpty()) tr("No se pudieron cargar. Comprueba la clave TMDB.", "Could not load them. Check the TMDB key.")
                else tr("Botones de España: se ven $visible de ${platforms.size}.", "Spain buttons: $visible of ${platforms.size} shown."),
                color = PlatformsDim,
                fontSize = 15.sp,
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(tr("OK para elegir ›", "OK to choose ›"), color = PlatformsDim, fontSize = 16.sp)
    }
    if (open) {
        PlatformsDialog(
            platforms = platforms,
            hidden = hidden,
            onToggle = viewModel::toggleWatchPlatform,
            onShowAll = viewModel::showAllWatchPlatforms,
            onClose = { open = false },
        )
    }
}

@Composable
private fun PlatformsDialog(
    platforms: List<WatchPlatform>,
    hidden: Set<Int>,
    onToggle: (WatchPlatform) -> Unit,
    onShowAll: () -> Unit,
    onClose: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        repeat(3) {
            runCatching { first.requestFocus() }
            delay(100)
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(900.dp).background(PlatformsPanel, RoundedCornerShape(18.dp))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp)).padding(28.dp),
        ) {
            Text(tr("Plataformas de España", "Platforms in Spain"), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                tr("OK muestra u oculta cada botón. Toca Listo al terminar.", "OK shows or hides each button. Choose Done when finished."),
                color = PlatformsDim,
                fontSize = 16.sp,
            )
            Spacer(Modifier.height(18.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(4.dp),
                modifier = Modifier.height(300.dp),
            ) {
                items(platforms, key = { it.id }) { platform ->
                    PlatformToggle(
                        platform = platform,
                        shown = platform.id !in hidden,
                        onClick = { onToggle(platform) },
                        modifier = if (platform == platforms.firstOrNull()) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlatformDialogButton(tr("Mostrar todas", "Show all"), onShowAll)
                PlatformDialogButton(tr("Listo", "Done"), onClose)
            }
        }
    }
}

@Composable
private fun PlatformToggle(platform: WatchPlatform, shown: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
            .background(if (focused) PlatformsFocused else Color.White.copy(alpha = 0.04f), RoundedCornerShape(10.dp))
            .border(1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }.tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(22.dp).background(if (shown) PlatformsRed else Color.Transparent, RoundedCornerShape(5.dp))
                .border(2.dp, if (shown) PlatformsRed else Color.White.copy(alpha = 0.4f), RoundedCornerShape(5.dp)),
        ) { if (shown) Text("✓", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(12.dp))
        Text(platform.name, color = if (shown) Color.White else PlatformsDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlatformDialogButton(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        text,
        color = if (focused) Color.Black else Color.White,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(if (focused) Color.White else Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }.tvClickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 12.dp),
    )
}
