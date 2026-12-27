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




private class F(val key: String, val label: String, val type: Char, val def: Any? = null, val options: List<Pair<String, String>> = emptyList())
private class Sec(val id: String, val title: String, val note: String, val fields: List<F>)

private val officials = listOf("chief_admin" to "Chairperson", "treasurer" to "Treasurer", "secretary" to "Secretary", "monitor" to "Monitor")
private fun roles(vararg r: String) = JSONArray(r.toList())
private fun all() = roles("chief_admin", "treasurer", "secretary", "monitor")
private fun yes(key: String, label: String, def: Boolean) = F(key, label, 'b', def)
private fun num(key: String, label: String, def: Any? = null) = F(key, label, 'n', def)
private fun who(key: String, label: String, def: JSONArray? = null) = F(key, label, 'm', def, officials)
private fun one(key: String, label: String, def: String?, vararg o: Pair<String, String>) = F(key, label, 'c', def, o.toList())

private val permissions = listOf(
    "members.read_all" to "See members", "members.register" to "Register members", "members.manage" to "Manage members",
    "ledger.read_all" to "See all money records", "ledger.record" to "Record money", "ledger.reverse" to "Reverse entries",
    "loans.approve" to "Approve loans", "recovery.approve" to "Approve recovery", "polls.create" to "Create polls",
    "suggestions.review" to "Review suggestions", "audit.read" to "See audit", "reports.read" to "See reports",
)

