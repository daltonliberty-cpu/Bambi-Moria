package com.shieldstream.tv.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.ai.AiLocalAction
import com.shieldstream.tv.ai.AiLocalResponder
import com.shieldstream.tv.ui.component.tvClickable
import java.util.Locale

@Composable
fun AssistantScreen(onSearch: (String) -> Unit, onAction: (AiLocalAction) -> Unit) {
    val context = LocalContext.current
    var prompt by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("Hola. Soy el asistente local de D+. Puedes hablarme o escribirme para buscar contenido, pedir recomendaciones y moverte por la aplicación.") }
    var suggestedSearch by remember { mutableStateOf<String?>(null) }
    var voiceStatus by remember { mutableStateOf("Pulsa Hablar y dicta tu petición en español.") }
    var speakReplies by remember { mutableStateOf(true) }
    val responder = remember { AiLocalResponder() }
    var textToSpeech by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (status == TextToSpeech.SUCCESS) {
                val languageResult = engine.setLanguage(Locale("es", "ES"))
                if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    ttsReady = false
                    voiceStatus = "El dispositivo no tiene una voz española instalada."
                }
            } else {
                voiceStatus = "No se ha podido iniciar la voz en este dispositivo."
            }
        }
        textToSpeech = engine
        onDispose {
            engine.stop()
            engine.shutdown()
            textToSpeech = null
        }
    }

    fun submitPrompt(value: String) {
        if (value.isBlank()) return
        val result = responder.respond(value.trim())
        reply = result.message
        suggestedSearch = result.searchQuery
        onAction(result.action)
        if (speakReplies && ttsReady) textToSpeech?.speak(result.message, TextToSpeech.QUEUE_FLUSH, null, "dplus_assistant_reply")
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == android.app.Activity.RESULT_OK && !spoken.isNullOrBlank()) {
            prompt = spoken
            voiceStatus = "Te he entendido: $spoken"
            submitPrompt(spoken)
        } else {
            voiceStatus = "No he recibido ninguna petición. Puedes intentarlo otra vez o escribirla."
        }
    }

    fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-ES")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Habla ahora: ¿qué quieres hacer en D+?")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechLauncher.launch(intent)
            voiceStatus = "Escuchando…"
        } catch (_: ActivityNotFoundException) {
            voiceStatus = "Este Fire TV no tiene un servicio de reconocimiento de voz compatible. Puedes seguir escribiendo."
        } catch (_: Exception) {
            voiceStatus = "No se ha podido iniciar el reconocimiento de voz en este dispositivo."
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF090B10)).padding(horizontal = 54.dp, vertical = 34.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Asistente D+", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Habla o escribe en español. La voz usa el reconocimiento disponible en el dispositivo.", color = Color(0xFFADB5C2), style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.fillMaxWidth().weight(1f).background(Color(0xFF171B23), RoundedCornerShape(12.dp)).padding(24.dp), contentAlignment = Alignment.TopStart) {
            Text(reply, color = Color.White, style = MaterialTheme.typography.titleLarge)
        }
        Text(voiceStatus, color = Color(0xFFB7C7E0), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).height(54.dp).background(Color(0xFF202632), RoundedCornerShape(8.dp)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (prompt.isBlank()) Text("Escribe o dicta tu petición…", color = Color(0xFF7F8998))
                BasicTextField(value = prompt, onValueChange = { prompt = it }, singleLine = true, textStyle = MaterialTheme.typography.titleMedium.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
            }
            ActionChip("Hablar") { startListening() }
            ActionChip("Enviar") { submitPrompt(prompt) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionChip(if (speakReplies) "Voz activada" else "Activar voz") { speakReplies = !speakReplies }
            ActionChip("Leer respuesta") {
                if (ttsReady) textToSpeech?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "dplus_assistant_read")
                else voiceStatus = "La síntesis de voz española no está disponible en este dispositivo."
            }
            if (suggestedSearch != null) ActionChip("Abrir resultados") { suggestedSearch?.let(onSearch) }
            ActionChip("Recomiéndame") { prompt = "Recomiéndame algo para ver" }
            ActionChip("No reproduce") { prompt = "No reproduce" }
            ActionChip("Abrir IPTV") { prompt = "Abre IPTV" }
        }
    }
}

@Composable
private fun ActionChip(label: String, onClick: () -> Unit) {
    Box(Modifier.background(Color(0xFF293548), RoundedCornerShape(8.dp)).tvClickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}
