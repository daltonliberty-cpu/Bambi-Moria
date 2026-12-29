package com.shieldstream.tv.settings

import androidx.compose.ui.platform.LocalContext
import com.shieldstream.tv.ui.component.restartApp
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.domain.ResolutionPreference
import com.shieldstream.tv.domain.requestedQuality
import com.shieldstream.tv.ui.component.DaltonBrand
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.theme.DisplayFont

private val Background = Brush.verticalGradient(listOf(Color(0xFF0B1220), Color.Black))
private val Panel = Color(0xFF172231)
private val Muted = Color.White.copy(alpha = 0.62f)
private val Green = Color(0xFF46D369)
private val Red = Color(0xFFFF5A5F)
private val Accent = Color(0xFF24D6C3)

/**
 * Guía de configuración (primer arranque sin claves, o desde Ajustes → "Guía de configuración").
 * Bienvenida → 1 Catálogo (TMDB) → 2 Servicio debrid → 3 Subtítulos (SubDL, opcional) → Todo listo.
 * Cada paso explica cómo sacar la clave y enseña un QR que abre esa página en el móvil.
 *
 * [onExit]: Atrás en la bienvenida o "Más tarde". [onFinish]: "Empezar a ver".
 */
@Composable
fun SetupScreen(
    onFinish: () -> Unit,
    onExit: () -> Unit,
    viewModel: SetupViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Background)
            .onBackKey(enabled = true) { if (!viewModel.back()) onExit() },
    ) {
        val s = state as? SetupUiState.Ready ?: return@Box
        Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 24.dp)) {
            SetupHeader(s.step)
            Spacer(Modifier.height(14.dp))
            when (s.step) {
                SetupStep.WELCOME -> WelcomeStep(
                    onStart = viewModel::next,
                    onLater = onExit,
                    onLanguage = {
                        val other = if (Lang.isEnglish) AppLanguage.ES else AppLanguage.EN
                        viewModel.setLanguage(other) { restartApp(context) }
                    },
                )
                SetupStep.RESOLUTION -> ResolutionChoiceStep(selected = s.resolutionPreference, maxDisplayQuality = viewModel.maxDisplayQuality, onSelect = viewModel::setResolutionPreference, onContinue = viewModel::next)
                SetupStep.DEBRID -> DebridChoiceStep(
                    state = s,
                    onChoose = viewModel::chooseDebrid,
                    onContinue = viewModel::continueDebrid,
                )
                SetupStep.DEBRID_KEY -> KeyStep(
                    state = s,
                    service = s.debrid.apiService,
                    title = tr("Clave de ${s.debrid.title}", "${s.debrid.title} key"),
                    intro = tr("Has elegido ${s.debrid.title}. Introduce únicamente la clave de ese servicio.", "You chose ${s.debrid.title}. Enter only that service's key.") +
                        if (s.debrid.viaTorrentio) tr(" La conexión se realiza a través de Torrentio, como en Stremio.", " The connection works through Torrentio, like in Stremio.") else "",
                    steps = debridSteps(s.debrid),
                    required = true,
                    onSubmit = { viewModel.submitKey(s.debrid.apiService, it) },
                    onNext = viewModel::backToDebrid,
                    onTyping = viewModel::clearError,
                )
                SetupStep.SUBDL -> KeyStep(
                    state = s,
                    service = ApiService.SUBDL,
                    title = tr("Subtítulos extra", "Extra subtitles"),
                    intro = tr("Opcional. Con una clave de SubDL aparecen más subtítulos externos. OpenSubtitles y Podnapisi ", "Optional. With a SubDL key you get more external subtitles. OpenSubtitles and Podnapisi ") +
                        tr("ya funcionan sin clave.", "already work without a key."),
                    steps = listOf(
                        tr("Crea una cuenta gratis en subdl.com.", "Create a free account at subdl.com."),
                        tr("Entra en tu panel → API y genera una clave.", "Go to your panel → API and generate a key."),
                        tr("Cópiala y escríbela aquí. Si no la quieres, pulsa «Saltar».", "Copy it and type it here. If you don't want it, press “Skip”."),
                    ),
                    required = false,
                    onSubmit = { viewModel.submitKey(ApiService.SUBDL, it) },
                    onNext = viewModel::next,
                    onTyping = viewModel::clearError,
                )
                SetupStep.DONE -> DoneStep(state = s, onFinish = onFinish)
            }
        }
    }
}


