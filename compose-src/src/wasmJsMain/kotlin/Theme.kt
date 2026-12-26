package app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The colours of the app icon: deep teal and gold. */
private val colours = lightColorScheme(
    primary = Color(0xFF0A5A60), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBE7), onPrimaryContainer = Color(0xFF04252C),
    secondary = Color(0xFF8F6216), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE9AE), onSecondaryContainer = Color(0xFF3A2800),
    background = Color(0xFFF8FAF8), surface = Color(0xFFF8FAF8),
    surfaceVariant = Color(0xFFE4EEEC), surfaceContainerHighest = Color(0xFFEDF3F1),
)

@Composable
fun SaccoTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colours, content = content)
