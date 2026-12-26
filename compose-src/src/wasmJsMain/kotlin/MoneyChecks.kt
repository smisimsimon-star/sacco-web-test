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


private class Checks(
    val role: String, val me: String, val names: Map<String, String>,
    val toConfirm: List<JSONObject>, val disputes: List<JSONObject>, val entries: Map<String, JSONObject>,
    val fines: List<JSONObject>, val fineTypes: List<JSONObject>, val counts: List<JSONObject>,
    val cash: JSONObject, val recorders: List<String>, val waivers: List<String>,
)

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun roles(o: JSONObject?, key: String, vararg default: String): List<String> {
    val a = o?.optJSONArray(key) ?: return default.toList()
    return (0 until a.length()).map { a.getString(it) }
}

private suspend fun load(s: Session): Checks {
    val t = "tenant_id=eq.${s.tenantId}"
    val mine = rows(s, "memberships?select=id,role_id&user_id=eq.${userId(s)}&$t").getJSONObject(0)
    val me = mine.getString("id")
    val role = rows(s, "roles?select=key&id=eq.${mine.getString("role_id")}").getJSONObject(0).getString("key")
    val names = rows(s, "memberships?select=id,full_name&$t").objects().associate { it.getString("id") to it.getString("full_name") }
    val confirmations = rows(s, "payment_confirmations?select=entry_id,membership_id,status,note,resolved_at&$t&status=in.(pending,disputed)").objects()
    val entries = if (confirmations.isEmpty()) emptyMap() else
        rows(s, "ledger_entries?select=id,receipt_no,entry_type,amount&id=in.(${confirmations.joinToString(",") { it.getString("entry_id") }})")
            .objects().associateBy { it.getString("id") }
    val rules = runCatching { rows(s, "meeting_rules?select=recorder_roles,waiver_roles&$t").optJSONObject(0) }.getOrNull()
    return Checks(
        role, me, names,
        confirmations.filter { it.getString("status") == "pending" && it.getString("membership_id") == me },
        confirmations.filter { it.getString("status") == "disputed" && it.isNull("resolved_at") },
        entries,
        rows(s, "fines?select=id,membership_id,fine_type_id,amount&$t&status=eq.issued&order=created_at.desc&limit=50").objects(),
        rows(s, "fine_types?select=id,name,amount,active&$t").objects(),
        rows(s, "cash_counts?select=id,account,expected,counted,status&$t&order=counted_at.desc&limit=10").objects(),
        bylaws(s).optJSONObject("cash") ?: JSONObject(),
        roles(rules, "recorder_roles", "chief_admin", "secretary"),
        roles(rules, "waiver_roles", "chief_admin"),
    )
}

private val accounts = listOf("cash" to "Cash box", "bank" to "Bank", "mtn_momo" to "MTN mobile money", "airtel_money" to "Airtel money", "other_money" to "Other")