@Composable
private fun ColumnScope.ResolutionChoiceStep(
    selected: ResolutionPreference,
    maxDisplayQuality: com.shieldstream.tv.model.Quality,
    onSelect: (ResolutionPreference) -> Unit,
    onContinue: () -> Unit,
) {
    val options = listOf(
        ResolutionPreference.AUTO to tr("Automática (según pantalla)", "Automatic (based on display)"),
        ResolutionPreference.UHD_4K to "4K / UHD · 2160p",
        ResolutionPreference.FHD_1080 to "Full HD · 1080p",
        ResolutionPreference.HD_720 to "HD · 720p",
        ResolutionPreference.SD to "SD · 480p",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth().weight(1f)) {
        Text(tr("ELIGE LA CALIDAD PREFERIDA", "CHOOSE YOUR PREFERRED QUALITY"), fontFamily = DisplayFont, fontSize = 34.sp, color = Color.White)
        Spacer(Modifier.height(10.dp))
        Text(tr("D+ pondrá primero los enlaces de esta calidad, pero mantendrá disponibles los demás. Podrás cambiarlo después en Ajustes.", "D+ will prioritize links at this quality but keep other resolutions available. You can change it later in Settings."), color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(22.dp))
        options.forEach { (value, label) ->
            TvButton(text = (if (selected == value) "✓ " else "") + label, onClick = { onSelect(value) }, modifier = Modifier.fillMaxWidth(0.65f).padding(vertical = 5.dp))
        }
        val requested = selected.requestedQuality()
        if (requested != null && requested.rank > maxDisplayQuality.rank) {
            Spacer(Modifier.height(8.dp))
            Text(tr("La pantalla detectada llega aproximadamente a " + maxDisplayQuality.label + ". Se priorizará ese máximo, sin ocultar enlaces 4K.", "The detected display reaches approximately " + maxDisplayQuality.label + ". That maximum will be prioritized without hiding 4K links."), color = Color(0xFFF5B83D), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(18.dp))
        TvButton(text = tr("Continuar", "Continue"), onClick = onContinue)
    }
}

@Composable
private fun ColumnScope.DebridChoiceStep(
    state: SetupUiState.Ready,
    onChoose: (DebridService) -> Unit,
    onContinue: () -> Unit,
) {
    val firstRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstRequester.requestFocus() }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().weight(1f),
    ) {
        Text(tr("CONFIGURA TUS SERVICIOS DEBRID", "CONFIGURE YOUR DEBRID SERVICES"), fontFamily = DisplayFont, fontSize = 38.sp, color = Color.White)
        Spacer(Modifier.height(8.dp))
        Text(
            tr("Puedes añadir todos los proveedores que tengas contratados. Torrentio y Comet consultarán en paralelo las cuentas configuradas; otros buscadores usarán su ruta compatible. Selecciona uno para introducir su clave.", "Add every provider you subscribe to. D+ will search all configured accounts in parallel. Select one to enter its API key."),
            style = MaterialTheme.typography.bodyLarge,
            color = Muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        DebridService.entries.filterNot { it == DebridService.DEBRID_LINK }.chunked(3).forEachIndexed { rowIndex, services ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(vertical = 7.dp)) {
                services.forEachIndexed { index, service ->
                    TvButton(
                        text = (if (state.has(service.apiService)) "✓ " else "") + service.title,
                        onClick = { onChoose(service) },
                        modifier = Modifier.width(220.dp).then(
                            if (rowIndex == 0 && index == 0) Modifier.focusRequester(firstRequester) else Modifier,
                        ),
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        TvButton(
            text = tr("Continuar a subtítulos", "Continue to subtitles"),
            onClick = onContinue,
        )
    }
}

private fun debridSteps(debrid: DebridService): List<String> = when (debrid) {
    DebridService.REAL_DEBRID -> listOf(
        tr("Entra en real-debrid.com con tu cuenta (necesita Premium).", "Sign in at real-debrid.com (Premium required)."),
        tr("Abre la página del token: real-debrid.com/apitoken", "Open the token page: real-debrid.com/apitoken"),
        tr("Copia el token y escríbelo aquí.", "Copy the token and type it here."),
    )
    DebridService.TORBOX -> listOf(
        tr("Entra en torbox.app con tu cuenta.", "Sign in at torbox.app."),
        tr("Abre Settings y busca tu API key.", "Open Settings and find your API key."),
        tr("Cópiala y escríbela aquí.", "Copy it and type it here."),
    )
    DebridService.PREMIUMIZE -> listOf(
        tr("Entra en premiumize.me con tu cuenta.", "Sign in at premiumize.me."),
        tr("Abre «Account» y busca la API Key.", "Open “Account” and find the API Key."),
        tr("Cópiala y escríbela aquí.", "Copy it and type it here."),
    )
    DebridService.ALLDEBRID -> listOf(
        tr("Entra en alldebrid.com con tu cuenta.", "Sign in at alldebrid.com."),
        tr("Abre la página de claves de API (alldebrid.com/apikeys) y crea una.", "Open the API keys page (alldebrid.com/apikeys) and create one."),
        tr("Cópiala y escríbela aquí.", "Copy it and type it here."),
    )
    DebridService.DEBRID_LINK -> listOf(
        tr("Debrid-Link no está habilitado como proveedor en D+.", "Debrid-Link is not enabled as a provider in D+."),
    )
    DebridService.OFFCLOUD -> listOf(
        tr("Entra en offcloud.com con tu cuenta.", "Sign in at offcloud.com."),
        tr("Abre «Account» y busca tu API key.", "Open “Account” and find your API key."),
        tr("Cópiala y escríbela aquí.", "Copy it and type it here."),
    )
}

// ------------------------------------------------------------------ cabecera

@Composable
private fun SetupHeader(step: SetupStep) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        DaltonBrand(markSize = 36.dp, nameSize = 18.sp)
        Spacer(Modifier.weight(1f))
        step.number?.let { n ->
            Text(tr("PASO $n DE 3", "STEP $n OF 3"), fontFamily = DisplayFont, fontSize = 22.sp, color = Muted)
            Spacer(Modifier.width(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..3).forEach { i ->
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(5.dp)
                            .background(if (i <= n) Accent else Color.White.copy(alpha = 0.18f), RoundedCornerShape(3.dp)),
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ bienvenida

@Composable
private fun ColumnScope.WelcomeStep(onStart: () -> Unit, onLater: () -> Unit, onLanguage: () -> Unit) {
    val startRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { startRequester.requestFocus() }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().weight(1f),
    ) {
        DaltonBrand(markSize = 120.dp, nameSize = 44.sp)
        Spacer(Modifier.height(16.dp))
        Text(tr("Vamos a dejar Dalton+ listo", "Let's get Dalton+ ready"), fontFamily = DisplayFont, fontSize = 44.sp, color = Color.White)
        Text(
            tr("Son 3 pasos y solo se hace una vez. Puedes configurar uno o varios servicios Debrid; D+ aprovechará las cuentas en los buscadores compatibles.", "It takes 3 steps and you only do it once. You can configure one or more Debrid services; D+ will use all their keys."),
            style = MaterialTheme.typography.bodyLarge,
            color = Muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            WelcomeTile("1", "Debrid", tr("Añade varios", "Add multiple"))
            WelcomeTile("2", tr("Claves API", "API keys"), tr("Una por servicio", "One per service"))
            WelcomeTile("3", tr("Subtítulos", "Subtitles"), tr("Opcional (SubDL)", "Optional (SubDL)"))
        }
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(text = tr("Empezar", "Start"), onClick = onStart, modifier = Modifier.focusRequester(startRequester))
            TvButton(text = tr("Más tarde", "Later"), onClick = onLater)
            // Siempre en el otro idioma, para que lo entienda quien no lee el actual.
            TvButton(text = if (Lang.isEnglish) "Español" else "English", onClick = onLanguage)
        }
    }
}

@Composable
private fun WelcomeTile(number: String, title: String, subtitle: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .width(240.dp)
            .background(Panel, RoundedCornerShape(14.dp))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        StepNumber(number)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

@Composable
private fun StepNumber(text: String, color: Color = Accent, size: Dp = 30.dp) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size).background(color, CircleShape)) {
        Text(text, fontFamily = DisplayFont, fontSize = (size.value * 0.6f).sp, color = Color.White)
    }
}

// ------------------------------------------------------------------ paso con clave

/**
 * Explicación + pasos + recuadro de la clave a la izquierda; QR a la derecha.
 * Foco: recuadro → ▼ botón principal; ▲ desde el recuadro → selector (paso del debrid).
 */
@Composable
private fun ColumnScope.KeyStep(
    state: SetupUiState.Ready,
    service: ApiService,
    title: String,
    intro: String,
    steps: List<String>,
    required: Boolean,
    onSubmit: (String) -> Unit,
    onNext: () -> Unit,
    onTyping: () -> Unit,
    selector: (@Composable (Modifier) -> Unit)? = null,
) {
    val has = state.has(service)
    // Con clave ya puesta se enseña "Conectada" y Siguiente; "Cambiar clave" vuelve a abrir el recuadro.
    var editing by rememberSaveable(service) { mutableStateOf(!has) }
    val detail = state.details[service]

    var input by rememberSaveable(service) { mutableStateOf("") }
    val fieldRequester = remember(service) { FocusRequester() }
    val primaryRequester = remember(service) { FocusRequester() }
    val skipRequester = remember(service) { FocusRequester() }
    val selectorRequester = remember { FocusRequester() }
    // El foco se coloca al entrar en el paso y tras cada acción (guardar, "Cambiar clave"…), pero NO al cambiar de
    // servicio con ◀▶ en el selector: si no, cada pulsación sacaría el foco del selector.
    var focusRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.step, focusRequest) {
        withFrameNanos { }
        runCatching {
            when {
                // Paso opcional sin clave: foco en "Saltar". En la tele, el teclado se abre solo con que el recuadro
                // reciba el foco, y quien quiere saltarse el paso tendría que cerrarlo primero.
                editing && !required && !has -> skipRequester.requestFocus()
                editing -> fieldRequester.requestFocus()
                else -> primaryRequester.requestFocus()
            }
        }
    }
    LaunchedEffect(detail) {
        if (detail != null && editing) {
            editing = false
            focusRequest++
        }
    }

    Row(Modifier.fillMaxWidth().weight(1f)) {
        // Desplazable por si no cabe (paso del debrid con selector): el foco lleva la vista hasta los botones.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(title.uppercase(), fontFamily = DisplayFont, fontSize = 38.sp, color = Color.White)
            Text(intro, style = MaterialTheme.typography.bodyMedium, color = Muted)
            Spacer(Modifier.height(10.dp))
            steps.forEachIndexed { i, text ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    StepNumber("${i + 1}", color = Color.White.copy(alpha = 0.14f), size = 24.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
            }
            Spacer(Modifier.height(12.dp))
            selector?.let {
                it(Modifier.focusRequester(selectorRequester))
                Spacer(Modifier.height(10.dp))
            }
            if (editing) {
                KeyField(
                    value = input,
                    onValueChange = {
                        input = it
                        onTyping()
                    },
                    enabled = !state.checking,
                    placeholder = tr("${service.keyName} de ${service.title}", "${service.title} ${service.keyName}"),
                    onDone = { onSubmit(input) },
                    modifier = Modifier
                        .focusRequester(fieldRequester)
                        .focusProperties { if (selector != null) up = selectorRequester },
                    downRequester = primaryRequester,
                )
                Spacer(Modifier.height(10.dp))
                StatusLine(state, service)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(
                        text = if (state.checking) tr("Comprobando…", "Checking…") else tr("Comprobar y guardar", "Check and save"),
                        onClick = { onSubmit(input) },
                        enabled = !state.checking,
                        modifier = Modifier.focusRequester(primaryRequester),
                    )
                    when {
                        has -> TvButton(text = tr("Dejar la que hay", "Keep the current one"), onClick = {
                            editing = false
                            focusRequest++
                        })
                        !required -> TvButton(text = tr("Saltar", "Skip"), onClick = onNext, modifier = Modifier.focusRequester(skipRequester))
                    }
                }
            } else {
                ConfiguredRow(service = service, maskedKey = state.keys[service], detail = detail)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(
                        text = tr("Siguiente", "Next"),
                        onClick = onNext,
                        modifier = Modifier
                            .focusRequester(primaryRequester)
                            .focusProperties { if (selector != null) up = selectorRequester },
                    )
                    TvButton(text = tr("Cambiar clave", "Change key"), onClick = {
                        input = ""
                        editing = true
                        focusRequest++
                    })
                }
            }
        }
        Spacer(Modifier.width(36.dp))
        QrPanel(url = service.url)
    }
}

