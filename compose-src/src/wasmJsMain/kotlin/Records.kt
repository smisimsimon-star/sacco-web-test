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


private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun word(v: String) = v.replace('_', ' ').replaceFirstChar(Char::uppercase)

private fun whenAt(v: String): String = runCatching {
    val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val show = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("Africa/Kampala") }
    show.format(utc.parse(v.take(19))!!)
}.getOrDefault(v)

private class Work(val busy: Boolean, val message: String, val version: Int, val run: (String, suspend () -> Unit) -> Unit)

/** One server action at a time, with what the server said. [version] rises after each, to reload. */
@Composable
private fun work(): Work {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    return Work(busy, message, version) { done, job ->
        busy = true
        message = ""
        scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching { job(); done }.getOrElse { (it as? Refused)?.message ?: "No answer. Check your internet and look again before retrying." }
            }
            busy = false
            version++
        }
    }
}

@Composable
private fun Said(w: Work) {
    if (w.message.isNotEmpty()) Glass(solid = true) { Text(w.message) }
    if (w.busy) CircularProgressIndicator()
}

@Composable
private fun Typed(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth())

/** Owner: whole groups only. */
@Composable
fun OwnerStatus(s: Session, groups: JSONArray?, onChanged: () -> Unit) {
    val w = work()
    var picked by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<String?>(null) }
    var archive by remember { mutableStateOf<List<JSONObject>?>(null) }
    var history by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var number by remember { mutableStateOf("") }
    var authority by remember { mutableStateOf("") }
    var expires by remember { mutableStateOf("") }

    LaunchedEffect(w.version) {
        archive = withContext(Dispatchers.IO) { runCatching { JSONArray(call(s, "owner_group_archive", JSONObject())).objects() }.getOrNull() }
        if (w.version > 0) onChanged()
    }
    LaunchedEffect(picked, w.version) {
        val id = picked ?: return@LaunchedEffect
        history = emptyList()
        withContext(Dispatchers.IO) {
            runCatching { history = JSONObject(call(s, "owner_group_history", JSONObject().put("p_tenant", id))).getJSONArray("history").objects() }
            runCatching {
                val l = JSONObject(call(s, "group_licence", JSONObject().put("p_tenant", id)))
                number = l.text("licence_number"); authority = l.text("authority"); expires = l.text("expires_on")
            }.onFailure { number = ""; authority = ""; expires = "" }
        }
    }

    Said(w)
    Text("Tap a group. These actions affect the whole group, not single members.")
    val list = groups?.objects().orEmpty()
    list.forEach { g ->
        val id = g.text("tenant_id")
        val status = g.text("status")
        ElevatedCard(onClick = { picked = if (picked == id) null else id; reason = "" }, modifier = Modifier.fillMaxWidth()) {
            Text(g.text("name") + "  \u00b7  " + word(status), Modifier.padding(16.dp))
        }
        if (picked == id) Glass(solid = true) {
            Typed("Reason (required)", reason) { reason = it }
            val closed = status == "suspended" || status == "deactivated"
            val actions = if (!closed) listOf("suspend", "deactivate") else if (status == "suspended") listOf("reactivate", "deactivate") else listOf("reactivate")
            actions.forEach { a ->
                Button(enabled = !w.busy && reason.trim().length >= 3, onClick = { confirm = a }, modifier = Modifier.fillMaxWidth()) { Text(word(a)) }
            }
            confirm?.let { a ->
                AlertDialog(
                    onDismissRequest = { confirm = null },
                    title = { Text("${word(a)} ${g.text("name")}?") },
                    text = { Text(if (a == "reactivate") "Its members get access again." else "Its members lose access until you reactivate it. Records are kept.") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirm = null
                            val why = reason.trim()
                            w.run("Done: $a.") {
                                call(s, "owner_set_group_status", JSONObject().put("p_tenant", id).put("p_action", a).put("p_reason", why))
                                reason = ""
                            }
                        }) { Text("Yes") }
                    },
                    dismissButton = { TextButton(onClick = { confirm = null }) { Text("No") } },
                )
            }
            Text("History", style = MaterialTheme.typography.titleMedium)
            if (history.isEmpty()) Text("No actions recorded.")
            history.forEach { Text("${word(it.text("action"))}, ${whenAt(it.text("at"))}, by ${it.text("by")}: ${it.text("reason")}") }
            Text("Licence", style = MaterialTheme.typography.titleMedium)
            Typed("Licence number", number) { number = it }
            Typed("Issued by", authority) { authority = it }
            Typed("Expires (2027-12-31)", expires) { expires = it }
            OutlinedButton(enabled = !w.busy && number.isNotBlank() && authority.isNotBlank() && expires.length == 10, onClick = {
                w.run("Licence saved.") {
                    call(s, "owner_save_licence", JSONObject().put("p_tenant", id).put("p_number", number).put("p_authority", authority).put("p_expires", expires))
                }
            }) { Text("Save licence") }
        }
    }
    Text("Archive", style = MaterialTheme.typography.titleLarge)
    val a = archive
    if (a == null) Text("Loading, or could not load.") else if (a.isEmpty()) Text("No group has been suspended or deactivated.")
    else a.forEach { g ->
        Glass {
            Text("${g.text("name")} (${g.text("group_code")})", style = MaterialTheme.typography.titleMedium)
            Text("Now: ${word(g.text("status"))}. District: ${g.text("district")}")
            Text("Last action: ${g.text("last_action")}, ${whenAt(g.text("acted_at"))}")
            Text("Reason: ${g.text("reason")}")
            TextButton(onClick = { picked = g.text("tenant_id") }) { Text("Show full history above") }
        }
    }
}

