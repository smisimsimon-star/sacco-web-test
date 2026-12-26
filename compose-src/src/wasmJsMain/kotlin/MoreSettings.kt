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


/** The "?" notes for one section, by option name. Blocking call. */
suspend fun helpNotes(s: Session, section: String): Map<String, String> {
    val name = when (section) { "seats" -> "checks"; "officemethod" -> "leadership"; else -> section }
    val all = rows(s, "option_help?select=key,help&section=eq.$name")
    val notes = (0 until all.length()).map { all.getJSONObject(it) }.associate { it.getString("key") to it.getString("help") }
    return when (section) {
        "modes" -> listOf("contributions", "loans", "fines", "reminders", "reports").associateWith { notes["modes"] ?: "" }.filterValues { it.isNotEmpty() }
        else -> notes
    }
}

private suspend fun myMembership(s: Session): String {
    val claims = android.util.Base64.decode(s.token.split(".")[1], android.util.Base64.URL_SAFE)
    val user = JSONObject(String(claims)).getString("sub")
    return rows(s, "memberships?select=id&user_id=eq.$user&tenant_id=eq.${s.tenantId}").getJSONObject(0).getString("id")
}

private fun why(t: Throwable) = if (t is Refused) t.message ?: "Not accepted." else "Could not connect. Try again."

@Composable
private fun Choose(label: String, on: Boolean, onClick: () -> Unit) {
    FilterChip(selected = on, onClick = onClick, label = { Text(label) })
}

private val offices = listOf("chief_admin" to "Chairperson", "treasurer" to "Treasurer", "secretary" to "Secretary", "monitor" to "Monitor")

private val rules = listOf(
    "savings" to "Saving rules", "loans" to "Loan rules", "fines" to "Fine rules", "social_fund" to "Social fund rules",
    "meetings" to "Meeting rules", "messages" to "Message rules", "membership" to "Membership rules", "shareout" to "Share-out rules",
    "cash" to "Cash count rules", "opening" to "Opening balance rules", "payout_approval" to "Payout approval", "leadership" to "Leadership rules",
    "checks" to "Safety checks", "features" to "Features on or off", "modes" to "Mode of operation", "image" to "Group image",
    "custom" to "Your own written rules",
)

private fun strings(a: JSONArray?) = if (a == null) emptySet() else (0 until a.length()).map { a.getString(it) }.toSet()

@Composable
private fun OfficePicker(picked: Set<String>, onChange: (Set<String>) -> Unit) {
    offices.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (key, name) -> Choose(name, key in picked) { onChange(if (key in picked) picked - key else picked + key) } }
        }
    }
}