private val sections = listOf(
    Sec("features", "Features on or off", "Switching a feature off stops new activity. Records are kept.", listOf(
        "savings" to "Savings", "loans" to "Loans", "social_fund" to "Social fund", "fines" to "Fines", "meetings" to "Meetings",
        "elections" to "Elections", "polls" to "Polls", "suggestions" to "Suggestions", "projects" to "Projects",
        "messages" to "Messages", "shareout" to "Share-out", "cash_counts" to "Cash counts",
    ).map { yes(it.first, it.second, true) }),
    Sec("loans", "Loans", "Who can borrow, the cost of a loan and who approves it. Each loan keeps the terms it started with.", listOf(
        yes("enabled", "Loans allowed", false),
        one("interest", "Interest", "none", "none" to "None", "once" to "Once", "monthly" to "Monthly", "reducing" to "Reducing"),
        num("interest_percent", "Interest percent", 0),
        one("repay_first", "Repay first", "principal", "principal" to "Principal", "interest" to "Interest"),
        num("savings_multiple", "Borrow up to this many times savings (empty: no limit)", 3),
        num("max_term_months", "Longest term in months", 12),
        num("max_open_loans", "Open loans per member", 1),
        num("guarantors", "Guarantors needed", 2),
        one("guarantor_hold", "Guarantor savings held", "equal", "equal" to "Equal share", "full" to "Full", "none" to "None"),
        num("approvals", "Approvals needed", 2),
        who("approver_roles", "Who approves", all()),
        yes("officials_decide_own", "Officials may decide their own loans", false),
        one("interest_to", "Interest goes to", "members", "members" to "Members", "group" to "Group", "social_fund" to "Social fund"),
        one("interest_share_by", "Interest shared by", "savings", "savings" to "Savings", "equal" to "Equally", "shares" to "Shares (not built)"),
        one("interest_share_when", "Interest shared", "share_out", "share_out" to "At share-out", "yearly" to "Yearly"),
    )),
    Sec("fines", "Fines", "Fines are only possible when your bylaws allow them.", listOf(
        yes("on", "Fines allowed", false),
        F("types", "Fine types, one per line, like Late=1000", 'f'),
    )),
    Sec("meetings", "Meetings", "Attendance rules. Fine names must match a fine type.", listOf(
        num("quorum_percent", "Quorum percent"), yes("auto_fine", "Fine late or absent automatically", false),
        F("late_fine", "Fine name for late", 't'), F("absent_fine", "Fine name for absent", 't'),
        who("recorder_roles", "Who records attendance"), who("waiver_roles", "Who can waive fines"),
    )),
    Sec("social_fund", "Social fund", "The shared help fund.", listOf(
        yes("on", "Social fund on", false), num("amount", "Contribution (UGX)"),
        one("frequency", "How often", "monthly", "once" to "Once", "weekly" to "Weekly", "monthly" to "Monthly", "yearly" to "Yearly", "any" to "Any time"),
        F("uses", "Allowed uses, one per line", 'l'), num("max_payout", "Largest payout (UGX)"), num("approvals", "Approvals needed", 2),
        who("approver_roles", "Who approves", all()), yes("officials_decide_own", "Officials may decide their own claims", false),
    )),
    Sec("messages", "Messages", "Who sends and who approves messages.", listOf(
        yes("enabled", "Messages on", true), yes("member_requests", "Members may request messages", true),
        who("approver_roles", "Who approves", roles("chief_admin", "secretary")),
        who("sender_roles", "Who sends", roles("chief_admin", "secretary", "treasurer")),
    )),
    Sec("membership", "Membership", "What a new member must fill in, and the group size.", listOf(
        num("max_members", "Most members (empty: no limit)"),
        F("required_fields", "Required details", 'm', JSONArray(), listOf("nin" to "NIN", "next_of_kin_name" to "Next of kin name",
            "next_of_kin_phone" to "Next of kin phone", "phones" to "Phones", "address" to "Address",
            "date_of_birth" to "Date of birth", "occupation" to "Occupation")),
    )),
    Sec("leadership", "Elections and handover", "How officials are chosen and replaced.", listOf(
        one("method", "How officials are chosen", null, "election_app" to "Vote in app", "election_meeting" to "Vote at meeting", "appointment" to "Appointment"),
        one("voting", "Voting", "secret", "secret" to "Secret", "open" to "Open"),
        one("win", "To win", "most", "most" to "Most votes", "majority" to "Majority"),
        num("min_turnout_percent", "Lowest turnout percent", 0), num("term_months", "Term in months (empty: none)"),
        one("chair_change", "Chairperson change applied by", "platform_owner", "platform_owner" to "Platform owner", "automatic" to "Automatic"),
        yes("confirm_required", "A second official confirms", true),
        who("proposer_roles", "Who proposes a handover", roles("chief_admin", "secretary")),
        who("confirmer_roles", "Who confirms", all()),
    )),
    Sec("offices", "What each office can do", "Only the offices you change are sent.",
        listOf("treasurer" to "Treasurer", "secretary" to "Secretary", "monitor" to "Monitor", "chief_whip" to "Chief whip").map { F(it.first, it.second, 'm', null, permissions) } +
            F("assistant", "Assistant (view only)", 'm', null, permissions.filter { it.first in setOf("members.read_all", "ledger.read_all", "reports.read") })),
    Sec("shareout", "Share-out", "How money is divided at the end of a cycle. Deductions and instalments are not built yet.", listOf(
        yes("enabled", "Share-out on", false), num("cycle_months", "Cycle in months"),
        one("savings_returned", "Savings returned", null, "all" to "All", "part" to "Part"), num("part_percent", "Part percent"),
        yes("interest_shared", "Share interest", false), one("social_fund", "Social fund", null, "returned" to "Returned", "kept" to "Kept"),
        one("payment", "Payment", null, "once" to "Once", "instalments" to "Instalments"), num("instalments", "Number of instalments"),
        yes("deductions", "Deductions", false), yes("second_person", "Second person approves", true),
        yes("member_disputes", "Members can dispute", true), yes("disputes_block", "Open disputes block approval", true),
        num("review_days", "Days to review", 0),
        who("preparer_roles", "Who prepares"), who("approver_roles", "Who approves", roles("chief_admin", "secretary", "monitor")),
    )),
    Sec("cash", "Cash counts", "Counting the group's cash and comparing it with the records.", listOf(
        yes("enabled", "Cash counts on", false), who("counter_roles", "Who counts", roles("treasurer")),
        who("confirmer_roles", "Who confirms", roles("chief_admin", "secretary", "monitor")),
        yes("confirmation_required", "Confirmation needed", true), yes("second_person", "Second person confirms", true),
        yes("note_on_difference", "Note needed on a difference", true), yes("one_open_count", "One open count at a time", true),
        yes("members_can_see", "Members can see counts", false), yes("reminder", "Reminder", false),
        num("reminder_days", "Remind after days", 30), yes("difference_followup", "Follow up differences", false),
    )),
    Sec("opening", "Opening balances", "Who enters and approves the balances you start with.", listOf(
        who("preparer_roles", "Who enters"), who("approver_roles", "Who approves", roles("chief_admin", "secretary", "monitor")),
        yes("second_person", "Second person approves", true),
    )),
    Sec("checks", "Safety checks", "Second-person checks and which officials do sensitive tasks.", listOf(
        yes("payout_second_person", "Second person for payouts", true), yes("member_approval_second_person", "Second person for new members", true),
        yes("code_second_person", "Second person for account codes", true), yes("dispute_independent", "Independent dispute answers", true),
        yes("direct_appointment", "Officials can be appointed directly", true), yes("proposer_may_approve", "Proposer may approve own change", true),
        who("member_approver_roles", "Who approves members", all()), who("payout_recorder_roles", "Who records payouts", roles("treasurer")),
        who("claim_for_others_roles", "Who claims for others", all()), who("code_approver_roles", "Who approves account codes", all()),
        who("chair_recovery_roles", "Who recovers the chairperson", roles("treasurer", "secretary", "monitor")),
    )),
    Sec("modes", "Mode of operation", "How much the system helps. Your choice is saved, but automatic actions are not built yet.",
        listOf("contributions" to "Contributions", "loans" to "Loans", "fines" to "Fines", "reminders" to "Reminders", "reports" to "Reports").map {
            one(it.first, it.second, "manual", "manual" to "Manual", "automated" to "Automatic", "hybrid" to "Hybrid", "ai_assisted" to "AI-assisted")
        }),
    Sec("payout_approval", "Payout approval", "Whether money going out, and corrections, must be approved, and by whom.", listOf(
        yes("required", "Approval needed", true), who("approver_roles", "Who approves", roles("chief_admin", "monitor")),
    )),
    Sec("amendment", "How rule changes are approved", "The usual rule for any change that has no rule of its own.", listOf(
        one("type", "Approved by", "chair", "chair" to "Chairperson", "officials" to "Officials", "members" to "Members", "majority" to "Most members", "review" to "After review"),
        who("roles", "If officials: which ones"), num("count", "If members: how many must approve"),
        num("days", "If after review: days members have, 1 to 90"),
    )),
    Sec("seats", "Number of officials", "How many people may hold each office.", listOf(
        num("treasurer", "Treasurers", 1), num("secretary", "Secretaries", 1), num("monitor", "Monitors", 1), num("assistant", "Assistants", 2),
    )),
    Sec("officemethod", "How each office is chosen", "Only the offices you change are sent. Others follow the general election rule.",
        listOf("chief_admin" to "Chairperson", "treasurer" to "Treasurer", "secretary" to "Secretary", "monitor" to "Monitor").map {
            one(it.first, it.second, null, "election_app" to "Vote in app", "election_meeting" to "Vote at meeting", "appointment" to "Appointment")
        }),
    Sec("roleaccept", "Accepting a role", "Whether a person must accept a role before getting it. Switching this off needs approval from most members.", listOf(
        yes("required", "Member must accept a new role", true), yes("handover_incoming_accepts", "Incoming official must accept a handover", true),
        num("offer_days", "Days an offer stays open", 7),
    )),
    Sec("custom", "Your own written rules", "Kept for members to read. The app does not enforce them.", listOf(F("rules", "One rule per line", 'l'))),
    Sec("image", "Who can upload the group image", "The officials allowed to change the group image.", listOf(who("uploader_roles", "Allowed", roles("chief_admin")))),
)

