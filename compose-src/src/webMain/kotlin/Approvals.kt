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


/** One thing waiting for this person. [ready] is false when its details could not be shown. */
private class Waiting(val kind: String, val id: String, val title: String, val lines: List<String>, val ready: Boolean)

/** One answer a person can give. [reason] means the server wants words with it. */
private class Choice(val label: String, val rpc: String, val body: JSONObject, val reason: Boolean = false, val noteKey: String? = null)

private fun heading(kind: String) = when (kind) {
    "setting" -> "Group rule change"
    "payout" -> "Money going out or correction"
    "loan" -> "Loan request"
    "guarantee" -> "Guarantee request"
    "claim" -> "Social fund claim"
    "opening_balances" -> "Opening balances"
    "shareout" -> "Share-out"
    "message" -> "Message"
    "cash_count" -> "Cash count"
    "member" -> "New member"
    "account_code" -> "Account code"
    "borrowing" -> "Outside borrowing"
    "exit_settlement" -> "Member exit settlement"
    "group_closure" -> "Closing the group"
    "handover" -> "Leadership handover"
    else -> "Approval"
}

private fun choices(w: Waiting): List<Choice> {
    fun b(key: String) = JSONObject().put(key, w.id)
    fun pair(rpc: String, key: String, flag: String, yes: String = "Approve", no: String = "Reject", noteKey: String? = null) = listOf(
        Choice(yes, rpc, b(key).put(flag, true), noteKey = noteKey),
        Choice(no, rpc, b(key).put(flag, false), noteKey = noteKey),
    )
    return when (w.kind) {
        "setting" -> listOf(Choice("Approve", "approve_bylaws", b("p_id")))
        "payout" -> listOf(Choice("Approve", "approve_ledger_entry", b("p_entry")))
        "account_code" -> listOf(Choice("Approve", "approve_member_code", b("p_membership")))
        "loan" -> pair("decide_loan", "p_loan", "p_approve")
        "guarantee" -> pair("respond_guarantee", "p_loan", "p_accept", "Accept", "Decline")
        "claim" -> pair("decide_social_claim", "p_claim", "p_approve")
        "opening_balances" -> pair("decide_opening_balances", "p_batch", "p_approve")
        "shareout" -> pair("decide_shareout", "p_batch", "p_approve")
        "cash_count" -> pair("decide_cash_count", "p_id", "p_confirm", "Confirm", noteKey = "p_note")
        "message" -> listOf(
            Choice("Approve", "decide_message", b("p_message").put("p_approve", true)),
            Choice("Reject", "decide_message", b("p_message").put("p_approve", false), reason = true, noteKey = "p_reason"),
        )
        "member" -> listOf(
            Choice("Approve", "review_member", b("p_membership").put("p_decision", "approve")),
            Choice("Return for correction", "review_member", b("p_membership").put("p_decision", "return"), reason = true, noteKey = "p_note"),
            Choice("Reject", "review_member", b("p_membership").put("p_decision", "reject"), reason = true, noteKey = "p_note"),
        )
        "handover" -> listOf(
            Choice("Confirm", "decide_handover", b("p_id").put("p_action", "confirm")),
            Choice("Cancel handover", "decide_handover", b("p_id").put("p_action", "cancel")),
        )
        "borrowing" -> pair("decide_outside_borrowing", "p_id", "p_approve")
        "exit_settlement" -> pair("decide_exit_settlement", "p_id", "p_approve")
        "group_closure" -> pair("vote_group_closure", "p_closure", "p_yes", "Vote yes", "Vote no")
        else -> emptyList()
    }
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)

