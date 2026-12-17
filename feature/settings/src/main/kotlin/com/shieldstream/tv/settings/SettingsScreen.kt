package com.shieldstream.tv.settings

import android.content.Context

import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.ui.component.restartApp
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.tr
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import com.shieldstream.tv.settings.update.UpdateCard
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.DisplayFont

private val Background = Brush.verticalGradient(listOf(Color(0xFF151622), Color.Black))
private val CardColor = Color(0xFF1A1C27)
private val CardFocused = Color(0xFF2A2D3D)
private val CardShape = RoundedCornerShape(14.dp)
private val Muted = Color.White.copy(alpha = 0.6f)
private val Green = Color(0xFF46D369)
private val Amber = Color(0xFFF5B83D)
private val Red = Color(0xFFFF5A5F)

/**
 * Ajustes: claves de los servicios, búfer del reproductor y versión.
 * Nota de foco: ningún elemento cambia de tamaño al enfocarse (sin escala) y las formas se dibujan en el
 * propio fondo, sin clip: en la Shield el clip se perdía y salían esquinas cuadradas.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSetup: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ready = state as? SettingsUiState.Ready
    val context = LocalContext.current
    val moriaStatus by viewModel.moriaStatus.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val moriaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importMoriaDatabase(it.toString()) }
    }
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val showIptv by viewModel.showIptv.collectAsStateWithLifecycle()
    Box(
        Modifier
            .fillMaxSize()
            .background(Background)
            // Con la ventana de clave abierta, Atrás la cierra ella (va antes en la cadena de teclas).
            .onBackKey(enabled = ready?.editor == null) { onBack() },
    ) {
        when (val s = state) {
            SettingsUiState.Loading -> Unit
            is SettingsUiState.Ready -> {
                SettingsList(
                    state = s,
                    onEditKey = viewModel::openEditor,
                    onBuffer = viewModel::changeBuffer,
                    onSeekMode = viewModel::setSeekThumbnails,
                    onDebrid = viewModel::setDebrid,
                    onOpenSetup = onOpenSetup,
                    onLanguage = { language -> viewModel.setLanguage(language) { restartApp(context) } },
                    providers = providers,
                    onToggleProvider = viewModel::toggleProvider,
                    showIptv = showIptv,
                    onShowIptv = viewModel::setShowIptv,
                    onOpenIptvManagement = {
                        context.getSharedPreferences("iptv_ui", Context.MODE_PRIVATE).edit().putBoolean("open_manager", true).apply()
                        onBack()
                    },
                    moriaStatus = moriaStatus,
                    diagnostics = diagnostics,
                    onRunDiagnostics = viewModel::runDiagnostics,
                    onImportMoria = { moriaPicker.launch(arrayOf("*/*")) },
                )
                s.editor?.let { editor ->
                    KeyEditorDialog(
                        editor = editor,
                        onSave = viewModel::saveKey,
                        onRemove = viewModel::removeKey,
                        onClose = viewModel::closeEditor,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsList(
    state: SettingsUiState.Ready,
    onEditKey: (ApiService) -> Unit,
    onBuffer: (Int) -> Unit,
    onSeekMode: (Boolean) -> Unit,
    onDebrid: (DebridService) -> Unit,
    onOpenSetup: () -> Unit,
    onLanguage: (AppLanguage) -> Unit,
    providers: Set<SourceProvider>,
    onToggleProvider: (SourceProvider) -> Unit,
    showIptv: Boolean,
    onShowIptv: (Boolean) -> Unit,
    onOpenIptvManagement: () -> Unit,
    moriaStatus: com.shieldstream.tv.domain.MoriaDatabaseStatus,
    diagnostics: DiagnosticReport,
    onRunDiagnostics: () -> Unit,
    onImportMoria: () -> Unit,
) {
    val requesters = remember { ApiService.entries.associateWith { FocusRequester() } }
    val debridRequester = remember { FocusRequester() }
    // El foco vuelve a la tarjeta del servicio que se estaba editando (al entrar: el selector de debrid).
    var lastEdited by rememberSaveable { mutableStateOf<ApiService?>(null) }
    LaunchedEffect(state.editor == null) {
        if (state.editor == null) {
            withFrameNanos { }
            runCatching { (lastEdited?.let { requesters.getValue(it) } ?: debridRequester).requestFocus() }
        }
    }
    val debridUi = state.services.first { it.service == state.debrid.apiService }
    val otherServices = state.services.filter { !it.service.isDebrid && it.service != ApiService.TMDB }
    ProvideMinimalScroll(margin = 56.dp) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 120.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Column(Modifier.padding(bottom = 8.dp)) {
                    Text(tr("AJUSTES", "SETTINGS"), fontFamily = DisplayFont, fontSize = 52.sp, color = Color.White)
                    Text(
                        tr("Claves de los servicios, reproducción y versión de la app", "Service keys, playback and app version"),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Muted,
                    )
                }
            }
            item { SectionTitle(tr("Servicio debrid", "Debrid service")) }
            item {
                DebridSelectorCard(
                    active = state.debrid,
                    onChange = onDebrid,
                    modifier = Modifier.focusRequester(debridRequester),
                )
            }
            item(key = "debrid_key") {
                ServiceCard(
                    ui = debridUi,
                    onClick = {
                        lastEdited = debridUi.service
                        onEditKey(debridUi.service)
                    },
                    modifier = Modifier.focusRequester(requesters.getValue(debridUi.service)),
                )
            }
            item {
                Text(
                    if (state.debrid.viaTorrentio) {
                        tr("${state.debrid.title} funciona a través de Torrentio, como en Stremio: tu clave se envía a ", "${state.debrid.title} works through Torrentio, like in Stremio: your key is sent to ") +
                            tr("Torrentio para que consulte la caché y pida los enlaces. Real-Debrid, en cambio, se conecta ", "Torrentio so it can check the cache and request the links. Real-Debrid, on the other hand, connects ") +
                            tr("directamente.", "directly.")
                    } else {
                        tr("Real-Debrid se conecta directamente desde la Shield: la clave no sale de tu casa.", "Real-Debrid connects directly from the Shield: your key never leaves your home.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
            item { SectionTitle(tr("Otros servicios", "Other services")) }
            items(otherServices, key = { it.service.name }) { ui ->
                ServiceCard(
                    ui = ui,
                    onClick = {
                        lastEdited = ui.service
                        onEditKey(ui.service)
                    },
                    modifier = Modifier.focusRequester(requesters.getValue(ui.service)),
                )
            }
            item {
                Text(
                    tr("Torrentio (fuentes), OpenSubtitles y Podnapisi (subtítulos) no necesitan clave.", "Torrentio (sources), OpenSubtitles and Podnapisi (subtitles) don't need a key."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
            item { SectionTitle("Catálogo Moria") }
            item { MoriaDatabaseCard(status = moriaStatus, onImport = onImportMoria) }
            item { DiagnosticsCard(report = diagnostics, onRun = onRunDiagnostics) }
            item { SectionTitle(tr("IPTV experimental", "Experimental IPTV")) }
            item { IptvVisibilityCard(enabled = showIptv, onChange = onShowIptv) }
            item {
                FocusCard(onClick = onOpenIptvManagement) { _ ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Gestión de listas IPTV", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Color.White)
                            Text("Administra listas, actualización y reproductor.", style = MaterialTheme.typography.bodyMedium, color = Muted)
                        }
                        Text("ABRIR  ›", color = Amber, fontWeight = FontWeight.Bold)
                    }
                }
            }
            item { SectionTitle(tr("Buscadores de fuentes", "Source finders")) }
            // Una tarjeta por sección (Torrentio, The Pirate Bay = todos los buscadores propios, AIOStreams).
            items(SourceProvider.entries.distinctBy { it.section }) { p ->
                ProviderCard(p, enabled = SourceProvider.entries.filter { it.section == p.section }.all { it in providers }, onClick = { onToggleProvider(p) })
            }
            item { SpanishFirstCard() }
            item { SectionTitle(tr("Inicio", "Home")) }
            item { HomePlatformsCard() }
            item { SectionTitle("Idioma · Language") }
            item { LanguageCard(current = state.language, onApply = onLanguage) }
            item { SectionTitle(tr("Reproducción", "Playback")) }
            item { SeekModeCard(thumbnails = state.seekThumbnails, onChange = onSeekMode) }
            item { AutoNextCard() }
            item { BufferCard(seconds = state.bufferSeconds, onChange = onBuffer) }
            item { SectionTitle(tr("Acerca de", "About")) }
            item { AboutCard() }
            item { UpdateCard() }
            item { SetupGuideCard(onClick = onOpenSetup) }
        }
    }
}

@Composable
private fun IptvVisibilityCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    FocusCard(onClick = { onChange(!enabled) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    tr("Mostrar IPTV (experimental)", "Show IPTV (experimental)"),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    tr(
                        "Activa esta opción para mostrar IPTV en el menú principal y probar tus listas. Desactivada por defecto.",
                        "Enable this option to show IPTV in the main menu and test your playlists. Off by default.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
            }
            Spacer(Modifier.width(20.dp))
            Switch(checked = enabled, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun MoriaDatabaseCard(
    status: com.shieldstream.tv.domain.MoriaDatabaseStatus,
    onImport: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FocusCard { _ ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Moria", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Color.White)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (status.busy) tr("PROCESANDO", "WORKING") else if (status.installed) tr("INSTALADA", "INSTALLED") else tr("SIN INSTALAR", "NOT INSTALLED"),
                        color = if (status.installed) Green else Amber,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    status.message ?: tr("Cat\u00e1logo Moria y actualizaciones autom\u00e1ticas.", "Moria catalogue with automatic updates."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
                if (status.installed) {
                    Text("${tr("Pel\u00edculas", "Movies")}: ${status.movieCount}    ${tr("Series", "Series")}: ${status.seriesCount}", color = Color.White)
                    val updatedAt = status.lastUpdatedAt?.toLongOrNull()?.let { java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) }
                    Text("${tr("\u00daltima actualizaci\u00f3n", "Last updated")}: ${updatedAt ?: tr("Sin fecha registrada", "No date recorded")}", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        FocusCard(onClick = { if (!status.busy) onImport() }) { _ ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Importación manual", "Manual import"), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                Text(
                    if (status.busy) tr("Espera a que termine la operación actual", "Wait for the current operation to finish") else tr("Seleccionar / actualizar moria.cm3 desde el almacenamiento", "Select / update moria.cm3 from storage"),
                    color = if (status.busy) Muted else Green,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsCard(report: DiagnosticReport, onRun: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FocusCard(onClick = onRun) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Diagnóstico de servicios", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Color.White)
                Text(if (report.running) "Comprobando claves, Moria y PeLis…" else "Pulsa para comprobar qué servicios están configurados y responden.", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        report.items.forEach { item ->
            Row(Modifier.fillMaxWidth().background(CardColor, CardShape).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                    val detail = when (val status = item.state) {
                        ServiceStatus.Missing -> "Sin configurar"
                        ServiceStatus.Checking -> "Comprobando…"
                        is ServiceStatus.Ok -> status.detail ?: "Responde correctamente"
                        is ServiceStatus.Bad -> status.message
                    }
                    Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                StatusPill(item.state)
            }
        }
    }
}
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        fontFamily = DisplayFont,
        fontSize = 26.sp,
        color = Color.White.copy(alpha = 0.85f),
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp, start = 4.dp),
    )
}

/** Tarjeta enfocable común: fondo y borde con forma (sin clip ni escala). */
@Composable
private fun FocusCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxWidth()
            .background(if (focused) CardFocused else CardColor, CardShape)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.08f),
                shape = CardShape,
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick ?: {})
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        content(focused)
    }
}

@Composable
private fun ServiceCard(ui: ServiceUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(modifier = modifier, onClick = onClick) { focused ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceLogo(ui.service)
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        ui.service.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            ui.service.isDebrid -> tr("En uso", "In use")
                            ui.service.required -> tr("Necesaria", "Required")
                            else -> tr("Opcional", "Optional")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Muted,
                    )
                }
                Text(ui.service.usedFor, style = MaterialTheme.typography.bodyMedium, color = Muted)
                Spacer(Modifier.height(6.dp))
                Text(
                    ui.maskedKey ?: tr("Sin clave", "No key"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.45f),
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(ui.status)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (ui.maskedKey == null) tr("OK para añadir ›", "OK to add ›") else tr("OK para cambiar ›", "OK to change ›"),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (focused) Color.White else Color.Transparent,
                )
            }
        }
    }
}

@Composable
private fun ServiceLogo(service: ApiService) {
    val (initials, color) = when (service) {
        ApiService.REAL_DEBRID -> "RD" to Color(0xFF6DB33F)
        ApiService.TORBOX -> "TB" to Color(0xFF7C5CFF)
        ApiService.PREMIUMIZE -> "PM" to Color(0xFFE5533D)
        ApiService.ALLDEBRID -> "AD" to Color(0xFFE9A21B)
        ApiService.DEBRID_LINK -> "DL" to Color(0xFF2F7DE1)
        ApiService.OFFCLOUD -> "OC" to Color(0xFF1FA58E)
        ApiService.TMDB -> "TM" to Color(0xFF01B4E4)
        ApiService.SUBDL -> "SD" to Color(0xFFF08A24)
        ApiService.AIOSTREAMS -> "+" to Color(0xFF8E5CF7)
        ApiService.TELEGRAM -> "TG" to Color(0xFF229ED9)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(52.dp).background(color, CircleShape),
    ) {
        Text(initials, fontFamily = DisplayFont, fontSize = 24.sp, color = Color.White)
    }
}

@Composable
private fun StatusPill(status: ServiceStatus) {
    val (color, text) = when (status) {
        ServiceStatus.Missing -> Amber to tr("Sin configurar", "Not set up")
        ServiceStatus.Checking -> Muted to tr("Comprobando…", "Checking…")
        is ServiceStatus.Ok -> Green to (status.detail ?: tr("Conectado", "Connected"))
        is ServiceStatus.Bad -> Red to status.message
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 2.dp),
        )
    }
}

