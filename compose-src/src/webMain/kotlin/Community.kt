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

private fun JSONObject.s(k: String) = if (isNull(k)) "" else optString(k)
private fun JSONArray.list() = (0 until length()).map { getJSONObject(it) }
private fun cap(v: String) = v.replace('_', ' ').replaceFirstChar(Char::uppercase)

private fun at(v: String): String = runCatching {
    val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val show = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("Africa/Kampala") }
    show.format(utc.parse(v.take(19))!!)
}.getOrDefault(v)

private class Who(val id: String, val role: String, val perms: Set<String>, val members: List<JSONObject>) {
    fun has(p: String) = p in perms
    fun name(id: String) = members.firstOrNull { it.s("id") == id }?.s("full_name") ?: "A member"
    val active get() = members.filter { it.s("status") == "active" }
}

private suspend fun who(s: Session): Who {
    val t = "tenant_id=eq.${s.tenantId}"
    val me = rows(s, "memberships?select=id,role_id&user_id=eq.${userId(s)}&$t").getJSONObject(0)
    val role = rows(s, "roles?select=key,permissions&id=eq.${me.getString("role_id")}").getJSONObject(0)
    val p = role.getJSONArray("permissions")
    return Who(me.getString("id"), role.getString("key"), (0 until p.length()).map { p.getString(it) }.toSet(),
        rows(s, "memberships?select=id,full_name,status,user_id&$t&order=full_name").list())
}

private typealias Act = (String, suspend () -> Unit) -> Unit

/** One page: loads, shows what the server said, and reloads after each action. */
@Composable
private fun <T> Screen(title: String, help: String, onBack: () -> Unit, load: suspend () -> T, body: @Composable (T, Boolean, Act) -> Unit) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<T?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        runCatching { withContext(Dispatchers.IO) { load() } }
            .onSuccess { data = it }
            .onFailure { message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Go back and try again." }
    }
    val act: Act = { done, job ->
        if (!busy) {
            busy = true
            message = ""
            scope.launch {
                message = runCatching { withContext(Dispatchers.IO) { job() }; done }
                    .getOrElse { (it as? Refused)?.message ?: "No answer. Check before trying again." }
                busy = false
                reload++
            }
        }
    }
    BackHandler { onBack() }
    Page {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text("? $help", style = MaterialTheme.typography.bodySmall)
        if (message.isNotEmpty()) Glass(solid = true) { Text(message) }
        val d = data
        if (d != null) body(d, busy, act) else if (message.isEmpty()) CircularProgressIndicator()
        TextButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun Sure(label: String, enabled: Boolean, onYes: () -> Unit) {
    var asked by remember { mutableStateOf(false) }
    OutlinedButton(enabled = enabled, onClick = { if (asked) onYes(); asked = !asked }) { Text(if (asked) "Tap again to confirm" else label) }
}

@Composable
private fun Entry(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth())

@Composable
private fun Choices(options: List<Pair<String, String>>, picked: String, onPick: (String) -> Unit) {
    options.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (key, words) ->
                if (key == picked) Button(onClick = { onPick(key) }) { Text(words) }
                else OutlinedButton(onClick = { onPick(key) }) { Text(words) }
            }
        }
    }
}

val communityScreens = setOf("attendance", "polls", "projects", "phonecodes", "leaving", "inbox", "notifications", "shares")

@Composable
fun CommunityPage(s: Session, screen: String, onBack: () -> Unit) {
    when (screen) {
        "attendance" -> Meetings(s, onBack)
        "polls" -> Polls(s, onBack)
        "shares" -> Shares(s, onBack)
        "projects" -> Projects(s, onBack)
        "phonecodes" -> PhoneCodes(s, onBack)
        "leaving" -> Leaving(s, onBack)
        "inbox" -> Inbox(s, onBack)
        else -> Notices(s, onBack)
    }
}

private class MeetingData(val who: Who, val meetings: List<JSONObject>, val marks: List<JSONObject>, val recorder: Boolean)

