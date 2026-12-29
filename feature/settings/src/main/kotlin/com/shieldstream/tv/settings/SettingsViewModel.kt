package com.shieldstream.tv.settings

import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.ApiKeysRepository
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.domain.KeyCheck
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.ResolutionPreference
import com.shieldstream.tv.media.DisplayCapabilityDetector
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.domain.MoriaDatabaseManager
import com.shieldstream.tv.domain.MoriaDatabaseStatus
import com.shieldstream.tv.domain.WatchPlatformRepository
import com.shieldstream.tv.domain.PelisCatalogRepository
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.shieldstream.tv.model.WatchPlatform
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Estado de la clave de un servicio. */
sealed interface ServiceStatus {
    data object Missing : ServiceStatus
    data object Checking : ServiceStatus
    data class Ok(val detail: String?) : ServiceStatus
    data class Bad(val message: String) : ServiceStatus
}

data class ServiceUi(
    val service: ApiService,
    /** Últimos 4 caracteres a la vista, el resto con puntos. null = sin clave. */
    val maskedKey: String?,
    val status: ServiceStatus,
)

/** Ventana para escribir una clave nueva. */
data class DiagnosticItem(val name: String, val state: ServiceStatus)
data class DiagnosticReport(val running: Boolean = false, val items: List<DiagnosticItem> = emptyList())

data class KeyEditor(
    val service: ApiService,
    val hasKey: Boolean,
    val busy: Boolean = false,
    val error: String? = null,
)

sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data class Ready(
        val services: List<ServiceUi>,
        val bufferSeconds: Int,
        /** ◀▶ en el reproductor: miniaturas (true) o saltos de 10 s (false). */
        val seekThumbnails: Boolean,
        /** Servicio debrid en uso. */
        val debrid: DebridService,
        val editor: KeyEditor?,
        /** Idioma con el que arrancó la app (cambiarlo la reinicia). */
        val language: AppLanguage = Lang.current,
        val resolutionPreference: ResolutionPreference = ResolutionPreference.AUTO,
    ) : SettingsUiState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val apiKeys: ApiKeysRepository,
    private val settings: SettingsRepository,
    displayCapabilities: DisplayCapabilityDetector,
    private val moriaDatabase: MoriaDatabaseManager,
    private val watchPlatformRepository: WatchPlatformRepository,
    private val pelisCatalog: PelisCatalogRepository,
) : ViewModel() {

    private val statuses = MutableStateFlow<Map<ApiService, ServiceStatus>>(emptyMap())
    private val editor = MutableStateFlow<KeyEditor?>(null)
    private val moriaState = MutableStateFlow(MoriaDatabaseStatus(busy = true))
    private val _diagnostics = MutableStateFlow(DiagnosticReport())
    val diagnostics: StateFlow<DiagnosticReport> = _diagnostics
    val moriaStatus: StateFlow<MoriaDatabaseStatus> = moriaState
    private val _watchPlatforms = MutableStateFlow<List<WatchPlatform>>(emptyList())
    val watchPlatforms: StateFlow<List<WatchPlatform>> = _watchPlatforms
    val maxDisplayQuality: Quality = displayCapabilities.maxDisplayQuality()
    val resolutionPreference: StateFlow<ResolutionPreference> = settings.resolutionPreference
        .stateIn(viewModelScope, SharingStarted.Eagerly, ResolutionPreference.AUTO)

    fun setResolutionPreference(preference: ResolutionPreference) {
        viewModelScope.launch { settings.setResolutionPreference(preference) }
    }

    val hiddenWatchPlatforms: StateFlow<Set<Int>> = settings.hiddenWatchPlatforms
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** IPTV permanece oculta salvo que el usuario la active expresamente. */
    val showIptv: StateFlow<Boolean> = settings.showIptv
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setShowIptv(enabled: Boolean) {
        viewModelScope.launch { settings.setShowIptv(enabled) }
    }

    private val playback = combine(
        settings.maxBufferSeconds,
        settings.seekThumbnails,
        settings.debridService,
        settings.resolutionPreference,
    ) { buffer, thumbnails, debrid, resolution -> listOf(buffer, thumbnails, debrid, resolution) }

    val uiState: StateFlow<SettingsUiState> = combine(
        apiKeys.keys,
        statuses,
        playback,
        editor,
    ) { keys, status, playbackValues, edit ->
        val buffer = playbackValues[0] as Int
        val thumbnails = playbackValues[1] as Boolean
        val debrid = playbackValues[2] as DebridService
        val resolution = playbackValues[3] as ResolutionPreference
        SettingsUiState.Ready(
            services = ApiService.entries.filterNot { it == ApiService.TELEGRAM }.map { service ->
                val key = keys[service]
                ServiceUi(
                    service = service,
                    maskedKey = key?.let(::mask),
                    status = if (key.isNullOrBlank()) ServiceStatus.Missing else status[service] ?: ServiceStatus.Checking,
                )
            },
            bufferSeconds = buffer,
            seekThumbnails = thumbnails,
            debrid = debrid,
            editor = edit,
            resolutionPreference = resolution,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState.Loading)

    init {
        viewModelScope.launch { moriaState.value = moriaDatabase.status() }
        viewModelScope.launch {
            _watchPlatforms.value = runCatching { watchPlatformRepository.getPlatforms("ES") }.getOrDefault(emptyList())
        }
        // Al entrar se prueban todas las claves guardadas (en paralelo) para enseñar su estado real.
        apiKeys.keys.value.filterKeys { it != ApiService.TELEGRAM }.forEach { (service, key) ->
            if (!key.isNullOrBlank()) {
                viewModelScope.launch {
                    val result = apiKeys.check(service, key).toStatus()
                    statuses.update { it + (service to result) }
                }
            }
        }
    }

    /** Diagnóstico bajo demanda: claves, Moria local y respuesta real de PeLis. */
    fun runDiagnostics() {
        if (_diagnostics.value.running) return
        viewModelScope.launch {
            _diagnostics.value = DiagnosticReport(running = true)
            val results = coroutineScope {
                val keysJob = async {
                    apiKeys.keys.value.filterKeys { it != ApiService.TELEGRAM }.map { (service, key) ->
                        val result = if (key.isNullOrBlank()) ServiceStatus.Missing else
                            runCatching { withTimeout(15_000) { apiKeys.check(service, key).toStatus() } }
                                .getOrElse { ServiceStatus.Bad(it.message ?: "Tiempo agotado o error de conexión") }
                        DiagnosticItem(service.title, result)
                    }
                }
                val moriaJob = async {
                    val status = runCatching { withTimeout(10_000) { moriaDatabase.status() } }.getOrNull()
                    DiagnosticItem("Moria", if (status?.installed == true) ServiceStatus.Ok("${status.movieCount} películas · ${status.seriesCount} series") else ServiceStatus.Bad(status?.message ?: "No se pudo comprobar la base"))
                }
                val pelisJob = async {
                    val result = runCatching { withTimeout(25_000) { pelisCatalog.loadCatalogs() } }
                    val snapshot = result.getOrNull()
                    DiagnosticItem("PeLis", if (snapshot != null) ServiceStatus.Ok("${snapshot.available.size} títulos recibidos") else ServiceStatus.Bad(result.exceptionOrNull()?.message ?: "No responde"))
                }
                keysJob.await() + listOf(moriaJob.await(), pelisJob.await())
            }
            _diagnostics.value = DiagnosticReport(items = results)
        }
    }
    /** Importa una base SQLite elegida por el usuario; la validación ocurre antes de sustituir la anterior. */
    fun importMoriaDatabase(uri: String) {
        if (moriaState.value.busy) return
        viewModelScope.launch {
            moriaState.value = moriaState.value.copy(busy = true, message = "Copiando y comprobando la base Moria…")
            moriaState.value = moriaDatabase.importFromUri(uri)
        }
    }

    /** Guarda el idioma y avisa para reiniciar la app (lo hace la pantalla, que tiene el Context). */
    fun setLanguage(language: AppLanguage, onSaved: () -> Unit) {
        if (language == settings.language) return
        viewModelScope.launch {
            settings.setLanguage(language)
            onSaved()
        }
    }

    /** Buscadores de fuentes activados (se pinta aparte del resto del estado). */
    val providers: StateFlow<Set<SourceProvider>> =
        settings.sourceProviders.stateIn(viewModelScope, SharingStarted.Eagerly, SourceProvider.entries.toSet())

    /** Activa o desactiva un buscador; siempre queda al menos uno. */
    fun toggleProvider(p: SourceProvider) {
        viewModelScope.launch {
            val current = settings.sourceProviders.first()
            // Toda la sección a la vez (los buscadores propios van juntos bajo "The Pirate Bay").
            val group = SourceProvider.entries.filter { it.section == p.section }.toSet()
            val next = if (group.all { it in current }) current - group else current + group
            if (next.isNotEmpty()) settings.setSourceProviders(next)
        }
    }

    fun openEditor(service: ApiService) {
        editor.value = KeyEditor(service, hasKey = !apiKeys.keys.value[service].isNullOrBlank())
    }

    fun closeEditor() {
        if (editor.value?.busy != true) editor.value = null
    }

    /** Solo se guarda si el servicio la acepta: así nunca se queda una clave rota guardada. */
    fun saveKey(input: String) {
        val current = editor.value ?: return
        val key = input.trim()
        if (key.isEmpty()) {
            editor.value = current.copy(error = tr("Escribe la clave primero", "Type the key first"))
            return
        }
        editor.value = current.copy(busy = true, error = null)
        viewModelScope.launch {
            when (val result = apiKeys.check(current.service, key)) {
                is KeyCheck.Valid -> {
                    apiKeys.set(current.service, key)
                    statuses.update { it + (current.service to ServiceStatus.Ok(result.detail)) }
                    editor.value = null
                }
                is KeyCheck.Invalid -> editor.value = current.copy(busy = false, error = result.message)
            }
        }
    }

    /** Solo para servicios opcionales (SubDL). */
    fun removeKey() {
        val current = editor.value ?: return
        if (current.service.required) return
        viewModelScope.launch {
            apiKeys.set(current.service, null)
            statuses.update { it - current.service }
            editor.value = null
        }
    }

    fun setDebrid(service: DebridService) {
        viewModelScope.launch { settings.setDebridService(service) }
    }

    /** "Castellano primero" (aparte del UiState principal: no cambia nada más de la pantalla). */
    val spanishFirst: StateFlow<Boolean> = settings.spanishFirst
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setSpanishFirst(enabled: Boolean) {
        viewModelScope.launch { settings.setSpanishFirst(enabled) }
    }

    /** Series: siguiente episodio automático. */
    val autoNextEpisode: StateFlow<Boolean> = settings.autoNextEpisode
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setAutoNextEpisode(enabled: Boolean) {
        viewModelScope.launch { settings.setAutoNextEpisode(enabled) }
    }

    /** Categorías del Inicio ocultas (nombres). */
    val hiddenCategories: StateFlow<Set<String>> = settings.hiddenCategories
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Muestra u oculta una categoría. Nunca se ocultan todas: la última visible no se deja quitar. */
    fun toggleCategory(category: com.shieldstream.tv.model.Category) {
        val hidden = hiddenCategories.value
        val next = if (category.name in hidden) {
            hidden - category.name
        } else {
            val visibleLeft = com.shieldstream.tv.model.Category.entries.count { it.name !in hidden && it != category }
            if (visibleLeft == 0) return
            hidden + category.name
        }
        viewModelScope.launch { settings.setHiddenCategories(next) }
    }

    fun showAllCategories() {
        viewModelScope.launch { settings.setHiddenCategories(emptySet()) }
    }

    fun toggleWatchPlatform(platform: WatchPlatform) {
        viewModelScope.launch {
            val hidden = settings.hiddenWatchPlatforms.first()
            settings.setHiddenWatchPlatforms(if (platform.id in hidden) hidden - platform.id else hidden + platform.id)
        }
    }

    fun showAllWatchPlatforms() {
        viewModelScope.launch { settings.setHiddenWatchPlatforms(emptySet()) }
    }

    fun setSeekThumbnails(enabled: Boolean) {
        viewModelScope.launch { settings.setSeekThumbnails(enabled) }
    }

    fun changeBuffer(deltaSeconds: Int) {
        viewModelScope.launch {
            val now = settings.maxBufferSeconds.first()
            settings.setMaxBufferSeconds(now + deltaSeconds)
        }
    }

    private fun KeyCheck.toStatus(): ServiceStatus = when (this) {
        is KeyCheck.Valid -> ServiceStatus.Ok(detail)
        is KeyCheck.Invalid -> ServiceStatus.Bad(message)
    }

    private fun mask(key: String): String = if (key.length <= 4) "••••" else "••••••••  " + key.takeLast(4)
}
