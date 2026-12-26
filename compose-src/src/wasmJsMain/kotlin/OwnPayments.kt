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


/** Officials' own payments, shown only to the person who may confirm them. */
@Composable
fun OwnPayments(session: Session, refresh: Int, onDone: () -> Unit) {
    var list by remember { mutableStateOf(emptyList<JSONObject>()) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        list = withContext(Dispatchers.IO) {
            runCatching {
                val a = JSONArray(call(session, "pending_own_payments", JSONObject().put("p_tenant", session.tenantId)))
                (0 until a.length()).map { a.getJSONObject(it) }
            }.getOrDefault(emptyList())
        }
    }
    if (list.isEmpty() && note.isEmpty()) return

    fun decide(id: String, confirm: Boolean) {
        busy = true
        scope.launch {
            note = withContext(Dispatchers.IO) {
                runCatching {
                    call(session, "decide_own_payment", JSONObject().put("p_id", id).put("p_confirm", confirm))
                    if (confirm) "Payment confirmed." else "Payment rejected."
                }.getOrElse { (it as? Refused)?.message ?: "Could not connect. Try again." }
            }
            busy = false
            onDone()
        }
    }

    Glass {
        Text("Officials' own payments", style = MaterialTheme.typography.titleMedium)
        list.forEach { p ->
            val type = p.optString("type").replace('_', ' ')
            Text("${p.optString("name")}: ${money(p.optLong("amount"))}, $type, ${p.optString("method").replace('_', ' ')}")
            if (!p.isNull("txn")) Text("Transaction ID: ${p.optString("txn")}")
            Button(enabled = !busy, onClick = { decide(p.getString("id"), true) }) { Text("Confirm") }
            TextButton(enabled = !busy, onClick = { decide(p.getString("id"), false) }) { Text("Reject") }
        }
        if (note.isNotEmpty()) Text(note)
    }
}
