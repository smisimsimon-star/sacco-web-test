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


private class ShareData(
    val role: String, val me: String, val names: Map<String, String>, val law: JSONObject,
    val batches: List<JSONObject>, val lines: List<JSONObject>, val disputes: List<JSONObject>,
    val paid: Set<String>, val opening: List<JSONObject>, val openingLines: List<JSONObject>, val loans: List<JSONObject>,
)

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun roles(o: JSONObject?, key: String, vararg default: String): List<String> {
    val a = o?.optJSONArray(key) ?: return default.toList()
    return (0 until a.length()).map { a.getString(it) }
}

private suspend fun load(s: Session): ShareData {
    val t = "tenant_id=eq.${s.tenantId}"
    val mine = rows(s, "memberships?select=id,role_id&user_id=eq.${userId(s)}&$t").getJSONObject(0)
    val me = mine.getString("id")
    val role = rows(s, "roles?select=key&id=eq.${mine.getString("role_id")}").getJSONObject(0).getString("key")
    val names = rows(s, "memberships?select=id,full_name&$t").objects().associate { it.getString("id") to it.getString("full_name") }
    return ShareData(
        role, me, names, bylaws(s),
        rows(s, "shareout_batches?select=id,cycle_start,cycle_end,status&$t&order=prepared_at.desc&limit=5").objects(),
        rows(s, "shareout_lines?select=id,batch_id,membership_id,savings,interest,social_fund,net&$t&order=id.desc&limit=500").objects(),
        rows(s, "shareout_disputes?select=id,batch_id,membership_id,reason,status&$t&order=raised_at.desc&limit=50").objects(),
        rows(s, "ledger_entries?select=shareout_line_id&$t&shareout_line_id=not.is.null").objects().map { it.getString("shareout_line_id") }.toSet(),
        rows(s, "opening_batches?select=id,kind,as_of,status&$t&order=prepared_at.desc&limit=5").objects(),
        rows(s, "opening_lines?select=batch_id,membership_id,account,amount&$t&limit=1000").objects(),
        rows(s, "loans?select=id,principal&membership_id=eq.$me&status=eq.requested").objects(),
    )
}

private val figures = listOf("savings" to "Member's savings", "loan_outstanding" to "Member's unpaid loan", "social_fund" to "Social fund",
    "cash" to "Cash box", "bank" to "Bank", "mtn_momo" to "MTN mobile money", "airtel_money" to "Airtel money")
private val perMember = setOf("savings", "loan_outstanding")

