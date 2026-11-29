package fr.fdscan.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Brand = Color(0xFF0F4C81)
val Accent = Color(0xFFFFC94D)

private val Light = lightColorScheme(
    primary = Brand, onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4F7), onPrimaryContainer = Color(0xFF00213F),
    secondary = Color(0xFF8A5A00), secondaryContainer = Color(0xFFFFE6B0), onSecondaryContainer = Color(0xFF2B1A00),
    background = Color(0xFFF7F9FC), surface = Color(0xFFF7F9FC),
    surfaceVariant = Color(0xFFE3E8EF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9FC8F2), onPrimary = Color(0xFF00325A),
    primaryContainer = Color(0xFF0F4C81), onPrimaryContainer = Color(0xFFD3E4F7),
    secondary = Accent, secondaryContainer = Color(0xFF5E4000), onSecondaryContainer = Color(0xFFFFE6B0),
)

@Composable
fun FdScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