@Composable
private fun Meetings(s: Session, onBack: () -> Unit) {
    var open by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    Screen("Meetings and attendance", "Say if you are coming. The recorder marks who was there, then closes the meeting.", onBack, {
        val w = who(s)
        val t = "tenant_id=eq.${s.tenantId}"
        val law = bylaws(s).optJSONObject("meetings")?.optJSONArray("recorder_roles")
        val rule = runCatching { rows(s, "meeting_rules?select=recorder_roles&$t").getJSONObject(0).getJSONArray("recorder_roles") }.getOrNull() ?: law
        val roles = if (rule == null) listOf("chief_admin", "secretary") else (0 until rule.length()).map { rule.getString(it) }
        MeetingData(w, rows(s, "meetings?select=id,title,starts_at,status,eligible,attended,quorum_met&$t&order=starts_at.desc&limit=20").list(),
            rows(s, "attendance?select=meeting_id,membership_id,rsvp,status&$t&limit=1000").list(), w.role in roles)
    }) { d, busy, act ->
        if (d.meetings.isEmpty()) Text("No meetings called yet.")
        d.meetings.forEach { m ->
            val id = m.s("id")
            val mine = d.marks.firstOrNull { it.s("meeting_id") == id && it.s("membership_id") == d.who.id }
            Glass {
                Text(m.s("title"), style = MaterialTheme.typography.titleMedium)
                Text(at(m.s("starts_at")))
                if (m.s("status") == "scheduled") {
                    val rsvp = mine?.s("rsvp").orEmpty()
                    if (rsvp.isNotEmpty()) Text("Your reply: " + if (rsvp == "attending") "Coming" else "Not coming")
                    Entry("Reason if not coming (optional)", if (open == id) "" else reason) { reason = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy, onClick = { act("Reply sent.") { call(s, "respond_meeting", JSONObject().put("p_meeting", id).put("p_attending", true)) } }) { Text("Coming") }
                        OutlinedButton(enabled = !busy, onClick = { act("Reply sent.") { call(s, "respond_meeting", JSONObject().put("p_meeting", id).put("p_attending", false).put("p_reason", reason)); Unit } }) { Text("Not coming") }
                    }
                    if (d.recorder) {
                        TextButton(onClick = { open = if (open == id) "" else id }) { Text(if (open == id) "Hide attendance" else "Mark attendance") }
                        if (open == id) {
                            d.who.active.forEach { p ->
                                val mark = d.marks.firstOrNull { it.s("meeting_id") == id && it.s("membership_id") == p.s("id") }?.s("status").orEmpty()
                                Text(p.s("full_name"))
                                Choices(listOf("present" to "Present", "late" to "Late", "absent" to "Absent", "excused" to "Excused"), mark) { v ->
                                    act("Saved.") { call(s, "record_attendance", JSONObject().put("p_meeting", id).put("p_membership", p.s("id")).put("p_status", v)) }
                                }
                            }
                            Sure("Close meeting", !busy) { act("Meeting closed.") { call(s, "close_meeting", JSONObject().put("p_meeting", id)) } }
                        }
                    }
                } else {
                    Text(cap(m.s("status")) + ". " + m.optInt("attended") + " of " + m.optInt("eligible") + " attended.")
                    if (!m.isNull("quorum_met")) Text(if (m.optBoolean("quorum_met")) "Quorum met" else "Quorum not met")
                    val status = mine?.s("status").orEmpty()
                    if (status.isNotEmpty()) Text("You: " + cap(status))
                }
            }
        }
    }
}

private class PollData(val who: Who, val polls: List<JSONObject>, val options: List<JSONObject>, val voted: Set<String>, val results: Map<String, List<JSONObject>>)

