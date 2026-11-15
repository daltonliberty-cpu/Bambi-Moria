package com.shieldstream.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.SelectedIptvChannelHolder
import com.shieldstream.tv.domain.MoriaDatabaseManager
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.ui.theme.ShieldStreamTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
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

    /** Al volver a la app (p. ej. tras ver algo en la otra Shield): se trae lo nuevo de Trakt (como mucho cada 2 min). */
    override fun onStart() {
        super.onStart()
        trakt.syncActive()
        // GitHub update check: at most once every 6 hours.
        updates.check(manual = false)
        lifecycleScope.launch { moriaDatabase.checkForUpdatesAutomatically() }
    }
}
