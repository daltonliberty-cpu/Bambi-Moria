package com.shieldstream.tv

import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.shieldstream.tv.details.DetailsScreen
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.home.MainScreen
import com.shieldstream.tv.player.PlayerScreen
import com.shieldstream.tv.player.IptvPlayerScreen
import com.shieldstream.tv.settings.SettingsScreen
import com.shieldstream.tv.settings.SettingsViewModel
import com.shieldstream.tv.settings.SetupGateViewModel
import com.shieldstream.tv.settings.SetupScreen
import com.shieldstream.tv.settings.profiles.ProfileEditScreen
import com.shieldstream.tv.settings.profiles.ProfileEditViewModel
import com.shieldstream.tv.settings.profiles.ProfilePickerScreen
import com.shieldstream.tv.settings.profiles.ProfilesViewModel
import com.shieldstream.tv.settings.profiles.TraktConnectScreen
import com.shieldstream.tv.settings.update.UpdatePrompt

@Composable
fun AppNavHost(holder: SelectedContentHolder, iptvChannelHolder: SelectedIptvChannelHolder) {
    val navController = rememberNavController()
    val context = LocalContext.current
    // Instalación nueva (sin clave de TMDB o sin ningún debrid): la guía de configuración va antes del Inicio.
    // Después, como Netflix, cada vez que se abre la app: "¿Quién está viendo?".
    val gate: SetupGateViewModel = hiltViewModel()
    val start = remember { if (gate.needsSetup) "setup" else "profiles" }
    // Al elegir perfil: Inicio desde cero (su "Seguir viendo"), sin nada detrás → Atrás en Inicio sale de la app.
    val toMainFresh = {
        navController.navigate("main") { popUpTo(navController.graph.id) { inclusive = true } }
    }

    NavHost(navController = navController, startDestination = start) {
        composable("setup") {
            val toProfiles = {
                navController.navigate("profiles") { popUpTo("setup") { inclusive = true } }
            }
            SetupScreen(onFinish = toProfiles, onExit = toProfiles)
        }
        composable("profiles") { entry ->
            ProfilePickerScreen(
                onSelected = { if (entry.isVisible()) toMainFresh() },
                onEdit = { id -> if (entry.isVisible()) navController.navigate("profile_edit/$id") },
                onAdd = { if (entry.isVisible()) navController.navigate("profile_edit/${ProfileEditViewModel.NEW}") },
            )
            UpdatePrompt()
        }
        composable("profile_edit/{id}") { entry ->
            ProfileEditScreen(
                onDone = { if (entry.isVisible()) navController.popBackStack() },
                onConnectTrakt = { id -> if (entry.isVisible()) navController.navigate("trakt_connect/$id") },
            )
        }
        composable("trakt_connect/{id}") { entry ->
            TraktConnectScreen(onDone = { if (entry.isVisible()) navController.popBackStack() })
        }
        // Desde Ajustes → "Guía de configuración": al acabar (o con Atrás) se vuelve a Ajustes.
        composable("setup_again") {
            SetupScreen(
                onFinish = { navController.popBackStack() },
                onExit = { navController.popBackStack() },
            )
        }
        // Navegar solo desde la pantalla visible: evita dobles pulsaciones y saltos tardíos
        // que apilaban fichas/reproductores de otro título.
        composable("main") { entry ->
            val profiles: ProfilesViewModel = hiltViewModel()
            val settingsViewModel: SettingsViewModel = hiltViewModel()
            val showIptv by settingsViewModel.showIptv.collectAsState()
            val showSmartTube by settingsViewModel.showSmartTube.collectAsState()
            val active by profiles.active.collectAsState()
            MainScreen(
                showIptv = showIptv,
                showSmartTube = showSmartTube,
                onOpenSmartTube = {
                    if (entry.isVisible() && showSmartTube) {
                        context.startActivity(Intent(context, SplashActivity::class.java))
                    }
                },
                profileInitial = active.initial,
                profileAvatar = active.avatar,
                onSwitchProfile = { if (entry.isVisible()) navController.navigate("profiles") },
                onOpenItem = { item ->
                    if (entry.isVisible()) {
                        holder.selectItem(item)
                        navController.navigate("details")
                    }
                },
                onOpenIptvChannel = { channel ->
                    if (entry.isVisible()) {
                        iptvChannelHolder.select(channel)
                        navController.navigate("iptv_player")
                    }
                },
                onOpenSettings = { navController.navigate("settings") },
            )
            // Versión nueva en GitHub: el aviso sale aquí y en "¿Quién está viendo?", nunca durante la reproducción.
            UpdatePrompt()
        }
        composable("details") { entry ->
            DetailsScreen(
                onBack = { if (entry.isVisible()) navController.popBackStack() },
                onPlay = { if (entry.isVisible()) navController.navigate("player") },
            )
        }
        composable("player") {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
        composable("iptv_player") {
            // Captura el canal al entrar. Al volver atrás se limpia el holder; no debe
            // provocar una segunda navegación durante la animación de salida.
            val channel = remember { iptvChannelHolder.current() }
            LaunchedEffect(channel) {
                if (channel == null) navController.popBackStack()
            }
            if (channel != null) IptvPlayerScreen(
                channel = channel,
                onBack = {
                    iptvChannelHolder.clear()
                    navController.popBackStack()
                },
            )
        }
        composable("settings") {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenSetup = { navController.navigate("setup_again") },
            )
        }
    }
}

/** Visible en pantalla (STARTED o más). Una pantalla tapada por otra baja a CREATED. */
private fun NavBackStackEntry.isVisible() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