@Composable
private fun Polls(s: Session, onBack: () -> Unit) {
    var question by remember { mutableStateOf("") }
    var choices by remember { mutableStateOf(listOf("", "")) }
    var days by remember { mutableStateOf("3") }
    var making by remember { mutableStateOf(false) }
    Screen("Polls and voting", "Each member votes once. Results show when voting closes.", onBack, {
        val w = who(s)
        val t = "tenant_id=eq.${s.tenantId}"
        val polls = rows(s, "polls?select=id,title,description,status,privacy,closes_at&$t&order=created_at.desc&limit=20").list()
        val results = polls.mapNotNull { p ->
            runCatching { p.s("id") to JSONArray(call(s, "poll_results", JSONObject().put("p_poll", p.s("id")))).list() }.getOrNull()
        }.toMap()
        PollData(w, polls, rows(s, "poll_options?select=id,poll_id,label,position&$t&order=position&limit=500").list(),
            rows(s, "poll_participation?select=poll_id&membership_id=eq.${w.id}&limit=500").list().map { it.s("poll_id") }.toSet(), results)
    }) { d, busy, act ->
        if (d.who.has("polls.create")) {
            Button(onClick = { making = !making }) { Text(if (making) "Cancel new poll" else "New poll") }
            if (making) Glass {
                Entry("Question", question) { question = it }
                choices.forEachIndexed { i, v -> Entry("Choice ${i + 1}", v) { n -> choices = choices.toMutableList().also { it[i] = n } } }
                if (choices.size < 10) TextButton(onClick = { choices = choices + "" }) { Text("Add a choice") }
                Text("Voting closes after")
                Choices(listOf("1" to "1 day", "3" to "3 days", "7" to "7 days", "" to "I close it"), days) { days = it }
                Button(enabled = !busy && question.trim().length >= 3 && choices.count { it.isNotBlank() } >= 2, onClick = {
                    act("Poll opened.") {
                        val body = JSONObject().put("p_tenant", s.tenantId).put("p_title", question.trim()).put("p_description", "").put("p_kind", "general")
                            .put("p_options", JSONArray(choices.map { it.trim() }.filter { it.isNotEmpty() }))
                        if (days.isNotEmpty()) {
                            val end = Date(Calendar.getInstance().time.time + days.toLong() * 86400000L)
                            body.put("p_closes_at", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(end) + "T23:59:00+03:00")
                        }
                        call(s, "create_poll", body)
                        question = ""; choices = listOf("", ""); making = false
                    }
                }) { Text("Open poll") }
            }
        }
        if (d.polls.isEmpty()) Text("No polls yet.")
        d.polls.forEach { p ->
            val id = p.s("id")
            Glass {
                Text(p.s("title"), style = MaterialTheme.typography.titleMedium)
                if (p.s("description").isNotEmpty()) Text(p.s("description"))
                Text((if (p.s("privacy") == "open") "Open vote" else "Secret vote") + if (p.s("status") == "closed") ", closed" else
                    if (p.isNull("closes_at")) "" else ", closes " + at(p.s("closes_at")))
                if (p.s("status") == "open" && id !in d.voted) d.options.filter { it.s("poll_id") == id }.forEach { o ->
                    Sure(o.s("label"), !busy) { act("Vote counted.") { call(s, "cast_vote", JSONObject().put("p_poll", id).put("p_option", o.s("id"))) } }
                } else if (id in d.voted) Text("You have voted.")
                d.results[id]?.forEach { r -> Text(r.s("label") + ": " + r.optInt("votes")) }
                if (p.s("status") == "open" && d.who.has("polls.create"))
                    Sure("Close voting", !busy) { act("Voting closed.") { call(s, "close_poll", JSONObject().put("p_poll", id)) } }
            }
        }
    }
}

private class ProjectData(val who: Who, val projects: List<JSONObject>, val entries: List<JSONObject>)

