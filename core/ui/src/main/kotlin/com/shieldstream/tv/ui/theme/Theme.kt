package com.shieldstream.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF24D6C3),
    onPrimary = Color(0xFF07131C),
    secondary = Color(0xFFF5B942),
    onSecondary = Color(0xFF171717),
    background = Color(0xFF0B1220),
    onBackground = Color.White,
    surface = Color(0xFF172231),
    onSurface = Color.White,
)

@Composable
fun ShieldStreamTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content,
    )
}
