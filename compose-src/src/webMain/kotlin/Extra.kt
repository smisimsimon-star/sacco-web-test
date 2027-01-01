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

val extraScreens = setOf("borrowing", "subscriptions", "closing", "settlement")

private class Ask(val label: String, val rpc: String, val body: JSONObject)

private fun JSONArray.list() = (0 until length()).map { getJSONObject(it) }

private fun day(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)

/** Loads the screen, asks "are you sure" before every action, and shows the server's answer. */
@Composable
private fun <T> Screen(session: Session, title: String, onBack: () -> Unit, load: suspend () -> T, content: @Composable (T, (Ask) -> Unit) -> Unit) {
    var data by remember { mutableStateOf<T?>(null) }
    var note by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf<Ask?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    BackHandler { onBack() }
    LaunchedEffect(reload) {
        data = null
        val got = withContext(Dispatchers.IO) { runCatching { load() } }
        data = got.getOrNull()
        if (got.isFailure) note = "Could not load. Check your internet, then tap Refresh."
    }
    Page {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (note.isNotEmpty()) Glass(solid = true) { Text(note) }
        val d = data
        if (d != null) content(d) { if (!busy) asking = it }
        else if (note.isEmpty()) CircularProgressIndicator()
        TextButton(enabled = !busy, onClick = { note = ""; reload++ }) { Text("Refresh") }
        TextButton(onClick = onBack) { Text("Back") }
    }
    asking?.let { a ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(a.label + "?") },
            confirmButton = {
                TextButton(onClick = {
                    asking = null
                    busy = true
                    scope.launch {
                        note = withContext(Dispatchers.IO) {
                            runCatching { call(session, a.rpc, a.body); "Saved." }
                                .getOrElse { (it as? Refused)?.message ?: "No answer. Tap Refresh to check before trying again." }
                        }
                        busy = false
                        reload++
                    }
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("No") } },
        )
    }
}

