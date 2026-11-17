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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.LayoutInflater
import android.view.View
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
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.media.Media3Factory
import com.shieldstream.tv.model.IptvChannel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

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
    LaunchedEffect(channel.id, channel.streamUrl) { viewModel.play(channel) }
    val playerView = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<PlayerView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            playerView.value?.player = null
            playerView.value?.visibility = View.GONE
            playerView.value = null
            viewModel.stop()
        }
    }
    BackHandler {
        // Ocultar y desconectar la superficie nativa antes de cerrar el destino.
        playerView.value?.player = null
        playerView.value?.visibility = View.GONE
        viewModel.stop()
        onBack()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                (LayoutInflater.from(context)
                    .inflate(R.layout.view_iptv_player, null, false) as PlayerView).apply {
                    useController = true
                    controllerAutoShow = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setKeepContentOnPlayerReset(true)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    playerView.value = this
                }
            },
            update = { view ->
                playerView.value = view
                view.player = player
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { view ->
                view.player = null
                view.visibility = View.GONE
                if (playerView.value === view) playerView.value = null
            },
        )
        Text(
            text = channel.name,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 22.dp),
        )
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
    private val settings: SettingsRepository,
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

        playJob = viewModelScope.launch {
            val maxBuffer = settings.maxBufferSeconds.first()
            if (activeChannel != channel.id) return@launch

            val created = media3.createIptvPlayer(maxBuffer)
            if (activeChannel != channel.id) {
                created.release()
                return@launch
            }

            _player.value = created
            created.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (_player.value === created && activeChannel == channel.id) {
                        _isBuffering.value = playbackState == Player.STATE_BUFFERING
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (_player.value === created && activeChannel == channel.id) {
                        _isBuffering.value = false
                        _error.value = "No se pudo reproducir el canal (${error.errorCodeName}). Comprueba el enlace, la cuenta y el formato que ofrece el servidor."
                    }
                }
            })
            created.setMediaItem(MediaItem.fromUri(channel.streamUrl))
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
