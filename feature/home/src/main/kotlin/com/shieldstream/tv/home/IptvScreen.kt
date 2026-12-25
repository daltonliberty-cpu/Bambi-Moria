package com.shieldstream.tv.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext

import androidx.compose.foundation.Image
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.shieldstream.tv.domain.IptvRepository
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.model.IptvPlaylistSource
import com.shieldstream.tv.model.IptvVodItem
import com.shieldstream.tv.model.IptvSeriesItem
import com.shieldstream.tv.model.IptvSeriesDetails
import com.shieldstream.tv.model.IptvEpisode
import com.shieldstream.tv.model.IptvSeason
import com.shieldstream.tv.ui.component.tvClickable
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// D+ adapta el lenguaje visual de OwnTV 5.2.3: negro verdoso, superficies profundas
// y acento teal. Se conserva la navegación y el foco de mando propios de D+.
private val IptvBackground = Color(0xFF07110F)
private val IptvPanel = Color(0xFF12201D)
private val IptvFocused = Color(0xFF1D3932)
private val IptvAccent = Color(0xFF48D6B0)
private val IptvDim = Color(0xFFA4BDB5)

data class IptvUiState(
    val configured: Boolean = false,
    val loading: Boolean = false,
    val categories: List<IptvCategory> = emptyList(),
    val channels: List<IptvChannel> = emptyList(),
    val error: String? = null,
    val favoriteIds: Set<String> = emptySet(),
    val channelPlayCounts: Map<String, Int> = emptyMap(),
    val secondaryCategories: List<IptvCategory> = emptyList(),
    val secondaryChannels: List<IptvChannel> = emptyList(),
    val playlistSources: List<IptvPlaylistSource> = emptyList(),
    val vodCategories: List<IptvCategory> = emptyList(),
    val vodItems: List<IptvVodItem> = emptyList(),
    val seriesCategories: List<IptvCategory> = emptyList(),
    val seriesItems: List<IptvSeriesItem> = emptyList(),
    val selectedSeriesDetails: IptvSeriesDetails? = null,
    val selectedSeriesMetadata: CatalogItem? = null,
)

