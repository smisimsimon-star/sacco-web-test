package app

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.ComposeViewport
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.preloadFont
import res.*

private fun visitJs(): Int = js("(function(){const n=+(localStorage.getItem('visit')||0);localStorage.setItem('visit',(n+1)%3000);return n})()")
fun nextVisit(): Int = visitJs()

@OptIn(ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)
fun main() {
    ComposeViewport {
        val emoji = preloadFont(Res.font.emoji).value
        val resolver = LocalFontFamilyResolver.current
        var ready by remember { mutableStateOf(false) }
        LaunchedEffect(emoji) { if (emoji != null) { resolver.preload(FontFamily(emoji)); ready = true } }
        var welcome by remember { mutableStateOf(true) }
        MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF0A5A60))) {
            if (!ready) Text("Loading…")
            else if (welcome) WelcomeScreens { welcome = false } else SignIn()
        }
    }
}
