package com.shieldstream.tv.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private const val CHANNELS_SOURCE =
    "https://www.dropbox.com/scl/fi/sfnt4lfezamq74uoz6wg6/canales.m3u?rlkey=3oaglfmlyvkaf5jpohxgsfl7k&st=o2am02jk&dl=1"

private data class LiveChannel(
    val name: String,
    val contentId: String,
)

private val acestreamRegex = Regex("^acestream://([a-fA-F0-9]{20,})$", RegexOption.IGNORE_CASE)
private val tvgNameRegex = Regex("""tvg-name="([^"]+)"""", RegexOption.IGNORE_CASE)

private fun parseM3uChannels(m3u: String): List<LiveChannel> {
    val channels = mutableListOf<LiveChannel>()
    var pendingName: String? = null

    for (rawLine in m3u.removePrefix("\uFEFF").lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue

        if (line.startsWith("#EXTINF", ignoreCase = true)) {
            val displayName = line.substringAfter(',', "").trim()
            val tvgName = tvgNameRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
            pendingName = displayName.ifBlank { tvgName.orEmpty() }
                .ifBlank { "Canal " + (channels.size + 1) }
            continue
        }

        if (line.startsWith("#")) continue

        val contentId = acestreamRegex.matchEntire(line)?.groupValues?.getOrNull(1)
        if (contentId != null && pendingName != null) {
            channels += LiveChannel(pendingName!!, contentId)
        }
        pendingName = null
    }

    return channels.distinctBy { it.contentId }
}

private suspend fun fetchDropboxChannels(): List<LiveChannel> = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    val request = Request.Builder()
        .url(CHANNELS_SOURCE)
        .header("User-Agent", "DPlusLiveTV/1.3")
        .build()

    client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            error("Dropbox respondió con HTTP " + response.code)
        }
        val m3u = response.body?.string().orEmpty()
        if (m3u.isBlank()) error("El archivo canales.m3u está vacío o no se pudo descargar.")

        val channels = parseM3uChannels(m3u)
        if (channels.isEmpty()) {
            error("No se encontraron entradas AceStream válidas en canales.m3u.")
        }
        channels
    }
}

/**
 * Lee la lista M3U alojada en Dropbox y entrega la reproducción al reproductor interno de Ace Stream.
 * Este intent oficial evita enviar la URL de reproducción a un reproductor externo, que puede requerir
 * la opción Premium "Proxy Server" de Ace Stream.
 */
@Composable
fun LiveTvScreen() {
    val context = LocalContext.current
    var channels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }

    LaunchedEffect(refreshKey) {
        loading = true
        errorMessage = null
        try {
            channels = fetchDropboxChannels()
        } catch (error: Exception) {
            errorMessage = error.message ?: "No se pudo cargar canales.m3u desde Dropbox."
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Live TV", style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Lista de canales desde Dropbox",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { refreshKey++ }, enabled = !loading) {
                Text("Actualizar")
            }
        }

        when {
            loading -> CircularProgressIndicator()
            errorMessage != null -> Text(
                text = errorMessage.orEmpty(),
                color = MaterialTheme.colorScheme.error,
            )
            else -> {
                Text(channels.size.toString() + " canales encontrados", style = MaterialTheme.typography.titleMedium)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(channels, key = { it.contentId }) { channel ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = channel.name,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Button(onClick = {
                                    // Integración básica oficial (Ace Stream 3.1.43+):
                                    // inicia contenido y fuerza el reproductor interno de Ace Stream.
                                    val intent = Intent("org.acestream.action.start_content").apply {
                                        data = Uri.parse("acestream:?content_id=" + channel.contentId)
                                        putExtra("org.acestream.EXTRA_SELECTED_PLAYER", """{"type": 3}""")
                                    }
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: ActivityNotFoundException) {
                                        Toast.makeText(
                                            context,
                                            "No encuentro Ace Stream. Instala o actualiza Ace Stream 3.1.43 o superior.",
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                }) {
                                    Text("Reproducir")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
