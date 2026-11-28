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
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.model.WatchPlatform
import com.shieldstream.tv.ui.component.TopBar
import com.shieldstream.tv.ui.component.TopTab
import com.shieldstream.tv.ui.component.onBackKey

@Composable
fun MainScreen(
    onOpenItem: (CatalogItem) -> Unit,
    onOpenIptvChannel: (IptvChannel) -> Unit,
    onOpenSettings: () -> Unit,
    showIptv: Boolean = false,
    profileInitial: String? = null,
    profileAvatar: Int = 0,
    onSwitchProfile: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(TopTab.HOME) }
    LaunchedEffect(showIptv) {
        if (tab == TopTab.TELEGRAM || (!showIptv && tab == TopTab.IPTV)) tab = TopTab.HOME
    }
    var category by rememberSaveable { mutableStateOf<Category?>(null) }
    var watchPlatform by remember { mutableStateOf<WatchPlatform?>(null) }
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

    val saveable = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val openCategory = category
        val openWatchPlatform = watchPlatform
        when {
            openWatchPlatform != null -> WatchPlatformScreen(
                platform = openWatchPlatform, filter = filter, onItemClick = onOpenItem,
                onBack = { watchPlatform = null },
            )
            openCategory != null -> CategoryScreen(
                category = openCategory, filter = filter, onItemClick = onOpenItem,
                onBack = { category = null },
            )
            tab == TopTab.SEARCH || tab == TopTab.MY_LIST || tab == TopTab.IPTV || tab == TopTab.PELIS -> {
                var topBarFocused by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxSize().onBackKey(enabled = !topBarFocused) { focusTopBar() }) {
                    topBar(Modifier.onFocusChanged { topBarFocused = it.hasFocus })
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (tab) {
                            TopTab.SEARCH -> SearchScreen(onItemClick = onOpenItem)
                            TopTab.IPTV -> IptvScreen(onOpenChannel = onOpenIptvChannel)
                            TopTab.PELIS -> PelisScreen(onItemClick = onOpenItem)
                            else -> saveable.SaveableStateProvider("tab_${tab.name}") { MyListScreen(onItemClick = onOpenItem) }
                        }
                    }
                }
            }
            else -> saveable.SaveableStateProvider("tab_${tab.name}") {
                HomeScreen(
                    filter = filter, onItemClick = onOpenItem,
                    onOpenCategory = { category = it }, onOpenPlatform = { watchPlatform = it },
                    topBar = topBar, topBarRequester = topBarRequester, focusTopBar = focusTopBar,
                    preferTopBarFocus = focusMenuAfterSwitch,
                    onTopBarFocusConsumed = { focusMenuAfterSwitch = false },
                )
            }
        }
    }
}