@Composable
private fun StatusLine(state: SetupUiState.Ready, service: ApiService) {
    val error = state.error
    val (text, color) = when {
        state.checking -> tr("Comprobando con ${service.title}…", "Checking with ${service.title}…") to Muted
        error != null -> error to Red
        else -> tr("Pulsa OK sobre el recuadro para escribir. Se comprueba con ${service.title} antes de guardarla.", "Press OK on the box to type. It's checked with ${service.title} before saving.") to Muted
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

@Composable
private fun ConfiguredRow(service: ApiService, maskedKey: String?, detail: String?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(Green.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
            .border(1.dp, Green.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp).background(Green, CircleShape)) {
            Text("✓", color = Color.Black, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                tr("${service.title} configurado", "${service.title} set up"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
            Text(
                listOfNotNull(detail, maskedKey?.let { tr("clave ····${it.takeLast(4)}", "key ····${it.takeLast(4)}") }).joinToString("  ·  "),
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
            )
        }
    }
}

/** Recuadro de clave: OK abre el teclado de la tele; ▼ baja a los botones (el campo se queda las flechas). */
@Composable
private fun KeyField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    placeholder: String,
    onDone: () -> Unit,
    downRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    // El teclado solo se abre si el OK se pulsó (y soltó) aquí: el OK de "Siguiente" del paso anterior suelta
    // la tecla ya con el foco en este recuadro y, si no, abría el teclado sin querer.
    var pressedHere by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(it.replace("\n", "").trim()) },
        singleLine = true,
        enabled = enabled,
        textStyle = TextStyle(color = Color.White, fontSize = 20.sp, fontFamily = FontFamily.Monospace),
        cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            // Compose abre el teclado solo con recibir el foco: aquí solo se abre con OK (ver onPreviewKeyEvent).
            showKeyboardOnFocus = false,
        ),
        keyboardActions = KeyboardActions(onDone = {
            keyboard?.hide()
            onDone()
        }),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                when (event.key) {
                    Key.DirectionCenter, Key.Enter -> {
                        if (event.type == KeyEventType.KeyDown) pressedHere = true
                        if (event.type == KeyEventType.KeyUp && pressedHere) {
                            pressedHere = false
                            keyboard?.show()
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) runCatching { downRequester.requestFocus() }
                        true
                    }
                    else -> false
                }
            },
        decorationBox = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF101119), RoundedCornerShape(10.dp))
                    .border(
                        width = if (focused) 2.dp else 1.dp,
                        color = if (focused) Color.White else Color.White.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 18.dp, vertical = 15.dp),
            ) {
                if (value.isEmpty()) {
                    Text(
                        if (focused) tr("Pulsa OK para escribir", "Press OK to type") else placeholder,
                        fontSize = 18.sp,
                        color = Color.White.copy(alpha = 0.35f),
                    )
                }
                field()
            }
        },
    )
}

