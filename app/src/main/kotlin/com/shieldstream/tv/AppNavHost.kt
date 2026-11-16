package com.shieldstream.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.hilt.navigation.compose.hiltViewModel
import com.shieldstream.tv.details.DetailsScreen
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.home.MainScreen
import com.shieldstream.tv.player.PlayerScreen
import com.shieldstream.tv.settings.SettingsScreen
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
    val gate: SetupGateViewModel = hiltViewModel()
    val start = remember { if (gate.needsSetup) "setup" else "profiles" }
    val toMainFresh = {
        navController.navigate("main") { popUpTo(navController.graph.id) { inclusive = true } }
    }

    NavHost(navController = navController, startDestination = start) {
        composable("setup") {
            val toProfiles = { navController.navigate("profiles") { popUpTo("setup") { inclusive = true } } }
            SetupScreen(onFinish = toProfiles, onExit = toProfiles)
        }
        composable("profiles") { entry ->
            ProfilePickerScreen(
                onSelected = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) toMainFresh() },
                onEdit = { id -> if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.navigate("profile_edit/$id") },
                onAdd = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.navigate("profile_edit/${ProfileEditViewModel.NEW}") },
            )
            UpdatePrompt()
        }
        composable("profile_edit/{id}") { entry ->
            ProfileEditScreen(
                onDone = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.popBackStack() },
                onConnectTrakt = { id -> if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.navigate("trakt_connect/$id") },
            )
        }
        composable("trakt_connect/{id}") { entry ->
            TraktConnectScreen(onDone = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.popBackStack() })
        }
        composable("setup_again") {
            SetupScreen(onFinish = { navController.popBackStack() }, onExit = { navController.popBackStack() })
        }
        composable("main") { entry ->
            val profiles: ProfilesViewModel = hiltViewModel()
            val active by profiles.active.collectAsState()
            MainScreen(
                profileInitial = active.initial,
                profileAvatar = active.avatar,
                onSwitchProfile = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.navigate("profiles") },
                onOpenItem = { item ->
                    if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        holder.selectItem(item)
                        navController.navigate("details")
                    }
                },
                onOpenLiveTv = { /* La pestaña LIVE TV se muestra dentro de MainScreen. */ },
                onOpenSettings = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.navigate("settings") },
            )
            UpdatePrompt()
        }
        composable("details") { entry ->
            DetailsScreen(
                onBack = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.popBackStack() },
                onPlay = { if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) navController.navigate("player") },
            )
        }
        composable("player") { PlayerScreen(onBack = { navController.popBackStack() }) }
        composable("settings") {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenSetup = { navController.navigate("setup_again") },
            )
        }
    }
}