/** Suspended and removed members of the official's own group. */
@Composable
fun MemberArchivePage(s: Session, onBack: () -> Unit) {
    val w = work()
    var list by remember { mutableStateOf<List<JSONObject>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    var canAct by remember { mutableStateOf(false) }
    BackHandler { onBack() }
    LaunchedEffect(w.version) {
        withContext(Dispatchers.IO) {
            canAct = runCatching { loadAccess(s).has("members.manage") }.getOrDefault(false)
            runCatching { list = JSONArray(call(s, "group_member_archive", JSONObject().put("p_tenant", s.tenantId))).objects() }
                .onFailure { failed = true }
        }
    }
    Page {
        Text("Suspended and removed", style = MaterialTheme.typography.headlineMedium)
        Said(w)
        if (failed) Text("Could not load the archive.") else if (list == null) CircularProgressIndicator()
        else if (list!!.isEmpty()) Text("No records yet.")
        list?.groupBy { it.text("membership_id") }?.forEach { (id, records) ->
            val m = records.first()
            Glass {
                Text(m.text("full_name"), style = MaterialTheme.typography.titleMedium)
                Text("Member ${m.text("member_no")}, ${m.text("account_id")}. Now: ${m.text("status")}")
                records.forEach { Text("${word(it.text("action"))}, ${whenAt(it.text("acted_at"))}, by ${it.text("acted_by")}. ${it.text("reason")}") }
                if (canAct && (m.text("status") == "suspended" || m.text("status") == "exited")) {
                    Typed("Note for reinstating", reason) { reason = it }
                    OutlinedButton(enabled = !w.busy, onClick = {
                        w.run("Member reinstated.") {
                            call(s, "reinstate_member", JSONObject().put("p_membership", id).put("p_reason", reason.trim()))
                            reason = ""
                        }
                    }) { Text("Reinstate") }
                }
            }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun ComplaintCard(s: Session, c: JSONObject, mine: Boolean, canAnswer: Boolean, w: Work) {
    var open by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var events by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    val id = c.text("id")
    val status = c.text("status")
    LaunchedEffect(open, w.version) {
        if (open) events = withContext(Dispatchers.IO) {
            runCatching { rows(s, "complaint_events?select=action,note,actor_name,created_at&complaint_id=eq.$id&order=id").objects() }.getOrDefault(emptyList())
        }
    }
    Glass {
        TextButton(onClick = { open = !open }) { Text("${c.text("title")}  \u00b7  ${word(status)}") }
        if (open) {
            Text(c.text("body"))
            events.forEach { Text("${word(it.text("action"))}, ${whenAt(it.text("created_at"))}, ${it.text("actor_name")}. ${it.text("note")}") }
            if (status != "closed" && (mine || canAnswer)) {
                Typed("Note", note) { note = it }
                val actions = listOfNotNull(
                    if (canAnswer) "answer" else null,
                    if (mine && status != "escalated") "escalate" else null,
                    if (mine) "close" else null,
                )
                actions.forEach { a ->
                    OutlinedButton(enabled = !w.busy && note.trim().length >= 3, onClick = {
                        w.run("Saved.") {
                            call(s, "update_complaint", JSONObject().put("p_id", id).put("p_action", a).put("p_note", note.trim()))
                            note = ""
                        }
                    }) { Text(if (a == "escalate") "Send to platform owner" else word(a)) }
                }
            }
        }
    }
}

@Composable
fun ComplaintsPage(s: Session, onBack: () -> Unit) {
    val w = work()
    var list by remember { mutableStateOf<List<JSONObject>?>(null) }
    var me by remember { mutableStateOf("") }
    var handler by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    BackHandler { onBack() }
    LaunchedEffect(w.version) {
        withContext(Dispatchers.IO) {
            runCatching {
                me = rows(s, "memberships?select=id&user_id=eq.${userId(s)}&tenant_id=eq.${s.tenantId}").getJSONObject(0).getString("id")
                handler = loadAccess(s).has("members.manage")
                list = rows(s, "complaints?select=id,membership_id,title,body,status&tenant_id=eq.${s.tenantId}&order=created_at.desc").objects()
            }
        }
    }
    Page {
        Text("Complaints", style = MaterialTheme.typography.headlineMedium)
        Said(w)
        Glass {
            Text("Officials who manage members can read complaints.")
            Typed("Title", title) { title = it }
            Typed("What happened", body) { body = it }
            Button(enabled = !w.busy && title.trim().length >= 3 && body.trim().length >= 3, onClick = {
                w.run("Complaint sent.") {
                    call(s, "file_complaint", JSONObject().put("p_tenant", s.tenantId).put("p_title", title.trim()).put("p_body", body.trim()))
                    title = ""; body = ""
                }
            }) { Text("Send complaint") }
        }
        if (list == null) Text("Loading, or could not load.")
        list?.forEach { c ->
            val mine = c.text("membership_id") == me
            key(c.text("id")) { ComplaintCard(s, c, mine, handler && !mine && c.text("status") != "escalated", w) }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

/** Complaints that members sent up to the owner. */
@Composable
fun OwnerComplaints(s: Session) {
    val w = work()
    var list by remember { mutableStateOf<List<JSONObject>?>(null) }
    LaunchedEffect(w.version) {
        list = withContext(Dispatchers.IO) {
            runCatching { rows(s, "complaints?select=id,membership_id,title,body,status&status=eq.escalated&order=created_at.desc").objects() }.getOrNull()
        }
    }
    Said(w)
    val l = list
    if (l == null) Text("Loading, or could not load.") else if (l.isEmpty()) Text("No complaints are waiting for you.")
    else l.forEach { c -> key(c.text("id")) { ComplaintCard(s, c, false, true, w) } }
}

@Composable
fun PrivacyPage(s: Session, onBack: () -> Unit) {
    val w = work()
    var notice by remember { mutableStateOf<JSONObject?>(null) }
    var data by remember { mutableStateOf("") }
    BackHandler { onBack() }
    LaunchedEffect(w.version) {
        notice = withContext(Dispatchers.IO) { runCatching { JSONObject(call(s, "privacy_status", JSONObject())) }.getOrNull() }
    }
    Page {
        Text("Privacy", style = MaterialTheme.typography.headlineMedium)
        Said(w)
        val n = notice
        if (n == null) Text("Loading, or could not load.") else Glass {
            Text(n.text("body"))
            if (n.text("accepted_at").isEmpty()) Button(enabled = !w.busy, onClick = {
                w.run("Accepted.") { call(s, "accept_privacy", JSONObject().put("p_version", n.getInt("version"))) }
            }) { Text("I accept") } else Text("You accepted this on ${whenAt(n.text("accepted_at"))}.")
        }
        OutlinedButton(enabled = !w.busy, onClick = {
            w.run("") {
                val d = JSONObject(call(s, "my_data", JSONObject().put("p_tenant", s.tenantId)))
                val out = StringBuilder()
                fun add(o: JSONObject?) = o?.keys()?.forEach { k ->
                    if (k != "id" && !k.endsWith("_id") || k == "account_id") out.append("${word(k)}: ${o.text(k).ifEmpty { "Not filled" }}\n")
                }
                add(d.optJSONObject("membership"))
                add(d.optJSONObject("details"))
                out.append("\nMoney records\n")
                d.getJSONArray("money").objects().forEach {
                    out.append("${whenAt(it.text("at"))}, ${word(it.text("type"))}, ${it.text("direction")}, ${money(it.optLong("amount"))}, receipt ${it.text("receipt")}\n")
                }
                data = out.toString()
            }
        }) { Text("See my data") }
        if (data.isNotEmpty()) Glass {
            androidx.compose.foundation.text.selection.SelectionContainer { Text(data) }
            Copy("Copy all", data)
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

/** A reminder on the home screen until the notice is accepted. */
@Composable
fun PrivacyPrompt(s: Session, onOpen: () -> Unit) {
    var needed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        needed = withContext(Dispatchers.IO) { runCatching { JSONObject(call(s, "privacy_status", JSONObject())).isNull("accepted_at") }.getOrDefault(false) }
    }
    if (needed) Glass {
        Text("Please read the privacy notice.")
        Button(onClick = onOpen) { Text("Read") }
    }
}

/** Office holders of the member's own group, two to a row. */
@Composable
fun LeadersPage(s: Session, onBack: () -> Unit) {
    var list by remember { mutableStateOf<List<JSONObject>?>(null) }
    var failed by remember { mutableStateOf(false) }
    BackHandler { onBack() }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { list = JSONArray(call(s, "group_leaders", JSONObject().put("p_tenant", s.tenantId))).objects() }
                .onFailure { failed = true }
        }
    }
    Page {
        Text("Our leaders", style = MaterialTheme.typography.headlineMedium)
        if (failed) Text("Could not load. Check your internet.") else if (list == null) CircularProgressIndicator()
        else if (list!!.isEmpty()) Text("No office holders yet.")
        list?.chunked(2)?.forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { m ->
                    ElevatedCard(Modifier.weight(1f)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Photo(s, "member-photos/${m.text("membership_id")}/image", 84.dp)
                            Text(m.text("full_name"), style = MaterialTheme.typography.titleMedium)
                            Text(m.text("position"))
                            androidx.compose.foundation.text.selection.SelectionContainer { Text(m.text("phone")) }
                            if (m.text("area").isNotEmpty()) Text(m.text("area"))
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

/** Chooses a picture from the phone and saves it at [path]. */
@Composable
fun PictureButton(s: Session, path: String, label: String, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    OutlinedButton(onClick = {
        scope.launch {
            message = try { if (choosePicture(s, path) != null) { onSaved(); "Picture saved." } else "" }
                catch (e: Refused) { e.message ?: "Not accepted." } catch (e: Throwable) { "Could not connect. Try again." }
        }
    }) { Text(label) }
    if (message.isNotEmpty()) Text(message)
}

/** Takes no space at all when there is no picture. */
@Composable
fun Photo(s: Session, path: String, size: Dp, version: Int = 0) {
    var shown by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path, version) { shown = fetchPicture(s, path) }
    shown?.let { Image(it, "Photo", Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop) }
}


/** The owner's own picture. Nobody else can see it. */
@Composable
fun MyPicture(s: Session) {
    var version by remember { mutableIntStateOf(0) }
    val path = "avatars/${userId(s)}/image"
    Photo(s, path, 120.dp, version)
    PictureButton(s, path, "Choose my picture") { version++ }
}

/** A member's own optional photo, and the area shown for office holders. */
@Composable
fun MyPhoto(s: Session) {
    val w = work()
    var me by remember { mutableStateOf("") }
    var area by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                me = rows(s, "memberships?select=id&user_id=eq.${userId(s)}&tenant_id=eq.${s.tenantId}").getJSONObject(0).getString("id")
                val p = rows(s, "member_profiles?select=details&membership_id=eq.$me")
                if (p.length() > 0) area = p.getJSONObject(0).getJSONObject("details").text("area")
            }
        }
    }
    if (me.isEmpty()) return
    Glass {
        Text("My photo (optional)", style = MaterialTheme.typography.titleMedium)
        Text("Your officials can see it to confirm who you are. If you hold an office, your group can see it.")
        Photo(s, "member-photos/$me/image", 120.dp, version)
        PictureButton(s, "member-photos/$me/image", "Choose my photo") { version++ }
        Typed("Village or area (optional)", area) { area = it }
        OutlinedButton(enabled = !w.busy, onClick = {
            w.run("Saved.") { call(s, "set_my_area", JSONObject().put("p_tenant", s.tenantId).put("p_area", area.trim())) }
        }) { Text("Save area") }
        Said(w)
    }
}