@Composable
private fun Field(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun SwitchOn(session: Session, access: Access, rpc: String, what: String, act: (Ask) -> Unit) {
    Glass {
        Text("$what is switched off for this group.")
        if (access.has("settings.manage")) Button(onClick = {
            act(Ask("Propose switching $what on", rpc, JSONObject().put("p_tenant", session.tenantId).put("p_options", JSONObject().put("on", true))))
        }) { Text("Switch on") }
        Text("Switching on is a rule change and follows your group's approval rules.")
    }
}

@Composable
private fun Methods(options: List<String>, picked: String, onPick: (String) -> Unit) {
    options.forEach { m ->
        TextButton(onClick = { onPick(m) }) { Text((if (m == picked) "\u25C9 " else "\u25CB ") + m.replace('_', ' ')) }
    }
}

private class Borrowing(val on: Boolean, val recorder: Boolean, val all: List<JSONObject>, val debts: List<JSONObject>)

@Composable
private fun BorrowingPage(session: Session, access: Access, onBack: () -> Unit) {
    var lender by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var interest by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }
    var txn by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("cash") }
    var pay by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    Screen(session, "Outside borrowing", onBack, {
        val o = bylaws(session).optJSONObject("borrowing")
        val roles = o?.optJSONArray("recorder_roles")
        val recorder = if (roles == null) access.role == "treasurer" else (0 until roles.length()).any { roles.getString(it) == access.role }
        Borrowing(
            o?.optBoolean("on") == true, recorder,
            rows(session, "outside_borrowing?select=*&tenant_id=eq.${session.tenantId}&order=created_at.desc&limit=50").list(),
            JSONArray(call(session, "outside_debts", JSONObject().put("p_tenant", session.tenantId))).list(),
        )
    }) { d, act ->
        if (!d.on) SwitchOn(session, access, "propose_borrowing_options", "Outside borrowing", act)
        if (d.debts.isNotEmpty()) Text("What the group owes", style = MaterialTheme.typography.titleMedium)
        d.debts.forEach { l ->
            Glass {
                Text(day(l, "lender") + ": " + money(l.optLong("owed")) + " still owed")
                Text("Due " + day(l, "due"))
                if (d.recorder) {
                    Button(enabled = pay.toLongOrNull() != null, onClick = {
                        act(Ask("Record repayment of " + money(pay.toLong()) + " by " + method.replace('_', ' '), "record_outside_repayment",
                            JSONObject().put("p_loan", l.getString("id")).put("p_amount", pay.toLong()).put("p_method", method).put("p_txn", txn.trim())))
                    }) { Text("Record repayment") }
                }
            }
        }
        if (d.recorder && d.on) Glass {
            if (d.debts.isNotEmpty()) Field(pay, "Repayment amount (UGX)") { pay = it }
            Text("New borrowing", style = MaterialTheme.typography.titleMedium)
            Field(lender, "Lender") { lender = it }
            Field(amount, "Amount (UGX)") { amount = it }
            Field(interest, "Interest (UGX)") { interest = it }
            Field(due, "Due date (2027-03-31)") { due = it }
            Methods(listOf("cash", "bank", "mtn_momo", "airtel_money"), method) { method = it }
            Field(txn, "Transaction ID (if any)") { txn = it }
            Button(enabled = lender.isNotBlank() && amount.toLongOrNull() != null && due.isNotBlank(), onClick = {
                act(Ask("Record borrowing " + money(amount.toLong()) + " from " + lender.trim(), "record_outside_borrowing",
                    JSONObject().put("p_tenant", session.tenantId).put("p_lender", lender.trim()).put("p_amount", amount.toLong())
                        .put("p_interest", interest.toLongOrNull() ?: 0L).put("p_due", due.trim()).put("p_method", method).put("p_txn", txn.trim())))
            }) { Text("Record borrowing") }
        }
        Text("Records", style = MaterialTheme.typography.titleMedium)
        if (d.all.isEmpty()) Text("None.")
        if (d.recorder && d.all.isNotEmpty()) Field(reason, "Reason (to reverse a record)") { reason = it }
        d.all.forEach { e ->
            Glass {
                Text((if (e.optString("kind") == "loan") "Borrowed from " + day(e, "lender") else "Repayment") + ": " + money(e.optLong("amount")))
                Text("Status: " + e.optString("status").replace('_', ' '))
                if (d.recorder && e.optString("status") == "approved") TextButton(enabled = reason.trim().length >= 3, onClick = {
                    act(Ask("Ask to reverse " + money(e.optLong("amount")), "request_outside_reversal",
                        JSONObject().put("p_id", e.getString("id")).put("p_reason", reason.trim())))
                }) { Text("Reverse") }
            }
        }
    }
}

@Composable
private fun SubscriptionPage(session: Session, onBack: () -> Unit) {
    Screen(session, "Subscriptions", onBack, {
        JSONObject(call(session, "subscription_status", JSONObject().put("p_tenant", session.tenantId)))
    }) { s, _ ->
        Glass {
            if (!s.optBoolean("on")) Text("No subscription has been set for this group. The platform owner sets it.")
            else {
                Text("Fee: " + money(s.optLong("fee")) + " every " + s.optLong("period_months") + " month(s)")
                Text("Paid until: " + day(s, "paid_until"))
                Text(if (s.optBoolean("lapsed")) "Payment is due. Nothing is locked." else "Up to date.")
            }
        }
    }
}

private class Closing(val on: Boolean, val status: JSONObject?)

@Composable
private fun ClosingPage(session: Session, access: Access, onBack: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    val chair = access.role == "chief_admin"
    Screen(session, "Close group", onBack, {
        val raw = call(session, "group_closure_status", JSONObject().put("p_tenant", session.tenantId)).trim()
        Closing(bylaws(session).optJSONObject("closing")?.optBoolean("on") == true, if (raw.isEmpty() || raw == "null") null else JSONObject(raw))
    }) { d, act ->
        if (!d.on) SwitchOn(session, access, "propose_closing_options", "Closing the group", act)
        val c = d.status
        val state = c?.optString("status") ?: ""
        if (c != null) Glass {
            Text("Last proposal: $state")
            Text("Reason: " + day(c, "reason"))
            Text("Yes: " + c.optLong("yes") + "   No: " + c.optLong("no"))
            val blockers = c.optJSONArray("blockers")
            if (blockers != null && blockers.length() > 0) {
                Text("To finish before closing:")
                for (i in 0 until blockers.length()) Text("\u2022 " + blockers.getString(i))
            }
            if (state == "voting") Text("Members vote from Approvals.")
            if (chair && state == "passed") Button(enabled = blockers == null || blockers.length() == 0, onClick = {
                act(Ask("Close the group for good. It becomes read only", "close_group", JSONObject().put("p_closure", c.getString("id"))))
            }) { Text("Close the group") }
            if (chair && (state == "voting" || state == "passed")) TextButton(onClick = {
                act(Ask("Cancel this proposal", "cancel_group_closure", JSONObject().put("p_closure", c.getString("id"))))
            }) { Text("Cancel proposal") }
        }
        if (chair && d.on && state != "voting" && state != "passed" && state != "closed") Glass {
            Field(reason, "Why close the group?") { reason = it }
            Button(enabled = reason.trim().length >= 3, onClick = {
                act(Ask("Ask all members to vote on closing", "propose_group_closure", JSONObject().put("p_tenant", session.tenantId).put("p_reason", reason.trim())))
            }) { Text("Propose closing") }
        }
    }
}

