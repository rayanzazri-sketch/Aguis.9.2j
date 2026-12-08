package com.futurix.jarvis.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Cyan = Color(0xFF22D3EE)
private val Dark = darkColorScheme(
    primary = Cyan, onPrimary = Color(0xFF00363D), background = Color(0xFF0B1016),
    surface = Color(0xFF121A22), onBackground = Color(0xFFE6EEF5), onSurface = Color(0xFFE6EEF5),
    surfaceVariant = Color(0xFF1B2631), secondary = Color(0xFF7DD3FC)
)
private val Light = lightColorScheme(
    primary = Color(0xFF0E7490), background = Color(0xFFF7FAFC), surface = Color.White,
    surfaceVariant = Color(0xFFE8EFF4)
)

@Composable
fun JarvisTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