@Composable
private fun Projects(s: Session, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("income") }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    Screen("Projects", "What the group is working on, with money in and money out.", onBack, {
        val t = "tenant_id=eq.${s.tenantId}"
        ProjectData(who(s), rows(s, "projects?select=id,name,description,status,target_amount&$t&order=created_at.desc").list(),
            rows(s, "project_entries?select=project_id,kind,amount,description,occurred_at&$t&order=occurred_at.desc&limit=500").list())
    }) { d, busy, act ->
        if (d.who.has("settings.manage")) {
            Button(onClick = { making = !making }) { Text(if (making) "Cancel new project" else "New project") }
            if (making) Glass {
                Entry("Project name", name) { name = it }
                Entry("About (optional)", about) { about = it }
                Entry("Target in UGX (optional)", target) { target = it.filter(Char::isDigit) }
                Button(enabled = !busy && name.trim().length >= 3, onClick = {
                    act("Project started.") {
                        val body = JSONObject().put("p_tenant", s.tenantId).put("p_name", name.trim()).put("p_description", about.trim())
                        target.toLongOrNull()?.let { if (it > 0) body.put("p_target", it) }
                        call(s, "create_project", body)
                        name = ""; about = ""; target = ""; making = false
                    }
                }) { Text("Start project") }
            }
        }
        if (d.projects.isEmpty()) Text("No projects yet.")
        d.projects.forEach { p ->
            val id = p.s("id")
            val mine = d.entries.filter { it.s("project_id") == id }
            val inn = mine.filter { it.s("kind") == "income" }.sumOf { it.optLong("amount") }
            val out = mine.filter { it.s("kind") == "expense" }.sumOf { it.optLong("amount") }
            Glass {
                Column(Modifier.fillMaxWidth().clickable { open = if (open == id) "" else id; amount = ""; note = "" }) {
                    Text(p.s("name"), style = MaterialTheme.typography.titleMedium)
                    Text(cap(p.s("status")))
                    Text("In ${privateMoney(inn)}, out ${privateMoney(out)}, left ${privateMoney(inn - out)}")
                    if (!p.isNull("target_amount")) Text("Target ${privateMoney(p.optLong("target_amount"))}")
                }
                if (open == id) {
                    if (p.s("description").isNotEmpty()) Text(p.s("description"))
                    mine.forEach { e -> Text(at(e.s("occurred_at")) + ": " + cap(e.s("kind")) + (if (e.isNull("amount")) "" else " " + privateMoney(e.optLong("amount"))) + ", " + e.s("description")) }
                    if (p.s("status") == "active" && d.who.has("ledger.record")) {
                        Choices(listOf("income" to "Money in", "expense" to "Money out", "note" to "Note"), kind) { kind = it }
                        if (kind != "note") Entry("Amount (UGX)", amount) { amount = it.filter(Char::isDigit) }
                        Entry("What it was for", note) { note = it }
                        Button(enabled = !busy && note.trim().length >= 2 && (kind == "note" || (amount.toLongOrNull() ?: 0L) > 0), onClick = {
                            act("Saved.") {
                                val body = JSONObject().put("p_project", id).put("p_kind", kind).put("p_description", note.trim())
                                    .put("p_amount", if (kind == "note") JSONObject.NULL else amount.toLong())
                                call(s, "add_project_entry", body)
                                amount = ""; note = ""
                            }
                        }) { Text("Save") }
                    }
                    if (p.s("status") == "active" && d.who.has("settings.manage")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Sure("Completed", !busy) { act("Project completed.") { call(s, "set_project_status", JSONObject().put("p_project", id).put("p_status", "completed")) } }
                        Sure("Cancel project", !busy) { act("Project cancelled.") { call(s, "set_project_status", JSONObject().put("p_project", id).put("p_status", "cancelled")) } }
                    }
                }
            }
        }
    }
}

private class PhoneData(val who: Who, val phones: List<JSONObject>)

@Composable
private fun PhoneCodes(s: Session, onBack: () -> Unit) {
    var open by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    Screen("Phone codes", "For a new phone or a forgotten PIN. A second official must approve the code under Approvals. While testing, members can sign in on any phone.", onBack, {
        PhoneData(who(s), rows(s, "devices?select=id,membership_id,label,status,last_seen_at&tenant_id=eq.${s.tenantId}&status=eq.active").list())
    }) { d, busy, act ->
        d.who.active.filter { it.s("id") != d.who.id && !it.isNull("user_id") }.forEach { p ->
            val id = p.s("id")
            Glass {
                Column(Modifier.fillMaxWidth().clickable { open = if (open == id) "" else id; code = "" }) { Text(p.s("full_name"), style = MaterialTheme.typography.titleMedium) }
                if (open == id) {
                    d.phones.filter { it.s("membership_id") == id }.forEach { ph ->
                        Text(ph.s("label").ifEmpty { "Phone" } + if (ph.isNull("last_seen_at")) "" else ", last used " + at(ph.s("last_seen_at")))
                        Sure("Remove this phone", !busy) { act("Phone removed.") { call(s, "revoke_device", JSONObject().put("p_device", ph.s("id"))) } }
                    }
                    listOf("device" to "Code for new phone", "recovery" to "Forgot PIN code").forEach { (purpose, words) ->
                        Sure(words, !busy) {
                            act("Code made. It works after a second official approves it.") {
                                code = call(s, "issue_member_code", JSONObject().put("p_membership", id).put("p_purpose", purpose)).trim('"')
                            }
                        }
                    }
                    if (code.isNotEmpty()) { Text(code, style = MaterialTheme.typography.headlineSmall); Copy("Copy code", code) }
                }
            }
        }
    }
}

private class LeaveData(val who: Who, val exits: List<JSONObject>)

