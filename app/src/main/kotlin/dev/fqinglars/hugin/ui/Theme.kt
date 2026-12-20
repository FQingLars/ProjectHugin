package dev.fqinglars.hugin.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val HuginColors = darkColorScheme(
    primary = Color(0xFFEDEDED),
    onPrimary = Color(0xFF000000),
    secondary = Color(0xFFD71920),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF141414),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF1E1E1E),
    onSurfaceVariant = Color(0xFFA5A5A5),
    outline = Color(0xFF3A3A3A),
)

@Composable
fun HuginTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = HuginColors, content = content)
}