/** Reads what the person is being asked to decide. Blocking call. */
private suspend fun details(s: Session, kind: String, id: String, title: String): Waiting {
    val lines = mutableListOf<String>()
    suspend fun one(table: String, key: String = "id") = rows(s, "$table?select=*&$key=eq.$id").getJSONObject(0)
    suspend fun who(member: String): String = runCatching {
        rows(s, "memberships?select=full_name,account_id&id=eq.$member").getJSONObject(0)
            .let { it.getString("full_name") }
    }.getOrDefault("name not visible to you")
    fun add(label: String, value: String) { if (value.isNotBlank()) lines.add("$label: $value") }

    val ready = runCatching {
        when (kind) {
            "payout" -> one("ledger_entries").let {
                add("Member", who(it.getString("membership_id")))
                add("Type", it.text("entry_type").replace('_', ' '))
                add("Amount", money(it.getLong("amount")))
                add("Method", it.text("method").replace('_', ' '))
                add("Reason", it.text("reason"))
                add("Note", it.text("note"))
                add("Recorded by", who(it.getString("recorded_by")))
            }
            "loan", "guarantee" -> one("loans").let {
                add("Borrower", who(it.getString("membership_id")))
                add("Loan", money(it.getLong("principal")))
                add("Interest", money(it.optLong("interest")))
                add("Months", it.text("term_months"))
                if (kind == "guarantee") {
                    val mine = rows(s, "loan_guarantors?select=hold&loan_id=eq.$id&status=eq.asked")
                    if (mine.length() == 1) add("Savings held if you accept", money(mine.getJSONObject(0).optLong("hold")))
                }
            }
            "claim" -> one("social_claims").let {
                add("For", who(it.getString("membership_id")))
                add("Purpose", it.text("purpose"))
                add("Amount", money(it.getLong("amount")))
            }
            "setting" -> one("bylaw_versions").let {
                val new = it.getJSONObject("content")
                val old = it.optJSONObject("base") ?: JSONObject()
                fun compare(path: String, was: JSONObject, next: JSONObject) {
                    for (key in (next.keys().asSequence() + was.keys().asSequence()).toSet()) {
                        val name = path + key.replace('_', ' ')
                        val a = was.opt(key)
                        val b = next.opt(key)
                        if (a is JSONObject || b is JSONObject) compare("$name, ", a as? JSONObject ?: JSONObject(), b as? JSONObject ?: JSONObject())
                        else if (a?.toString() != b?.toString()) lines.add("$name\nNow: ${a ?: "not set"}\nProposed: ${b ?: "removed"}")
                    }
                }
                compare("", old, new)
                check(lines.isNotEmpty())
            }
            "opening_balances" -> {
                one("opening_batches").let { add("As of", it.text("as_of")); add("Reason", it.text("reason")) }
                val all = rows(s, "opening_lines?select=membership_id,account,amount&batch_id=eq.$id").objects()
                check(all.isNotEmpty())
                all.forEach { add(who(it.getString("membership_id")), "${it.text("account").replace('_', ' ')} ${money(it.getLong("amount"))}") }
            }
            "shareout" -> {
                one("shareout_batches").let { add("Period", it.text("cycle_start") + " to " + it.text("cycle_end")) }
                val all = rows(s, "shareout_lines?select=membership_id,net&batch_id=eq.$id").objects()
                check(all.isNotEmpty())
                add("Total", money(all.sumOf { it.getLong("net") }))
                all.forEach { add(who(it.getString("membership_id")), money(it.getLong("net"))) }
            }
            "message" -> one("group_messages").let {
                add("From", who(it.getString("author_id")))
                add("To", it.text("audience"))
                add("Title", it.text("title"))
                add("Message", it.text("body"))
            }
            "cash_count" -> one("cash_counts").let {
                add("Account", it.text("account"))
                add("Expected", money(it.getLong("expected")))
                add("Counted", money(it.getLong("counted")))
                add("Difference", money(it.getLong("difference")))
                add("Note", it.text("note"))
                add("Counted by", who(it.getString("counted_by")))
            }
            "member", "account_code" -> rows(s, "memberships?select=full_name,account_id,phone&id=eq.$id").getJSONObject(0).let {
                add("Name", it.text("full_name"))
                
                add("Phone", it.text("phone"))
            }
            "handover" -> one("handovers").let {
                add("Office", it.text("office").replace("chief_admin", "chairperson"))
                add("New holder", who(it.getString("new_holder")))
                add("Note", it.text("note"))
            }
            "borrowing" -> one("outside_borrowing").let {
                add("Lender", it.text("lender"))
                add("Amount", money(it.getLong("amount")))
                add("Interest", money(it.optLong("interest")))
                add("Due", it.text("due_date"))
                add("Method", it.text("method").replace('_', ' '))
                add("Recorded by", who(it.getString("recorded_by")))
                add("Reversal reason", it.text("reversal_reason"))
            }
            "exit_settlement" -> one("exit_settlements").let {
                add("Member", who(it.getString("membership_id")))
                for ((label, key) in listOf("Savings" to "savings", "Interest" to "interest", "Shares" to "shares",
                    "Exit fee" to "fee", "Fines" to "fines", "Loans" to "loans", "To be paid" to "net", "Still owed" to "still_owed")
                ) add(label, money(it.getLong(key)))
                add("Prepared by", who(it.getString("prepared_by")))
            }
            "group_closure" -> one("group_closures").let {
                add("Reason", it.text("reason"))
                add("Votes needed", when (it.text("required")) { "all" -> "all members"; "two_thirds" -> "two thirds of members"; else -> "more than half of members" })
                add("Proposed by", who(it.getString("proposed_by")))
            }
            else -> error("unknown")
        }
    }.isSuccess
    return Waiting(kind, id, title, lines, ready)
}