@Composable
private fun Leaving(s: Session, onBack: () -> Unit) {
    var picked by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var mine by remember { mutableStateOf("") }
    Screen("Leaving members", "Records are kept when someone leaves. Money still owed must be settled first.", onBack, {
        val w = who(s)
        val exits = runCatching { rows(s, "member_exits?select=membership_id,kind,reason,created_at,reinstated_at&tenant_id=eq.${s.tenantId}&order=created_at.desc&limit=50").list() }.getOrDefault(emptyList())
        LeaveData(w, exits)
    }) { d, busy, act ->
        if (d.who.has("members.manage")) {
            Text("Remove a member", style = MaterialTheme.typography.titleMedium)
            d.who.active.filter { it.s("id") != d.who.id }.forEach { p ->
                val id = p.s("id")
                Glass {
                    Column(Modifier.fillMaxWidth().clickable { picked = if (picked == id) "" else id; reason = "" }) { Text(p.s("full_name")) }
                    if (picked == id) {
                        Entry("Reason", reason) { reason = it }
                        listOf("removed" to "Remove", "deceased" to "Has passed away").forEach { (kind, words) ->
                            Sure(words, !busy && reason.isNotBlank()) {
                                act("Recorded.") { call(s, "remove_member", JSONObject().put("p_membership", id).put("p_kind", kind).put("p_reason", reason.trim())); picked = "" }
                            }
                        }
                    }
                }
            }
            Text("Past exits", style = MaterialTheme.typography.titleMedium)
            if (d.exits.isEmpty()) Text("None.")
            d.exits.forEach { e ->
                Glass {
                    Text(d.who.name(e.s("membership_id")) + ": " + cap(e.s("kind")))
                    Text(at(e.s("created_at")) + if (e.s("reason").isEmpty()) "" else ", " + e.s("reason"))
                    if (!e.isNull("reinstated_at")) Text("Brought back " + at(e.s("reinstated_at")))
                    else Sure("Bring back", !busy) { act("Brought back.") { call(s, "reinstate_member", JSONObject().put("p_membership", e.s("membership_id")).put("p_reason", "Brought back")) } }
                }
            }
        }
        Glass {
            Text("Leave this group", style = MaterialTheme.typography.titleMedium)
            Entry("Your reason", mine) { mine = it }
            Sure("Leave the group", !busy && mine.isNotBlank()) {
                act("You have left the group.") { call(s, "leave_group", JSONObject().put("p_tenant", s.tenantId).put("p_reason", mine.trim())); mine = "" }
            }
        }
    }
}

private class InboxData(val who: Who, val messages: List<JSONObject>)

@Composable
private fun Inbox(s: Session, onBack: () -> Unit) {
    Screen("Inbox", "Messages from your group. Messages waiting for approval are marked.", onBack, {
        InboxData(who(s), rows(s, "group_messages?select=author_id,audience,title,body,status,reason,created_at&tenant_id=eq.${s.tenantId}&order=created_at.desc&limit=50").list())
    }) { d, _, _ ->
        if (d.messages.isEmpty()) Text("No messages yet.")
        d.messages.forEach { m ->
            Glass {
                Text(m.s("title"), style = MaterialTheme.typography.titleMedium)
                Text(m.s("body"))
                Text(d.who.name(m.s("author_id")) + ", " + at(m.s("created_at")) + ", to " + m.s("audience"))
                if (m.s("status") != "sent") Text(if (m.s("status") == "pending") "Waiting for approval" else "Not sent: " + m.s("reason"))
            }
        }
    }
}

@Composable
private fun Notices(s: Session, onBack: () -> Unit) {
    Screen("Notifications", "Things that happened that concern you.", onBack, {
        val w = who(s)
        rows(s, "notifications?select=title,body,created_at,read_at&recipient_membership_id=eq.${w.id}&order=created_at.desc&limit=50").list()
    }) { list, busy, act ->
        if (list.any { it.isNull("read_at") }) Button(enabled = !busy, onClick = { act("Marked as read.") { call(s, "mark_notifications_read", JSONObject()) } }) { Text("Mark all as read") }
        if (list.isEmpty()) Text("Nothing yet.")
        list.forEach { n ->
            Glass(solid = n.isNull("read_at")) {
                Text((if (n.isNull("read_at")) "\u25CF " else "") + n.s("title"), style = MaterialTheme.typography.titleMedium)
                if (n.s("body").isNotEmpty()) Text(n.s("body"))
                Text(at(n.s("created_at")))
            }
        }
    }
}

