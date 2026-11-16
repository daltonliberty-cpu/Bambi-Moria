package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pantalla inicial de LIVE TV. El contenedor WebView se añadirá cuando esté confirmada
 * la autorización para integrar el portal y sus emisiones.
 */
@Composable
internal fun LiveTvScreen() {
    Box(
        Modifier.fillMaxSize().background(Color(0xFF080D16)).padding(36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.background(Color(0xFF172231), RoundedCornerShape(18.dp)).padding(36.dp),
        ) {
            Text("LIVE TV", color = Color(0xFFF5B942), fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text("Televisión en directo", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "El espacio está preparado. El portal web se conectará aquí cuando confirmemos que sus emisiones se pueden integrar.",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 16.sp,
            )
        }
    }
}
