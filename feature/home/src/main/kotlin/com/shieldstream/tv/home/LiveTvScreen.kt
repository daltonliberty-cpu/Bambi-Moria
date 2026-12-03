package com.shieldstream.tv.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.Html
import android.widget.Toast
import androidx.compose.foundation.clickable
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
    "https://raw.githubusercontent.com/antuanct78/Canales-Acestream-Elcano.top/main/index.html"

private data class LiveChannel(
    val name: String,
    val contentId: String,
)

private val channelRowRegex =
    Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val tableCellRegex =
    Regex("<td\\b[^>]*>(.*?)</td>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val acestreamRegex = Regex("acestream://([a-fA-F0-9]{20,})", RegexOption.IGNORE_CASE)
private val htmlTagRegex = Regex("<[^>]+>")

private suspend fun fetchTestChannels(): List<LiveChannel> = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
    val request = Request.Builder()
        .url(CHANNELS_SOURCE)
        .header("User-Agent", "DPlusLiveTV/1.0")
        .build()

    client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            error("La página respondió con HTTP ${response.code}")
        }
        val html = response.body?.string().orEmpty()
        if (html.isBlank()) error("La página no contiene datos")

        channelRowRegex.findAll(html).mapNotNull { row ->
            val cells = tableCellRegex.findAll(row.groupValues[1]).map { it.groupValues[1] }.toList()
            val firstCell = cells.firstOrNull() ?: return@mapNotNull null
            val rawName = firstCell.replace(htmlTagRegex, " ")
            val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Html.fromHtml(rawName, Html.FROM_HTML_MODE_LEGACY).toString()
            } else {
                @Suppress("DEPRECATION")
                Html.fromHtml(rawName).toString()
            }.replace(Regex("\\s+"), " ").trim()

            val contentId = acestreamRegex.find(row.value)?.groupValues?.getOrNull(1)
                ?: return@mapNotNull null
            if (name.isBlank()) return@mapNotNull null
            LiveChannel(name, contentId)
        }.distinctBy { it.contentId }.toList()
    }
}

/**
 * Pantalla de prueba: lee nombres e identificadores AceStream de una página HTML
 * y entrega la reproducción a la aplicación AceStream instalada en el dispositivo.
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
            channels = fetchTestChannels()
            if (channels.isEmpty()) errorMessage = "No se encontraron canales AceStream en la página."
        } catch (error: Exception) {
            errorMessage = error.message ?: "No se pudo cargar la lista de prueba."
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
                    "Lista AceStream de prueba",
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
                Text("${channels.size} canales encontrados", style = MaterialTheme.typography.titleMedium)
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
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("acestream://${channel.contentId}"),
                                    )
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: ActivityNotFoundException) {
                                        Toast.makeText(
                                            context,
                                            "Instala Ace Stream Engine para reproducir este enlace.",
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
