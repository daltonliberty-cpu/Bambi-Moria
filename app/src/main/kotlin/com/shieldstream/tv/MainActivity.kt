package com.shieldstream.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.MoriaDatabaseManager
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.ui.theme.ShieldStreamTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var holder: SelectedContentHolder

    @Inject
    lateinit var iptvChannelHolder: SelectedIptvChannelHolder

    @Inject
    lateinit var trakt: TraktRepository

    @Inject
    lateinit var updates: UpdateRepository

    @Inject
    lateinit var moriaDatabase: MoriaDatabaseManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ShieldStreamTheme {
                AppNavHost(holder = holder, iptvChannelHolder = iptvChannelHolder)
            }
        }
    }

    /** Al volver a la app, espera a que SmartTube haya terminado de liberar su actividad y recursos. */
    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            delay(8_000)
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            trakt.syncActive()
            // GitHub update check: at most once cada 6 horas.
            updates.check(manual = false)
            moriaDatabase.checkForUpdatesAutomatically()
        }
    }
}