@Composable
fun ControlsPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var law by remember { mutableStateOf<JSONObject?>(null) }
    var chosen by remember { mutableStateOf<Pair<String, String>?>(null) }
    var approval by remember { mutableStateOf("") }
    var approvers by remember { mutableStateOf(emptySet<String>()) }
    var proposers by remember { mutableStateOf(emptySet<String>()) }
    var count by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val back = { if (chosen == null) onBack() else { chosen = null; message = "" } }
    LaunchedEffect(Unit) {
        law = withContext(Dispatchers.IO) { runCatching { bylaws(session) }.getOrNull() }
        if (law == null) message = "Could not load. Check your internet and go back."
    }
    BackHandler(enabled = !busy) { back() }
    Page {
        Text(chosen?.second ?: "Who proposes and approves", style = MaterialTheme.typography.headlineMedium)
        val l = law
        val c = chosen
        if (l != null && c == null) Glass {
            rules.forEach { rule ->
                TextButton(onClick = {
                    val now = l.optJSONObject("controls")?.optJSONObject(rule.first)
                    approval = now?.optString("approval") ?: ""
                    approvers = strings(now?.optJSONArray("roles"))
                    proposers = strings(now?.optJSONArray("proposers"))
                    count = now?.optString("count") ?: ""
                    message = ""
                    chosen = rule
                }, modifier = Modifier.fillMaxWidth()) { Text(rule.second, Modifier.fillMaxWidth()) }
            }
        }
        if (l != null && c != null) Glass {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Who approves a change", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Help("Who approves", "Who must agree before a change to these rules takes effect. Usual rule follows how your group approves all rule changes.")
            }
            listOf("" to "Usual rule", "none" to "Nobody", "chair" to "Chairperson", "officials" to "Officials", "members" to "Members")
                .chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (k, name) -> Choose(name, approval == k) { approval = k } }
                    }
                }
            if (approval == "officials") {
                Text("Every one of these must approve:")
                OfficePicker(approvers) { approvers = it }
            }
            if (approval == "members") OutlinedTextField(count, { count = it.filter(Char::isDigit).take(5) }, label = { Text("How many members") }, singleLine = true)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Who else may propose a change", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Help("Who proposes", "Officials who may suggest a change, besides those who manage settings.")
            }
            OfficePicker(proposers) { proposers = it }
            val ready = (approval != "officials" || approvers.isNotEmpty()) && (approval != "members" || (count.toIntOrNull() ?: 0) > 0)
            Button(onClick = { ask = true }, enabled = ready && !busy, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
        if (busy || (l == null && message.isEmpty())) CircularProgressIndicator()
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = back, enabled = !busy) { Text("Back") }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("Save this rule?") },
        text = { Text("It applies to the whole group and may wait for approval.") },
        confirmButton = {
            TextButton(onClick = {
                ask = false
                val key = chosen!!.first
                val rule = JSONObject().put("proposers", JSONArray(proposers.sorted()))
                if (approval.isNotEmpty()) rule.put("approval", approval)
                if (approval == "officials") rule.put("roles", JSONArray(approvers.sorted()))
                if (approval == "members") rule.put("count", count.toInt())
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            call(session, "propose_controls", JSONObject().put("p_tenant", session.tenantId).put("p_controls", JSONObject().put(key, rule)))
                            bylaws(session)
                        }
                    }
                    busy = false
                    message = r.fold({ law = it; "Sent. If it needs approval, it shows under Changes waiting." }, { why(it) })
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
    )
}

private val details = listOf(
    "full_name" to "Full name", "phone" to "Phone", "phones" to "Other phones, one per line", "nin" to "NIN",
    "sex" to "Sex", "date_of_birth" to "Date of birth (1990-05-31)", "district" to "District", "sub_county" to "Sub-county",
    "village" to "Village", "address" to "Address", "occupation" to "Occupation",
    "next_of_kin_name" to "Next of kin name", "next_of_kin_phone" to "Next of kin phone",
)

private suspend fun myDetails(s: Session): Pair<Map<String, String>, Boolean> {
    val me = myMembership(s)
    val member = rows(s, "memberships?select=full_name,phone&id=eq.$me").getJSONObject(0)
    val found = rows(s, "member_profiles?select=details,pending_changes&membership_id=eq.$me")
    val profile = if (found.length() > 0) found.getJSONObject(0) else JSONObject()
    val saved = profile.optJSONObject("details") ?: JSONObject()
    val values = details.associate { (key, _) ->
        val source = if (key == "full_name" || key == "phone") member else saved
        val list = source.optJSONArray(key)
        key to when {
            list != null -> strings(list).joinToString("\n")
            source.isNull(key) -> ""
            else -> source.optString(key)
        }
    }
    return (values + contactValues(saved.optJSONArray("contacts"))) to !profile.isNull("pending_changes")
}

/** True until this member has filled in the parts everyone must give. */
suspend fun registrationIncomplete(s: Session): Boolean {
    val v = myDetails(s).first
    return listOf("sex", "date_of_birth", "district", "village", contactKey(0, "phone"), contactKey(1, "phone")).any { v[it].isNullOrBlank() }
}