/** QR que abre en el móvil la página donde se saca la clave (más cómodo que teclear la dirección). */
@Composable
private fun QrPanel(url: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(250.dp)
            .background(Panel, RoundedCornerShape(18.dp))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(20.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(190.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(12.dp),
        ) {
            QrCode(url, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(12.dp))
        Text(
            tr("Escanéalo con la cámara del móvil", "Scan it with your phone's camera"),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Text(
            url.removePrefix("https://").removePrefix("www."),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun QrCode(url: String, modifier: Modifier = Modifier) {
    val matrix: BitMatrix? = remember(url) {
        runCatching {
            QRCodeWriter().encode(
                url,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
            )
        }.getOrNull()
    }
    Canvas(modifier) {
        val m = matrix ?: return@Canvas
        val cell = size.minDimension / m.width
        for (y in 0 until m.height) {
            for (x in 0 until m.width) {
                if (m[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.6f, cell + 0.6f))
            }
        }
    }
}

// ------------------------------------------------------------------ final

@Composable
private fun ColumnScope.DoneStep(state: SetupUiState.Ready, onFinish: () -> Unit) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { requester.requestFocus() }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().weight(1f),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(84.dp).background(Green, CircleShape)) {
            Text("✓", color = Color.Black, fontSize = 44.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Text(tr("¡Todo listo!", "All set!"), fontFamily = DisplayFont, fontSize = 48.sp, color = Color.White)
        Text(
            tr("Puedes cambiar cualquier clave cuando quieras en Ajustes (la rueda de arriba a la derecha).", "You can change any key whenever you like in Settings (the gear at the top right)."),
            style = MaterialTheme.typography.bodyLarge,
            color = Muted,
        )
        Spacer(Modifier.height(22.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.width(560.dp),
        ) {
            SummaryRow(tr("Catálogo · TMDB", "Catalog · TMDB"), state.has(ApiService.TMDB), required = true)
            SummaryRow("Debrid · ${state.debrid.title}", state.has(state.debrid.apiService), required = true)
            SummaryRow(tr("Subtítulos extra · SubDL", "Extra subtitles · SubDL"), state.has(ApiService.SUBDL), required = false)
        }
        Spacer(Modifier.height(26.dp))
        TvButton(text = tr("Empezar a ver", "Start watching"), onClick = onFinish, modifier = Modifier.focusRequester(requester))
    }
}

@Composable
private fun SummaryRow(label: String, ok: Boolean, required: Boolean) {
    val (mark, color, note) = when {
        ok -> Triple("✓", Green, tr("Configurado", "Set up"))
        required -> Triple("!", Red, tr("Falta: sin esto no funcionará", "Missing: it won't work without this"))
        else -> Triple("–", Muted, tr("Sin configurar (opcional)", "Not set up (optional)"))
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(Panel, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(mark, color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.width(24.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f))
        Text(note, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}
