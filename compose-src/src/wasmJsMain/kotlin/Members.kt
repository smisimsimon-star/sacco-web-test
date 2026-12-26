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


private class Loaded(val me: String, val canRegister: Boolean, val canChooseRole: Boolean, val members: JSONArray, val roles: JSONArray,
    val canResetPin: Boolean, val canAddPhone: Boolean, val canRecoverChair: Boolean)

private suspend fun load(s: Session): Loaded {
    val members = rows(s, "memberships?select=id,user_id,full_name,account_id,role_id,status,pending_role_id&tenant_id=eq.${s.tenantId}&order=member_no")
    val roles = rows(s, "roles?select=id,key,name,permissions&tenant_id=eq.${s.tenantId}")
    val user = userId(s)
    val mine = (0 until members.length()).map { members.getJSONObject(it) }.first { it.optString("user_id") == user }
    val myRole = (0 until roles.length()).map { roles.getJSONObject(it) }.first { it.getString("id") == mine.getString("role_id") }
    val perms = myRole.getJSONArray("permissions").toString()
    val set = bylaws(s).optJSONObject("checks")?.optJSONArray("chair_recovery_roles")
    val chairHelpers = if (set == null) listOf("treasurer", "secretary", "monitor") else (0 until set.length()).map { set.getString(it) }
    return Loaded(mine.getString("id"), perms.contains("members.register"), perms.contains("roles.manage"), members, roles,
        perms.contains("recovery.approve"), perms.contains("members.manage"), myRole.getString("key") in chairHelpers)
}