@Composable
internal fun IptvScreen(
    onOpenChannel: (IptvChannel) -> Unit,
    initialVodId: String? = null,
    initialSeriesId: String? = null,
    onInitialItemHandled: () -> Unit = {},
    viewModel: IptvViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showAmigoKikito by remember { mutableStateOf(false) }
    var showPlaylistManager by remember { mutableStateOf(false) }
    val webManager = remember(context) { LocalIptvWebManager(context) }
    var webSession by remember { mutableStateOf<LocalIptvWebManager.Session?>(null) }
    var webManagerError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(webSession) {
        while (webSession != null) {
            kotlinx.coroutines.delay(700)
            val received = webManager.takePending()
            if (received != null) {
                webManager.stop()
                webSession = null
                when {
                    received.playlistContent.isNotBlank() -> viewModel.importSecondaryPlaylist(received.playlistContent)
                    received.playlistUrl.isNotBlank() -> viewModel.addPlaylistSource("Lista M3U web", received.playlistUrl)
                }
                showPlaylistManager = true
            }
        }
    }
    DisposableEffect(webManager) { onDispose { webManager.stop() } }
    val lifecycleOwner = LocalLifecycleOwner.current
    val managementPrefs = remember(context) { context.getSharedPreferences("iptv_ui", Context.MODE_PRIVATE) }
    DisposableEffect(lifecycleOwner, managementPrefs) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && managementPrefs.getBoolean("open_manager", false)) {
                managementPrefs.edit().putBoolean("open_manager", false).apply()
                showPlaylistManager = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var newPlaylistName by remember { mutableStateOf("") }
    var newPlaylistUrl by remember { mutableStateOf("") }
    val importPlaylistLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("No se pudo leer el archivo seleccionado.")
            }.onSuccess { content ->
                showAmigoKikito = true
                viewModel.importSecondaryPlaylist(content)
            }.onFailure { viewModel.reportImportError(it.message ?: "No se pudo importar la lista.") }
        }
    }
    val visibleCategories = if (showAmigoKikito) state.secondaryCategories else state.categories
    val visibleChannels = if (showAmigoKikito) state.secondaryChannels else state.channels
    val playerOptions = remember(context) { findCompatibleIptvPlayers(context) }
    val playerPrefs = remember(context) { context.getSharedPreferences("iptv_external_player", Context.MODE_PRIVATE) }
    var selectedPlayerComponent by remember { mutableStateOf(playerPrefs.getString("component", "internal")) }
    var selectedPlayerLabel by remember { mutableStateOf(playerPrefs.getString("label", "D+ (reproductor interno)")) }
    var showPlayerPicker by remember { mutableStateOf(false) }
    var pendingChannel by remember { mutableStateOf<IptvChannel?>(null) }
    var playerError by remember { mutableStateOf<String?>(null) }

    fun launchChannel(channel: IptvChannel, option: ResolveInfo) {
        try {
            val activity = option.activityInfo
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setClassName(activity.packageName, activity.name)
                setDataAndType(Uri.parse(channel.streamUrl), "video/*")
            }
            context.startActivity(intent)
            playerError = null
        } catch (error: Exception) {
            playerError = "No se pudo abrir ${option.loadLabel(context.packageManager)}. Comprueba que el reproductor siga instalado."
            playerPrefs.edit().remove("component").remove("label").apply()
            selectedPlayerComponent = null
            selectedPlayerLabel = null
        }
    }

    fun openChannel(channel: IptvChannel) {
        if (selectedPlayerComponent == "internal") {
            viewModel.recordChannelPlay(channel.id)
            onOpenChannel(channel)
            return
        }
        val selected = playerOptions.firstOrNull {
            "${it.activityInfo.packageName}/${it.activityInfo.name}" == selectedPlayerComponent
        }
        if (selected != null) { viewModel.recordChannelPlay(channel.id); launchChannel(channel, selected) }
        else {
            if (selectedPlayerComponent != null) {
                playerPrefs.edit().remove("component").remove("label").apply()
                selectedPlayerComponent = null
                selectedPlayerLabel = null
            }
            pendingChannel = channel
            showPlayerPicker = true
        }
    }

    fun chooseInternalPlayer() {
        playerPrefs.edit().putString("component", "internal").putString("label", "D+ (reproductor interno)").apply()
        selectedPlayerComponent = "internal"
        selectedPlayerLabel = "D+ (reproductor interno)"
        showPlayerPicker = false
        pendingChannel?.let { viewModel.recordChannelPlay(it.id); onOpenChannel(it) }
        pendingChannel = null
        playerError = null
    }

    fun choosePlayer(option: ResolveInfo) {
        val component = "${option.activityInfo.packageName}/${option.activityInfo.name}"
        val label = option.loadLabel(context.packageManager).toString()
        playerPrefs.edit().putString("component", component).putString("label", label).apply()
        selectedPlayerComponent = component
        selectedPlayerLabel = label
        showPlayerPicker = false
        pendingChannel?.let { viewModel.recordChannelPlay(it.id); launchChannel(it, option) }
        pendingChannel = null
        playerError = null
    }

    var showSetup by rememberSaveable { mutableStateOf(!state.configured) }
    var selectedCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedChannelId by rememberSaveable { mutableStateOf<String?>(null) }
    var showFavorites by rememberSaveable { mutableStateOf(false) }
    var activeTab by rememberSaveable { mutableStateOf("HOME") }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(initialVodId, initialSeriesId) {
        when {
            initialSeriesId != null -> activeTab = "SERIES"
            initialVodId != null -> activeTab = "VOD"
        }
    }
    val favoriteIds = state.favoriteIds
    val focusRequester = remember { FocusRequester() }
    val categoryListState = rememberLazyListState()
    val channelListState = rememberLazyListState()

    LaunchedEffect(state.configured) { if (!state.configured) showSetup = true }
    LaunchedEffect(activeTab) {
        if (activeTab == "HOME" || activeTab == "VOD") viewModel.refreshVod()
        if (activeTab == "HOME" || activeTab == "SERIES") viewModel.refreshSeries()
    }
    LaunchedEffect(visibleCategories) { if (selectedCategoryId !in visibleCategories.map { it.id }) selectedCategoryId = null }

    Box(Modifier.fillMaxSize().background(IptvBackground).padding(horizontal = 28.dp, vertical = 5.dp)) {
        if (!state.configured || showSetup) {
            IptvSetup(
                loading = state.loading,
                error = state.error,
                onConnect = viewModel::connect,
                onConnectPlaylist = viewModel::connectPlaylist,
                onCancel = { if (state.configured) showSetup = false },
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IptvIconAction("INICIO", selected = activeTab == "HOME", description = "Inicio IPTV", onClick = { activeTab = "HOME" })
                    IptvIconAction("DIRECTOS", selected = activeTab == "LIVE", description = "Canales en directo", onClick = { activeTab = "LIVE" })
                    IptvIconAction("VOD", selected = activeTab == "VOD", description = "VOD", onClick = { activeTab = "VOD" })
                    IptvIconAction("SERIES", selected = activeTab == "SERIES", description = "Series", onClick = { activeTab = "SERIES" })
                }
                if (activeTab == "HOME") {
                    IptvHomeHub(
                        state = state,
                        onPlayChannel = { channel -> selectedChannelId = channel.id; openChannel(channel) },
                        onPlayVod = { viewModel.playVod(it, onOpenChannel) },
                        onSelectSeries = { series -> viewModel.loadSeriesDetails(series) },
                    )
                } else if (activeTab == "VOD" || activeTab == "SERIES") {
                    IptvVodSeriesPanel(
                        tab = activeTab,
                        state = state,
                        initialVodId = initialVodId,
                        initialSeriesId = initialSeriesId,
                        onInitialItemHandled = onInitialItemHandled,
                        onCategorySelected = { categoryId -> if (activeTab == "VOD") viewModel.selectVodCategory(categoryId) else viewModel.selectSeriesCategory(categoryId) },
                        onPlayVod = { viewModel.playVod(it, onOpenChannel) },
                        onSelectSeries = { series -> viewModel.loadSeriesDetails(series) },
                        onBackToSeries = viewModel::clearSeriesDetails,
                        onPlayEpisode = { viewModel.playEpisode(it, onOpenChannel) },
                    )
                } else if (showAmigoKikito && state.secondaryChannels.isEmpty() && !state.loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(state.error ?: "Importa un archivo M3U para cargar sus grupos y canales.", color = Color.White, fontSize = 18.sp)
                            Spacer(Modifier.height(14.dp))
                            IptvAction("Seleccionar archivo M3U", onClick = { importPlaylistLauncher.launch(arrayOf("application/x-mpegURL", "audio/x-mpegurl", "text/plain", "*/*")) })
                        }
                    }
                } else if (activeTab == "LIVE" && (state.loading && state.secondaryChannels.isEmpty() && showAmigoKikito || state.loading && visibleChannels.isEmpty() && !showAmigoKikito)) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
                } else if (activeTab == "LIVE" && state.error != null && visibleChannels.isEmpty()) {
                    Column(Modifier.align(Alignment.CenterHorizontally), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error.orEmpty(), color = Color.White, fontSize = 18.sp)
                        Spacer(Modifier.height(14.dp))
                        IptvAction("Reintentar", onClick = viewModel::refresh)
                    }
                } else {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.fillMaxWidth(0.25f).fillMaxHeight().background(IptvPanel, RoundedCornerShape(14.dp)).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)).padding(8.dp)) {
                            Text("GRUPOS", color = IptvDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 7.dp, bottom = 8.dp))
                            LazyColumn(state = categoryListState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                item(key = "favorite_channels") {
                                    IptvCategoryButton("★ Favoritos", showFavorites, { showFavorites = true; selectedCategoryId = null }, Modifier.focusRequester(focusRequester))
                                }
                                item(key = "all_channels") {
                                    IptvCategoryButton("Todos los canales", !showFavorites && selectedCategoryId == null, { showFavorites = false; selectedCategoryId = null })
                                }
                                items(visibleCategories, key = { it.id }) { category ->
                                    IptvCategoryButton(category.name, !showFavorites && selectedCategoryId == category.id, { showFavorites = false; selectedCategoryId = category.id })
                                }
                            }
                        }
                        val channels = remember(visibleChannels, selectedCategoryId, showFavorites, favoriteIds, searchQuery) {
                            visibleChannels.filter { channel ->
                                (!showFavorites || channel.id in favoriteIds) &&
                                    (showFavorites || selectedCategoryId == null || channel.categoryId == selectedCategoryId) &&
                                    (searchQuery.isBlank() || channel.name.contains(searchQuery.trim(), ignoreCase = true))
                            }
                        }
                        Column(Modifier.weight(1f).fillMaxHeight().background(IptvPanel, RoundedCornerShape(14.dp)).padding(10.dp)) {
                            OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, label = { Text("Buscar canal", fontSize = 12.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    if (showFavorites) "Mis favoritos" else selectedCategoryId?.let { id -> visibleCategories.firstOrNull { it.id == id }?.name } ?: "Todos los canales",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text("${channels.size} canales", color = IptvDim, fontSize = 10.sp)
                            }
                            if (channels.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("No hay canales en este grupo.", color = IptvDim, fontSize = 17.sp)
                                }
                            } else {
                                LazyColumn(state = channelListState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(channels, key = { it.id }) { channel ->
                                        IptvChannelButton(channel, favorite = channel.id in favoriteIds, selected = selectedChannelId == channel.id, onFavorite = { viewModel.toggleFavorite(channel.id) }, onClick = { selectedChannelId = channel.id; openChannel(channel) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (showPlaylistManager) {
                AlertDialog(
                    onDismissRequest = { showPlaylistManager = false },
                    title = { Text("CENTRO DE IPTV") },
                    text = {
                        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Listas, actualización y reproductor en un solo sitio.", fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IptvAction(if (showAmigoKikito) "Ver Xtream" else "Ver lista M3U", onClick = {
                                    showAmigoKikito = !showAmigoKikito; showFavorites = false; selectedCategoryId = null; showPlaylistManager = false
                                    if (showAmigoKikito && state.secondaryChannels.isEmpty()) viewModel.refreshSecondary()
                                })
                                IptvAction("Actualizar", onClick = { if (showAmigoKikito) viewModel.refreshSecondary() else viewModel.refresh() })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IptvAction("Importar archivo M3U", onClick = { showPlaylistManager = false; importPlaylistLauncher.launch(arrayOf("application/x-mpegURL", "audio/x-mpegurl", "text/plain", "*/*")) })
                                IptvAction("Importar lista con QR", onClick = {
                                    runCatching { webManager.start() }
                                        .onSuccess { webSession = it; webManagerError = null }
                                        .onFailure { webManagerError = it.message ?: "No se pudo iniciar la gestión web." }
                                })
                                IptvAction("Elegir reproductor", onClick = { showPlaylistManager = false; pendingChannel = null; showPlayerPicker = true })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IptvAction("Cambiar acceso", onClick = { showPlaylistManager = false; showSetup = true })
                                IptvAction("Desconectar", onClick = { showPlaylistManager = false; viewModel.disconnect() })
                            }
                            Text("LISTAS M3U AÑADIDAS", color = IptvDim, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            if (state.playlistSources.isEmpty()) {
                                Text("Todavía no has añadido listas M3U remotas.", fontSize = 13.sp)
                            }
                            state.playlistSources.forEach { source ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(source.name, fontWeight = FontWeight.SemiBold)
                                        Text(source.url, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    TextButton(onClick = { viewModel.removePlaylistSource(source.id) }) { Text("Quitar") }
                                }
                            }
                            OutlinedTextField(
                                value = newPlaylistName,
                                onValueChange = { newPlaylistName = it },
                                label = { Text("Nombre de la lista") },
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = newPlaylistUrl,
                                onValueChange = { newPlaylistUrl = it },
                                label = { Text("Enlace M3U o Dropbox") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            )
                            Text("Se comprobará el enlace antes de guardarlo. Cada lista se podrá quitar sin afectar a las demás.", fontSize = 12.sp)
                            if (state.error != null) Text(state.error.orEmpty(), color = Color(0xFFFF7777), fontSize = 12.sp)
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !state.loading && newPlaylistName.isNotBlank() && newPlaylistUrl.isNotBlank(),
                            onClick = {
                                viewModel.addPlaylistSource(newPlaylistName, newPlaylistUrl)
                                newPlaylistName = ""
                                newPlaylistUrl = ""
                            },
                        ) { Text(if (state.loading) "Cargando…" else "Añadir lista") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showPlaylistManager = false }) { Text("Cerrar") }
                    },
                )
            }

            if (playerError != null) {
                Text(playerError.orEmpty(), color = Color(0xFFFF7777), fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
            if (webManagerError != null) {
                AlertDialog(
                    onDismissRequest = { webManagerError = null },
                    title = { Text("Gestión web IPTV") },
                    text = { Text(webManagerError.orEmpty()) },
                    confirmButton = { TextButton(onClick = { webManagerError = null }) { Text("Aceptar") } },
                )
            }
            webSession?.let { session ->
                val qrBitmap = remember(session.url) {
                    val matrix = QRCodeWriter().encode(session.url, BarcodeFormat.QR_CODE, 420, 420)
                    Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888).also { bitmap ->
                        for (y in 0 until 420) for (x in 0 until 420) {
                            bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                        }
                    }.asImageBitmap()
                }
                AlertDialog(
                    onDismissRequest = { webManager.stop(); webSession = null },
                    title = { Text("IMPORTAR LISTA IPTV CON QR") },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Conecta el móvil a la misma Wi-Fi y escanea para enviar un enlace o archivo M3U.", fontSize = 13.sp)
                            Image(qrBitmap, contentDescription = "Código QR para importar una lista M3U", modifier = Modifier.size(210.dp))
                            Text(session.url, color = IptvAccent, fontSize = 11.sp)
                            Text("PIN: " + session.pin, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                            Text("El PIN es temporal. Solo permite importar una lista IPTV.", color = IptvDim, fontSize = 11.sp)
                        }
                    },
                    confirmButton = { TextButton(onClick = { webManager.stop(); webSession = null }) { Text("Cerrar") } },
                )
            }
            if (showPlayerPicker) {
                AlertDialog(
                    onDismissRequest = { showPlayerPicker = false; pendingChannel = null },
                    title = { Text("Elegir reproductor para IPTV") },
                    text = {
                        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { chooseInternalPlayer() }) {
                                Text("D+ (reproductor interno)")
                            }
                            playerOptions.forEach { option ->
                                TextButton(onClick = { choosePlayer(option) }) {
                                    Text(option.loadLabel(context.packageManager).toString())
                                }
                            }
                            if (playerOptions.isEmpty()) {
                                Text("No hay reproductores externos instalados. Puedes usar el reproductor interno de D+.")
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showPlayerPicker = false; pendingChannel = null }) { Text("Cerrar") }
                    },
                )
            }
            LaunchedEffect(state.configured, showSetup) { if (!showSetup) runCatching { focusRequester.requestFocus() } }
        }
    }
}

