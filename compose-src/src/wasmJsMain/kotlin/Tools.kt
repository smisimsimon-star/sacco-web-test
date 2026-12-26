package app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/** One tap copies [value], so nothing has to be retyped by eye. */
@Composable
fun Copy(label: String, value: String) {
    val clipboard = LocalClipboardManager.current
    var done by remember(value) { mutableStateOf(false) }
    TextButton(onClick = { clipboard.setText(AnnotatedString(value)); done = true }) {
        Text(if (done) "Copied \u2713" else "\uD83D\uDCCB $label")
    }
}

/** The eye button: show or hide something private. */
@Composable
fun Eye(shown: Boolean, onToggle: () -> Unit) {
    TextButton(onClick = onToggle) { Text(if (shown) "\uD83D\uDE48 Hide" else "\uD83D\uDC41 Show") }
}

object Privacy {
    var hideMoney by mutableStateOf(false)
}

fun privateMoney(v: Long): String = if (Privacy.hideMoney) "UGX \u2022\u2022\u2022\u2022\u2022" else money(v)