private fun current(law: JSONObject, sec: String, key: String): Any? {
    val block = when (sec) {
        "seats" -> law.optJSONObject("checks")?.optJSONObject("seats")
        "officemethod" -> law.optJSONObject("leadership")?.optJSONObject("offices")
        "roleaccept" -> law.optJSONObject("checks")?.optJSONObject("role_acceptance")
        else -> law.optJSONObject(sec)
    } ?: return null
    val value = block.opt(key)
    return if (value == JSONObject.NULL) null else value
}

/** Turns what was typed or tapped into what the server stores. */
private fun wire(f: F, v: Any?): Any {
    if (v == null) return JSONObject.NULL
    if (v !is String || f.type == 'c' || f.type == 't') return v
    if (f.type == 'n') return v.toLongOrNull() ?: v.toDoubleOrNull() ?: JSONObject.NULL
    val lines = v.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (f.type == 'l') return JSONArray(lines)
    return JSONArray(lines.map {
        JSONObject().put("name", it.substringBefore("=").trim()).put("amount", it.substringAfter("=", "").trim().toLongOrNull() ?: 0L)
    })
}

private fun shown(f: F, v: Any?): String = when {
    v == null -> ""
    v is JSONArray && f.type == 'f' -> (0 until v.length()).joinToString("\n") { v.getJSONObject(it).let { o -> "${o.optString("name")}=${o.optLong("amount")}" } }
    v is JSONArray -> (0 until v.length()).joinToString("\n") { v.getString(it) }
    else -> v.toString()
}