private enum class IptvSetupMode { XTREAM, PLAYLIST }

@Composable
private fun IptvSetup(
    loading: Boolean,
    error: String?,
    onConnect: (String, String, String) -> Unit,
    onConnectPlaylist: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var mode by remember { mutableStateOf(IptvSetupMode.XTREAM) }
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var playlistUrl by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    val playlist = remember { FocusRequester() }

    Column(
        modifier.widthIn(max = 620.dp)
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .background(IptvPanel, RoundedCornerShape(18.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Configurar IPTV", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Elige el tipo de acceso que te ha dado tu proveedor.", color = IptvDim, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IptvModeButton("Xtream Codes", mode == IptvSetupMode.XTREAM) { mode = IptvSetupMode.XTREAM }
            IptvModeButton("Lista M3U", mode == IptvSetupMode.PLAYLIST) { mode = IptvSetupMode.PLAYLIST }
        }
        when (mode) {
            IptvSetupMode.XTREAM -> {
                Text("Introduce el servidor, usuario y contraseña de tu proveedor.", color = IptvDim, fontSize = 14.sp)
                OutlinedTextField(server, { server = it }, label = { Text("Servidor (http:// o https://)") }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(first), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                if (server.trim().startsWith("http://", ignoreCase = true)) {
                    Text("HTTP no cifra usuario ni contraseña: alguien en la misma red podría verlos. Puedes continuar si confías en tu red; la app los guarda cifrados en este dispositivo.", color = Color(0xFF72B9D8), fontSize = 12.sp)
                }
                OutlinedTextField(username, { username = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
            IptvSetupMode.PLAYLIST -> {
                Text("Pega el enlace que te han dado. Admite listas M3U/M3U8 y enlaces compartidos de Dropbox.", color = IptvDim, fontSize = 14.sp)
                OutlinedTextField(playlistUrl, { playlistUrl = it }, label = { Text("Enlace de lista IPTV") }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(playlist), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                if (playlistUrl.trim().startsWith("http://", ignoreCase = true)) {
                    Text("HTTP no cifra el enlace; si contiene usuario y contraseña, alguien en la misma red podría verlos. Puedes continuar si confías en tu red.", color = Color(0xFF72B9D8), fontSize = 12.sp)
                }
            }
        }
        if (error != null) Text(error, color = Color(0xFFFF7777), fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IptvSetupAction(
                title = if (mode == IptvSetupMode.PLAYLIST) "Cargar lista" else "Conectar",
                loading = loading,
                enabled = !loading,
                onClick = {
                    when (mode) {
                        IptvSetupMode.XTREAM -> onConnect(server, username, password)
                        IptvSetupMode.PLAYLIST -> onConnectPlaylist(playlistUrl)
                    }
                },
            )
            IptvSetupAction(title = "Cancelar", loading = false, enabled = !loading, onClick = onCancel)
        }
    }
    LaunchedEffect(mode) {
        runCatching {
            when (mode) {
                IptvSetupMode.XTREAM -> first.requestFocus()
                IptvSetupMode.PLAYLIST -> playlist.requestFocus()
            }
        }
    }
}

@Composable
private fun IptvSetupAction(
    title: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .background(
                color = if (focused) Color(0xFF48D6B0) else IptvFocused,
                shape = RoundedCornerShape(10.dp),
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.28f),
                shape = RoundedCornerShape(10.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = { if (enabled) onClick() })
            .padding(horizontal = 20.dp, vertical = 13.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = if (focused) Color.Black else Color.White,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = title,
            color = if (focused) Color.Black else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun IptvModeButton(title: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        title,
        color = if (focused) Color.Black else Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(if (focused) Color(0xFFE7F1F7) else if (selected) IptvFocused else IptvPanel, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

@Composable
private fun IptvHomeHub(
    state: IptvUiState,
    onPlayChannel: (IptvChannel) -> Unit,
    onPlayVod: (IptvVodItem) -> Unit,
    onSelectSeries: (IptvSeriesItem) -> Unit,
) {
    val channels = state.channels.sortedByDescending { state.channelPlayCounts[it.id] ?: 0 }
        .filter { (state.channelPlayCounts[it.id] ?: 0) > 0 }.take(12)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("TUS CANALES MÁS VISTOS", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (channels.isEmpty()) {
            Text("Aún no hay historial de uso. Los canales que reproduzcas aparecerán aquí.", color = IptvDim, fontSize = 12.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(channels, key = { "channel-${it.id}" }) { channel ->
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        Modifier.width(150.dp)
                            .background(if (focused) IptvFocused else Color(0xFF0D1916), RoundedCornerShape(12.dp))
                            .border(if (focused) 2.dp else 1.dp, if (focused) IptvAccent else Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                            .onFocusChanged { focused = it.isFocused }
                            .tvClickable(onClick = { onPlayChannel(channel) }).padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AsyncImage(channel.iconUrl, contentDescription = channel.name, modifier = Modifier.size(66.dp))
                        Text(channel.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${state.channelPlayCounts[channel.id] ?: 0} reproducciones", color = IptvDim, fontSize = 10.sp)
                    }
                }
            }
        }
        Text("PELÍCULAS VOD", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (state.vodItems.isEmpty() && state.loading) {
            CircularProgressIndicator(color = IptvAccent)
        } else if (state.vodItems.isEmpty()) {
            Text("No hay películas VOD disponibles.", color = IptvDim, fontSize = 12.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.vodItems.take(18), key = { "vod-${it.id}" }) { item ->
                    IptvPosterCard(item.name, item.posterUrl, item.year, { onPlayVod(item) })
                }
            }
        }
        Text("SERIES", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (state.seriesItems.isEmpty() && state.loading) {
            CircularProgressIndicator(color = IptvAccent)
        } else if (state.seriesItems.isEmpty()) {
            Text("No hay series disponibles.", color = IptvDim, fontSize = 12.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.seriesItems.take(18), key = { "series-${it.id}" }) { item ->
                    IptvPosterCard(item.name, item.posterUrl, item.year, { onSelectSeries(item) })
                }
            }
        }
    }
}
@Composable
private fun IptvVodSeriesPanel(
    tab: String,
    state: IptvUiState,
    initialVodId: String?,
    initialSeriesId: String?,
    onInitialItemHandled: () -> Unit,
    onCategorySelected: (String?) -> Unit,
    onPlayVod: (IptvVodItem) -> Unit,
    onSelectSeries: (IptvSeriesItem) -> Unit,
    onBackToSeries: () -> Unit,
    onPlayEpisode: (IptvEpisode) -> Unit,
) {
    val categories = if (tab == "VOD") state.vodCategories else state.seriesCategories
    var selectedCategory by remember(tab) { mutableStateOf<String?>(null) }
    var selectedSeason by remember(tab) { mutableStateOf<Int?>(null) }
    var selectedVod by remember(tab) { mutableStateOf<IptvVodItem?>(null) }
    var selectedSeries by remember(tab) { mutableStateOf<IptvSeriesItem?>(null) }
    LaunchedEffect(tab, initialVodId, initialSeriesId, state.vodItems, state.seriesItems) {
        if (tab == "VOD" && initialVodId != null) {
            state.vodItems.firstOrNull { it.id == initialVodId }?.let {
                selectedVod = it
                onInitialItemHandled()
            }
        } else if (tab == "SERIES" && initialSeriesId != null) {
            state.seriesItems.firstOrNull { it.id == initialSeriesId }?.let {
                selectedSeries = it
                selectedSeason = null
                onSelectSeries(it)
                onInitialItemHandled()
            }
        }
    }
    val selectedVodItems = state.vodItems.filter { selectedCategory == null || it.categoryId == selectedCategory }
    val selectedSeriesItems = state.seriesItems.filter { selectedCategory == null || it.categoryId == selectedCategory }
    val isLoadingItems = if (tab == "VOD") state.vodItems.isEmpty() else state.seriesItems.isEmpty()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth(0.25f).fillMaxHeight().background(IptvPanel, RoundedCornerShape(14.dp)).padding(8.dp)) {
            Text("GRUPOS", color = IptvDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 7.dp, bottom = 8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { IptvCategoryButton("Todos", selectedCategory == null, { selectedCategory = null; onCategorySelected(null) }) }
                items(categories, key = { it.id }) { category ->
                    IptvCategoryButton(category.name, selectedCategory == category.id, { selectedCategory = category.id; onCategorySelected(category.id) })
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().background(IptvPanel, RoundedCornerShape(14.dp)).padding(10.dp)) {
            if (state.loading && isLoadingItems) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = IptvAccent) }
            } else if (state.error != null && isLoadingItems) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(state.error, color = IptvDim) }
            } else if (tab == "VOD") {
                val item = selectedVod
                if (item == null) {
                    Text("${selectedVodItems.size} películas", color = IptvDim, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
                    LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 112.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        gridItems(selectedVodItems, key = { it.id }) { vod -> IptvPosterCard(vod.name, vod.posterUrl, vod.year, { selectedVod = vod }) }
                    }
                } else {
                    IptvMetadataHeader(title = item.name, poster = item.posterUrl, year = item.year, rating = item.rating,
                        plot = item.plot, kind = "PELÍCULA", onBack = { selectedVod = null },
                        actionLabel = "REPRODUCIR", onAction = { onPlayVod(item) })
                }
            } else {
                val item = selectedSeries
                if (item == null) {
                    Text("${selectedSeriesItems.size} series", color = IptvDim, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
                    LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 112.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        gridItems(selectedSeriesItems, key = { it.id }) { series ->
                            IptvPosterCard(series.name, series.posterUrl, series.year, {
                                selectedSeason = null
                                selectedSeries = series
                                onSelectSeries(series)
                            })
                        }
                    }
                } else {
                    val tmdbItem = state.selectedSeriesMetadata
                    Box(Modifier.fillMaxSize()) {
                        AsyncImage(
                            tmdbItem?.backdropUrl ?: item.posterUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(250.dp).align(Alignment.TopCenter).alpha(0.24f),
                        )
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    listOf(Color(0x6605080A), Color(0xE605080A), Color(0xFF05080A)),
                                ),
                            ),
                        )
                        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                        IptvMetadataHeader(
                            title = tmdbItem?.title ?: item.name,
                            poster = tmdbItem?.posterUrl ?: item.posterUrl,
                            year = tmdbItem?.year?.toString() ?: item.year,
                            rating = tmdbItem?.rating?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: item.rating,
                            plot = tmdbItem?.overview?.takeIf { it.isNotBlank() } ?: item.plot,
                            kind = "SERIE",
                            onBack = { selectedSeries = null; selectedSeason = null; onBackToSeries() },
                        )
                        Spacer(Modifier.height(8.dp))
                        val details = state.selectedSeriesDetails
                        if (state.loading && details == null) {
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = IptvAccent) }
                        } else if (state.error != null && details == null) {
                            Text(state.error, color = IptvDim)
                        } else if (details != null) {
                            if (details.seasons.isEmpty()) {
                                Text(
                                    state.error ?: "El servidor Xtream no ha enviado temporadas ni episodios para esta serie.",
                                    color = IptvDim,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            } else {
                                Text("TEMPORADAS Y EPISODIOS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(bottom = 7.dp))
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    details.seasons.forEach { season ->
                                        IptvModeButton(season.name, selectedSeason == season.number || (selectedSeason == null && season.number == details.seasons.firstOrNull()?.number), onClick = { selectedSeason = season.number })
                                    }
                                }
                                val activeSeason = selectedSeason ?: details.seasons.firstOrNull()?.number
                                val episodes = details.seasons.firstOrNull { it.number == activeSeason }?.episodes.orEmpty()
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 228.dp),
                                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    gridItems(episodes, key = { "${it.season}:${it.episode}" }) { episode ->
                                        IptvEpisodeCard(
                                            episode = episode,
                                            fallbackPoster = tmdbItem?.posterUrl ?: item.posterUrl,
                                            onPlay = { onPlayEpisode(episode) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun IptvMetadataHeader(
    title: String, poster: String?, year: String?, rating: String?, plot: String?, kind: String,
    onBack: () -> Unit, actionLabel: String? = null, onAction: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 190.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        AsyncImage(poster, contentDescription = title, modifier = Modifier.width(116.dp).height(166.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            IptvAction("‹ VOLVER", onClick = onBack)
            Spacer(Modifier.height(7.dp))
            Text(kind, color = IptvAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 5.dp, bottom = 6.dp)) {
                year?.takeIf { it.isNotBlank() }?.let { Text(it, color = IptvDim, fontSize = 11.sp) }
                rating?.takeIf { it.isNotBlank() && it != "0" }?.let { Text("★ $it", color = IptvAccent, fontSize = 11.sp) }
            }
            Text(plot?.takeIf { it.isNotBlank() } ?: "Sin sinopsis disponible.", color = Color.White.copy(alpha = 0.88f), fontSize = 11.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(8.dp))
                IptvAction("▶ $actionLabel", onClick = onAction)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun IptvEpisodeCard(
    episode: IptvEpisode,
    fallbackPoster: String?,
    onPlay: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth()
            .background(if (focused) IptvFocused else IptvPanel, RoundedCornerShape(13.dp))
            .border(1.dp, if (focused) IptvAccent else Color.White.copy(alpha = 0.08f), RoundedCornerShape(13.dp))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onPlay)
            .padding(7.dp),
    ) {
        AsyncImage(
            episode.stillUrl ?: fallbackPoster,
            contentDescription = episode.name,
            modifier = Modifier.fillMaxWidth().height(126.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "E${episode.episode.toString().padStart(2, '0')} · ${episode.name}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                episode.runtimeMinutes?.takeIf { it > 0 }?.let {
                    Text("$it min", color = IptvDim, fontSize = 10.sp)
                }
            }
            Text("▶", color = IptvAccent, fontSize = 17.sp)
        }
        episode.overview?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                color = IptvDim,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}

@Composable
private fun IptvPosterCard(title: String, poster: String?, year: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.width(116.dp).background(if (focused) IptvFocused else Color(0xFF101823), RoundedCornerShape(12.dp))
            .border(1.dp, if (focused) IptvAccent else Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }.tvClickable(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AsyncImage(poster, contentDescription = title, modifier = Modifier.fillMaxWidth().height(150.dp))
        Text(title, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        year?.let { Text(it, color = IptvDim, fontSize = 9.sp) }
    }
}

@Composable
private fun IptvCategoryButton(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth()
            .background(if (focused) IptvFocused else if (selected) IptvFocused.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(11.dp))
             .border(if (focused || selected) 1.dp else 0.dp, if (focused) IptvAccent else Color.White.copy(alpha = 0.08f), RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) Box(Modifier.size(width = 3.dp, height = 18.dp).background(IptvAccent, RoundedCornerShape(3.dp)))
        if (selected) Spacer(Modifier.width(9.dp))
        Text(name, color = Color.White.copy(alpha = if (selected) 1f else 0.86f),
            fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun IptvChannelButton(channel: IptvChannel, favorite: Boolean, selected: Boolean, onFavorite: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
             .background(if (focused || selected) IptvFocused else Color(0xFF101823), RoundedCornerShape(13.dp))
            .border(1.dp, if (focused || selected) IptvAccent else Color.White.copy(alpha = 0.07f), RoundedCornerShape(13.dp))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp),
    ) {
        Box(Modifier.size(width = 44.dp, height = 30.dp).background(Color(0xFF091512), RoundedCornerShape(9.dp)).padding(5.dp), contentAlignment = Alignment.Center) {
            AsyncImage(channel.iconUrl, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(10.dp))
        Text(channel.name, color = Color.White, fontSize = 12.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(if (favorite) "★" else "☆", color = if (favorite) IptvAccent else IptvDim, fontSize = 18.sp,
            modifier = Modifier.tvClickable(onClick = onFavorite).padding(horizontal = 12.dp))
        Text("VER  ›", color = if (focused) IptvAccent else IptvDim, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp))
    }
}

@Composable
private fun IptvIconAction(label: String, selected: Boolean, description: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.size(width = 78.dp, height = 32.dp)
            .background(if (focused || selected) Color(0xFFE7F1F7) else IptvPanel, RoundedCornerShape(8.dp))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (focused || selected) Color.Black else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun IptvAction(title: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        title,
        color = if (focused) Color.Black else Color.White,
        fontSize = 12.sp,
        modifier = Modifier.background(if (focused) Color(0xFFE7F1F7) else IptvPanel, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }.tvClickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 7.dp),
    )
}

@HiltViewModel
class IptvViewModel @Inject constructor(
    private val repository: IptvRepository,
    private val catalogRepository: CatalogRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    private val favoritesPrefs = context.getSharedPreferences("iptv_favorites", Context.MODE_PRIVATE)
    private val favorites = MutableStateFlow(favoritesPrefs.getStringSet("channel_ids", emptySet()).orEmpty().toSet())
    private val playCountsPrefs = context.getSharedPreferences("iptv_channel_usage", Context.MODE_PRIVATE)
    private val playCounts = MutableStateFlow(playCountsPrefs.all.mapNotNull { (key, value) -> (value as? Int)?.let { key to it } }.toMap())
    private val _state = MutableStateFlow(IptvUiState(configured = repository.isConfigured, favoriteIds = favorites.value, channelPlayCounts = playCounts.value))
    val state: StateFlow<IptvUiState> = _state.asStateFlow()

    private var selectedVodCategory: String? = null
    private var selectedSeriesCategory: String? = null

    fun selectVodCategory(id: String?) { selectedVodCategory = id }
    fun selectSeriesCategory(id: String?) { selectedSeriesCategory = id }

    fun refreshVod() {
        if (!repository.isConfigured) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { repository.getVodCategories() to repository.getVodItems() }
                .onSuccess { (categories, items) -> _state.update { it.copy(loading = false, vodCategories = categories, vodItems = items, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: "No se pudo cargar el catálogo VOD.") } }
        }
    }

    fun refreshSeries() {
        if (!repository.isConfigured) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, selectedSeriesDetails = null) }
            runCatching { repository.getSeriesCategories() to repository.getSeriesItems() }
                .onSuccess { (categories, items) -> _state.update { it.copy(loading = false, seriesCategories = categories, seriesItems = items, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: "No se pudo cargar el catálogo de series.") } }
        }
    }

    fun clearSeriesDetails() { _state.update { it.copy(selectedSeriesDetails = null, selectedSeriesMetadata = null, error = null) } }

    fun loadSeriesDetails(series: IptvSeriesItem) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    selectedSeriesDetails = null,
                    selectedSeriesMetadata = null,
                )
            }

            // Primero se muestran SIEMPRE las temporadas y episodios que entrega Xtream.
            // TMDB es opcional: nunca debe retrasar ni bloquear la lista reproducible.
            val providerDetails = runCatching {
                repository.getSeriesDetails(series.id)
            }.getOrElse { error ->
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: "No se pudieron cargar los episodios de Xtream.",
                    )
                }
                return@launch
            }

            _state.update {
                it.copy(
                    loading = false,
                    selectedSeriesDetails = providerDetails,
                    selectedSeriesMetadata = null,
                    error = if (providerDetails.seasons.isEmpty()) {
                        "Xtream no ha devuelto episodios para esta serie."
                    } else null,
                )
            }
            if (providerDetails.seasons.isEmpty()) return@launch

            // Enriquecimiento secundario. Si TMDB falla o tarda, los episodios de Xtream
            // permanecen visibles y reproducibles.
            runCatching {
                val tmdbItem = catalogRepository.search(series.name)
                    .asSequence()
                    .filter { it.type == MediaType.TV }
                    .maxByOrNull { candidate ->
                        val wanted = normalizeSeriesTitle(series.name)
                        val found = normalizeSeriesTitle(candidate.title)
                        (if (wanted == found) 100 else if (found.contains(wanted) || wanted.contains(found)) 50 else 0) +
                            (if (series.year?.let { candidate.year?.toString() == it.take(4) } == true) 20 else 0) +
                            (if (candidate.posterUrl != null) 2 else 0)
                    }
                    ?.takeIf { candidate ->
                        val wanted = normalizeSeriesTitle(series.name)
                        val found = normalizeSeriesTitle(candidate.title)
                        wanted == found || found.contains(wanted) || wanted.contains(found)
                    } ?: return@runCatching

                val tmdbDetails = catalogRepository.getDetails(tmdbItem)
                val enrichedSeasons = providerDetails.seasons.map { providerSeason ->
                    val tmdbSeason = tmdbDetails.seasons.firstOrNull { it.number == providerSeason.number }
                    val tmdbEpisodes = if (tmdbSeason != null) {
                        runCatching {
                            catalogRepository.getEpisodes(tmdbItem, providerSeason.number)
                        }.getOrDefault(emptyList())
                    } else emptyList()

                    val enrichedEpisodes = providerSeason.episodes.map { providerEpisode ->
                        val metadata = tmdbEpisodes.firstOrNull { it.number == providerEpisode.episode }
                        providerEpisode.copy(
                            name = metadata?.title?.takeIf { it.isNotBlank() } ?: providerEpisode.name,
                            overview = metadata?.overview,
                            stillUrl = metadata?.stillUrl,
                            runtimeMinutes = metadata?.runtimeMinutes,
                            available = true,
                        )
                    }
                    IptvSeason(
                        providerSeason.number,
                        tmdbSeason?.name?.takeIf { it.isNotBlank() } ?: providerSeason.name,
                        enrichedEpisodes,
                    )
                }
                _state.update {
                    it.copy(
                        selectedSeriesMetadata = tmdbDetails.item,
                        selectedSeriesDetails = IptvSeriesDetails(enrichedSeasons),
                        error = null,
                    )
                }
            }
        }
    }

    private fun normalizeSeriesTitle(value: String): String =
        java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]"), "")

    fun playVod(item: IptvVodItem, open: (IptvChannel) -> Unit) {
        viewModelScope.launch { runCatching { repository.getVodPlaybackChannel(item) }.onSuccess(open).onFailure { e -> _state.update { it.copy(error = e.message) } } }
    }

    fun playEpisode(episode: IptvEpisode, open: (IptvChannel) -> Unit) {
        viewModelScope.launch { runCatching { repository.getEpisodePlaybackChannel(episode) }.onSuccess(open).onFailure { e -> _state.update { it.copy(error = e.message) } } }
    }

    fun recordChannelPlay(id: String) {
        val next = playCounts.value + (id to ((playCounts.value[id] ?: 0) + 1))
        playCountsPrefs.edit().putInt(id, next.getValue(id)).apply()
        playCounts.value = next
        _state.update { it.copy(channelPlayCounts = next) }
    }

    fun toggleFavorite(id: String) {
        val next = if (id in favorites.value) favorites.value - id else favorites.value + id
        favoritesPrefs.edit().putStringSet("channel_ids", next).apply()
        favorites.value = next
        _state.update { it.copy(favoriteIds = next) }
    }

    init {
        if (repository.isConfigured) refresh()
        if (repository.hasSecondaryPlaylist) refreshSecondary()
    }

    fun importSecondaryPlaylist(content: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                repository.saveSecondaryPlaylist(content)
                repository.getSecondaryCategories() to repository.getSecondaryChannels()
            }.onSuccess { (categories, channels) ->
                _state.update { it.copy(loading = false, secondaryCategories = categories, secondaryChannels = channels) }
            }.onFailure { error ->
                _state.update { it.copy(loading = false, error = error.message ?: "No se pudo importar la lista secundaria.") }
            }
        }
    }

    fun refreshSecondary() {
        if (!repository.hasSecondaryPlaylist) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { repository.getSecondaryCategories() to repository.getSecondaryChannels() }
                .onSuccess { (categories, channels) ->
                    _state.update { it.copy(loading = false, secondaryCategories = categories, secondaryChannels = channels) }
                }
                .onFailure { error ->
                    _state.update { it.copy(loading = false, error = error.message ?: "No se pudo cargar la lista secundaria.") }
                }
        }
    }

    fun reportImportError(message: String) {
        _state.update { it.copy(error = message) }
    }

    fun addPlaylistSource(name: String, url: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                repository.addPlaylistSource(name, url)
                Triple(repository.getLiveCategories(), repository.getLiveChannels(), repository.getPlaylistSources())
            }.onSuccess { (categories, channels, sources) ->
                _state.update { it.copy(configured = true, loading = false, categories = categories, channels = channels, playlistSources = sources, error = null) }
            }.onFailure { error ->
                _state.update { it.copy(loading = false, error = error.message ?: "No se pudo añadir la lista.") }
            }
        }
    }

    fun removePlaylistSource(id: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                repository.removePlaylistSource(id)
                Triple(repository.getLiveCategories(), repository.getLiveChannels(), repository.getPlaylistSources())
            }.onSuccess { (categories, channels, sources) ->
                _state.update { it.copy(loading = false, categories = categories, channels = channels, playlistSources = sources, error = null) }
            }.onFailure { error ->
                _state.update { it.copy(loading = false, error = error.message ?: "No se pudo quitar la lista.") }
            }
        }
    }


    fun connect(server: String, username: String, password: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                repository.saveCredentials(server, username, password)
                Triple(repository.getLiveCategories(), repository.getLiveChannels(), repository.getPlaylistSources())
            }.onSuccess { (categories, channels, sources) ->
                _state.update { it.copy(configured = true, loading = false, error = null, categories = categories, channels = channels, playlistSources = sources, favoriteIds = favorites.value) }
            }.onFailure { error ->
                _state.update { it.copy(configured = repository.isConfigured, loading = false, error = error.message ?: "No se pudo conectar.") }
            }
        }
    }

    fun connectPlaylist(url: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                repository.savePlaylistUrl(url)
                Triple(repository.getLiveCategories(), repository.getLiveChannels(), repository.getPlaylistSources())
            }.onSuccess { (categories, channels, sources) ->
                _state.update { it.copy(configured = true, loading = false, error = null, categories = categories, channels = channels, playlistSources = sources, favoriteIds = favorites.value) }
            }.onFailure { error ->
                _state.update { it.copy(configured = repository.isConfigured, loading = false, error = error.message ?: "No se pudo cargar la lista IPTV.") }
            }
        }
    }

    fun refresh() {
        if (!repository.isConfigured) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { Triple(repository.getLiveCategories(), repository.getLiveChannels(), repository.getPlaylistSources()) }
                .onSuccess { (categories, channels, sources) -> _state.update { it.copy(configured = true, loading = false, error = null, categories = categories, channels = channels, playlistSources = sources, favoriteIds = favorites.value) } }
                .onFailure { error -> _state.update { it.copy(loading = false, error = error.message ?: "No se pudieron cargar los canales.") } }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            repository.clearCredentials()
            if (repository.isConfigured) {
                refresh()
            } else {
                _state.update { it.copy(configured = false, loading = false, categories = emptyList(), channels = emptyList(), playlistSources = emptyList(), error = null, favoriteIds = favorites.value) }
            }
        }
    }
}

/** Lista aplicaciones instaladas que declaran aceptar vídeo o listas HLS. */
private fun findCompatibleIptvPlayers(context: Context): List<ResolveInfo> {
    val packageManager = context.packageManager
    val mimeTypes = listOf("video/*", "application/vnd.apple.mpegurl", "application/x-mpegURL", "audio/x-mpegurl")
    val found = linkedMapOf<String, ResolveInfo>()
    mimeTypes.forEach { mimeType ->
        val intent = Intent(Intent.ACTION_VIEW).setType(mimeType)
        @Suppress("DEPRECATION")
        val matches = packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        matches.forEach { resolveInfo ->
            val activity = resolveInfo.activityInfo
            if (activity != null && activity.exported && activity.enabled) {
                found["${activity.packageName}/${activity.name}"] = resolveInfo
            }
        }
    }
    return found.values.sortedBy { it.loadLabel(packageManager).toString().lowercase() }
}
