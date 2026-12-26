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


private suspend fun offers(s: Session): List<JSONObject> {
    val all = JSONArray(call(s, "my_offers", JSONObject()))
    return (0 until all.length()).map { all.getJSONObject(it) }.filter { it.getString("tenant_id") == s.tenantId }
}

private fun words(t: String) = t.replace("chief_admin", "Chairperson").replace('_', ' ')

/** A role or office offered to this person. Nothing changes until they accept. */
@Composable
fun Offers(session: Session, refresh: Int, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(emptyList<JSONObject>()) }
    var ask by remember { mutableStateOf<Pair<JSONObject, Boolean>?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        list = withContext(Dispatchers.IO) { runCatching { offers(session) }.getOrDefault(emptyList()) }
    }
    if (list.isEmpty() && message.isEmpty()) return
    Glass(solid = true) {
        Text("Offered to you", style = MaterialTheme.typography.titleMedium)
        if (message.isNotEmpty()) Text(message)
        list.forEach { o ->
            Text(words(o.getString("title")))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = { ask = o to true }) { Text("Accept") }
                OutlinedButton(enabled = !busy, onClick = { ask = o to false }) { Text("Decline") }
            }
        }
    }
    ask?.let { (offer, yes) ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(if (yes) "Accept?" else "Decline?") },
            text = { Text(words(offer.getString("title"))) },
            confirmButton = {
                TextButton(onClick = {
                    ask = null
                    busy = true
                    val role = offer.getString("kind") == "role"
                    val body = JSONObject().put(if (role) "p_membership" else "p_handover", offer.getString("id")).put("p_accept", yes)
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching { call(session, if (role) "respond_role_offer" else "respond_handover_offer", body).trim().trim('"') }
                        }
                        busy = false
                        message = r.fold(
                            {
                                when (it) {
                                    "accepted" -> if (role) "Accepted. Your new tools are ready." else "Accepted. It now waits for the officials to confirm."
                                    "declined" -> "Declined."
                                    else -> "That offer has expired."
                                }
                            },
                            { (it as? Refused)?.message ?: "No answer. Check your internet." },
                        )
                        onDone()
                    }
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("No") } },
        )
    }
}
