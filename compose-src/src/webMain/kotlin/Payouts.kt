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


private fun what(kind: String) = when (kind) {
    "loan" -> "Loan to pay out"
    "social" -> "Social fund help to pay out"
    else -> "Fines owed (receive payment)"
}

/** Money the Treasurer still has to hand out, and fines still to be received. */
@Composable
fun PayoutsPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>?>(null) }
    var picked by remember { mutableStateOf<JSONObject?>(null) }
    var method by remember { mutableStateOf("cash") }
    var txn by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    // Kept until the details change, so retrying cannot save the same money twice.
    var request by remember { mutableStateOf(UUID.randomUUID().toString()) }

    LaunchedEffect(reload) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val a = JSONArray(call(session, "money_due", JSONObject().put("p_tenant", session.tenantId)))
                (0 until a.length()).map { a.getJSONObject(it) }
            }
        }
        result.onSuccess { items = it }.onFailure {
            items = emptyList()
            message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Go back and try again."
        }
    }

    val mobile = method == "mtn_momo" || method == "airtel_money"

    fun save() {
        val item = picked ?: return
        busy = true
        message = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    call(
                        session, "record_due",
                        JSONObject().put("p_tenant", session.tenantId).put("p_kind", item.getString("kind"))
                            .put("p_ref", item.getString("id")).put("p_amount", item.getLong("amount"))
                            .put("p_method", method).put("p_txn", if (mobile) txn.trim() else "").put("p_request", request),
                    ).trim()
                }
            }
            busy = false
            result.onSuccess {
                message = "Saved. Receipt number $it." +
                    if (item.getString("kind") == "fine") "" else " If your group requires approval, it counts after another official approves it."
                picked = null
                txn = ""
                request = UUID.randomUUID().toString()
                reload++
            }.onFailure {
                message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Press Save again; it will not be saved twice."
            }
        }
    }

    BackHandler(enabled = !busy) { if (picked != null) picked = null else onBack() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Pay out and fines", style = MaterialTheme.typography.headlineMedium)
        val item = picked
        val list = items
        if (item == null) {
            if (list == null) CircularProgressIndicator()
            else if (list.isEmpty() && message.isEmpty()) Text("Nothing is waiting.")
            else list.forEach { x ->
                OutlinedButton(
                    onClick = { picked = x; message = ""; method = "cash"; txn = ""; request = UUID.randomUUID().toString() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("${x.getString("name")}\n${what(x.getString("kind"))}: ${money(x.getLong("amount"))}") }
            }
        } else {
            Text(item.getString("name"), style = MaterialTheme.typography.titleLarge)
            Text("${what(item.getString("kind"))}: ${money(item.getLong("amount"))}")
            Text("How did the money move?")
            listOf("cash" to "Cash", "mtn_momo" to "MTN mobile money", "airtel_money" to "Airtel money", "bank" to "Bank", "other" to "Other")
                .forEach { (key, label) ->
                    FilterChip(
                        selected = method == key,
                        onClick = { method = key; request = UUID.randomUUID().toString() },
                        label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
            if (mobile) OutlinedTextField(
                value = txn, onValueChange = { txn = it.take(40); request = UUID.randomUUID().toString() },
                label = { Text("Transaction ID") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Text("A saved record cannot be edited. Check the name and amount first.")
            Button(onClick = { save() }, enabled = !busy && (!mobile || txn.trim().length >= 4), modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Please wait" else "Save")
            }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { if (picked != null) picked = null else onBack() }, enabled = !busy) { Text("Back") }
    }
}