private class HoldingData(val who: Who, val sum: JSONObject)

@Composable
private fun Shares(s: Session, onBack: () -> Unit) {
    var picked by remember { mutableStateOf("") }
    var units by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("cash") }
    var txn by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var low by remember { mutableStateOf("") }
    var high by remember { mutableStateOf("") }
    var setting by remember { mutableStateOf(false) }
    // Kept until the details change, so retrying cannot save twice.
    var request by remember { mutableStateOf(UUID.randomUUID().toString()) }
    fun changed() { request = UUID.randomUUID().toString() }
    Screen("Shares", "Members buy shares at the group's price. The Treasurer records each purchase, never their own.", onBack, {
        HoldingData(who(s), JSONObject(call(s, "share_summary", JSONObject().put("p_tenant", s.tenantId))))
    }) { d, busy, act ->
        val o = d.sum.optJSONObject("options") ?: JSONObject()
        val on = o.optBoolean("on")
        val cost = o.optLong("price")
        val all = d.sum.optJSONArray("members")?.list() ?: emptyList()
        Glass {
            Text(if (on) "Shares are on" else "Shares are off", style = MaterialTheme.typography.titleMedium)
            if (cost > 0) Text("One share: ${money(cost)}. From ${o.optLong("min")} to ${o.optLong("max")} shares per meeting day.")
        }
        if (d.who.has("settings.manage")) {
            Button(onClick = { setting = !setting }) { Text(if (setting) "Cancel" else "Share settings") }
            if (setting) Glass {
                Entry("Price of one share (UGX)", price) { price = it.filter(Char::isDigit).take(9) }
                Entry("Fewest shares at once", low) { low = it.filter(Char::isDigit).take(4) }
                Entry("Most shares per meeting day", high) { high = it.filter(Char::isDigit).take(4) }
                val p = price.toLongOrNull() ?: 0L
                val a = low.toLongOrNull() ?: 0L
                val b = high.toLongOrNull() ?: 0L
                Button(enabled = !busy && p > 0 && a > 0 && b >= a, onClick = {
                    act("Sent. If your group needs approval, it starts after approval.") {
                        call(s, "propose_options", JSONObject().put("p_tenant", s.tenantId).put("p_section", "shares")
                            .put("p_options", JSONObject().put("on", true).put("price", p).put("min", a).put("max", b)))
                        setting = false
                    }
                }) { Text("Save and switch on") }
                if (on) Sure("Switch shares off", !busy) {
                    act("Sent.") {
                        call(s, "propose_options", JSONObject().put("p_tenant", s.tenantId).put("p_section", "shares")
                            .put("p_options", JSONObject().put("on", false)))
                        setting = false
                    }
                }
            }
        }
        if (on && d.sum.optBoolean("can_record")) Glass {
            Text("Record a purchase", style = MaterialTheme.typography.titleMedium)
            Choices(all.filter { !it.optBoolean("mine") }.map { it.s("id") to "${it.s("name")} (${it.s("account")})" }, picked) { picked = it; changed() }
            Entry("Number of shares", units) { units = it.filter(Char::isDigit).take(4); changed() }
            Choices(listOf("cash" to "Cash", "mtn_momo" to "MTN mobile money", "airtel_money" to "Airtel money", "bank" to "Bank"), method) { method = it; changed() }
            val mobile = method == "mtn_momo" || method == "airtel_money"
            if (mobile) Entry("Transaction ID", txn) { txn = it.take(40); changed() }
            val n = units.toLongOrNull() ?: 0L
            if (n > 0) Text("Amount: ${money(n * cost)}")
            Sure("Save purchase", !busy && picked.isNotEmpty() && n > 0 && (!mobile || txn.trim().length >= 4)) {
                act("Purchase saved.") {
                    call(s, "record_shares", JSONObject().put("p_tenant", s.tenantId).put("p_member", picked).put("p_units", n)
                        .put("p_method", method).put("p_txn", if (mobile) txn.trim() else "").put("p_request", request))
                    units = ""; txn = ""; changed()
                }
            }
        }
        all.forEach { m ->
            Glass { Text("${m.s("name")}: ${m.optLong("units")} shares, ${money(m.optLong("value"))}") }
        }
    }
}
