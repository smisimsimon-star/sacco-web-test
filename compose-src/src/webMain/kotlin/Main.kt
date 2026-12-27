@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package app

import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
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
        SaccoTheme {
            if (!ready) Text("Loading…")
            else Surface(Modifier.fillMaxSize()) { App() }
        }
    }
}
