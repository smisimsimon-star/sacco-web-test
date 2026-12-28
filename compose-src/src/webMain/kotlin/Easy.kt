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

private fun easyRead(): Boolean = js("(function(){ try { return localStorage.getItem('easy_mode') === '1' } catch (e) { return false } })()")
private fun easyWrite(v: String) { js("{ try { localStorage.setItem('easy_mode', v) } catch (e) {} }") }
private fun speak(t: String) { js("{ if (window.speechSynthesis) { window.speechSynthesis.cancel(); const u = new SpeechSynthesisUtterance(t); u.lang = 'en-GB'; u.rate = 0.85; window.speechSynthesis.speak(u) } }") }

@Composable
fun rememberEasy(): Pair<Boolean, (Boolean) -> Unit> {
    var on by remember { mutableStateOf(easyRead()) }
    return on to { v: Boolean -> on = v; easyWrite(if (v) "1" else "0") }
}

@Composable
private fun rememberSpeaker(): (String) -> Unit = { speak(it) }

/** Spoken and picture check before a payment is saved. Off until switched on for this phone. */
@Composable
fun EasySwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("\uD83D\uDD0A Picture and voice help", Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = onChange)
    }
}

@Composable
fun EasyConfirm(type: String, method: String, name: String, amount: Long, onYes: () -> Unit, onNo: () -> Unit) {
    val say = rememberSpeaker()
    val (typeIcon, typeWord) = when (type) {
        "contribution" -> "\uD83D\uDCB0" to "savings"
        "social_fund" -> "\u2764\uFE0F" to "the social fund"
        else -> "\uD83D\uDD01" to "a loan repayment"
    }
    val (methodIcon, methodWord) = when (method) {
        "cash" -> "\uD83D\uDCB5" to "cash"
        "mtn_momo" -> "\uD83D\uDCF1" to "M T N mobile money"
        "airtel_money" -> "\uD83D\uDCF1" to "Airtel money"
        "bank" -> "\uD83C\uDFE6" to "bank"
        else -> "\uD83D\uDCB3" to "another way"
    }
    AlertDialog(
        onDismissRequest = onNo,
        title = {
            Text("$typeIcon  $methodIcon", Modifier.fillMaxWidth(), fontSize = 56.sp, textAlign = TextAlign.Center)
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("\uD83D\uDC64 $name", style = MaterialTheme.typography.titleLarge)
                Text(money(amount), style = MaterialTheme.typography.headlineLarge)
                Text("For $typeWord. A saved record cannot be edited.", textAlign = TextAlign.Center)
                OutlinedButton(onClick = { say("$name is paying $amount shillings for $typeWord, by $methodWord. Is this correct? Press yes, or no.") }) {
                    Text("\uD83D\uDD0A Listen")
                }
                Button(onClick = onYes, modifier = Modifier.fillMaxWidth().height(64.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B7F4B), contentColor = Color.White)) {
                    Text("\u2705 Yes", fontSize = 22.sp)
                }
                Button(onClick = onNo, modifier = Modifier.fillMaxWidth().height(64.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E), contentColor = Color.White)) {
                    Text("\u274C No", fontSize = 22.sp)
                }
            }
        },
        confirmButton = {},
    )
}
