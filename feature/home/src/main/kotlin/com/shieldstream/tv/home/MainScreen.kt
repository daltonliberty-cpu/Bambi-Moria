package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import com.shieldstream.tv.ai.AiLocalAction
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.model.WatchPlatform
import com.shieldstream.tv.ui.component.TopBar
import com.shieldstream.tv.ui.component.TopTab
import com.shieldstream.tv.ui.component.onBackKey

/**
 * Contenedor principal: menú superior (🔍 · Inicio · Series · Películas · Mi lista · ⚙) + sección activa.
 * Las categorías (Dramas, Anime…) se abren encima; Atrás vuelve. Atrás desde el menú sale de la app.
 */
@Composable
fun MainScreen(
    onOpenItem: (CatalogItem) -> Unit,
    onOpenIptvChannel: (IptvChannel) -> Unit,
    onOpenSettings: () -> Unit,
    showIptv: Boolean = false,
    /** Perfil activo para el avatar del menú (null = sin avatar). */
    profileInitial: String? = null,
    profileAvatar: Int = 0,
    onSwitchProfile: () -> Unit = {},
    onSetDebrid: (DebridService) -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(TopTab.HOME) }
    var assistantSearchQuery by rememberSaveable { mutableStateOf("") }
    var initialIptvVodId by rememberSaveable { mutableStateOf<String?>(null) }
    var initialIptvSeriesId by rememberSaveable { mutableStateOf<String?>(null) }
    val onHomeItemClick: (CatalogItem) -> Unit = { item ->
        when {
            item.id.startsWith("iptv_vod_") -> {
                initialIptvVodId = item.id.removePrefix("iptv_vod_")
                initialIptvSeriesId = null
                tab = TopTab.IPTV
            }
            item.id.startsWith("iptv_series_") -> {
                initialIptvSeriesId = item.id.removePrefix("iptv_series_")
                initialIptvVodId = null
                tab = TopTab.IPTV
            }
            else -> onOpenItem(item)
        }
    }
    LaunchedEffect(showIptv) {
        // TELEGRAM se conserva en el enum para restaurar estados antiguos, pero ya no es una pestaña.
        if (tab == TopTab.TELEGRAM || (!showIptv && tab == TopTab.IPTV)) tab = TopTab.HOME
    }
    var category by rememberSaveable { mutableStateOf<Category?>(null) }
    var watchPlatform by remember { mutableStateOf<WatchPlatform?>(null) }
    // Tras cambiar de pestaña, el foco se queda en el menú (como Netflix) en vez de saltar a la portada.
    var focusMenuAfterSwitch by remember { mutableStateOf(false) }
    val topBarRequester = remember { FocusRequester() }
    val filter = when (tab) {
        TopTab.TV -> HomeFilter.TV
        TopTab.MOVIES -> HomeFilter.MOVIES
        else -> HomeFilter.ALL
    }
    val focusTopBar: () -> Unit = { runCatching { topBarRequester.requestFocus() } }
    val topBar: @Composable (Modifier) -> Unit = { modifier ->
        TopBar(
            selected = tab,
            showIptv = showIptv,
            onSelect = { selected ->
                if (selected != tab) {
                    tab = selected
                    focusMenuAfterSwitch = selected != TopTab.SEARCH && selected != TopTab.MY_LIST
                }
            },
            onSettings = onOpenSettings,
            selectedRequester = topBarRequester,
            modifier = modifier,
            profileInitial = profileInitial,
            profileAvatar = profileAvatar,
            onProfile = onSwitchProfile,
        )
    }

    // Guarda el estado de cada pestaña (foco, filas, portada) aunque se tape con una categoría: al volver
    // con Atrás todo sigue donde estaba.
    val saveable = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val openCategory = category
        val openWatchPlatform = watchPlatform
        when {
            openWatchPlatform != null -> WatchPlatformScreen(
                platform = openWatchPlatform,
                filter = filter,
                onItemClick = onOpenItem,
                onBack = { watchPlatform = null },
            )
            openCategory != null -> CategoryScreen(
                category = openCategory,
                filter = filter,
                onItemClick = onOpenItem,
                onBack = { category = null },
            )
            // Buscar y Mi lista: menú arriba fijo y la pantalla debajo. Atrás (fuera del menú) → menú.
            tab == TopTab.SEARCH || tab == TopTab.MY_LIST || tab == TopTab.IPTV || tab == TopTab.ASSISTANT -> {
                var topBarFocused by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxSize().onBackKey(enabled = !topBarFocused) { focusTopBar() }) {
                    topBar(Modifier.onFocusChanged { topBarFocused = it.hasFocus })
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        if (tab == TopTab.ASSISTANT) {
                            AssistantScreen(
                                onSearch = { query -> assistantSearchQuery = query; tab = TopTab.SEARCH },
                                onAction = { action ->
                                    when (action) {
                                        AiLocalAction.OPEN_IPTV -> if (showIptv) tab = TopTab.IPTV
                                        AiLocalAction.OPEN_SETTINGS -> onOpenSettings()
                                        AiLocalAction.SWITCH_PROFILE -> onSwitchProfile()
                                        AiLocalAction.DEBRID_RD -> onSetDebrid(DebridService.REAL_DEBRID)
                                        AiLocalAction.DEBRID_TORBOX -> onSetDebrid(DebridService.TORBOX)
                                        AiLocalAction.DEBRID_PREMIUMIZE -> onSetDebrid(DebridService.PREMIUMIZE)
                                        AiLocalAction.DEBRID_ALLDEBRID -> onSetDebrid(DebridService.ALLDEBRID)
                                        AiLocalAction.DEBRID_LINK -> onSetDebrid(DebridService.DEBRID_LINK)
                                        AiLocalAction.DEBRID_OFFCLOUD -> onSetDebrid(DebridService.OFFCLOUD)
                                        AiLocalAction.SEARCH, AiLocalAction.NONE -> Unit
                                    }
                                },
                            )
                        } else if (tab == TopTab.SEARCH) {
                            SearchScreen(onItemClick = onOpenItem, initialQuery = assistantSearchQuery)
                        } else if (tab == TopTab.IPTV) {
                            saveable.SaveableStateProvider("tab_${tab.name}") {
                                IptvScreen(
                                onOpenChannel = onOpenIptvChannel,
                                initialVodId = initialIptvVodId,
                                initialSeriesId = initialIptvSeriesId,
                                onInitialItemHandled = { initialIptvVodId = null; initialIptvSeriesId = null },
                            )
                            }
                        } else {
                            saveable.SaveableStateProvider("tab_${tab.name}") { MyListScreen(onItemClick = onOpenItem) }
                        }
                    }
                }
            }
            else -> saveable.SaveableStateProvider("tab_${tab.name}") {
                HomeScreen(
                    filter = filter,
                    onItemClick = onHomeItemClick,
                    onOpenCategory = { category = it },
                    onOpenPlatform = { watchPlatform = it },
                    topBar = topBar,
                    topBarRequester = topBarRequester,
                    focusTopBar = focusTopBar,
                    preferTopBarFocus = focusMenuAfterSwitch,
                    onTopBarFocusConsumed = { focusMenuAfterSwitch = false },
                )
            }
        }
    }
}