private class Settle(val on: Boolean, val preparer: Boolean, val names: Map<String, String>, val left: List<JSONObject>, val all: List<JSONObject>)

@Composable
private fun SettlementPage(session: Session, access: Access, onBack: () -> Unit) {
    var method by remember { mutableStateOf("cash") }
    Screen(session, "Exit settlement", onBack, {
        val o = bylaws(session).optJSONObject("exit")
        val roles = o?.optJSONArray("preparer_roles")
        val preparer = if (roles == null) access.role == "treasurer" else (0 until roles.length()).any { roles.getString(it) == access.role }
        val people = rows(session, "memberships?select=id,full_name,status&tenant_id=eq.${session.tenantId}").list()
        Settle(
            o?.optBoolean("on") == true, preparer,
            people.associate { it.getString("id") to it.getString("full_name") },
            people.filter { it.optString("status") == "exited" },
            rows(session, "exit_settlements?select=*&tenant_id=eq.${session.tenantId}&order=prepared_at.desc&limit=50").list(),
        )
    }) { d, act ->
        if (!d.on) SwitchOn(session, access, "propose_exit_options", "Exit settlement", act)
        val open = d.all.filter { it.optString("status") in listOf("prepared", "approved", "paid") }.map { it.optString("membership_id") }.toSet()
        val waiting = d.left.filter { it.getString("id") !in open }
        Text("Members who left", style = MaterialTheme.typography.titleMedium)
        if (waiting.isEmpty()) Text("Nobody is waiting for a settlement.")
        waiting.forEach { m ->
            Glass {
                Text(m.getString("full_name"))
                if (d.preparer && d.on) Button(onClick = {
                    act(Ask("Prepare the settlement for " + m.getString("full_name"), "prepare_exit_settlement", JSONObject().put("p_membership", m.getString("id"))))
                }) { Text("Prepare") }
            }
        }
        Text("Settlements", style = MaterialTheme.typography.titleMedium)
        if (d.all.isEmpty()) Text("None.")
        if (d.preparer && d.all.any { it.optString("status") == "approved" }) Methods(listOf("cash", "bank"), method) { method = it }
        d.all.forEach { e ->
            val who = d.names[e.optString("membership_id")] ?: "Member"
            Glass {
                Text(who + ": " + money(e.optLong("net")))
                Text("Savings " + money(e.optLong("savings")) + ", loans " + money(e.optLong("loans")) + ", fines " + money(e.optLong("fines")) + ", fee " + money(e.optLong("fee")))
                Text("Status: " + e.optString("status"))
                if (d.preparer && e.optString("status") == "approved") Button(onClick = {
                    act(Ask("Record " + money(e.optLong("net")) + " paid to " + who + " by " + method, "pay_exit_settlement",
                        JSONObject().put("p_id", e.getString("id")).put("p_method", method)))
                }) { Text("Record payment") }
            }
        }
    }
}

@Composable
fun ExtraPage(session: Session, screen: String, access: Access, onBack: () -> Unit) {
    when (screen) {
        "borrowing" -> BorrowingPage(session, access, onBack)
        "subscriptions" -> SubscriptionPage(session, onBack)
        "closing" -> ClosingPage(session, access, onBack)
        else -> SettlementPage(session, access, onBack)
    }
}