private suspend fun waitingList(s: Session): List<Waiting> = approvalsList(s).objects().map {
    details(s, it.getString("kind"), it.getString("item_id"), it.getString("title"))
}

@Composable
fun ApprovalsPage(session: Session, onBack: () -> Unit) {
    var list by remember { mutableStateOf<List<Waiting>?>(null) }
    var message by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf<Pair<Waiting, Choice>?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler { onBack() }
    LaunchedEffect(attempt) {
        list = null
        val got = withContext(Dispatchers.IO) { runCatching { waitingList(session) } }
        list = got.getOrDefault(emptyList())
        if (got.isFailure) message = "Could not load approvals. Check your internet, then tap Refresh."
    }
    Page {
        Text("Approvals", style = MaterialTheme.typography.headlineMedium)
        if (message.isNotEmpty()) Glass { Text(message) }
        val items = list
        if (items == null) CircularProgressIndicator()
        else {
            if (items.isEmpty() && message.isEmpty()) Text("Nothing is waiting for you.")
            items.forEach { w ->
                Glass {
                    Text(heading(w.kind), style = MaterialTheme.typography.titleMedium)
                    Text(w.title)
                    w.lines.forEach { Text(it) }
                    if (!w.ready) Text("The full details could not be loaded, so it cannot be approved here.")
                    choices(w).forEachIndexed { i, c ->
                        // Never say yes to something that could not be read.
                        val allowed = !busy && (w.ready || i > 0)
                        if (i == 0) Button(onClick = { note = ""; asking = w to c }, enabled = allowed) { Text(c.label) }
                        else OutlinedButton(onClick = { note = ""; asking = w to c }, enabled = allowed) { Text(c.label) }
                    }
                }
            }
        }
        TextButton(onClick = { message = ""; attempt++ }, enabled = !busy) { Text("Refresh") }
        TextButton(onClick = onBack) { Text("Back") }
    }
    asking?.let { (w, c) ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("${c.label}?") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(heading(w.kind) + ": " + w.title)
                    if (c.noteKey != null) OutlinedTextField(note, { note = it }, label = { Text(if (c.reason) "Reason (needed)" else "Note (optional)") })
                }
            },
            confirmButton = {
                TextButton(enabled = !c.reason || note.isNotBlank(), onClick = {
                    asking = null
                    busy = true
                    scope.launch {
                        val body = JSONObject(c.body.toString())
                        if (c.noteKey != null && note.isNotBlank()) body.put(c.noteKey, note.trim())
                        val done = withContext(Dispatchers.IO) { runCatching { call(session, c.rpc, body) } }
                        message = done.fold(
                            { reply ->
                                when (reply.trim().trim('"')) {
                                    "waiting", "requested" -> "Saved. It still needs more approvals."
                                    "voting" -> "Vote saved. Voting is still open."
                                    "passed" -> "Vote saved. The group has voted to close."
                                    "waiting_for_platform_owner" -> "Saved. The platform owner makes the final change."
                                    else -> "Done: ${c.label.lowercase()}."
                                }
                            },
                            { (it as? Refused)?.message ?: "Could not reach the server. Tap Refresh to see if it was saved." },
                        )
                        busy = false
                        attempt++
                    }
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("No") } },
        )
    }
}
