package com.shieldstream.tv.home

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.model.IptvPlaylistSource
import com.shieldstream.tv.model.IptvVodItem
import com.shieldstream.tv.model.IptvSeriesItem
import com.shieldstream.tv.model.IptvSeriesDetails
import com.shieldstream.tv.model.IptvEpisode
import com.shieldstream.tv.ui.component.tvClickable
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// Tokens aislados: el rediseño afecta únicamente a la sección IPTV.
private val IptvBackground = IptvSkin.Page
private val IptvPanel = IptvSkin.Panel
private val IptvFocused = IptvSkin.PanelSelected
private val IptvAccent = IptvSkin.Accent
private val IptvDim = IptvSkin.Muted

data class IptvUiState(
    val configured: Boolean = false,
    val loading: Boolean = false,
    val categories: List<IptvCategory> = emptyList(),
    val channels: List<IptvChannel> = emptyList(),
    val error: String? = null,
    val favoriteIds: Set<String> = emptySet(),
    val hiddenChannelIds: Set<String> = emptySet(),
    val channelPlayCounts: Map<String, Int> = emptyMap(),
    val secondaryCategories: List<IptvCategory> = emptyList(),
    val secondaryChannels: List<IptvChannel> = emptyList(),
    val playlistSources: List<IptvPlaylistSource> = emptyList(),
    val vodCategories: List<IptvCategory> = emptyList(),
    val vodItems: List<IptvVodItem> = emptyList(),
    val seriesCategories: List<IptvCategory> = emptyList(),
    val seriesItems: List<IptvSeriesItem> = emptyList(),
    val selectedSeriesDetails: IptvSeriesDetails? = null,
    val seriesDetailsLoading: Boolean = false,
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
    var showChannelManager by remember { mutableStateOf(false) }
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
                    received.xtreamServer.isNotBlank() && received.xtreamUsername.isNotBlank() && received.xtreamPassword.isNotBlank() ->
                        viewModel.connect(received.xtreamServer, received.xtreamUsername, received.xtreamPassword)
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
    val visibleCategories = if (showAmigoKikito) state.secondaryCategories else state.categories
    val visibleChannels = (if (showAmigoKikito) state.secondaryChannels else state.channels)
        .filterNot { !showAmigoKikito && it.id in state.hiddenChannelIds }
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
    LaunchedEffect(activeTab, selectedCategoryId, showFavorites, searchQuery) {
        if (activeTab == "LIVE") channelListState.animateScrollToItem(0)
    }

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
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("D+  /  IPTV", color = IptvSkin.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                        Text("STAGE  •  TELEVISIÓN", color = IptvSkin.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        Modifier.background(IptvSkin.Panel, RoundedCornerShape(16.dp))
                            .border(1.dp, IptvSkin.Outline, RoundedCornerShape(16.dp))
                            .padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IptvIconAction("INICIO", selected = activeTab == "HOME", description = "Inicio IPTV", onClick = { activeTab = "HOME" })
                        IptvIconAction("DIRECTOS", selected = activeTab == "LIVE", description = "Canales en directo", onClick = { activeTab = "LIVE" })
                        IptvIconAction("VOD", selected = activeTab == "VOD", description = "Películas IPTV", onClick = { activeTab = "VOD" })
                        IptvIconAction("SERIES", selected = activeTab == "SERIES", description = "Series IPTV", onClick = { activeTab = "SERIES" })
                    }
                }
                if (activeTab == "HOME") {
                    IptvHomeHub(
                        state = state,
                        onOpenTab = { activeTab = it },
                        onPlayChannel = { channel -> selectedChannelId = channel.id; openChannel(channel) },
                        onPlayVod = { viewModel.playVod(it, onOpenChannel) },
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
                        Text(state.error ?: "Importa una lista IPTV mediante el código QR para cargar sus grupos y canales.", color = Color.White, fontSize = 18.sp)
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
                        Column(
                            Modifier.fillMaxWidth(0.24f).fillMaxHeight()
                                .background(IptvSkin.PanelRaised, RoundedCornerShape(18.dp))
                                .border(1.dp, IptvSkin.Outline, RoundedCornerShape(18.dp))
                                .padding(10.dp),
                        ) {
                            Text("EXPLORAR", color = IptvSkin.Muted, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 8.dp, top = 7.dp, bottom = 8.dp))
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
                        Column(
                            Modifier.weight(0.70f).fillMaxHeight()
                                .background(IptvSkin.Panel, RoundedCornerShape(18.dp))
                                .border(1.dp, IptvSkin.Outline, RoundedCornerShape(18.dp))
                                .padding(14.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("DIRECTOS", color = IptvSkin.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                    Text("CANALES EN VIVO", color = IptvSkin.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("${visibleChannels.size} CANALES", color = IptvSkin.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    if (!showAmigoKikito) IptvAction("GESTIONAR TDT", onClick = { showChannelManager = true })
                                }
                            }
                            OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, label = { Text("Buscar canal", fontSize = 12.sp) }, singleLine = true, colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = IptvSkin.Accent, unfocusedBorderColor = IptvSkin.Outline, focusedLabelColor = IptvSkin.Accent, unfocusedLabelColor = IptvSkin.Muted, cursorColor = IptvSkin.Accent), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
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
                        val selectedLiveChannel = visibleChannels.firstOrNull { it.id == selectedChannelId }
                        Column(
                            Modifier.weight(0.30f).fillMaxHeight()
                                .background(IptvSkin.PanelRaised, RoundedCornerShape(18.dp))
                                .border(1.dp, IptvSkin.Outline, RoundedCornerShape(18.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("CANAL SELECCIONADO", color = IptvSkin.Muted, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                            if (selectedLiveChannel == null) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("Selecciona un canal para ver su información.", color = IptvDim, fontSize = 12.sp)
                                }
                            } else {
                                Box(Modifier.fillMaxWidth().height(112.dp)
                                    .background(IptvSkin.Page, RoundedCornerShape(12.dp)).padding(12.dp),
                                    contentAlignment = Alignment.Center) {
                                    AsyncImage(model = selectedLiveChannel.iconUrl, contentDescription = selectedLiveChannel.name,
                                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                }
                                Text(selectedLiveChannel.name, color = IptvSkin.Text, fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text("TELEVISIÓN EN DIRECTO", color = IptvSkin.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                IptvAction("▶ REPRODUCIR", onClick = { openChannel(selectedLiveChannel) })
                                IptvAction(if (selectedLiveChannel.id in favoriteIds) "★ QUITAR FAVORITO" else "☆ AÑADIR FAVORITO",
                                    onClick = { viewModel.toggleFavorite(selectedLiveChannel.id) })
                            }
                        }
                    }
                }
            }
            if (showChannelManager) {
                IptvTdtChannelManagerDialog(
                    channels = state.channels.filter { it.id.startsWith("tdtes:") },
                    hiddenIds = state.hiddenChannelIds,
                    onDismiss = { showChannelManager = false },
                    onSave = viewModel::saveHiddenChannels,
                )
            }
            if (showPlaylistManager) {
                AlertDialog(
                    containerColor = IptvSkin.PanelRaised,
                    titleContentColor = IptvSkin.Text,
                    textContentColor = IptvSkin.Body,
                    shape = RoundedCornerShape(22.dp),
                    tonalElevation = 0.dp,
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
                                IptvAction("Añadir lista mediante QR", onClick = {
                                    runCatching { webManager.start() }
                                        .onSuccess { webSession = it; webManagerError = null }
                                        .onFailure { webManagerError = it.message ?: "No se pudo iniciar la importación QR." }
                                })
                                IptvAction("Elegir reproductor", onClick = { showPlaylistManager = false; pendingChannel = null; showPlayerPicker = true })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IptvAction("Cambiar acceso", onClick = { showPlaylistManager = false; showSetup = true })
                                IptvAction("Desconectar", onClick = { showPlaylistManager = false; viewModel.disconnect() })
                            }
                            Text("LISTAS IPTV AÑADIDAS", color = IptvDim, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            if (state.playlistSources.isEmpty()) {
                                Text("Todavía no has añadido listas IPTV remotas.", fontSize = 13.sp)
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
                            Text("Para añadir una lista nueva M3U o Xtream Codes, escanea el QR. Las listas ya añadidas se pueden quitar desde aquí.", fontSize = 12.sp)
                            if (state.error != null) Text(state.error.orEmpty(), color = IptvSkin.Error, fontSize = 12.sp)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showPlaylistManager = false }) { Text("Cerrar") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showPlaylistManager = false }) { Text("Cerrar") }
                    },
                )
            }

            if (playerError != null) {
                Text(playerError.orEmpty(), color = IptvSkin.Error, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
            if (webManagerError != null) {
                AlertDialog(
                    containerColor = IptvSkin.PanelRaised,
                    titleContentColor = IptvSkin.Text,
                    textContentColor = IptvSkin.Body,
                    shape = RoundedCornerShape(22.dp),
                    tonalElevation = 0.dp,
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
                    containerColor = IptvSkin.PanelRaised,
                    titleContentColor = IptvSkin.Text,
                    textContentColor = IptvSkin.Body,
                    shape = RoundedCornerShape(22.dp),
                    tonalElevation = 0.dp,
                    onDismissRequest = { webManager.stop(); webSession = null },
                    title = { Text("IMPORTAR LISTA IPTV CON QR") },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Conecta el móvil a la misma Wi-Fi y escanea para importar una lista M3U o configurar Xtream Codes (servidor, usuario y contraseña).", fontSize = 13.sp)
                            Image(qrBitmap, contentDescription = "Código QR para importar M3U o Xtream Codes", modifier = Modifier.size(210.dp))
                            Text(session.url, color = IptvAccent, fontSize = 11.sp)
                            Text("PIN: " + session.pin, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                            Text("El PIN es temporal. Permite importar M3U o enviar credenciales Xtream por la red local.", color = IptvDim, fontSize = 11.sp)
                        }
                    },
                    confirmButton = { TextButton(onClick = { webManager.stop(); webSession = null }) { Text("Cerrar") } },
                )
            }
            if (showPlayerPicker) {
                AlertDialog(
                    containerColor = IptvSkin.PanelRaised,
                    titleContentColor = IptvSkin.Text,
                    textContentColor = IptvSkin.Body,
                    shape = RoundedCornerShape(22.dp),
                    tonalElevation = 0.dp,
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
            LaunchedEffect(state.configured, showSetup, activeTab) {
                if (state.configured && !showSetup && activeTab == "LIVE") {
                    runCatching { focusRequester.requestFocus() }
                }
            }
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
                OutlinedTextField(server, { server = it }, label = { Text("Servidor (http:// o https://)") }, singleLine = true, colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = IptvSkin.Accent, unfocusedBorderColor = IptvSkin.Outline, focusedLabelColor = IptvSkin.Accent, unfocusedLabelColor = IptvSkin.Muted, cursorColor = IptvSkin.Accent), modifier = Modifier.fillMaxWidth().focusRequester(first), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                if (server.trim().startsWith("http://", ignoreCase = true)) {
                    Text("HTTP no cifra usuario ni contraseña: alguien en la misma red podría verlos. Puedes continuar si confías en tu red; la app los guarda cifrados en este dispositivo.", color = IptvSkin.Info, fontSize = 12.sp)
                }
                OutlinedTextField(username, { username = it }, label = { Text("Usuario") }, singleLine = true, colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = IptvSkin.Accent, unfocusedBorderColor = IptvSkin.Outline, focusedLabelColor = IptvSkin.Accent, unfocusedLabelColor = IptvSkin.Muted, cursorColor = IptvSkin.Accent), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = IptvSkin.Accent, unfocusedBorderColor = IptvSkin.Outline, focusedLabelColor = IptvSkin.Accent, unfocusedLabelColor = IptvSkin.Muted, cursorColor = IptvSkin.Accent), modifier = Modifier.fillMaxWidth())
            }
            IptvSetupMode.PLAYLIST -> {
                Text("Pega el enlace que te han dado. Admite listas M3U/M3U8 y enlaces compartidos de Dropbox.", color = IptvDim, fontSize = 14.sp)
                OutlinedTextField(playlistUrl, { playlistUrl = it }, label = { Text("Enlace de lista IPTV") }, singleLine = true, colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = IptvSkin.Accent, unfocusedBorderColor = IptvSkin.Outline, focusedLabelColor = IptvSkin.Accent, unfocusedLabelColor = IptvSkin.Muted, cursorColor = IptvSkin.Accent), modifier = Modifier.fillMaxWidth().focusRequester(playlist), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                if (playlistUrl.trim().startsWith("http://", ignoreCase = true)) {
                    Text("HTTP no cifra el enlace; si contiene usuario y contraseña, alguien en la misma red podría verlos. Puedes continuar si confías en tu red.", color = IptvSkin.Info, fontSize = 12.sp)
                }
            }
        }
        if (error != null) Text(error, color = IptvSkin.Error, fontSize = 14.sp)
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
        modifier = Modifier.background(if (focused) IptvSkin.Accent else if (selected) IptvFocused else IptvPanel, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

@Composable
private fun IptvStageSectionHeader(title: String, subtitle: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.width(3.dp).height(17.dp).background(IptvSkin.Accent, RoundedCornerShape(2.dp)))
            Text(title, color = IptvSkin.Text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = IptvSkin.Muted, fontSize = 10.sp, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun IptvHomeHub(
    state: IptvUiState,
    onOpenTab: (String) -> Unit,
    onPlayChannel: (IptvChannel) -> Unit,
    onPlayVod: (IptvVodItem) -> Unit,
) {
    val channels = state.channels.sortedByDescending { state.channelPlayCounts[it.id] ?: 0 }
        .filter { (state.channelPlayCounts[it.id] ?: 0) > 0 }.take(12)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Cabecera principal: la portada IPTV comparte el lenguaje visual de Directos, VOD y Series.
        Row(
            Modifier.fillMaxWidth()
                .background(
                    Brush.horizontalGradient(listOf(IptvSkin.PanelSelected, IptvSkin.PanelRaised, IptvSkin.Panel)),
                    RoundedCornerShape(20.dp),
                )
                .border(1.dp, IptvSkin.Outline, RoundedCornerShape(20.dp))
                .padding(horizontal = 20.dp, vertical = 15.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("TU IPTV", color = IptvSkin.Accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                Text("Todo tu entretenimiento", color = IptvSkin.Text, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                Text("Canales en directo, cine y series en un mismo lugar.", color = IptvSkin.Body, fontSize = 11.sp)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${state.channels.size}", color = IptvSkin.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("CANALES", color = IptvSkin.Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Accesos principales con contadores reales del catálogo cargado.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            IptvHomeShortcut(
                modifier = Modifier.weight(1f),
                eyebrow = "TELEVISIÓN",
                title = "DIRECTOS",
                detail = "${state.channels.size} canales",
                action = "ENTRAR  ›",
                onClick = { onOpenTab("LIVE") },
            )
            IptvHomeShortcut(
                modifier = Modifier.weight(1f),
                eyebrow = "A LA CARTA",
                title = "CINE IPTV",
                detail = "${state.vodItems.size} películas",
                action = "EXPLORAR  ›",
                onClick = { onOpenTab("VOD") },
            )
            IptvHomeShortcut(
                modifier = Modifier.weight(1f),
                eyebrow = "TEMPORADAS",
                title = "SERIES IPTV",
                detail = "${state.seriesItems.size} series",
                action = "EXPLORAR  ›",
                onClick = { onOpenTab("SERIES") },
            )
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IptvStageSectionHeader("TUS CANALES", "Acceso rápido a los que más utilizas")
        }
        if (channels.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().background(IptvSkin.Panel, RoundedCornerShape(14.dp))
                    .border(1.dp, IptvSkin.Outline, RoundedCornerShape(14.dp)).padding(14.dp),
            ) {
                Text("Cuando reproduzcas canales, tus favoritos de uso aparecerán aquí.", color = IptvDim, fontSize = 11.sp)
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(channels, key = { "channel-${it.id}" }) { channel ->
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        Modifier.width(145.dp)
                            .background(IptvSkin.PanelRaised, RoundedCornerShape(14.dp))
                            .border(if (focused) 2.dp else 1.dp, if (focused) IptvSkin.FocusOutline else IptvSkin.Outline, RoundedCornerShape(14.dp))
                            .onFocusChanged { focused = it.isFocused }
                            .tvClickable(onClick = { onPlayChannel(channel) }).padding(9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            Modifier.size(width = 92.dp, height = 58.dp)
                                .background(IptvSkin.Page, RoundedCornerShape(9.dp)).padding(7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            AsyncImage(channel.iconUrl, contentDescription = channel.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                        Text(channel.name, color = IptvSkin.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${state.channelPlayCounts[channel.id] ?: 0} reproducciones", color = IptvSkin.Muted, fontSize = 9.sp)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IptvStageSectionHeader("CINE IPTV", "Películas disponibles en tu lista")
        }
        if (state.vodItems.isEmpty() && state.loading) {
            Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IptvAccent)
            }
        } else if (state.vodItems.isEmpty()) {
            Text("No hay películas VOD disponibles.", color = IptvDim, fontSize = 11.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                items(state.vodItems.take(14), key = { "vod-${it.id}" }) { item ->
                    IptvCompactPosterCard(item.name, item.posterUrl, { onPlayVod(item) })
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IptvStageSectionHeader("SERIES IPTV", "Continúa explorando temporadas y capítulos")
        }
        if (state.seriesItems.isEmpty() && state.loading) {
            Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IptvAccent)
            }
        } else if (state.seriesItems.isEmpty()) {
            Text("No hay series disponibles.", color = IptvDim, fontSize = 11.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                items(state.seriesItems.take(14), key = { "series-${it.id}" }) { item ->
                    IptvCompactPosterCard(item.name, item.posterUrl, { onOpenTab("SERIES") })
                }
            }
        }
    }
}

@Composable
private fun IptvHomeShortcut(
    modifier: Modifier,
    eyebrow: String,
    title: String,
    detail: String,
    action: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .background(
                if (focused) IptvSkin.PanelSelected else IptvSkin.PanelRaised,
                RoundedCornerShape(15.dp),
            )
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) IptvSkin.FocusOutline else IptvSkin.Outline,
                RoundedCornerShape(15.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(eyebrow, color = IptvSkin.Muted, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
        Text(title, color = IptvSkin.Text, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, color = IptvSkin.Body, fontSize = 10.sp)
        Text(action, color = IptvSkin.Accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun IptvVodSeriesPanel(
    tab: String, state: IptvUiState, initialVodId: String?, initialSeriesId: String?,
    onInitialItemHandled: () -> Unit, onCategorySelected: (String?) -> Unit,
    onPlayVod: (IptvVodItem) -> Unit, onSelectSeries: (IptvSeriesItem) -> Unit,
    onBackToSeries: () -> Unit, onPlayEpisode: (IptvEpisode) -> Unit,
) {
    val isSeries = tab == "SERIES"
    val categories = if (isSeries) state.seriesCategories else state.vodCategories
    var selectedCategory by remember(tab) { mutableStateOf<String?>(null) }
    var selectedSeason by remember(tab) { mutableStateOf<Int?>(null) }
    var selectedVod by remember(tab) { mutableStateOf<IptvVodItem?>(null) }
    var selectedSeries by remember(tab) { mutableStateOf<IptvSeriesItem?>(null) }
    BackHandler(enabled = selectedVod != null || selectedSeries != null) {
        if (isSeries) { selectedSeries = null; selectedSeason = null; onBackToSeries() } else selectedVod = null
    }
    LaunchedEffect(tab, initialVodId, initialSeriesId, state.vodItems, state.seriesItems) {
        if (!isSeries && initialVodId != null) state.vodItems.firstOrNull { it.id == initialVodId }?.let { selectedVod = it; onInitialItemHandled() }
        if (isSeries && initialSeriesId != null) state.seriesItems.firstOrNull { it.id == initialSeriesId }?.let {
            selectedSeries = it; onSelectSeries(it); onInitialItemHandled()
        }
    }
    val vodItems = state.vodItems.filter { selectedCategory == null || it.categoryId == selectedCategory }
    val seriesItems = state.seriesItems.filter { selectedCategory == null || it.categoryId == selectedCategory }
    val count = if (isSeries) seriesItems.size else vodItems.size
    val isLoadingItems = if (isSeries) state.seriesItems.isEmpty() else state.vodItems.isEmpty()

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        // Navegación lateral reducida a una columna de categorías.
        Column(Modifier.weight(0.19f).fillMaxHeight().background(IptvSkin.PanelRaised, RoundedCornerShape(15.dp))
            .border(1.dp, IptvSkin.Outline, RoundedCornerShape(15.dp)).padding(8.dp)) {
            Text(if (isSeries) "GÉNEROS" else "CATEGORÍAS", color = IptvDim, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 7.dp, top = 6.dp, bottom = 8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { IptvCategoryButton("Todos", selectedCategory == null, { selectedCategory = null; onCategorySelected(null) }) }
                items(categories, key = { it.id }) { category ->
                    IptvCategoryButton(category.name, selectedCategory == category.id, { selectedCategory = category.id; onCategorySelected(category.id) })
                }
            }
        }

        // Catálogo central persistente: la ficha de una serie ya no reemplaza el catálogo.
        Column(Modifier.weight(if ((isSeries && selectedSeries != null) || (!isSeries && selectedVod != null)) 0.43f else 0.81f).fillMaxHeight()
            .background(IptvPanel, RoundedCornerShape(15.dp)).border(1.dp, IptvSkin.Outline, RoundedCornerShape(15.dp)).padding(9.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (isSeries) "SERIES" else "PELÍCULAS", color = IptvSkin.Text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    Text(if (isSeries) "CATÁLOGO IPTV" else "VÍDEO BAJO DEMANDA", color = IptvSkin.Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
                Text("$count", color = IptvSkin.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            if (state.loading && isLoadingItems) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = IptvAccent) }
            } else if (state.error != null && isLoadingItems) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(state.error, color = IptvDim) }
            } else if (isSeries) {
                LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 104.dp), modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    gridItems(seriesItems, key = { it.id }) { series ->
                        IptvCompactPosterCard(series.name, series.posterUrl, {
                            selectedSeason = null; selectedSeries = series; onSelectSeries(series)
                        }, selected = selectedSeries?.id == series.id)
                    }
                }
            } else {
                LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 112.dp), modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    gridItems(vodItems, key = { it.id }) { vod ->
                        IptvCompactPosterCard(vod.name, vod.posterUrl, { selectedVod = vod }, selected = selectedVod?.id == vod.id)
                    }
                }
            }
        }

        // Panel derecho independiente: ficha compacta arriba y episodios con scroll propio.
        if (!isSeries && selectedVod != null) {
            val item = selectedVod!!
            Column(Modifier.weight(0.38f).fillMaxHeight().background(IptvSkin.PanelRaised, RoundedCornerShape(15.dp))
                .border(1.dp, IptvSkin.Outline, RoundedCornerShape(15.dp)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("PELÍCULA IPTV", color = IptvSkin.Accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                AsyncImage(model = item.posterUrl, contentDescription = item.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 220.dp))
                Text(item.name, color = IptvSkin.Text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item.year?.takeIf { it.isNotBlank() }?.let { Text(it, color = IptvSkin.Muted, fontSize = 10.sp) }
                    item.rating?.takeIf { it.isNotBlank() && it != "0" }?.let { Text("★ $it", color = IptvSkin.Accent, fontSize = 10.sp) }
                }
                Text(item.plot?.takeIf { it.isNotBlank() } ?: "Sin sinopsis disponible.",
                    color = IptvSkin.Body, fontSize = 10.sp, maxLines = 7, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                IptvAction("‹ VOLVER AL CATÁLOGO", onClick = { selectedVod = null })
                IptvAction("▶ REPRODUCIR", onClick = { onPlayVod(item) })
            }
        } else if (isSeries && selectedSeries != null) {
            val series = selectedSeries!!
            Column(Modifier.weight(0.38f).fillMaxHeight().background(IptvSkin.PanelRaised, RoundedCornerShape(15.dp))
                .border(1.dp, IptvSkin.Outline, RoundedCornerShape(15.dp)).padding(9.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AsyncImage(model = series.posterUrl, contentDescription = series.name, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(48.dp).height(64.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("SERIE IPTV", color = IptvSkin.Accent, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
                        Text(series.name, color = IptvSkin.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { selectedSeries = null; selectedSeason = null; onBackToSeries() }) {
                            Text("VOLVER", fontSize = 9.sp, color = IptvSkin.Accent)
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
                val details = state.selectedSeriesDetails
                when {
                    state.seriesDetailsLoading && details == null ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = IptvAccent) }
                    state.error != null && details == null -> Text(state.error, color = IptvDim, fontSize = 10.sp)
                    details == null -> Text("Cargando episodios…", color = IptvDim, fontSize = 10.sp)
                    details.seasons.isEmpty() -> Text(state.error ?: "El proveedor no ha enviado episodios.", color = IptvDim, fontSize = 10.sp)
                    else -> {
                        Text("TEMPORADAS", color = IptvSkin.Muted, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(start = 3.dp, bottom = 4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(details.seasons, key = { it.number }) { season ->
                                IptvSeasonButton(season.name, selectedSeason == season.number ||
                                    (selectedSeason == null && season.number == details.seasons.firstOrNull()?.number),
                                    { selectedSeason = season.number })
                            }
                        }
                        val activeSeason = selectedSeason ?: details.seasons.firstOrNull()?.number
                        val episodes = details.seasons.firstOrNull { it.number == activeSeason }?.episodes.orEmpty()
                        Row(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("EPISODIOS", color = IptvSkin.Text, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                            Text("${episodes.size}", color = IptvSkin.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                        if (episodes.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("No hay capítulos en esta temporada.", color = IptvDim, fontSize = 10.sp)
                            }
                        } else {
                            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                items(episodes, key = { "${it.season}:${it.episode}:${it.id}" }) { episode ->
                                    IptvCompactEpisodeRow(episode) { onPlayEpisode(episode) }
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
private fun IptvCompactPosterCard(title: String, poster: String?, onClick: () -> Unit, selected: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().background(if (selected) IptvSkin.PanelSelected else IptvSkin.PanelRaised, shape)
        .border(if (focused) 3.dp else 1.dp, if (focused) IptvSkin.FocusOutline else IptvSkin.Outline, shape)
        .onFocusChanged { focused = it.isFocused }.tvClickable(onClick = onClick).padding(5.dp),
        horizontalAlignment = Alignment.Start) {
        AsyncImage(model = poster, contentDescription = title, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(116.dp))
        Text(title, color = IptvSkin.Text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp, end = 3.dp, top = 5.dp))
    }
}

@Composable
private fun IptvCompactEpisodeRow(episode: IptvEpisode, onPlay: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp)
        .background(if (focused) IptvSkin.PanelSelected else IptvSkin.Panel, shape)
        .border(if (focused) 2.dp else 1.dp, if (focused) IptvSkin.FocusOutline else IptvSkin.Outline, shape)
        .onFocusChanged { focused = it.isFocused }.tvClickable(onClick = onPlay)
        .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(29.dp).background(if (focused) IptvSkin.Accent else IptvSkin.PanelSelected, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center) {
            Text(episode.episode.toString().padStart(2, '0'), color = if (focused) IptvSkin.FocusText else IptvSkin.Accent,
                fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        }
        Text(episode.name, Modifier.weight(1f), color = IptvSkin.Text, fontSize = 10.sp, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("▶", color = IptvSkin.Accent, fontSize = 11.sp)
    }
}

@Composable
private fun IptvMetadataHeader(
    title: String, poster: String?, year: String?, rating: String?, plot: String?, kind: String,
    onBack: () -> Unit, actionLabel: String? = null, onAction: (() -> Unit)? = null,
) {
    val heroShape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 218.dp)
            .background(
                Brush.horizontalGradient(listOf(IptvSkin.PanelSelected.copy(alpha = 0.72f), IptvSkin.PanelRaised, IptvSkin.Panel)),
                heroShape,
            )
            .border(1.dp, IptvSkin.Outline, heroShape)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = poster,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(132.dp).height(186.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(kind, color = IptvSkin.Accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
            Text(title, color = IptvSkin.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                year?.takeIf { it.isNotBlank() }?.let { Text(it, color = IptvSkin.Muted, fontSize = 11.sp) }
                rating?.takeIf { it.isNotBlank() && it != "0" }?.let { Text("★ $it", color = IptvSkin.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
            Text(
                plot?.takeIf { it.isNotBlank() } ?: "Sin sinopsis disponible.",
                color = IptvSkin.Body,
                fontSize = 11.sp,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 5.dp)) {
                IptvAction("‹ VOLVER", onClick = onBack)
                if (actionLabel != null && onAction != null) {
                    IptvAction("▶ $actionLabel", onClick = onAction)
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
}
@Composable
private fun IptvSeasonButton(title: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .background(
                if (focused) IptvSkin.Accent else if (selected) IptvSkin.PanelSelected else IptvSkin.PanelRaised,
                shape,
            )
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) IptvSkin.FocusOutline else if (selected) IptvSkin.Accent.copy(alpha = 0.55f) else IptvSkin.Outline,
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Box(Modifier.size(6.dp).background(if (focused) IptvSkin.FocusText else IptvSkin.Accent, CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title,
            color = if (focused) IptvSkin.FocusText else IptvSkin.Text,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun IptvEpisodeCard(
    episode: IptvEpisode,
    onPlay: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val episodeShape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 76.dp)
            .background(
                if (focused) Brush.horizontalGradient(listOf(IptvSkin.PanelSelected, IptvSkin.PanelRaised))
                else Brush.horizontalGradient(listOf(IptvSkin.PanelRaised, IptvSkin.Panel)),
                episodeShape,
            )
            .border(if (focused) 2.dp else 1.dp, if (focused) IptvSkin.FocusOutline else IptvSkin.Outline, episodeShape)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onPlay)
            .padding(horizontal = 15.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(width = 58.dp, height = 52.dp)
                .background(if (focused) IptvSkin.Accent else IptvSkin.Page, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                episode.episode.toString().padStart(2, '0'),
                color = if (focused) IptvSkin.FocusText else IptvSkin.Accent,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "EPISODIO ${episode.episode.toString().padStart(2, '0')}",
                color = if (focused) IptvSkin.Accent else IptvSkin.Muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp,
            )
            Text(
                episode.name,
                color = IptvSkin.Text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(38.dp)
                .background(if (focused) IptvSkin.FocusText.copy(alpha = 0.12f) else IptvSkin.PanelSelected, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            Text("▶", color = if (focused) IptvSkin.FocusText else IptvSkin.Accent, fontSize = 15.sp)
        }
    }
}

@Composable
private fun IptvPosterCard(title: String, poster: String?, year: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.width(132.dp)
            .background(IptvSkin.PanelRaised, shape)
            .border(if (focused) 3.dp else 1.dp, if (focused) IptvSkin.FocusOutline else IptvSkin.Outline, shape)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        AsyncImage(
            model = poster,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(176.dp),
        )
        Text(
            title,
            color = IptvSkin.Text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
        )
        year?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = IptvSkin.Muted, fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 3.dp))
        }
    }
}

@Composable
private fun IptvCategoryButton(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth()
            .background(
                if (focused) IptvSkin.PanelSelected else if (selected) IptvSkin.PanelRaised else Color.Transparent,
                RoundedCornerShape(13.dp),
            )
            .border(
                if (focused) 2.dp else if (selected) 1.dp else 0.dp,
                if (focused) IptvSkin.FocusOutline else if (selected) IptvSkin.FocusOutline.copy(alpha = 0.35f) else Color.Transparent,
                RoundedCornerShape(13.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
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
    var favoriteFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(15.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .background(
                Brush.horizontalGradient(if (focused || selected) listOf(IptvSkin.PanelSelected, IptvSkin.PanelRaised)
                else listOf(IptvSkin.PanelRaised, IptvSkin.PanelRaised)),
                shape,
            )
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) IptvSkin.FocusOutline else if (selected) IptvSkin.Accent.copy(alpha = 0.7f) else IptvSkin.Outline,
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Box(
            Modifier.size(width = 58.dp, height = 42.dp)
                .background(IptvSkin.Page, RoundedCornerShape(10.dp))
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = channel.iconUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                channel.name,
                color = IptvSkin.Text,
                fontSize = 13.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (selected) "REPRODUCIENDO" else "CANAL EN DIRECTO",
                color = if (selected) IptvSkin.Accent else IptvSkin.Muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp,
            )
        }
        Box(
            Modifier.size(40.dp)
                .background(
                    if (favoriteFocused) IptvSkin.PanelSelected else Color.Transparent,
                    RoundedCornerShape(11.dp),
                )
                .border(
                    if (favoriteFocused) 2.dp else 1.dp,
                    if (favoriteFocused) IptvSkin.FocusOutline else IptvSkin.Outline,
                    RoundedCornerShape(11.dp),
                )
                .onFocusChanged { favoriteFocused = it.isFocused }
                .tvClickable(onClick = onFavorite),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (favorite) "★" else "☆",
                color = if (favorite) IptvSkin.Accent else IptvSkin.Muted,
                fontSize = 19.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            "VER  ›",
            color = if (focused) IptvSkin.Accent else IptvSkin.Body,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun IptvIconAction(label: String, selected: Boolean, description: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val active = focused || selected
    Box(
        Modifier.size(width = 86.dp, height = 42.dp)
            .background(
                if (focused) IptvSkin.Accent else if (selected) IptvSkin.PanelSelected else Color.Transparent,
                RoundedCornerShape(12.dp),
            )
            .border(
                width = if (focused) 2.dp else if (selected) 1.dp else 1.dp,
                color = if (focused) IptvSkin.FocusOutline else if (selected) IptvSkin.FocusOutline.copy(alpha = 0.42f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
            )
            .semantics { contentDescription = description }
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (focused) IptvSkin.FocusText else if (active) IptvSkin.Accent else IptvSkin.Body,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun IptvAction(title: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        title,
        color = if (focused) Color.Black else Color.White,
        fontSize = 12.sp,
        modifier = Modifier.background(if (focused) IptvSkin.Accent else IptvPanel, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }.tvClickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 7.dp),
    )
}

@Composable
private fun IptvTdtChannelManagerDialog(
    channels: List<IptvChannel>,
    hiddenIds: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    val tdtChannelIds = remember(channels) { channels.map { it.id }.toSet() }
    var hiddenDraft by remember(channels, hiddenIds) {
        mutableStateOf(hiddenIds.toSet())
    }
    val hiddenTdtCount = hiddenDraft.intersect(tdtChannelIds).size
    val filtered = remember(channels, search) {
        channels.filter { search.isBlank() || it.name.contains(search.trim(), ignoreCase = true) }
    }
    AlertDialog(
        containerColor = IptvSkin.PanelRaised,
        titleContentColor = IptvSkin.Text,
        textContentColor = IptvSkin.Body,
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text("GESTIONAR CANALES TDT") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Marca todos los canales que quieras ocultar. Puedes buscar y marcar varios antes de guardar.", fontSize = 13.sp)
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Buscar canal", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${hiddenTdtCount} canales ocultos · ${channels.size} en total", color = IptvSkin.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                LazyColumn(Modifier.heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(filtered, key = { it.id }) { channel ->
                        val checked = channel.id in hiddenDraft
                        Row(
                            Modifier.fillMaxWidth()
                                .tvClickable { hiddenDraft = if (checked) hiddenDraft - channel.id else hiddenDraft + channel.id }
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { value -> hiddenDraft = if (value) hiddenDraft + channel.id else hiddenDraft - channel.id },
                            )
                            Text(channel.name, color = IptvSkin.Text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(hiddenDraft); onDismiss() }) { Text("GUARDAR CAMBIOS") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { hiddenDraft = hiddenDraft - tdtChannelIds }) { Text("MOSTRAR TODOS") }
                TextButton(onClick = onDismiss) { Text("CANCELAR") }
            }
        },
    )
}

@HiltViewModel
class IptvViewModel @Inject constructor(
    private val repository: IptvRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    private val favoritesPrefs = context.getSharedPreferences("iptv_favorites", Context.MODE_PRIVATE)
    private val hiddenChannelsPrefs = context.getSharedPreferences("iptv_hidden_channels", Context.MODE_PRIVATE)
    private val hiddenChannelIds = hiddenChannelsPrefs.getStringSet("channel_ids", emptySet()).orEmpty().toSet()
    private val favorites = MutableStateFlow(favoritesPrefs.getStringSet("channel_ids", emptySet()).orEmpty().toSet())
    private val playCountsPrefs = context.getSharedPreferences("iptv_channel_usage", Context.MODE_PRIVATE)
    private val playCounts = MutableStateFlow(playCountsPrefs.all.mapNotNull { (key, value) -> (value as? Int)?.let { key to it } }.toMap())
    private val _state = MutableStateFlow(IptvUiState(configured = repository.isConfigured, favoriteIds = favorites.value, hiddenChannelIds = hiddenChannelIds, channelPlayCounts = playCounts.value))
    val state: StateFlow<IptvUiState> = _state.asStateFlow()

    private var selectedVodCategory: String? = null
    private var selectedSeriesCategory: String? = null
    private var seriesDetailsRequestId: Long = 0L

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
            _state.update { it.copy(loading = true, error = null) }
            runCatching { repository.getSeriesCategories() to repository.getSeriesItems() }
                .onSuccess { (categories, items) -> _state.update { it.copy(loading = false, seriesCategories = categories, seriesItems = items, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: "No se pudo cargar el catálogo de series.") } }
        }
    }

    fun clearSeriesDetails() {
        seriesDetailsRequestId++
        _state.update { it.copy(selectedSeriesDetails = null, seriesDetailsLoading = false, error = null) }
    }

    fun loadSeriesDetails(series: IptvSeriesItem) {
        val requestId = ++seriesDetailsRequestId
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = true,
                    seriesDetailsLoading = true,
                    error = null,
                    selectedSeriesDetails = null,
                )
            }

            // La ficha y los episodios salen exclusivamente de Xtream/IPTV.
            // No se consulta TMDB ni se sustituyen títulos, temporadas o episodios.
            val providerDetails = runCatching {
                repository.getSeriesDetails(series.id)
            }.getOrElse { error ->
                if (requestId != seriesDetailsRequestId) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        seriesDetailsLoading = false,
                        error = error.message ?: "No se pudieron cargar los episodios de Xtream.",
                    )
                }
                return@launch
            }

            if (requestId != seriesDetailsRequestId) return@launch
            _state.update {
                it.copy(
                    loading = false,
                    seriesDetailsLoading = false,
                    selectedSeriesDetails = providerDetails,
                    error = if (providerDetails.seasons.isEmpty()) {
                        "Xtream no ha devuelto episodios para esta serie."
                    } else null,
                )
            }
        }
    }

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

    fun saveHiddenChannels(ids: Set<String>) {
        hiddenChannelsPrefs.edit().putStringSet("channel_ids", ids.toSet()).apply()
        _state.update { it.copy(hiddenChannelIds = ids.toSet()) }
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