private suspend fun send(s: Session, sec: String, changes: Map<String, Any>) {
    val options = JSONObject()
    changes.forEach { (k, v) -> options.put(k, v) }
    fun merged(old: JSONObject?): JSONObject {
        val all = JSONObject((old ?: JSONObject()).toString())
        changes.forEach { (k, v) -> all.put(k, v) }
        return all
    }
    val body = JSONObject().put("p_tenant", s.tenantId)
    when (sec) {
        "features" -> call(s, "propose_features", body.put("p_features", options))
        "shareout" -> call(s, "propose_shareout_options", body.put("p_options", options))
        "cash" -> call(s, "propose_cash_options", body.put("p_options", options))
        "checks" -> call(s, "propose_checks", body.put("p_options", options))
        "modes" -> call(s, "propose_modes", body.put("p_modes", options))
        "seats" -> {
            val seats = merged(bylaws(s).optJSONObject("checks")?.optJSONObject("seats"))
            call(s, "propose_checks", body.put("p_options", JSONObject().put("seats", seats)))
        }
        "officemethod" -> {
            val offices = merged(bylaws(s).optJSONObject("leadership")?.optJSONObject("offices"))
            call(s, "propose_options", body.put("p_section", "leadership").put("p_options", JSONObject().put("offices", offices)))
        }
        "roleaccept" -> {
            val law = bylaws(s)
            val checks = law.optJSONObject("checks") ?: JSONObject()
            checks.put("role_acceptance", merged(checks.optJSONObject("role_acceptance")))
            call(s, "propose_bylaws", body.put("p_content", law.put("checks", checks)))
        }
        "payout_approval", "amendment" -> {
            val law = bylaws(s)
            law.put(sec, merged(law.optJSONObject(sec)))
            call(s, "propose_bylaws", body.put("p_content", law))
        }
        "image" -> {
            val law = bylaws(s)
            law.put("image", options)
            call(s, "propose_bylaws", body.put("p_content", law))
        }
        else -> call(s, "propose_options", body.put("p_section", sec).put("p_options", options))
    }
}

private fun problem(t: Throwable) = if (t is Refused) t.message ?: "Not accepted." else "Could not connect. Try again."

@Composable
private fun Head(text: String, note: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Help(text, note)
    }
}

@Composable
private fun Link(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(text, Modifier.fillMaxWidth()) }
}

@Composable
fun SettingsScreen(session: Session, start: String, onBack: () -> Unit) {
    var page by remember { mutableStateOf(start) }
    val back = { onBack() }
    val section = sections.firstOrNull { it.id == page }
    when {
        page == "period" -> WorkPeriodSettings(session, back)
        page == "picture" -> PicturePage(session, back)
        page == "pin" -> PinPage(session, back)
        page == "ready" -> ReadyPage(session, back)
        page == "waiting" -> WaitingPage(session, back)
        page == "controls" -> ControlsPage(session, back)
        page == "details" -> DetailsPage(session, onBack = back)
        page == "notify" -> NotifyPage(session, back)
        section != null -> key(section.id) { SectionPage(session, section, back) }
        else -> LaunchedEffect(Unit) { onBack() }
    }
}