/** Share-out, opening balances and cancelling a loan request. */
@Composable
fun ShareOpeningPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<ShareData?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var asOf by remember { mutableStateOf("") }
    var figure by remember { mutableStateOf("savings") }
    var member by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    var amount by remember { mutableStateOf("") }
    var entered by remember { mutableStateOf(mapOf<Pair<String, String>, Long>()) }

    LaunchedEffect(reload) {
        runCatching { withContext(Dispatchers.IO) { load(session) } }
            .onSuccess { data = it }
            .onFailure { message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Go back and try again." }
    }

    fun send(name: String, body: JSONObject, done: String, after: () -> Unit = {}) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { call(session, name, body) } }
                .onSuccess { message = done; text = ""; after(); reload++ }
                .onFailure { message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Check the list before trying again." }
            busy = false
        }
    }

    BackHandler(enabled = !busy) { onBack() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Share-out, opening, loans", style = MaterialTheme.typography.headlineMedium)
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        val d = data
        if (d == null) {
            if (message.isEmpty()) CircularProgressIndicator()
        } else {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(200) },
                label = { Text("Note or reason (when needed)") }, modifier = Modifier.fillMaxWidth(),
            )
            fun name(id: String) = d.names[id] ?: "Member"

            if (d.loans.isNotEmpty()) {
                Text("My loan requests", style = MaterialTheme.typography.titleLarge)
                d.loans.forEach { l ->
                    Text(money(l.optLong("principal")))
                    TextButton(enabled = !busy, onClick = { send("cancel_loan", JSONObject().put("p_loan", l.getString("id")), "Request cancelled.") }) { Text("Cancel request") }
                }
            }

            val so = d.law.optJSONObject("shareout")
            val on = so?.optBoolean("enabled") == true
            val approvers = roles(so, "approver_roles", "chief_admin", "secretary", "monitor")
            val payers = roles(d.law.optJSONObject("checks"), "payout_recorder_roles", "treasurer")
            Text("Share-out", style = MaterialTheme.typography.titleLarge)
            if (!on) Text("Share-out is switched off. Turn it on in Money, Share-out.")
            if (on && d.role in roles(so, "preparer_roles", "treasurer")) {
                OutlinedTextField(from, { from = it.take(10) }, label = { Text("Cycle start (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(to, { to = it.take(10) }, label = { Text("Cycle end (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(enabled = !busy && from.length == 10 && to.length == 10, onClick = {
                    send("prepare_shareout", JSONObject().put("p_tenant", session.tenantId).put("p_start", from).put("p_end", to), "Share-out calculated.")
                }) { Text("Calculate share-out") }
            }
            d.batches.forEach { b ->
                val id = b.getString("id")
                val status = b.getString("status")
                Text("${b.getString("cycle_start")} to ${b.getString("cycle_end")}: $status")
                d.lines.filter { it.getString("batch_id") == id }.forEach { l ->
                    val line = l.getString("id")
                    Text("${name(l.getString("membership_id"))}: ${money(l.optLong("net"))}" + if (line in d.paid) " (payment recorded)" else "")
                    if (status == "approved" && line !in d.paid && l.optLong("net") > 0 && d.role in payers) {
                        listOf("cash" to "Paid in cash", "bank" to "Paid by bank").forEach { (method, label) ->
                            TextButton(enabled = !busy, onClick = {
                                send("record_shareout_payout", JSONObject().put("p_line", l.getLong("id")).put("p_method", method), "Payment recorded.")
                            }) { Text(label) }
                        }
                    }
                }
                if (status == "prepared" && d.role in approvers) {
                    Button(enabled = !busy, onClick = { send("decide_shareout", JSONObject().put("p_batch", id).put("p_approve", true), "Share-out approved.") }) { Text("Approve") }
                    TextButton(enabled = !busy, onClick = { send("decide_shareout", JSONObject().put("p_batch", id).put("p_approve", false), "Share-out rejected.") }) { Text("Reject") }
                }
            }
            // A member cannot read the batch itself, only their own line in it.
            d.lines.filter { it.getString("membership_id") == d.me }.take(2).forEach { l ->
                val id = l.getString("batch_id")
                val status = d.batches.firstOrNull { it.getString("id") == id }?.getString("status")
                Text("My share: ${money(l.optLong("net"))} (savings ${money(l.optLong("savings"))}, interest ${money(l.optLong("interest"))}, social fund ${money(l.optLong("social_fund"))})")
                if (status == null || status == "prepared") TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                    send("dispute_shareout", JSONObject().put("p_batch", id).put("p_reason", text.trim()), "Dispute sent.")
                }) { Text("Dispute my share (write why above)") }
            }
            d.disputes.forEach { x ->
                Text("Dispute by ${name(x.getString("membership_id"))}: ${x.optString("reason")} (${x.getString("status")})")
                if (x.getString("status") == "open" && d.role in approvers && x.getString("membership_id") != d.me) {
                    listOf(true to "Accept (write answer above)", false to "Decline (write answer above)").forEach { (yes, label) ->
                        TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                            send("answer_shareout_dispute", JSONObject().put("p_dispute", x.getString("id")).put("p_accept", yes).put("p_answer", text.trim()), "Answer sent.")
                        }) { Text(label) }
                    }
                }
            }

            val opening = d.law.optJSONObject("opening")
            val prepares = d.role in roles(opening, "preparer_roles", "treasurer")
            val decides = d.role in roles(opening, "approver_roles", "chief_admin", "secretary", "monitor")
            if (prepares || decides) {
                Text("Opening balances", style = MaterialTheme.typography.titleLarge)
                if (prepares) {
                    OutlinedTextField(asOf, { asOf = it.take(10) }, label = { Text("Figures as of (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    figures.forEach { (key, label) ->
                        FilterChip(selected = figure == key, onClick = { figure = key }, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
                    }
                    if (figure in perMember) {
                        OutlinedButton(onClick = { choosing = !choosing }, modifier = Modifier.fillMaxWidth()) { Text(d.names[member] ?: "Choose member") }
                        if (choosing) d.names.forEach { (id, n) -> TextButton(onClick = { member = id; choosing = false }) { Text(n) } }
                    }
                    OutlinedTextField(
                        amount, { v -> amount = v.filterIndexed { i, c -> c.isDigit() || (c == '-' && i == 0) }.take(12) },
                        label = { Text("Amount (UGX). Minus only to correct") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    val value = amount.toLongOrNull() ?: 0L
                    OutlinedButton(enabled = value != 0L && (figure !in perMember || member.isNotEmpty()), onClick = {
                        entered = entered + (((if (figure in perMember) member else "") to figure) to value)
                        amount = ""
                    }) { Text("Add to list") }
                    entered.forEach { (key, v) ->
                        val label = figures.first { it.first == key.second }.second
                        TextButton(onClick = { entered = entered - key }) { Text("${if (key.first.isEmpty()) "" else name(key.first) + ", "}$label: ${money(v)} (tap to remove)") }
                    }
                    Button(enabled = !busy && asOf.length == 10 && entered.isNotEmpty(), onClick = {
                        val list = JSONArray()
                        entered.forEach { (key, v) ->
                            val o = JSONObject().put("account", key.second).put("amount", v)
                            if (key.first.isNotEmpty()) o.put("membership_id", key.first)
                            list.put(o)
                        }
                        val body = JSONObject().put("p_tenant", session.tenantId).put("p_as_of", asOf).put("p_lines", list)
                        if (text.isNotBlank()) body.put("p_reason", text.trim())
                        send("prepare_opening_balances", body, "Sent for approval.") { entered = emptyMap() }
                    }) { Text("Send for approval") }
                }
                d.opening.forEach { b ->
                    val id = b.getString("id")
                    Text("${b.getString("kind")} as of ${b.getString("as_of")}: ${b.getString("status")}")
                    if (b.getString("status") == "pending") {
                        d.openingLines.filter { it.getString("batch_id") == id }.forEach { l ->
                            val who = if (l.isNull("membership_id")) "" else name(l.getString("membership_id")) + ", "
                            Text("$who${figures.firstOrNull { it.first == l.getString("account") }?.second ?: l.getString("account")}: ${money(l.optLong("amount"))}")
                        }
                        if (decides) {
                            Button(enabled = !busy, onClick = { send("decide_opening_balances", JSONObject().put("p_batch", id).put("p_approve", true), "Approved.") }) { Text("Approve figures") }
                            TextButton(enabled = !busy, onClick = { send("decide_opening_balances", JSONObject().put("p_batch", id).put("p_approve", false), "Rejected.") }) { Text("Reject figures") }
                        }
                    }
                }
            }
        }
        TextButton(onClick = onBack, enabled = !busy) { Text("Back") }
    }
}