@Composable
fun DetailsPage(session: Session, first: Boolean = false, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<Map<String, String>?>(null) }
    val typed = remember { mutableStateMapOf<String, String>() }
    var waiting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) {
        val got = withContext(Dispatchers.IO) { runCatching { myDetails(session) }.getOrNull() }
        if (got == null) message = "Could not load. Check your internet and go back."
        else { saved = got.first; waiting = got.second; typed.clear() }
    }
    val changes = typed.filter { (k, v) -> !k.startsWith("c") || k.length < 3 || k[2] != '_' }.filter { (k, v) -> v.isNotBlank() && v.trim() != saved?.get(k) }
    fun merged(key: String) = typed[key] ?: saved?.get(key).orEmpty()
    val contacts = contactList(::merged)
    val contactsChanged = saved != null && contacts.toString() != contactList { saved?.get(it).orEmpty() }.toString()
    BackHandler(enabled = !busy) { onBack() }
    Page {
        Text(if (first) "Complete your registration" else "My details", style = MaterialTheme.typography.headlineMedium)
        if (first) Text("Fill in your own details. Sex, date of birth, district, village and two contact persons are required.")
        val now = saved
        if (now != null) Glass {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("About changing details", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Help("Changing details", "An empty item is saved at once. Changing something already filled in waits for an official to approve it.")
            }
            if (waiting) Text("You have a change waiting for approval.")
            details.forEach { (key, label) ->
                OutlinedTextField(typed[key] ?: now[key].orEmpty(), { typed[key] = it }, label = { Text(label) },
                    singleLine = key != "phones", modifier = Modifier.fillMaxWidth())
            }
            Text("Contact persons", style = MaterialTheme.typography.titleMedium)
            ContactInputs(::merged) { k, v -> typed[k] = v }
            Button(enabled = (changes.isNotEmpty() || contactsChanged) && !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                val body = JSONObject()
                changes.forEach { (k, v) ->
                    if (k == "phones") body.put(k, JSONArray(v.lines().map { it.trim() }.filter { it.isNotEmpty() })) else body.put(k, v.trim())
                }
                if (contactsChanged) body.put("contacts", contacts)
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { JSONObject(call(session, "request_profile_change", JSONObject().put("p_tenant", session.tenantId).put("p_changes", body))) }
                    }
                    busy = false
                    message = r.fold({
                        round++
                        if ((it.optJSONArray("pending")?.length() ?: 0) > 0) "Sent. Some changes wait for approval." else "Saved."
                    }, { why(it) })
                }
            }) { Text("Save") }
        }
        if (busy || (now == null && message.isEmpty())) CircularProgressIndicator()
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack, enabled = !busy) { Text(if (first) "Sign out" else "Back") }
    }
    if (first && round > 0) LaunchedEffect(round) {
        if (withContext(Dispatchers.IO) { runCatching { !registrationIncomplete(session) }.getOrDefault(false) }) onBack()
    }
}

@Composable
fun NotifyPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        on = withContext(Dispatchers.IO) {
            runCatching {
                val all = rows(session, "notification_prefs?select=enabled&membership_id=eq.${myMembership(session)}")
                all.length() == 0 || all.getJSONObject(0).getBoolean("enabled")
            }.getOrNull()
        }
        if (on == null) message = "Could not load. Check your internet and go back."
    }
    BackHandler(enabled = !busy) { onBack() }
    Page {
        Text("Notifications", style = MaterialTheme.typography.headlineMedium)
        val now = on
        if (now != null) Glass {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notify me", Modifier.weight(1f))
                Help("Notify me", "Whether the system records notices for you. Sending them to your phone is not built yet.")
                Spacer(Modifier.width(8.dp))
                Switch(checked = now, enabled = !busy, onCheckedChange = { wanted ->
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching { call(session, "set_notifications_enabled", JSONObject().put("p_tenant", session.tenantId).put("p_enabled", wanted)) }
                        }
                        busy = false
                        message = r.fold({ on = wanted; "Saved." }, { why(it) })
                    }
                })
            }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack, enabled = !busy) { Text("Back") }
    }
}