@Composable
fun MembersPage(session: Session, onBack: () -> Unit) {
    var data by remember { mutableStateOf<Loaded?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var role by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }
    var needed by remember { mutableStateOf(emptySet<String>()) }
    val details = remember { mutableStateMapOf<String, String>() }
    val later = remember { mutableStateMapOf<String, String>() }
    var adding by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    BackHandler { onBack() }

    LaunchedEffect(attempt) {
        data = withContext(Dispatchers.IO) { runCatching { load(session) }.getOrNull() }
        if (data == null) note = "Could not load members. Check your internet."
        needed = withContext(Dispatchers.IO) { runCatching { required(session) }.getOrDefault(emptySet()) }
    }

    fun run(work: suspend () -> String) {
        busy = true
        note = ""
        scope.launch {
            note = withContext(Dispatchers.IO) {
                runCatching(work).getOrElse { (it as? Refused)?.message ?: "No answer. Check the list before trying again." }
            }
            busy = false
            attempt++
        }
    }

    Page {
        Text("Members", style = MaterialTheme.typography.headlineMedium)
        if (note.isNotEmpty()) Glass(solid = true) {
            SelectionContainer { Text(note) }
            if ("Code: " in note) {
                Copy("Copy Account ID", note.substringAfter("Account ID: ").substringBefore("\n"))
                Copy("Copy code", note.substringAfter("Code: ").trim())
                Copy("Copy both", note.substringAfter("two:\n"))
            }
        }
        val d = data
        if (d != null) {
            val roles = (0 until d.roles.length()).map { d.roles.getJSONObject(it) }
            val ordinary = roles.firstOrNull { it.getString("key") == "member" }?.getString("id")
            if (d.canRegister) Glass {
                Text("Register a member", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(name, { name = it }, label = { Text("Full name") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true)
                DetailInputs(details, needed)
                if (d.canChooseRole) roles.forEach { r ->
                    val id = r.getString("id")
                    FilterChip(selected = (role ?: ordinary) == id, onClick = { role = id }, label = { Text(r.getString("name")) })
                }
                val chosen = role ?: ordinary
                Button(enabled = !busy && name.isNotBlank() && phone.isNotBlank() && chosen != null, onClick = {
                    val n = name.trim()
                    val p = phone.trim()
                    run {
                        val newId = UUID.randomUUID().toString()
                        registerMember(session, newId, d.me, n, p, chosen!!)
                        name = ""
                        phone = ""
                        val saved = runCatching { saveDetails(session, newId, p, details.toMap(), needed) }
                        if (saved.isSuccess) {
                            details.clear()
                            "$n registered. Tap Get code below."
                        } else {
                            "$n is registered, but the details were not saved: ${saved.exceptionOrNull()?.message}. Tap Add details under the name."
                        }
                    }
                }) { Text("Register") }
            }
            for (i in 0 until d.members.length()) {
                val m = d.members.getJSONObject(i)
                if (m.getString("status") == "exited") continue
                val title = roles.firstOrNull { it.getString("id") == m.getString("role_id") }?.getString("name") ?: ""
                val same = (0 until d.members.length()).map { d.members.getJSONObject(it) }
                    .filter { it.getString("status") != "exited" && it.getString("full_name").trim().equals(m.getString("full_name").trim(), true) }
                    .sortedBy { it.getString("account_id") }.map { it.getString("id") }
                Glass {
                    Photo(session, "member-photos/${m.getString("id")}/image", 64.dp)
                    Text(m.getString("full_name") + if (same.size > 1) " (${same.indexOf(m.getString("id")) + 1})" else "", style = MaterialTheme.typography.titleMedium)
                    Text("$title \u00b7 ${m.getString("status")}")
                    if (!m.isNull("pending_role_id")) {
                        val offered = roles.firstOrNull { it.getString("id") == m.getString("pending_role_id") }?.getString("name") ?: "a new role"
                        Text("Offered $offered. Waiting for them to accept.")
                        if (d.canChooseRole) TextButton(enabled = !busy, onClick = {
                            run {
                                call(session, "cancel_role_offer", JSONObject().put("p_membership", m.getString("id")))
                                "Offer cancelled."
                            }
                        }) { Text("Cancel offer") }
                    }
                    if (d.canRegister && m.getString("status") == "invited") Button(enabled = !busy, onClick = {
                        run {
                            val code = call(session, "issue_member_code", JSONObject().put("p_membership", m.getString("id")).put("p_purpose", "member")).trim().trim('"')
                            "Give ${m.getString("full_name")} these two:\nAccount ID: ${m.getString("account_id")}\nCode: $code"
                        }
                    }) { Text("Get code") }
                    if (d.canRegister && (m.getString("status") == "invited" || m.getString("status") == "submitted")) {
                        val who = m.getString("id")
                        TextButton(enabled = !busy, onClick = { adding = if (adding == who) null else who; later.clear() }) { Text("Add details") }
                        if (adding == who) {
                            DetailInputs(later, needed)
                            Button(enabled = !busy && later.values.any { it.isNotBlank() }, onClick = {
                                run {
                                    val main = rows(session, "memberships?select=phone&id=eq.$who").getJSONObject(0).optString("phone")
                                    saveDetails(session, who, main, later.toMap(), needed)
                                    adding = null
                                    "Details saved."
                                }
                            }) { Text("Save details") }
                        }
                    }
                    val id = m.getString("id")
                    val status = m.getString("status")
                    if (d.canChooseRole && id != d.me && (status == "active" || status == "invited")) {
                        TextButton(onClick = { editing = if (editing == id) null else id }) { Text("Manage") }
                        if (editing == id) {
                            roles.forEach { r ->
                                FilterChip(selected = r.getString("id") == m.getString("role_id"), enabled = !busy, onClick = {
                                    run {
                                        call(session, "assign_role", JSONObject().put("p_membership", id).put("p_role", r.getString("id")))
                                        val now = rows(session, "memberships?select=pending_role_id&id=eq.$id").getJSONObject(0)
                                        if (now.isNull("pending_role_id")) "Role changed." else "Offer sent. The role changes when the member accepts."
                                    }
                                }, label = { Text(r.getString("name")) })
                            }
                            if (status == "active") {
                                OutlinedTextField(reason, { reason = it }, label = { Text("Reason for suspending") })
                                OutlinedButton(enabled = !busy && reason.isNotBlank(), onClick = {
                                    val why = reason.trim()
                                    run {
                                        call(session, "suspend_member", JSONObject().put("p_membership", id).put("p_reason", why))
                                        reason = ""
                                        "Member suspended."
                                    }
                                }) { Text("Suspend") }
                            }
                        }
                    }
                    if (d.canChooseRole && id != d.me) {
                        TextButton(enabled = !busy, onClick = { removing = if (removing == id) null else id; reason = "" }) { Text("Remove member") }
                        if (removing == id) {
                            OutlinedTextField(reason, { reason = it }, label = { Text("Reason for removing") })
                            Button(enabled = !busy && reason.isNotBlank(), onClick = {
                                val why = reason.trim()
                                run {
                                    call(session, "remove_member", JSONObject().put("p_membership", id).put("p_kind", "removed").put("p_reason", why))
                                    removing = null
                                    reason = ""
                                    "Member removed."
                                }
                            }) { Text("Yes, remove ${m.getString("full_name")}") }
                        }
                    }
                    val chair = roles.any { it.getString("id") == m.getString("role_id") && it.getString("key") == "chief_admin" }
                    val forgot = if (chair) d.canRecoverChair else d.canResetPin
                    val phoneToo = if (chair) d.canRecoverChair else d.canAddPhone
                    if (status == "active" && id != d.me) listOf(
                        Triple("recovery", "Forgot PIN", forgot), Triple("device", "New phone", phoneToo),
                    ).filter { it.third }.forEach { (purpose, label, _) ->
                        TextButton(enabled = !busy, onClick = {
                            run {
                                val code = call(session, "issue_member_code", JSONObject().put("p_membership", id).put("p_purpose", purpose)).trim().trim('"')
                                "It works only after another official approves it under Approvals. It lasts 48 hours.\n" +
                                    "Give ${m.getString("full_name")} these two:\nAccount ID: ${m.getString("account_id")}\nCode: $code"
                            }
                        }) { Text(label) }
                    }
                    if (d.canChooseRole && status == "suspended") OutlinedButton(enabled = !busy, onClick = {
                        run {
                            call(session, "reinstate_member", JSONObject().put("p_membership", id))
                            "Member reinstated."
                        }
                    }) { Text("Reinstate") }
                }
            }
        } else if (note.isEmpty()) CircularProgressIndicator()
        TextButton(onClick = onBack) { Text("Back") }
    }
}

private val detailFields = listOf(
    "address" to "Address",
    "date_of_birth" to "Date of birth (1990-05-31)",
    "occupation" to "Occupation",
    "phones" to "Other phone",
    "nin" to "National ID number",
    "next_of_kin_name" to "Next of kin",
    "next_of_kin_phone" to "Next of kin phone",
)

private suspend fun required(s: Session): Set<String> {
    val a = bylaws(s).optJSONObject("membership")?.optJSONArray("required_fields") ?: return emptySet()
    return (0 until a.length()).map { a.getString(it) }.toSet()
}

@Composable
private fun DetailInputs(values: MutableMap<String, String>, needed: Set<String>) {
    Text("* means your group requires it")
    detailFields.forEach { (key, label) ->
        OutlinedTextField(values[key] ?: "", { values[key] = it }, label = { Text(if (key in needed) "$label *" else label) })
    }
}

/** Saves what was typed. The main phone is always the first number in the list of phones. */
private suspend fun saveDetails(s: Session, id: String, mainPhone: String, values: Map<String, String>, needed: Set<String>) {
    val d = JSONObject()
    values.forEach { (k, v) -> if (k != "phones" && v.isNotBlank()) d.put(k, v.trim()) }
    val other = values["phones"]?.trim().orEmpty()
    if (other.isNotEmpty() || "phones" in needed) {
        d.put("phones", JSONArray(listOf(mainPhone, other).filter { it.isNotEmpty() }.distinct()))
    }
    if (d.length() > 0) call(s, "set_applicant_details", JSONObject().put("p_membership", id).put("p_details", d))
}
