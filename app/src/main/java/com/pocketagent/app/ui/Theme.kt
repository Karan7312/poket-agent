package com.pocketagent.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0D1117)
val SurfaceCard = Color(0xFF161B26)
val SurfaceElevated = Color(0xFF1E2636)
val AccentCyan = Color(0xFF38BDF8)
val AccentIndigo = Color(0xFF6366F1)
val StatusGreen = Color(0xFF22C55E)
val StatusAmber = Color(0xFFF59E0B)
val StatusRed = Color(0xFFEF4444)
val TextPrimary = Color(0xFFF1F5F9)
val TextMuted = Color(0xFF94A3B8)

private val PocketDarkScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF082F49),
    secondary = AccentIndigo,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextMuted,
    error = StatusRed
)

@Composable
fun PocketAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PocketDarkScheme,
        content = content
    )
}
