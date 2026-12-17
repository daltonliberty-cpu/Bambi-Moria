package com.shieldstream.tv.player

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.shieldstream.tv.media.Media3Factory
import com.shieldstream.tv.model.IptvChannel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import javax.inject.Inject
import android.util.Log
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager

@OptIn(UnstableApi::class)
@Composable
fun IptvPlayerScreen(
    channel: IptvChannel,
    onBack: () -> Unit,
    viewModel: IptvPlayerViewModel = hiltViewModel(),
) {
    val player by viewModel.player.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val isBuffering by viewModel.isBuffering.collectAsStateWithLifecycle()
    val screenView = LocalView.current
    val activityWindow = LocalContext.current.findActivity()?.window
    DisposableEffect(screenView, activityWindow) {
        // La vista evita el apagado normal; la bandera de ventana también evita que Fire TV
        // considere inactiva la pantalla mientras el reproductor IPTV está visible.
        screenView.keepScreenOn = true
        activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            screenView.keepScreenOn = false
            activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    var backHandled by remember { mutableStateOf(false) }
    var showChannelTitle by remember(channel.id, channel.streamUrl) { mutableStateOf(true) }
    LaunchedEffect(channel.id, channel.streamUrl) {
        showChannelTitle = true
        viewModel.play(channel)
        delay(10_000)
        showChannelTitle = false
    }
    BackHandler(enabled = !backHandled) {
        // Evita dos popBackStack por pulsaciones rápidas del mando.
        backHandled = true
        onBack()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    useController = true
                    controllerAutoShow = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setKeepContentOnPlayerReset(true)
                    isFocusable = true
                    isFocusableInTouchMode = true
                }
            },
            update = { view -> view.player = player },
            modifier = Modifier.fillMaxSize(),
            onRelease = { view ->
                // No liberar ExoPlayer mientras PlayerView todavía lo mantiene asociado.
                view.player = null
                viewModel.stop()
            },
        )
        if (showChannelTitle) {
            Text(
                text = channel.name,
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 22.dp),
            )
        }
        if ((player == null || isBuffering) && error == null) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
        if (error != null) {
            Text(error.orEmpty(), color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp))
        }
    }
}

@HiltViewModel
class IptvPlayerViewModel @Inject constructor(
    private val media3: Media3Factory,
) : ViewModel() {
    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _isBuffering = MutableStateFlow(true)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()
    private var activeChannel: String? = null
    private var playJob: Job? = null

    fun play(channel: IptvChannel) {
        if (activeChannel == channel.id && _player.value != null) return
        activeChannel = channel.id
        playJob?.cancel()
        releaseCurrentPlayer()
        _error.value = null
        _isBuffering.value = true
        Log.i("DPlusIPTV", "Abriendo canal en reproductor interno")

        playJob = viewModelScope.launch {
            if (activeChannel != channel.id) return@launch

            val created = media3.createIptvPlayer(channel.requestHeaders)
            if (activeChannel != channel.id) {
                created.release()
                return@launch
            }

            _player.value = created
            created.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (_player.value === created && activeChannel == channel.id) {
                        _isBuffering.value = playbackState == Player.STATE_BUFFERING
                        Log.d("DPlusIPTV", "Estado de reproducción: $playbackState")
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (_player.value === created && activeChannel == channel.id) {
                        _isBuffering.value = false
                        Log.e("DPlusIPTV", "Error de reproducción: ${error.errorCodeName}", error)
                        _error.value = "No se pudo reproducir el canal (${error.errorCodeName}). Comprueba el enlace, la cuenta y el formato que ofrece el servidor."
                    }
                }
            })
            val mediaItem = MediaItem.Builder()
                .setUri(channel.streamUrl)
                .apply { channel.mimeType?.let(::setMimeType) }
                .build()
            created.setMediaItem(mediaItem)
            created.prepare()
            created.playWhenReady = true
        }
    }

    private fun releaseCurrentPlayer() {
        val current = _player.value
        _player.value = null
        current?.release()
    }

    fun stop() {
        if (activeChannel == null && _player.value == null && playJob == null) return
        Log.i("DPlusIPTV", "Cerrando y liberando reproductor")
        activeChannel = null
        playJob?.cancel()
        playJob = null
        _isBuffering.value = false
        releaseCurrentPlayer()
    }

    override fun onCleared() {
        stop()
        super.onCleared()
    }
}


private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