@Composable
private fun SectionPage(session: Session, sec: Sec, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var law by remember { mutableStateOf<JSONObject?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(Unit) {
        help = withContext(Dispatchers.IO) { runCatching { helpNotes(session, sec.id) }.getOrDefault(emptyMap()) }
    }
    val changed = remember { mutableStateMapOf<String, Any>() }

    LaunchedEffect(Unit) {
        law = withContext(Dispatchers.IO) { runCatching { bylaws(session) }.getOrNull() }
        if (law == null) message = "Could not load. Check your internet and go back."
    }

    fun save() {
        ask = false
        busy = true
        message = ""
        val asked = sec.fields.filter { it.key in changed }.associate { it.key to wire(it, changed[it.key]) }
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { send(session, sec.id, asked); bylaws(session) } }
            busy = false
            result.onSuccess { now ->
                law = now
                val done = asked.all { (k, v) -> (current(now, sec.id, k) ?: JSONObject.NULL).toString() == v.toString() }
                if (done) changed.clear()
                message = if (done) "Saved." else "Sent. See Changes waiting for approval."
            }.onFailure { message = problem(it) }
        }
    }

    BackHandler(enabled = !busy) { onBack() }
    Page {
        Text(sec.title, style = MaterialTheme.typography.headlineMedium)
        val l = law
        if (l != null) Glass {
            Head("About these settings", sec.note)
            sec.fields.forEach { f ->
                val value = if (f.key in changed) changed[f.key] else current(l, sec.id, f.key) ?: f.def
                Spacer(Modifier.height(8.dp))
                when (f.type) {
                    'b' -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.label, Modifier.weight(1f))
                        help[f.key]?.let { Help(f.label, it) }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = value == true, onCheckedChange = { changed[f.key] = it })
                    }
                    'c', 'm' -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.label, Modifier.weight(1f))
                            help[f.key]?.let { Help(f.label, it) }
                        }
                        val picked = (value as? JSONArray)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
                        f.options.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { (k, name) ->
                                    val on = if (f.type == 'c') value == k else k in picked
                                    FilterChip(selected = on, onClick = {
                                        changed[f.key] = if (f.type == 'c') k else JSONArray((if (on) picked - k else picked + k).sorted())
                                    }, label = { Text(name) })
                                }
                            }
                        }
                    }
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = shown(f, value), onValueChange = { changed[f.key] = it }, label = { Text(f.label) },
                            singleLine = f.type == 'n' || f.type == 't', modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = if (f.type == 'n') KeyboardType.Decimal else KeyboardType.Text),
                        )
                        help[f.key]?.let { Spacer(Modifier.width(8.dp)); Help(f.label, it) }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { ask = true }, enabled = changed.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth()) { Text("Save changes") }
        }
        if (busy || (l == null && message.isEmpty())) CircularProgressIndicator()
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack, enabled = !busy) { Text("Back") }
    }

    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("Save these changes?") },
        text = { Text("They apply to the whole group. Under your group's rules they may wait for approval.") },
        confirmButton = { TextButton(onClick = { save() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ReadyPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf("") }
    BackHandler { onBack() }
    Page {
        Text("Ready setups", style = MaterialTheme.typography.headlineMedium)
        Glass {
            Head("Choose one", "Sets who proposes and approves changes, and the safety checks. Simple: the chairperson approves. Standard and strict need an active treasurer and secretary and ask for more approvals.")
            listOf("simple" to "Simple", "standard" to "Standard", "strict" to "Strict").forEach { (k, name) -> Link(name) { ask = k } }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack) { Text("Back") }
    }
    if (ask.isNotEmpty()) AlertDialog(
        onDismissRequest = { ask = "" },
        title = { Text("Use the $ask setup?") },
        text = { Text("It changes approval rules for the whole group and may be hard to undo if officials are missing.") },
        confirmButton = {
            TextButton(onClick = {
                val profile = ask
                ask = ""
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { call(session, "apply_profile", JSONObject().put("p_tenant", session.tenantId).put("p_profile", profile)) }
                    }
                    message = r.fold({ "Sent. If your rules need approval, it shows under Changes waiting." }, { problem(it) })
                }
            }) { Text("Use it") }
        },
        dismissButton = { TextButton(onClick = { ask = "" }) { Text("Cancel") } },
    )
}

