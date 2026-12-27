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


private class Form(val title: String, val rpc: String, val fields: List<Pair<String, String>>, val body: (List<String>) -> JSONObject)

private val forms = listOf(
    Form("Ask for a loan", "request_loan", listOf("Amount (UGX)" to "", "Months to repay" to "")) {
        JSONObject().put("p_amount", it[0].toLong()).put("p_months", it[1].toInt())
    },
    Form("Ask for social fund help", "request_social_claim", listOf("What it is for" to "", "Amount (UGX)" to "")) {
        JSONObject().put("p_purpose", it[0]).put("p_amount", it[1].toLong())
    },
    Form("Send a message to the group", "send_message", listOf("Title" to "", "Message" to "")) {
        JSONObject().put("p_title", it[0]).put("p_body", it[1])
    },
    Form("Make a suggestion", "submit_suggestion", listOf("Title" to "", "Details" to "")) {
        JSONObject().put("p_title", it[0]).put("p_body", it[1])
    },
    Form("Call a meeting", "schedule_meeting", listOf("Title" to "", "Date and time (2027-01-05 14:00)" to "")) {
        JSONObject().put("p_title", it[0]).put("p_starts", it[1].replace(' ', 'T') + ":00+03:00")
    },
)

@Composable
fun ActionsPage(session: Session, only: String, onBack: () -> Unit) {
    var open by remember { mutableStateOf<Form?>(forms.firstOrNull { it.rpc == only }) }
    val values = remember { mutableStateListOf("", "") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler { onBack() }

    Page {
        Text("Request", style = MaterialTheme.typography.headlineMedium)
        if (note.isNotEmpty()) Glass(solid = true) { Text(note) }
        forms.filter { it.rpc == only }.forEach { f ->
            Glass {
                TextButton(enabled = !busy, onClick = { open = if (open == f) null else f; values[0] = ""; values[1] = ""; note = "" }) { Text(f.title) }
                if (open == f) {
                    f.fields.forEachIndexed { i, field ->
                        OutlinedTextField(values[i], { values[i] = it }, label = { Text(field.first) })
                    }
                    Button(enabled = !busy && values.all { it.isNotBlank() }, onClick = {
                        val body = runCatching { f.body(values.map { it.trim() }).put("p_tenant", session.tenantId) }.getOrNull()
                        if (body == null) note = "Use numbers only for amounts and months."
                        else {
                            busy = true
                            scope.launch {
                                note = withContext(Dispatchers.IO) {
                                    runCatching { call(session, f.rpc, body); "Sent." }
                                        .getOrElse { (it as? Refused)?.message ?: "No answer. Check before sending again." }
                                }
                                if (note == "Sent.") open = null
                                busy = false
                            }
                        }
                    }) { Text("Send") }
                }
            }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}
