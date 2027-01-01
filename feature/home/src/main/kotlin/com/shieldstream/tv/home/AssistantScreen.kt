package com.shieldstream.tv.home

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.ai.AiLocalAction
import com.shieldstream.tv.ai.AiLocalResponder
import com.shieldstream.tv.ui.component.tvClickable

@Composable
fun AssistantScreen(onSearch: (String) -> Unit, onAction: (AiLocalAction) -> Unit) {
    var prompt by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("Hola. Soy el asistente local de D+. Puedo ayudarte a buscar contenido, recomendarte qué ver y orientarte con problemas de reproducción.") }
    var suggestedSearch by remember { mutableStateOf<String?>(null) }
    val responder = remember { AiLocalResponder() }
    Column(Modifier.fillMaxSize().background(Color(0xFF090B10)).padding(horizontal = 54.dp, vertical = 34.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("Asistente D+", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Comprende tus peticiones y te ayuda a moverte por D+. Esta versión funciona localmente.", color = Color(0xFFADB5C2), style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.fillMaxWidth().weight(1f).background(Color(0xFF171B23), RoundedCornerShape(12.dp)).padding(24.dp), contentAlignment = Alignment.TopStart) {
            Text(reply, color = Color.White, style = MaterialTheme.typography.titleLarge)
        }
        if (suggestedSearch != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Acción sugerida: buscar en el catálogo", color = Color(0xFFB7C7E0))
            Spacer(Modifier.width(16.dp))
            ActionChip("Abrir resultados") { suggestedSearch?.let(onSearch) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(54.dp).background(Color(0xFF202632), RoundedCornerShape(8.dp)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (prompt.isBlank()) Text("Escribe: «recomiéndame una serie de suspense»…", color = Color(0xFF7F8998))
                BasicTextField(value = prompt, onValueChange = { prompt = it }, singleLine = true, textStyle = MaterialTheme.typography.titleMedium.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.width(12.dp))
            ActionChip("Enviar") { if (prompt.isNotBlank()) { val result = responder.respond(prompt); reply = result.message; suggestedSearch = result.searchQuery; onAction(result.action) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionChip("Recomiéndame algo") { prompt = "Recomiéndame algo para ver" }
            ActionChip("Seguir viendo") { prompt = "Quiero continuar viendo" }
            ActionChip("No reproduce") { prompt = "No reproduce" }
            ActionChip("Abrir IPTV") { prompt = "Abre IPTV" }
            ActionChip("Ajustes") { prompt = "Abre ajustes" }
            ActionChip("Cambiar perfil") { prompt = "Cambiar perfil" }
        }
    }
}

@Composable
private fun ActionChip(label: String, onClick: () -> Unit) {
    Box(Modifier.background(Color(0xFF293548), RoundedCornerShape(8.dp)).tvClickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}