@Composable
private fun WaitingPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf<JSONArray?>(null) }
    var mine by remember { mutableStateOf<JSONArray?>(null) }
    var message by remember { mutableStateOf("") }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) {
        waiting = withContext(Dispatchers.IO) { runCatching { waitingChanges(session) }.getOrNull() }
        mine = withContext(Dispatchers.IO) { runCatching { approvalsList(session) }.getOrNull() }
    }
    fun act(name: String, id: String) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { call(session, name, JSONObject().put("p_id", id)) } }
            message = r.fold({ "Done." }, { problem(it) })
            round++
        }
    }
    BackHandler { onBack() }
    Page {
        Text("Changes waiting", style = MaterialTheme.typography.headlineMedium)
        val list = waiting
        if (list == null) Text("Loading, or could not load.")
        else if (list.length() == 0) Text("No rule change is waiting.")
        else for (i in 0 until list.length()) {
            val id = list.getJSONObject(i).getString("id")
            val a = mine
            val approvable = if (a == null) null else (0 until a.length()).map { a.getJSONObject(it) }
                .firstOrNull { it.optString("kind") == "setting" && it.optString("item_id") == id }
            Glass {
                Text(approvable?.optString("title") ?: "Rule change sent ${list.getJSONObject(i).optString("proposed_at").take(10)}")
                Row {
                    if (approvable != null) TextButton(onClick = { act("approve_bylaws", id) }) { Text("Approve") }
                    TextButton(onClick = { act("withdraw_bylaws", id) }) { Text("Withdraw") }
                }
            }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun PinPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    BackHandler(enabled = !busy) { onBack() }
    Page {
        Text("Account and PIN", style = MaterialTheme.typography.headlineMedium)
        Glass {
            Text("Account ID: ${session.accountId}")
            listOf(Triple("Current PIN", old) { v: String -> old = v }, Triple("New PIN, 6 digits", new) { v: String -> new = v },
                Triple("New PIN again", again) { v: String -> again = v }).forEach { (label, value, set) ->
                OutlinedTextField(
                    value = value, onValueChange = { set(it.filter(Char::isDigit).take(6)) }, label = { Text(label) }, singleLine = true,
                    trailingIcon = { Eye(visible) { visible = !visible } },
                    visualTransformation = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
                )
            }
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching { call(session, "change_my_pin", JSONObject().put("p_old", old).put("p_new", new)).trim().trim('"') }
                        }
                        busy = false
                        message = r.fold({
                            when (it) {
                                "ok" -> { old = ""; new = ""; again = ""; "PIN changed." }
                                "wrong" -> "The current PIN is wrong."
                                "weak" -> "Choose a different PIN that is harder to guess."
                                "locked" -> "Too many wrong tries. Try later."
                                else -> "This account has no PIN to change."
                            }
                        }, { problem(it) })
                    }
                },
                enabled = !busy && old.length >= 4 && new.length == 6 && new == again, modifier = Modifier.fillMaxWidth(),
            ) { Text("Change PIN") }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack, enabled = !busy) { Text("Back") }
    }
}





@Composable
private fun PicturePage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    Page {
        Text("Group image", style = MaterialTheme.typography.headlineMedium)
        Glass {
            Head("Add a picture or logo", "Shown behind the screens of everyone in this group, and no other group.")
            Button(onClick = {
                scope.launch {
                    message = try {
                        val got = choosePicture(session, "group-images/${session.tenantId}/image")
                        if (got != null) { GroupImage.bitmap = got; "Saved. Your group now sees this image." } else ""
                    } catch (e: Refused) { "Not accepted. Only the chairperson, or an official your group allows, can change the image." }
                    catch (e: Throwable) { "Could not connect. Try again." }
                }
            }) { Text("Choose a picture") }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack) { Text("Back") }
    }
}
