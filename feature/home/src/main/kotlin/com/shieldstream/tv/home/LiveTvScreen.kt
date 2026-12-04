package com.shieldstream.tv.home

import android.net.Uri
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.shieldstream.tv.ui.component.tvClickable
import com.dalton.tv.acestream.study.AceStreamStudyRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

private data class LiveTvEntry(
    val name: String,
    val url: String,
    val group: String?,
    val logo: String?,
)

@Composable
internal fun LiveTvScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("dplus_live_tv", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var playlistUrl by remember { mutableStateOf(prefs.getString("playlist_url", "") ?: "") }
    var entries by remember { mutableStateOf<List<LiveTvEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<LiveTvEntry?>(null) }
    var query by remember { mutableStateOf("") }
    var playbackMessage by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        val raw = playlistUrl.trim()
        if (raw.isBlank()) {
            error = "Introduce el enlace M3U de Dropbox."
            return
        }
        loading = true
        error = null
        prefs.edit().putString("playlist_url", raw).apply()
        try {
            val parsed = withContext(Dispatchers.IO) {
                val normalized = normalizeDropboxUrl(raw)
                val connection = URL(normalized).openConnection().apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "DPlus-LiveTV/1.0")
                }
                connection.getInputStream().bufferedReader(Charsets.UTF_8).use { reader ->
                    parseM3u(reader.readLines())
                }
            }
            entries = parsed
            if (parsed.isEmpty()) error = "La lista se ha descargado, pero no contiene canales reconocibles."
        } catch (e: Exception) {
            error = "No se pudo cargar la lista: ${e.message ?: "comprueba el enlace y que sea público"}"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        if (playlistUrl.isNotBlank()) refresh()
    }

    val visible = remember(entries, query) {
        entries.filter { it.name.contains(query.trim(), ignoreCase = true) || it.group.orEmpty().contains(query.trim(), ignoreCase = true) }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0B1220)).padding(horizontal = 36.dp, vertical = 24.dp)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Live TV", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Lista M3U alojada en Dropbox · ${entries.size} canales", color = Color.White.copy(alpha = .7f), fontSize = 14.sp)
            OutlinedTextField(
                value = playlistUrl,
                onValueChange = { playlistUrl = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Enlace compartido de Dropbox o M3U") },
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { scope.launch { refresh() } }, enabled = !loading) { Text("Guardar y cargar") }
                Button(onClick = { scope.launch { refresh() } }, enabled = !loading && entries.isNotEmpty()) { Text("Actualizar") }
            }
            if (loading) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 14.sp) }
                if (entries.isNotEmpty()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Buscar canal") },
                        singleLine = true,
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(visible, key = { it.url }) { entry ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(Color(0xFF172231), RoundedCornerShape(8.dp))
                                    .tvClickable { selected = entry }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(entry.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(entry.group ?: "Sin categoría", color = Color.White.copy(alpha = .62f), fontSize = 12.sp)
                                }
                                Text("Abrir", color = Color(0xFFF5B942), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else if (error == null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Añade tu enlace M3U de Dropbox para cargar los canales.", color = Color.White.copy(alpha = .7f))
                    }
                }
            }
        }
    }

    selected?.let { entry ->
        AlertDialog(
            onDismissRequest = { selected = null; playbackMessage = null },
            title = { Text(entry.name) },
            text = {
                Text(
                    playbackMessage ?: if (entry.url.startsWith("acestream://", ignoreCase = true))
                        AceStreamStudyRuntime.statusMessage(AceStreamStudyRuntime.inspect(context)) + " No se abrirá la aplicación Ace Stream externa."
                    else
                        "La emisión se abrirá con VLC externo."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (playbackMessage != null || entry.url.startsWith("acestream://", ignoreCase = true)) {
                        selected = null
                        playbackMessage = null
                    } else {
                        val uri = Uri.parse(entry.url)
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "video/*")
                            setPackage("org.videolan.vlc")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            context.startActivity(intent)
                            selected = null
                        } catch (_: ActivityNotFoundException) {
                            val fallback = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "video/*")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            try {
                                context.startActivity(Intent.createChooser(fallback, "Reproducir emisión"))
                                selected = null
                            } catch (_: ActivityNotFoundException) {
                                playbackMessage = "No se ha encontrado VLC ni otro reproductor compatible."
                            }
                        } catch (_: SecurityException) {
                            playbackMessage = "Android no ha permitido abrir el enlace en VLC."
                        }
                    }
                }) { Text(if (playbackMessage != null || entry.url.startsWith("acestream://", ignoreCase = true)) "Entendido" else "Reproducir") }
            },
        )
    }
}

private fun normalizeDropboxUrl(value: String): String {
    val uri = Uri.parse(value)
    require(uri.scheme == "https" && uri.host != null) { "el enlace debe ser HTTPS" }
    if (uri.host?.endsWith("dropbox.com", ignoreCase = true) == true) {
        val builder = uri.buildUpon().clearQuery()
        uri.queryParameterNames.forEach { name ->
            if (!name.equals("dl", ignoreCase = true)) {
                uri.getQueryParameters(name).forEach { value ->
                    builder.appendQueryParameter(name, value)
                }
            }
        }
        builder.appendQueryParameter("dl", "1")
        return builder.build().toString()
    }
    return value
}

private fun parseM3u(lines: List<String>): List<LiveTvEntry> {
    val result = mutableListOf<LiveTvEntry>()
    var name: String? = null
    var group: String? = null
    var logo: String? = null
    val attribute = Regex("([A-Za-z0-9_-]+)=\\\"([^\\\"]*)\\\"")
    for (lineValue in lines) {
        val line = lineValue.trim().removePrefix("\uFEFF")
        if (line.isBlank() || line == "#EXTM3U") continue
        if (line.startsWith("#EXTINF", ignoreCase = true)) {
            val comma = line.lastIndexOf(',')
            val metadata = if (comma >= 0) line.substring(0, comma) else line
            name = if (comma >= 0) line.substring(comma + 1).trim().ifBlank { null } else null
            val attrs = attribute.findAll(metadata).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            group = attrs["group-title"]?.takeIf { it.isNotBlank() }
            logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
            if (name == null) name = attrs["tvg-name"]?.takeIf { it.isNotBlank() }
        } else if (!line.startsWith("#") && name != null) {
            val scheme = Uri.parse(line).scheme?.lowercase()
            if (scheme in setOf("http", "https", "acestream")) {
                result += LiveTvEntry(name = name!!, url = line, group = group, logo = logo)
            }
            name = null
            group = null
            logo = null
        }
    }
    return result.distinctBy { it.url }
}