/** Vuelve a abrir la guía de configuración inicial (paso a paso, con QR). */
@Composable
private fun SetupGuideCard(onClick: () -> Unit) {
    FocusCard(onClick = onClick) { focused ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("Guía de configuración", "Setup guide"),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    tr("Repite paso a paso la configuración del primer arranque (catálogo, debrid y subtítulos).", "Repeat the first-run setup step by step (catalog, debrid and subtitles)."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
            }
            Text(
                tr("OK para abrir ›", "OK to open ›"),
                style = MaterialTheme.typography.labelLarge,
                color = if (focused) Color.White else Color.Transparent,
            )
        }
    }
}

/** Servicio debrid en uso: ◀ ▶ (u OK) recorren Real-Debrid, TorBox, Premiumize, AllDebrid, Debrid-Link y Offcloud. */
@Composable
internal fun DebridSelectorCard(active: DebridService, onChange: (DebridService) -> Unit, modifier: Modifier = Modifier) {
    val all = DebridService.entries
    fun shift(delta: Int) = onChange(all[(all.indexOf(active) + delta + all.size) % all.size])
    FocusCard(
        onClick = { shift(1) },
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> { shift(-1); true }
                Key.DirectionRight -> { shift(1); true }
                else -> false
            }
        },
    ) { focused ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("Servicio en uso", "Service in use"),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    if (active.viaTorrentio) tr("Fuentes y enlaces a través de Torrentio.", "Sources and links through Torrentio.") else tr("Conexión directa con Real-Debrid.", "Direct connection to Real-Debrid."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
            }
            Spacer(Modifier.width(24.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Arrow("◀", enabled = focused)
                    Text(
                        active.title.uppercase(),
                        fontFamily = DisplayFont,
                        fontSize = 30.sp,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                    Arrow("▶", enabled = focused)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    all.forEach { service ->
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(
                                    if (service == active) Color.White else Color.White.copy(alpha = 0.25f),
                                    CircleShape,
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Cómo funcionan ◀▶ en el reproductor. OK alterna; ◀ elige "Miniaturas" y ▶ "Saltos de 10 s".
 */
/**
 * "Castellano primero": en Fuentes y al pulsar Reproducir, las releases con audio en español van delante (tras las
 * que están en caché). Se detecta por la bandera de Torrentio o por el nombre (SPANISH, CASTELLANO, DUAL…).
 */
@Composable
private fun SpanishFirstCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.spanishFirst.collectAsStateWithLifecycle()
    FocusCard(
        onClick = { viewModel.setSpanishFirst(!enabled) },
        modifier = Modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> { viewModel.setSpanishFirst(true); true }
                Key.DirectionRight -> { viewModel.setSpanishFirst(false); true }
                else -> false
            }
        },
    ) { _ ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("Castellano primero", "Spanish audio first"),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    tr(
                        "Las fuentes con audio en español van delante (también al pulsar Reproducir). Se reconocen por la bandera o por el nombre: SPANISH, CASTELLANO, DUAL…",
                        "Sources with Spanish audio go first (also when you press Play). Detected by flag or name: SPANISH, CASTELLANO, DUAL…",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
            }
            Spacer(Modifier.width(24.dp))
            Row(
                Modifier
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(50))
                    .padding(4.dp),
            ) {
                SegmentOption(tr("Sí", "On"), selected = enabled)
                SegmentOption(tr("No", "Off"), selected = !enabled)
            }
        }
    }
}

/** Series: "Siguiente episodio" en los créditos y paso automático al terminar. ◀ = Sí, ▶ = No, OK cambia. */
@Composable
private fun AutoNextCard(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.autoNextEpisode.collectAsStateWithLifecycle()
    FocusCard(