/** Confirm or dispute payments, settle disputes, fines and cash counts. */
@Composable
fun MoneyChecksPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Checks?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var member by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("cash") }
    var counted by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        runCatching { withContext(Dispatchers.IO) { load(session) } }
            .onSuccess { data = it }
            .onFailure { message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Go back and try again." }
    }

    fun send(name: String, body: JSONObject, done: String) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { call(session, name, body) } }
                .onSuccess { message = done; text = ""; counted = ""; member = ""; reload++ }
                .onFailure { message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Check the list before trying again." }
            busy = false
        }
    }

    BackHandler(enabled = !busy) { onBack() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Confirm, fines and cash", style = MaterialTheme.typography.headlineMedium)
        val d = data
        if (d == null) {
            if (message.isEmpty()) CircularProgressIndicator()
        } else {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(200) },
                label = { Text("Note or reason (when needed)") }, modifier = Modifier.fillMaxWidth(),
            )
            if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
            fun entry(c: JSONObject) = d.entries[c.getString("entry_id")]?.let {
                "${money(it.optLong("amount"))}, ${it.optString("entry_type").replace('_', ' ')}, receipt ${it.optInt("receipt_no")}"
            } ?: "Payment"

            Text("My payments to confirm", style = MaterialTheme.typography.titleLarge)
            if (d.toConfirm.isEmpty()) Text("Nothing to confirm.")
            d.toConfirm.forEach { c ->
                Text(entry(c))
                val id = c.getString("entry_id")
                Button(enabled = !busy, onClick = { send("respond_to_payment", JSONObject().put("p_entry", id).put("p_status", "confirmed"), "Confirmed.") }) { Text("Correct") }
                TextButton(enabled = !busy && text.trim().length >= 5, onClick = {
                    send("respond_to_payment", JSONObject().put("p_entry", id).put("p_status", "disputed").put("p_note", text.trim()), "Dispute sent.")
                }) { Text("Dispute (write what is wrong above)") }
            }

            if (d.role != "member" && d.disputes.isNotEmpty()) {
                Text("Open disputes", style = MaterialTheme.typography.titleLarge)
                d.disputes.forEach { c ->
                    Text("${d.names[c.getString("membership_id")] ?: "Member"}: ${entry(c)}\n${c.optString("note")}")
                    Button(enabled = !busy && text.trim().length >= 5, onClick = {
                        send("resolve_dispute", JSONObject().put("p_entry", c.getString("entry_id")).put("p_resolution", text.trim()), "Dispute settled.")
                    }) { Text("Settle (write how above)") }
                }
            }

            Text("Fines", style = MaterialTheme.typography.titleLarge)
            if (d.fines.isEmpty()) Text("No fines.")
            d.fines.forEach { f ->
                val type = d.fineTypes.firstOrNull { it.getString("id") == f.getString("fine_type_id") }?.optString("name") ?: "Fine"
                Text("${d.names[f.getString("membership_id")] ?: "Member"}: $type, ${money(f.optLong("amount"))}")
                if (d.role in d.waivers && f.getString("membership_id") != d.me) TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                    send("waive_fine", JSONObject().put("p_fine", f.getString("id")).put("p_reason", text.trim()), "Fine waived.")
                }) { Text("Waive (write why above)") }
            }
            if (d.role in d.recorders) {
                val types = d.fineTypes.filter { it.optBoolean("active") }
                if (types.isEmpty()) Text("No fine types are set for this group yet.")
                else {
                    Text("Give a fine: choose the member, then the fine")
                    OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) { Text(d.names[member] ?: "Choose member") }
                    if (open) d.names.forEach { (id, name) -> TextButton(onClick = { member = id; open = false }) { Text(name) } }
                    if (member.isNotEmpty()) types.forEach { type ->
                        Button(enabled = !busy, onClick = {
                            send("issue_fine", JSONObject().put("p_membership", member).put("p_fine_type", type.getString("id")), "Fine given.")
                        }, modifier = Modifier.fillMaxWidth()) { Text("${type.optString("name")}: ${money(type.optLong("amount"))}") }
                    }
                }
            }

            val counters = roles(d.cash, "counter_roles", "treasurer")
            val confirmers = roles(d.cash, "confirmer_roles", "chief_admin", "secretary", "monitor")
            if (d.role in counters || d.role in confirmers || d.counts.isNotEmpty()) {
                Text("Cash counts", style = MaterialTheme.typography.titleLarge)
                if (!d.cash.optBoolean("enabled")) Text("Cash counts are switched off. Turn them on in Money, Cash counts.")
                else if (d.role in counters) {
                    accounts.forEach { (key, label) ->
                        FilterChip(selected = account == key, onClick = { account = key }, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(
                        value = counted, onValueChange = { counted = it.filter(Char::isDigit).take(12) },
                        label = { Text("Amount counted (UGX)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Button(enabled = !busy && counted.isNotEmpty(), onClick = {
                        val body = JSONObject().put("p_tenant", session.tenantId).put("p_account", account).put("p_counted", counted.toLong())
                        if (text.isNotBlank()) body.put("p_note", text.trim())
                        send("record_cash_count", body, "Count saved.")
                    }) { Text("Save count") }
                }
                d.counts.forEach { c ->
                    val id = c.getString("id")
                    val label = accounts.firstOrNull { it.first == c.getString("account") }?.second ?: c.getString("account")
                    Text("$label: counted ${money(c.optLong("counted"))}, records ${money(c.optLong("expected"))}, ${c.getString("status")}")
                    if (d.role in confirmers) {
                        if (c.getString("status") == "pending") {
                            Button(enabled = !busy, onClick = { send("decide_cash_count", JSONObject().put("p_id", id).put("p_confirm", true), "Count confirmed.") }) { Text("Confirm count") }
                            TextButton(enabled = !busy, onClick = { send("decide_cash_count", JSONObject().put("p_id", id).put("p_confirm", false), "Count rejected.") }) { Text("Reject count") }
                        }
                        if (d.cash.optBoolean("difference_followup") && c.optLong("counted") != c.optLong("expected")) TextButton(
                            enabled = !busy && text.trim().length >= 3,
                            onClick = { send("add_cash_followup", JSONObject().put("p_count", id).put("p_outcome", "explained").put("p_note", text.trim()), "Follow-up saved.") },
                        ) { Text("Explain the difference (write above)") }
                    }
                }
            }
        }
        if (data == null && message.isNotEmpty()) Text(message)
        TextButton(onClick = onBack, enabled = !busy) { Text("Back") }
    }
}
