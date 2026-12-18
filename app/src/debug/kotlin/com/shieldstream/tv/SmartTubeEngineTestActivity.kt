package com.shieldstream.tv

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ExoPlaybackException
import com.google.android.exoplayer2.ExoPlayerFactory
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.source.dash.DashMediaSource
import com.google.android.exoplayer2.source.dash.DefaultDashChunkSource
import com.google.android.exoplayer2.source.hls.HlsMediaSource
import com.google.android.exoplayer2.source.ExtractorMediaSource
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector
import com.google.android.exoplayer2.trackselection.TrackSelectionArray
import com.google.android.exoplayer2.source.TrackGroupArray
import com.google.android.exoplayer2.ui.SimpleExoPlayerView
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory
import com.google.android.exoplayer2.upstream.DefaultHttpDataSourceFactory
import com.google.android.exoplayer2.util.Util

/**
 * Banco de pruebas DEBUG: usa el ExoPlayer antiguo incluido en SmartTube,
 * sin iniciar la interfaz ni los servicios de YouTube.
 *
 * Esta Activity no se empaqueta en el APK release.
 */
class SmartTubeEngineTestActivity : Activity() {
    private var player: SimpleExoPlayer? = null
    private lateinit var playerView: SimpleExoPlayerView
    private lateinit var urlInput: EditText
    private lateinit var headersInput: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 12, 20, 12)
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        urlInput = EditText(this).apply {
            hint = "URL de vídeo (m3u8, mpd, mp4...)"
            singleLine = true
            setTextSize(16f)
        }
        headersInput = EditText(this).apply {
            hint = "Cabeceras opcionales: User-Agent: ... (una por línea)"
            minLines = 1
            maxLines = 3
            setTextSize(13f)
        }
        val playButton = Button(this).apply {
            text = "REPRODUCIR EN MOTOR SMARTTUBE"
            setOnClickListener { playUrl() }
        }
        status = TextView(this).apply {
            text = "Prueba aislada del motor ExoPlayer de SmartTube. No usa YouTube."
            setTextSize(13f)
        }
        controls.addView(urlInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        controls.addView(headersInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        controls.addView(playButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        controls.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val scroll = ScrollView(this).apply { addView(controls) }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        playerView = SimpleExoPlayerView(this).apply {
            useController = true
            resizeMode = com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        root.addView(playerView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)

        val selector = DefaultTrackSelector()
        player = ExoPlayerFactory.newSimpleInstance(this, selector).also { exo ->
            playerView.player = exo
            exo.addListener(object : Player.EventListener {
                override fun onPlayerError(error: ExoPlaybackException) {
                    status.text = "Error de reproducción: ${error.localizedMessage ?: error.type}"
                }

                override fun onTracksChanged(
                    trackGroups: TrackGroupArray,
                    trackSelections: TrackSelectionArray
                ) {
                    status.text = "Motor SmartTube activo · grupos de pistas detectados: ${trackGroups.length}"
                }
            })
        }
    }

    private fun playUrl() {
        val rawUrl = urlInput.text.toString().trim()
        if (rawUrl.isBlank()) {
            Toast.makeText(this, "Introduce una URL de vídeo", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val httpFactory = DefaultHttpDataSourceFactory(
                Util.getUserAgent(this, "Dplus-SmartTube-POC"),
                null,
                15_000,
                30_000,
                true
            )
            headersInput.text.toString().lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.contains(":") }
                .forEach { line ->
                    val split = line.indexOf(':')
                    val name = line.substring(0, split).trim()
                    val value = line.substring(split + 1).trim()
                    if (name.isNotEmpty()) httpFactory.defaultRequestProperties.set(name, value)
                }

            val dataSourceFactory = DefaultDataSourceFactory(this, null, httpFactory)
            val uri = Uri.parse(rawUrl)
            val mediaSource = when (Util.inferContentType(uri)) {
                C.TYPE_HLS -> HlsMediaSource.Factory(dataSourceFactory).createMediaSource(uri)
                C.TYPE_DASH -> DashMediaSource.Factory(
                    DefaultDashChunkSource.Factory(dataSourceFactory),
                    dataSourceFactory
                ).createMediaSource(uri)
                else -> ExtractorMediaSource.Factory(dataSourceFactory).createMediaSource(uri)
            }
            player?.apply {
                stop(true)
                prepare(mediaSource)
                playWhenReady = true
            }
            status.text = "Abriendo: ${uri.lastPathSegment ?: uri.host}"
        }.onFailure {
            status.text = "No se pudo preparar el enlace: ${it.localizedMessage}"
        }
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }
}
